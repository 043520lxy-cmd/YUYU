package com.fengkao.timetable.data.parcel

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class XiaomiExpressProviderTest {

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                val updated = transform(state.value)
                state.value = updated
                updated
            }
    }

    private lateinit var server: MockWebServer
    private lateinit var store: ParcelStore
    private lateinit var provider: XiaomiExpressProvider

    private val testCipher = object : ParcelCipher {
        override fun encrypt(plain: String): String =
            "ENC:" + Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))

        override fun decrypt(encoded: String): String {
            require(encoded.startsWith("ENC:"))
            return String(Base64.getDecoder().decode(encoded.removePrefix("ENC:")), Charsets.UTF_8)
        }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = ParcelStore(InMemoryPreferencesDataStore(), testCipher)
        val baseUrl = server.url("/").toString().trimEnd('/')
        val http = OkHttpClient()
        provider = XiaomiExpressProvider(
            store = store,
            passportBase = baseUrl,
            assistantBase = baseUrl,
            stsBase = baseUrl,
            client = http,
            longPollClient = http,
            nowProvider = { 1_760_000_010_000L },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun qrLoginFlow_completesStsCallback_encryptsCredentialsAndSyncsPhones() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')

        // 1. startQrLogin 响应（含 &&&START&&& 安全前缀）+ 预取二维码图片
        server.enqueue(
            MockResponse().setBody(
                """&&&START&&&{"result":"ok","code":0,"qr":"$baseUrl/qr.png","lp":"$baseUrl/lp/poll?ticket=t1","timeout":120}"""
            )
        )
        server.enqueue(MockResponse().setBody("PNG_BYTES"))

        val ticket = provider.startQrLogin().getOrThrow()
        assertEquals("$baseUrl/qr.png", ticket.qrUrl)
        assertEquals("$baseUrl/lp/poll?ticket=t1", ticket.pollingUrl)

        // 2. pollQrLogin 扫码确认 -> STS 回调签发 serviceToken -> 拉取初始绑定手机号
        server.enqueue(
            MockResponse().setBody(
                """&&&START&&&{"code":0,"userId":"288123456","cUserId":"c_288","passToken":"pt_secret","ssecurity":"ssec_key","nonce":"998877","nickname":"测试同学","location":"$baseUrl/sts?ticket=st_1"}"""
            )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Set-Cookie", "serviceToken=st_live_token_abc; Path=/")
                .addHeader("Set-Cookie", "cUserId=c_288; Path=/")
                .setBody("ok")
        )

        val pollState = provider.pollQrLogin(ticket)
        assertTrue(pollState is XiaomiQrPollState.Authorized)
        val authorized = pollState as XiaomiQrPollState.Authorized
        assertEquals("测试同学", authorized.account.displayName)
        assertTrue(provider.isConfigured())

        // 验证 STS 请求携带了 clientSign 且本地凭据已加密保存
        val loginUrlReq = server.takeRequest()
        assertTrue(loginUrlReq.path!!.startsWith("/longPolling/loginUrl"))
        server.takeRequest() // /qr.png
        server.takeRequest() // /lp/poll
        val stsReq = server.takeRequest()
        assertTrue("STS callback must include clientSign", stsReq.path!!.contains("clientSign="))

        val savedCred = provider.loadSessionCredential()
        assertNotNull(savedCred)
        assertEquals("st_live_token_abc", savedCred!!.serviceToken)
    }

    @Test
    fun bindAndUnbindPhones_persistsEncryptedMultiPhoneList() = runBlocking {
        // 先写入有效会话（带 cUserId 与 serviceToken）
        provider.saveSessionFromWebCookies("userId=10086; cUserId=c_10086; serviceToken=tok_1; passToken=pt_1").getOrThrow()

        // 1. 发送验证码 -> /cpa/express/phone/sendVerificationCode
        server.enqueue(MockResponse().setBody("""{"code":0,"message":"success","data":"null"}"""))
        provider.sendBindPhoneCode("13900139000").getOrThrow()
        val sendReq = server.takeRequest()
        assertTrue(sendReq.path!!.startsWith("/cpa/express/phone/sendVerificationCode?"))
        assertTrue(sendReq.path!!.contains("appkey=yellowpage"))
        assertTrue(sendReq.path!!.contains("sign="))
        assertTrue(sendReq.getHeader("Cookie")!!.contains("serviceToken=tok_1"))
        val sendDecrypted = XiaomiExpressProvider.aesCbcDecryptBase64(sendReq.body.readUtf8())
        assertTrue(sendDecrypted.contains("\"phone\":\"13900139000\""))

        // 2. 校验验证码 + 绑定手机号 -> /cpa/express/phone/checkVerificationCode + /cpa/express/phone/bind(type=1)
        server.enqueue(MockResponse().setBody("""{"code":0,"message":"success","data":"null"}"""))
        server.enqueue(MockResponse().setBody("""{"code":0,"message":"success","data":"null"}"""))
        val afterBind = provider.bindPhone("13900139000", "654321").getOrThrow()
        assertEquals(listOf("13900139000"), afterBind)
        val checkReq = server.takeRequest()
        assertTrue(checkReq.path!!.startsWith("/cpa/express/phone/checkVerificationCode?"))
        val checkDecrypted = XiaomiExpressProvider.aesCbcDecryptBase64(checkReq.body.readUtf8())
        assertTrue(checkDecrypted.contains("\"verificationCode\":\"654321\""))
        val bindReq = server.takeRequest()
        assertTrue(bindReq.path!!.startsWith("/cpa/express/phone/bind?"))
        val bindDecrypted = XiaomiExpressProvider.aesCbcDecryptBase64(bindReq.body.readUtf8())
        assertTrue(bindDecrypted.contains("\"type\":1"))

        // 3. 再绑定第二个手机号（免短信本地关联模式）
        val twoPhones = provider.bindPhone("15800158000", "").getOrThrow()
        assertEquals(listOf("13900139000", "15800158000"), twoPhones)

        // 4. 解绑第一个手机号 -> /cpa/express/phone/bind(type=2)
        server.enqueue(MockResponse().setBody("""{"code":0,"message":"success"}"""))
        val remaining = provider.unbindPhone("13900139000").getOrThrow()
        assertEquals(listOf("15800158000"), remaining)
        val unbindReq = server.takeRequest()
        assertTrue(unbindReq.path!!.startsWith("/cpa/express/phone/bind?"))
        val unbindDecrypted = XiaomiExpressProvider.aesCbcDecryptBase64(unbindReq.body.readUtf8())
        assertTrue(unbindDecrypted.contains("\"type\":2"))
    }

    @Test
    fun syncPackages_fusesWithPhase1NotificationAndEnrichesDetailTrace() = runBlocking {
        val baseTime = 1_760_000_000_000L
        provider.saveSessionFromWebCookies("userId=10086; cUserId=c_10086; serviceToken=tok_ok").getOrThrow()
        provider.bindPhone("13800138000", "").getOrThrow()
        val repo = ParcelRepository(store, listOf(provider))

        // 先写入一条仅有后 4 位尾号与取件码的驿站待取记录
        repo.upsertRecord(
            ParcelRecord(
                id = "station-tail-8821",
                trackingTail = "8821",
                pickupCode = "12-3-4567",
                station = "南区菜鸟驿站",
                status = ParcelStatus.PENDING_PICKUP,
                sources = setOf(ParcelSource.NOTIFICATION),
                pickupSource = ParcelSource.NOTIFICATION,
                updatedAt = baseTime,
            )
        )

        // 随后小米智能助理 /cpa/express/v2/getList 返回 AES-CBC 加密的 expressList
        val listPlain = """
            {
              "expressList": [
                {
                  "mailNo": "YT7512345678821",
                  "cpCode": "YTO",
                  "name": "圆通速递",
                  "itemName": "无线降噪蓝牙耳机",
                  "state": "运输中",
                  "stateNum": 104,
                  "details": [
                    {"time": "2026-11-26 10:00:00", "desc": "已揽收"},
                    {"time": "2026-11-27 08:00:00", "desc": "快件已从南昌发出"}
                  ],
                  "eta": "今日送达",
                  "updateTime": ${baseTime + 2_000L}
                },
                {
                  "mailNo": "SF1423567890555",
                  "cpCode": "SF",
                  "name": "顺丰速运",
                  "itemName": "人体工学鼠标垫",
                  "state": "派送中",
                  "stateNum": 105,
                  "updateTime": ${baseTime + 3_000L}
                }
              ]
            }
        """.trimIndent()
        val encList = XiaomiExpressProvider.aesCbcEncryptBase64(listPlain)
        server.enqueue(MockResponse().setBody("""{"code":0,"message":"success","data":"$encList"}"""))

        // 第二笔包裹无内联轨迹，触发 /cpa/express/v2/query 返回加密 details 补全轨迹
        val detailPlain = """
            {
              "eta": "预计17:00前送达",
              "state": "派送中",
              "stateNum": 105,
              "details": [
                {"time": "2026-11-27 15:20:00", "desc": "顺丰快递员王师傅正在为您派件"}
              ]
            }
        """.trimIndent()
        val encDetail = XiaomiExpressProvider.aesCbcEncryptBase64(detailPlain)
        server.enqueue(MockResponse().setBody("""{"code":0,"message":"success","data":"$encDetail"}"""))

        val report = repo.syncAll(nowMillis = baseTime + 5_000L)
        assertEquals(listOf(ParcelSource.XIAOMI), report.syncedSources)
        assertEquals(2, report.totalParcels)

        val listReq = server.takeRequest()
        assertTrue(listReq.path!!.startsWith("/cpa/express/v2/getList?"))
        val detailReq = server.takeRequest()
        assertTrue(detailReq.path!!.startsWith("/cpa/express/v2/query?"))

        val all = store.parcels()
        val fused = all.first { it.trackingNo == "YT7512345678821" }
        assertEquals("12-3-4567", fused.pickupCode)
        assertEquals("南区菜鸟驿站", fused.station)
        assertEquals("无线降噪蓝牙耳机", fused.title)
        assertEquals(ParcelStatus.PENDING_PICKUP, fused.status)
        assertEquals(setOf(ParcelSource.NOTIFICATION, ParcelSource.XIAOMI), fused.sources)

        val sfDelivering = all.first { it.trackingNo == "SF1423567890555" }
        assertEquals(ParcelStatus.IN_TRANSIT, sfDelivering.status)
        assertEquals(DeliveryStage.DELIVERING, sfDelivering.deliveryStage)
        assertEquals("顺丰快递员王师傅正在为您派件", sfDelivering.latestTrace)
        assertEquals("预计17:00前送达", sfDelivering.etaText)
    }

    @Test
    fun transitionDetector_suppressesFirstBaseline_notifiesDeliveringAndArrivedOnlyOnce() {
        val shipped = ParcelRecord(
            id = "p1",
            trackingNo = "SF100001",
            title = "机械键盘",
            carrier = "顺丰速运",
            status = ParcelStatus.IN_TRANSIT,
            deliveryStage = DeliveryStage.SHIPPED,
            sources = setOf(ParcelSource.XIAOMI),
        )
        val delivering = shipped.copy(
            deliveryStage = DeliveryStage.DELIVERING,
            latestTrace = "快递员正在为您派件",
        )
        val arrived = delivering.copy(
            status = ParcelStatus.PENDING_PICKUP,
            deliveryStage = DeliveryStage.ARRIVED_STATION,
            station = "南区菜鸟驿站",
            pickupCode = "5-1-2026",
        )

        // 1. 首次建立基线：不发送任何通知
        assertTrue(
            ParcelTransitionDetector.detectAlerts(
                previous = emptyList(),
                current = listOf(delivering, arrived),
                firstBaseline = true,
            ).isEmpty()
        )

        // 2. 已发货 -> 派送中：触发 DELIVERING 提醒
        val alerts1 = ParcelTransitionDetector.detectAlerts(
            previous = listOf(shipped),
            current = listOf(delivering),
            firstBaseline = false,
        )
        assertEquals(1, alerts1.size)
        assertEquals(ParcelAlertType.DELIVERING, alerts1.single().type)

        // 3. 持续处于派送中：不重复提醒
        assertTrue(
            ParcelTransitionDetector.detectAlerts(
                previous = listOf(delivering),
                current = listOf(delivering),
                firstBaseline = false,
            ).isEmpty()
        )

        // 4. 派送中 -> 已到站待取：触发 ARRIVED_PENDING_PICKUP 提醒
        val alerts2 = ParcelTransitionDetector.detectAlerts(
            previous = listOf(delivering),
            current = listOf(arrived),
            firstBaseline = false,
        )
        assertEquals(1, alerts2.size)
        assertEquals(ParcelAlertType.ARRIVED_PENDING_PICKUP, alerts2.single().type)
        assertFalse(ParcelTransitionDetector.hasActiveParcels(listOf(arrived.copy(status = ParcelStatus.PICKED_UP))))
    }

    @Test
    fun defaultSidAndStsRedirect_usesVerifiedAssistantSidAndStopsAfterServiceTokenIssued() = runBlocking {
        assertEquals("assistant", XiaomiExpressProvider.DEFAULT_SID)
        assertEquals(
            "https://account.xiaomi.com/pass/serviceLogin?sid=assistant",
            XiaomiExpressProvider.WEB_SERVICE_LOGIN_URL,
        )

        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse().setBody(
                """&&&START&&&{"result":"ok","code":0,"qr":"$baseUrl/qr.png","loginUrl":"https://sgp.account.xiaomi.com/longPolling/login?ticket=t2","lp":"$baseUrl/lp/poll?ticket=t2","timeout":300}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(404)) // 模拟二维码图片拉取失败时保留 loginUrl 兜底

        val ticket = provider.startQrLogin().getOrThrow()
        assertEquals("https://sgp.account.xiaomi.com/longPolling/login?ticket=t2", ticket.loginUrl)

        val loginUrlReq = server.takeRequest()
        assertTrue(loginUrlReq.path!!.contains("sid=assistant"))
        server.takeRequest() // /qr.png

        // 模拟 /sts 302 签发 serviceToken 并重定向至可能返回 404 的根路径落地页，应立即成功落盘不抛 404
        server.enqueue(
            MockResponse().setBody(
                """&&&START&&&{"code":0,"userId":"288999000","cUserId":"c_999","passToken":"pt_ok","ssecurity":"ssec","nonce":"123","location":"$baseUrl/sts?ticket=st_302"}"""
            )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Set-Cookie", "serviceToken=st_from_302; Path=/")
                .addHeader("Location", "$baseUrl/")
        )

        val state = provider.pollQrLogin(ticket)
        assertTrue("Expected Authorized but got $state", state is XiaomiQrPollState.Authorized)
        assertEquals("st_from_302", provider.loadSessionCredential()?.serviceToken)
    }

    @Test
    fun xiaomiStateNum106AndStaleItems_areFilteredAsSignedOrExpired() {
        // stateNum=106 无取件码/待取文案 -> 已签收（不再误判为派送中）
        val (s106, stage106) = XiaomiExpressProvider.mapXiaomiStatusAndStage(
            rawStateCode = "106",
            rawStateDesc = "代签收",
            latestTrace = "快件已由驿站代签收",
            hasPickupCode = false,
        )
        assertEquals(ParcelStatus.PICKED_UP, s106)
        assertEquals(DeliveryStage.SIGNED, stage106)

        // stateNum=106 明确带有取件码且尚未签收 -> 待取件
        val (s106Pending, stage106Pending) = XiaomiExpressProvider.mapXiaomiStatusAndStage(
            rawStateCode = "106",
            rawStateDesc = "已入柜",
            latestTrace = "已存入丰巢快递柜，请凭取件码 829104 取件",
            hasPickupCode = true,
        )
        assertEquals(ParcelStatus.PENDING_PICKUP, s106Pending)
        assertEquals(DeliveryStage.ARRIVED_STATION, stage106Pending)

        // stateNum=105 -> 派送中
        val (s105, stage105) = XiaomiExpressProvider.mapXiaomiStatusAndStage(
            rawStateCode = "105",
            rawStateDesc = "派送中",
            latestTrace = "快递员正在派送",
            hasPickupCode = false,
        )
        assertEquals(ParcelStatus.IN_TRANSIT, s105)
        assertEquals(DeliveryStage.DELIVERING, stage105)
    }
}
