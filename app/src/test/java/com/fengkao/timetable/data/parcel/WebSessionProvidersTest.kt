package com.fengkao.timetable.data.parcel

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class WebSessionProvidersTest {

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
    private lateinit var vault: WebSessionVaultManager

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
        vault = WebSessionVaultManager(store)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun cookieVault_strictlyIsolatesDomainsAndSupportsIndependentLogout() = runBlocking {
        // 仅含访客预下发令牌（cookie2 / _m_h5_tk / tracknick）时，不应被误判为已登录淘宝账号
        val guestAttempt = vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.TAOBAO,
            domainCookies = mapOf(
                "taobao.com" to "cookie2=guest_c2; _m_h5_tk=guestTok_999; tracknick=lastRememberedUser",
            ),
        )
        assertTrue("Guest MTOP cookies must not pass Taobao auth check", guestAttempt.isFailure)

        vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.TAOBAO,
            domainCookies = mapOf(
                "taobao.com" to "unb=220012345; sgcookie=E100valid; cookie2=tb_secret_1; _m_h5_tk=tok123_999; lgc=testUser",
                // 混入非淘宝域名应被直接丢弃，绝不污染淘宝 Cookie 沙盒
                "jd.com" to "pt_key=polluted_jd_key",
            ),
        ).getOrThrow()

        vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.JD,
            domainCookies = mapOf("jd.com" to "pt_key=jd_secret_1; pt_pin=jdStudent"),
        ).getOrThrow()

        vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.PDD,
            domainCookies = mapOf("yangkeduo.com" to "PDDAccessToken=pdd_tok_1; pdd_user_id=99008877"),
        ).getOrThrow()

        val tbJar = vault.loadCookieJar(EcommerceSessionPlatform.TAOBAO)
        assertNotNull(tbJar)
        assertNull("Taobao jar must reject jd.com cookies", tbJar!!.cookieMap()["pt_key"])
        assertEquals("tb_secret_1", tbJar.cookieMap()["cookie2"])

        // 单独退出拼多多后，淘宝与京东会话完好无损
        vault.logoutPlatform(EcommerceSessionPlatform.PDD)
        assertNull(vault.loadCookieJar(EcommerceSessionPlatform.PDD))
        assertNotNull(vault.loadCookieJar(EcommerceSessionPlatform.TAOBAO))
        assertNotNull(vault.loadCookieJar(EcommerceSessionPlatform.JD))
    }

    @Test
    fun threeWayAcceptance_notificationPlusXiaomiPlusTaobao_deduplicatesIntoOneCompleteCardAndKeepsPrivacyAndSignedOrders() =
        runBlocking {
            val baseTime = 1_760_000_000_000L
            val baseUrl = server.url("/").toString().trimEnd('/')
            val http = OkHttpClient()
            var boughtListRequests = 0
            var seenSignedCookieHeader = ""

            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path.startsWith("/cpa/express/v2/getList") -> {
                            val enc = XiaomiExpressProvider.aesCbcEncryptBase64(
                                """
                                {
                                  "expressList": [
                                    {
                                      "mailNo": "YT7512345678821",
                                      "cpCode": "YTO",
                                      "name": "圆通速递",
                                      "state": "运输中",
                                      "stateNum": 104,
                                      "details": [
                                        {"time": "2026-11-27 10:00:00", "desc": "已到达校园派送部"}
                                      ],
                                      "updateTime": ${baseTime + 1_000L}
                                    }
                                  ]
                                }
                                """.trimIndent()
                            )
                            MockResponse().setBody("""{"code":0,"message":"success","data":"$enc"}""")
                        }
                        path.startsWith("/h5/mtop.taobao.order.queryboughtlistv2/1.0/") -> {
                            boughtListRequests++
                            val hasSign = path.contains("sign=")
                            if (!hasSign) {
                                // 第一步握手刷新 _m_h5_tk / _m_h5_tk_enc
                                MockResponse()
                                    .addHeader("Set-Cookie", "_m_h5_tk=freshToken999_1760000999; Path=/; Domain=.taobao.com")
                                    .addHeader("Set-Cookie", "_m_h5_tk_enc=enc999; Path=/; Domain=.taobao.com")
                                    .setBody("""{"ret":["FAIL_SYS_TOKEN_EMPTY::令牌为空"]}""")
                            } else {
                                seenSignedCookieHeader = request.getHeader("Cookie").orEmpty()
                                val innerResult = """
                                    {
                                      "mainOrders": [
                                        {
                                          "id": "TB_ORD_1",
                                          "extra": {"tradeStatus": "WAIT_BUYER_CONFIRM_GOODS"},
                                          "statusInfo": {"text": "卖家已发货"},
                                          "subOrders": [{"itemInfo": {"title": "Sony WH-1000XM5 降噪耳机", "pic": "//img.alicdn.com/a.jpg"}}]
                                        },
                                        {
                                          "id": "TB_ORD_2",
                                          "extra": {"tradeStatus": "WAIT_BUYER_CONFIRM_GOODS"},
                                          "statusInfo": {"text": "派送中"},
                                          "subOrders": [{"itemInfo": {"title": "维达超韧抽纸24包整箱（号码保护隐私件）", "pic": "//img.alicdn.com/b.jpg"}}]
                                        },
                                        {
                                          "id": "TB_ORD_3",
                                          "extra": {"tradeStatus": "TRADE_FINISHED"},
                                          "statusInfo": {"text": "交易成功"},
                                          "subOrders": [{"itemInfo": {"title": "今日已签收的机械键盘键帽", "pic": "//img.alicdn.com/c.jpg"}}]
                                        },
                                        {
                                          "id": "TB_ORD_CLOSED",
                                          "extra": {"tradeStatus": "TRADE_CLOSED"},
                                          "statusInfo": {"text": "交易关闭"},
                                          "subOrders": [{"itemInfo": {"title": "已取消订单不应入库"}}]
                                        }
                                      ]
                                    }
                                """.trimIndent()
                                val wrapper = org.json.JSONObject()
                                    .put("ret", org.json.JSONArray().put("SUCCESS::调用成功"))
                                    .put("data", org.json.JSONObject().put("result", innerResult))
                                MockResponse().setBody("mtopjsonp1(${wrapper})")
                            }
                        }
                        path.contains("/wow/z/app/mtb/logisticsV2/h5-detail") && path.contains("bizOrderId=TB_ORD_1") -> {
                            val ssrJson = """
                                {
                                  "result": {
                                    "data": {
                                      "newLogistics": {
                                        "fields": {
                                          "mailNo": "YT7512345678821",
                                          "logisticCompany": {"name": "圆通速递", "mailNo": "YT7512345678821"},
                                          "multiStage": [
                                            {"title": "待取件", "subtitle": "2026-11-27 11:00:00", "labelDesc": {"richContent": [{"text": "已存放至代收点，取件码 旧码000"}]}}
                                          ]
                                        }
                                      }
                                    }
                                  }
                                }
                            """.trimIndent()
                            MockResponse().setBody("<html><script>window['__ICE_SUSPENSE_LOADER__']['undefined'] = $ssrJson;</script></html>")
                        }
                        path.contains("/wow/z/app/mtb/logisticsV2/h5-detail") && path.contains("bizOrderId=TB_ORD_2") -> {
                            val ssrJson = """
                                {
                                  "result": {
                                    "data": {
                                      "newLogistics": {
                                        "fields": {
                                          "mailNo": "JT5210009991111",
                                          "logisticCompany": {"name": "极兔速递", "mailNo": "JT5210009991111"},
                                          "multiStage": [
                                            {"title": "派送中", "subtitle": "2026-11-27 12:30:00", "labelDesc": {"richContent": [{"text": "极兔派件员正在派送"}]}}
                                          ]
                                        }
                                      }
                                    }
                                  }
                                }
                            """.trimIndent()
                            MockResponse().setBody("<html><script>window['__ICE_SUSPENSE_LOADER__']['undefined'] = $ssrJson;</script></html>")
                        }
                        path.contains("/wow/z/app/mtb/logisticsV2/h5-detail") && path.contains("bizOrderId=TB_ORD_3") -> {
                            val ssrJson = """
                                {
                                  "result": {
                                    "data": {
                                      "newLogistics": {
                                        "fields": {
                                          "mailNo": "SF1423567890555",
                                          "logisticCompany": {"name": "顺丰速运", "mailNo": "SF1423567890555"},
                                          "multiStage": [
                                            {"title": "已签收", "subtitle": "2026-11-27 15:20:00", "labelDesc": {"richContent": [{"text": "您的快件已由本人签收"}]}}
                                          ]
                                        }
                                      }
                                    }
                                  }
                                }
                            """.trimIndent()
                            MockResponse().setBody("<html><script>window['__ICE_SUSPENSE_LOADER__']['undefined'] = $ssrJson;</script></html>")
                        }
                        path.startsWith("/h5/mtop.taobao.logisticstracedetailservice.queryalltrace/1.0/") -> {
                            MockResponse().setBody(
                                """
                                {
                                  "ret": ["SUCCESS::调用成功"],
                                  "data": {
                                    "result": [
                                      {
                                        "cpName": "中通快递",
                                        "packageItems": [{"goodsName": "菜鸟反查补全的蓝牙音箱", "itemPic": "//img.alicdn.com/speaker.jpg"}],
                                        "fullTraceDetail": [
                                          {"time": "2026-11-27 09:00:00", "desc": "已揽收"},
                                          {"time": "2026-11-27 14:00:00", "desc": "快件已到达南昌转运中心"}
                                        ]
                                      }
                                    ]
                                  }
                                }
                                """.trimIndent()
                            )
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val xiaomiProvider = XiaomiExpressProvider(
                store = store,
                passportBase = baseUrl,
                assistantBase = baseUrl,
                stsBase = baseUrl,
                client = http,
                longPollClient = http,
                nowProvider = { baseTime + 5_000L },
            )
            xiaomiProvider.saveSessionFromWebCookies("userId=10001; cUserId=c_10001; serviceToken=xm_tok").getOrThrow()
            xiaomiProvider.bindPhone("13800138000", "").getOrThrow()

            // 预置一条本地无商品名的小米包裹，验证菜鸟 queryalltrace 跨源补全
            val repo = ParcelRepository(store)
            repo.upsertRecord(
                ParcelRecord(
                    id = "xm_ZT998877665544",
                    trackingNo = "ZT998877665544",
                    carrier = "中通快递",
                    status = ParcelStatus.IN_TRANSIT,
                    sources = setOf(ParcelSource.XIAOMI),
                    updatedAt = baseTime,
                )
            )

            vault.savePlatformCookies(
                platform = EcommerceSessionPlatform.TAOBAO,
                domainCookies = mapOf("taobao.com" to "unb=22009988; sgcookie=E100ok; cookie2=tb_ok; _m_h5_tk=oldToken_12345"),
            ).getOrThrow()
            val taobaoProvider = TaobaoSessionProvider(
                store = store,
                vault = vault,
                apiBaseUrl = baseUrl,
                allowLoopbackForTest = true,
                baseClient = http,
            )

            repo.registerProvider(xiaomiProvider)
            repo.registerProvider(taobaoProvider)

            // 1. 先进入仅含后 4 位尾号 8821 + 精确驿站与取件码的待取记录
            repo.upsertRecord(
                ParcelRecord(
                    id = "station-tail-8821",
                    trackingTail = "8821",
                    pickupCode = "12-3-4567",
                    station = "南区商业街菜鸟驿站",
                    carrier = "圆通速递",
                    status = ParcelStatus.PENDING_PICKUP,
                    sources = setOf(ParcelSource.NOTIFICATION),
                    pickupSource = ParcelSource.NOTIFICATION,
                    updatedAt = baseTime,
                )
            )

            // 2. 并发执行 Phase 2 小米同步 + Phase 3 淘宝新协议同步（仅拉取在途与待取，自动跳过未追踪的历史已签收订单 TB_ORD_3）
            val report = repo.syncAll(nowMillis = baseTime + 5_000L)
            assertEquals(2, report.syncedSources.size)
            assertEquals(3, report.totalParcels)
            assertTrue("Must execute 2-step MTOP token handshake", boughtListRequests >= 2)
            assertTrue("Signed MTOP call must send refreshed single _m_h5_tk", seenSignedCookieHeader.contains("_m_h5_tk=freshToken999_1760000999"))
            assertFalse("Signed MTOP call must not leak stale duplicate _m_h5_tk", seenSignedCookieHeader.contains("oldToken_12345"))

            val parcels = store.parcels()
            assertEquals(3, parcels.size)

            // 验收标准 1：三源同一包裹仅展示 1 条，且同时具备淘宝商品名、商品封面图、完整运单号、精确驿站名与取件码
            val fused = parcels.first { it.trackingNo == "YT7512345678821" }
            assertEquals("Sony WH-1000XM5 降噪耳机", fused.title)
            assertEquals("https://img.alicdn.com/a.jpg", fused.imageUrl)
            assertEquals("南区商业街菜鸟驿站", fused.station)
            assertEquals("12-3-4567", fused.pickupCode)
            assertEquals(ParcelStatus.PENDING_PICKUP, fused.status)
            assertEquals(
                setOf(ParcelSource.NOTIFICATION, ParcelSource.XIAOMI, ParcelSource.TAOBAO),
                fused.sources,
            )

            // 号码保护隐私件也被淘宝会话成功补齐（含封面图）
            val privacyOrder = parcels.first { it.trackingNo == "JT5210009991111" }
            assertEquals("维达超韧抽纸24包整箱（号码保护隐私件）", privacyOrder.title)
            assertEquals("https://img.alicdn.com/b.jpg", privacyOrder.imageUrl)
            assertEquals(DeliveryStage.DELIVERING, privacyOrder.deliveryStage)

            // 未追踪过的历史已签收订单（TB_ORD_3 / SF1423567890555）不会灌入列表
            assertTrue("Historical signed order must not be imported", parcels.none { it.trackingNo == "SF1423567890555" })

            // 菜鸟 queryalltrace 反查补全小米无标题运单的名称与商品封面图
            val enriched = parcels.first { it.trackingNo == "ZT998877665544" }
            assertEquals("菜鸟反查补全的蓝牙音箱", enriched.title)
            assertEquals("https://img.alicdn.com/speaker.jpg", enriched.imageUrl)
            assertEquals(setOf(ParcelSource.XIAOMI, ParcelSource.TAOBAO), enriched.sources)
        }

    @Test
    fun taobaoMtop_rgv587RiskAndTokenRetry_surfacesClearDiagnosticInsteadOfSilentZero() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val http = OkHttpClient()
        var signedAttempts = 0

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (!path.contains("sign=")) {
                    return MockResponse()
                        .addHeader("Set-Cookie", "_m_h5_tk=tok1_1000; Path=/")
                        .setBody("""{"ret":["FAIL_SYS_TOKEN_EMPTY::空"]}""")
                }
                signedAttempts++
                return if (signedAttempts == 1) {
                    MockResponse()
                        .addHeader("Set-Cookie", "_m_h5_tk=tok2_2000; Path=/")
                        .setBody("""{"ret":["FAIL_SYS_TOKEN_EXOIRED::令牌过期"]}""")
                } else {
                    MockResponse().setBody("""{"ret":["RGV587_ERROR::SM::哎哟喂,被挤爆啦,请稍后重试"]}""")
                }
            }
        }

        vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.TAOBAO,
            domainCookies = mapOf("taobao.com" to "unb=22009988; sgcookie=E100ok; cookie2=tb_ok"),
        ).getOrThrow()

        val provider = TaobaoSessionProvider(
            store = store,
            vault = vault,
            apiBaseUrl = baseUrl,
            allowLoopbackForTest = true,
            baseClient = http,
        )
        val result = provider.sync()
        assertTrue("RGV587 must fail with explicit message, not silent 0-parcel success", result is ProviderSyncResult.Failure)
        assertEquals(2, signedAttempts)
        assertTrue((result as ProviderSyncResult.Failure).summary.contains("RGV587"))
    }

    @Test
    fun jdWebCaptureParser_parsesSignedAndActiveOrdersAndTrackDom_andProviderPersistsRefreshedCookies() = runBlocking {
        val now = 1_760_000_000_000L
        val jdOrderListPayload = """
            __yuJdWrap_cb({
              "body": {
                "totalNum": 3,
                "orderList": [
                  {
                    "orderId": "300188990011",
                    "orderType": "22",
                    "orderStatusInfo": {"orderStatusName": "已完成", "originOrderStatus": "1024"},
                    "progressInfo": {"content": "您的订单已由本人签收，感谢您在京东购物", "tip": "2026-11-27 14:22:00"},
                    "wareInfoList": [{"wareName": "苹果 Apple Pencil Pro 手写笔", "skuId": "1001", "imageUrl": "//img14.360buyimg.com/n2/pencil.jpg"}],
                    "shopInfo": {"shopId": "1000001"}
                  },
                  {
                    "orderId": "300188990022",
                    "orderType": "22",
                    "orderStatusInfo": {"orderStatusName": "等待收货", "originOrderStatus": "32"},
                    "progressInfo": {
                      "content": "您的包裹已放入图书馆京东自提柜，取件码 829104",
                      "tip": "2026-11-27 16:05:00",
                      "progressLink": "//trade.m.jd.com/order/deal_wuliu_jdm.shtml?dealId=300188990022"
                    },
                    "wareInfoList": [{"wareName": "小米 67W 氮化镓充电头", "skuId": "1002", "imgPath": "jfs/t1/12345/1/2026/charger.jpg"}]
                  },
                  {
                    "orderId": "300188990099",
                    "orderStatusInfo": {"orderStatusName": "已取消"},
                    "wareInfoList": [{"wareName": "取消订单应跳过"}]
                  }
                ]
              }
            })
        """.trimIndent()

        val parsed = JdWebCaptureParser.parseCapturedEntries(listOf("" to jdOrderListPayload), now)
        assertEquals(2, parsed.size)
        assertEquals(3, JdWebCaptureParser.extractTotalNumEntries(listOf("" to jdOrderListPayload)))

        val signed = parsed.first { it.orderId == "300188990011" }.record
        assertEquals("苹果 Apple Pencil Pro 手写笔", signed.title)
        assertEquals("https://img14.360buyimg.com/n2/pencil.jpg", signed.imageUrl)
        assertEquals(ParcelStatus.PICKED_UP, signed.status)
        assertEquals(DeliveryStage.SIGNED, signed.deliveryStage)

        val pending = parsed.first { it.orderId == "300188990022" }.record
        assertEquals("jd_order_300188990022", pending.id)
        // 严禁把京东订单号冒充成快递单号；未拿到真实 JD/承运商单号前 trackingNo 必须为 null
        assertNull(pending.trackingNo)
        assertEquals("小米 67W 氮化镓充电头", pending.title)
        assertEquals("829104", pending.pickupCode)
        assertEquals("https://img10.360buyimg.com/n2/jfs/t1/12345/1/2026/charger.jpg", pending.imageUrl)
        assertEquals(ParcelStatus.PENDING_PICKUP, pending.status)

        val domRaw = org.json.JSONObject.quote(
            """
            订单跟踪
            国内承运人：京东快递
            运单号：JDX009988776655
            您的快件已到达【南昌高新营业部】，派送员张师傅正在为您派送
            2026-11-27 17:10:00
            """.trimIndent()
        )
        val track = JdWebCaptureParser.parseTrackDom(domRaw, orderId = "300188990022")
        assertNotNull(track)
        assertEquals("JDX009988776655", track!!.waybillNo)
        assertEquals("京东快递", track.carrier)
        assertTrue(track.latestTrace!!.contains("南昌高新营业部"))

        // 验证二级物流页 get_logistics_list_by_order_m JSON 提取真实 carriageId / pickCode
        val trackJson = """
            {
              "body": {
                "carriageId": "JDV012345678901",
                "carrierName": "京东快递",
                "pickCode": "5-2-8899",
                "trackNodeVOList": [
                  {"opeRemark": "您的快件已存入南区京东自提柜", "opeTime": "2026-11-27 18:30:00"}
                ]
              }
            }
        """.trimIndent()
        val trackFromJson = JdWebCaptureParser.parseTrackPayloadsAndDom(
            jsonPayloads = listOf(trackJson),
            rawDomEvalValue = null,
            orderId = "300188990022",
        )
        assertNotNull(trackFromJson)
        assertEquals("JDV012345678901", trackFromJson!!.waybillNo)
        assertEquals("京东快递", trackFromJson.carrier)
        assertEquals("5-2-8899", trackFromJson.pickupCode)

        vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.JD,
            domainCookies = mapOf("jd.com" to "pt_key=jd_old; pt_pin=student1"),
        ).getOrThrow()

        val fakeJdFetcher = object : JdWebOrderFetcher {
            override suspend fun fetchOrders(
                storedCookieMap: Map<String, String>,
                nowMillis: Long,
                activeLocalTrackings: Set<String>,
                activeLocalOrderIds: Set<String>,
            ): WebOrderCaptureResult = WebOrderCaptureResult.Success(
                parcels = parsed.map { it.record },
                refreshedDomainCookies = mapOf("jd.com" to "pt_key=jd_fresh; pt_pin=student1"),
            )
        }
        val provider = JdSessionProvider(store = store, vault = vault, webFetcher = fakeJdFetcher)
        val res = provider.sync()
        assertTrue(res is ProviderSyncResult.Success)
        val ok = res as ProviderSyncResult.Success
        // 未追踪过的历史已完成京东单被过滤，仅保留在途/待取件包裹
        assertEquals(1, ok.parcels.size)
        assertEquals("jd_order_300188990022", ok.parcels.single().id)
        assertNull(ok.parcels.single().trackingNo)
        assertTrue(ok.summary.contains("共 1 笔在途/待取包裹"))
        assertEquals("jd_fresh", vault.loadCookieJar(EcommerceSessionPlatform.JD)!!.cookieMap()["pt_key"])

        // 验证英文 Accomplish、showRemove=1、仅含评价/再次购买按钮、以及非 order_list_m 杂项接口全部被正确识别/过滤
        val nov27 = PddWebCaptureParser.parseOrderSnDateMillis("261127-000001")!!
        val mixedEntries = listOf(
            // 非 order_list_m 杂项接口：必须被 URL 过滤掉，绝不污染或覆盖主订单列表
            "https://api.m.jd.com/client.action?functionId=data_reportData_m" to """
                {"body":{"orderList":[{"orderId":"3697420005874626","orderStatusInfo":{"stateTip":"Accomplish"}}]}}
            """.trimIndent(),
            // 真正 order_list_m 返回的 Accomplish / showRemove=1 / 老旧单 / 正常在途单
            "https://api.m.jd.com/client.action?functionId=order_list_m&body=%7B%22orderListTag%22%3A128%7D" to """
                {
                  "body": {
                    "orderList": [
                      {
                        "orderId": "3697420005874626",
                        "orderStatusInfo": {"orderStatusName": "Accomplish", "showRemove": 1},
                        "wareInfoList": [{"wareName": "英文Accomplish已完成单"}]
                      },
                      {
                        "orderId": "300100000001",
                        "dateSubmit": "2026-07-10 10:00:00",
                        "orderStatusInfo": {"orderStatusName": "已自提", "originOrderStatus": "1024"},
                        "wareInfoList": [{"wareName": "4个月前已自提京东旧单"}]
                      },
                      {
                        "orderId": "300100000002",
                        "orderStatusInfo": {"orderStatusName": ""},
                        "buttonList": [{"id": "buyAgain", "name": "再次购买"}, {"id": "comment", "name": "评价"}],
                        "wareInfoList": [{"wareName": "仅含评价与再次购买按钮的已完成单"}]
                      },
                      {
                        "orderId": "3699000011223344",
                        "orderStatusInfo": {"orderStatusName": "等待收货", "showRemove": 0},
                        "progressInfo": {"content": "您的快件已发往南昌转运中心", "tip": "2026-11-27 10:00:00"},
                        "wareInfoList": [{"wareName": "罗技无线鼠标", "imageUrl": "//img10.360buyimg.com/n2/mouse.jpg"}]
                      }
                    ]
                  }
                }
            """.trimIndent(),
        )
        val parsedMixed = JdWebCaptureParser.parseCapturedEntries(mixedEntries, nov27)
        val activeOnly = parsedMixed.filter { it.record.status != ParcelStatus.PICKED_UP }
        assertEquals(1, activeOnly.size)
        assertEquals("3699000011223344", activeOnly.single().orderId)
        assertEquals("罗技无线鼠标", activeOnly.single().record.title)
        assertNull(activeOnly.single().record.trackingNo)
        assertTrue(parsedMixed.filter { it.orderId != "3699000011223344" }.all { it.record.status == ParcelStatus.PICKED_UP })

        // 验证 window.orderListData 二维分页数组解析
        val windowListDataJson = """[[{"orderId":"3699000011223344","orderStatusInfo":{"orderStatusName":"等待收货"},"wareInfoList":[{"wareName":"罗技无线鼠标","imageUrl":"//img10.360buyimg.com/n2/mouse.jpg"}]}]]"""
        val fromWindowData = JdWebCaptureParser.parseCapturedEntries(
            listOf("${JdWebCaptureParser.WINDOW_ORDER_LIST_DATA_SOURCE}?tab=waitReceipt" to windowListDataJson),
            nov27,
        )
        assertEquals(1, fromWindowData.size)
        assertEquals("罗技无线鼠标", fromWindowData.single().record.title)

        // 验证清空已取件与删除已取件后再次同步绝不会复活回「已取件」，且自动清理旧版纯数字订单号京东幽灵卡
        val repo = ParcelRepository(store)
        val legacyGhostPickedUp = ParcelRecord(
            id = "jd_3665420004317322",
            trackingNo = "3665420004317322",
            title = null,
            carrier = "京东快递",
            status = ParcelStatus.PICKED_UP,
            manualPickedUp = true,
            sources = setOf(ParcelSource.JD),
            updatedAt = nov27,
        )
        val legacyAccomplishGhost = ParcelRecord(
            id = "jd_3697420005874626",
            trackingNo = "3697420005874626",
            title = null,
            carrier = "京东快递",
            status = ParcelStatus.IN_TRANSIT,
            latestTrace = "Accomplish",
            sources = setOf(ParcelSource.JD),
            updatedAt = nov27,
        )
        val legitimatePickedUp = ParcelRecord(
            id = "xm_JDV000111222333",
            trackingNo = "JDV000111222333",
            title = "正常京东快递件",
            carrier = "京东快递",
            status = ParcelStatus.PICKED_UP,
            sources = setOf(ParcelSource.JD),
            updatedAt = nov27,
        )
        val pruned = ParcelRepository.pruneStalePddOrderPlaceholders(
            listOf(legacyGhostPickedUp, legacyAccomplishGhost, legitimatePickedUp),
            nov27,
        )
        assertEquals(1, pruned.size)
        assertEquals("JDV000111222333", pruned.single().trackingNo)

        // 清空已取件后，即使云端再次返回同一包裹（即便状态仍为待取/在途），也绝不复活回「已取件」
        store.saveParcels(listOf(legitimatePickedUp))
        assertEquals(1, repo.clearPickedUpParcels())
        assertTrue(store.parcels().isEmpty())
        val afterClearFiltered = ParcelRepository.filterIncomingForActiveSync(
            existing = store.parcels(),
            incoming = listOf(legitimatePickedUp.copy(status = ParcelStatus.IN_TRANSIT)),
            manualPickups = store.manualPickups(),
        )
        assertTrue("Cleared picked-up parcel must never resurrect on sync", afterClearFiltered.isEmpty())
        assertTrue(JdWebCaptureParser.hasConfirmedEmptyOrderListEntries(listOf("" to """{"body":{"totalNum":0,"orderList":[]}}""")))
    }

    @Test
    fun pddWebCaptureParser_filtersNoiseKeepsEmptyTrackingOrdersAndExtractsRealExpressDom() = runBlocking {
        val now = 1_760_000_000_000L
        val captures = listOf(
            // 必须排除：状态码表
            "https://mobile.yangkeduo.com/proxy/api/api/express/track/status?pdduid=123" to
                """{"result_list":[{"order_sn":"260729-1755001","status":"SIGN"}]}""",
            // 必须排除：推荐流
            "https://mobile.yangkeduo.com/proxy/api/api/caterham/v3/query/my_order_group?pdduid=123" to
                """{"data":{"goods_list":[{"goods_name":"推荐广告不应入库","order_sn":"FAKE_REC"}]}}""",
            // 真实订单列表：tracking_number 为空，包含今日已签收与在途单
            "https://mobile.yangkeduo.com/proxy/api/api/aristotle/order_list_v4?pdduid=123" to
                """
                {
                  "server_time": 1760000000,
                  "orders": [
                    {
                      "order_sn": "261127-1755001",
                      "order_status_prompt": "已签收",
                      "tracking_number": "",
                      "order_link_url": "order.html?order_sn=261127-1755001",
                      "order_goods": [{"goods_name": "纯棉磨毛宿舍四件套", "goods_number": 1}]
                    },
                    {
                      "order_sn": "261127-1755002",
                      "order_status_prompt": "待收货",
                      "tracking_number": "",
                      "order_link_url": "order.html?order_sn=261127-1755002",
                      "order_goods": [{"goods_name": "得力中性笔 0.5mm 整盒装", "goods_number": 1, "thumb_url": "//t00img.yangkeduo.com/goods/pen.jpg"}]
                    },
                    {
                      "order_sn": "261127-1755999",
                      "order_status_prompt": "退款成功",
                      "order_goods": [{"goods_name": "退款单应跳过"}]
                    }
                  ]
                }
                """.trimIndent(),
        )

        val parsed = PddWebCaptureParser.parseCapturedOrders(captures, now)
        assertEquals(2, parsed.size)
        assertTrue(parsed.none { it.orderSn == "FAKE_REC" || it.orderSn == "261127-1755999" })

        val signedPdd = parsed.first { it.orderSn == "261127-1755001" }
        assertEquals("pdd_order_261127-1755001", signedPdd.record.id)
        assertEquals("纯棉磨毛宿舍四件套", signedPdd.record.title)
        assertEquals(ParcelStatus.PICKED_UP, signedPdd.record.status)
        assertTrue(signedPdd.needsExpressLookup)

        val inTransitPdd = parsed.first { it.orderSn == "261127-1755002" }
        assertEquals(ParcelStatus.IN_TRANSIT, inTransitPdd.record.status)
        assertEquals("https://t00img.yangkeduo.com/goods/pen.jpg", inTransitPdd.record.imageUrl)
        assertTrue(inTransitPdd.needsExpressLookup)

        // 验证仓库级过滤：跳过全新历史已签收订单，同时允许本地原本在追踪中的活跃包裹自动流转至已取件，且支持一键清空已取件
        val repo = ParcelRepository(store)
        val trackedActive = ParcelRecord(
            id = "tracked_1",
            trackingNo = "SF900000111222",
            title = "原本在途今日签收的包裹",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            updatedAt = now,
        )
        repo.upsertRecord(trackedActive)
        val filtered = ParcelRepository.filterIncomingForActiveSync(
            existing = store.parcels(),
            incoming = listOf(
                signedPdd.record, // 未追踪的历史已签收 -> 过滤
                inTransitPdd.record, // 在途 -> 保留
                trackedActive.copy(status = ParcelStatus.PICKED_UP, deliveryStage = DeliveryStage.SIGNED), // 原在途刚签收 -> 保留流转
            ),
        )
        assertEquals(2, filtered.size)
        assertTrue(filtered.none { it.id == signedPdd.record.id })
        assertTrue(filtered.any { it.trackingNo == "SF900000111222" && it.status == ParcelStatus.PICKED_UP })

        repo.upsertRecord(trackedActive.copy(status = ParcelStatus.PICKED_UP, deliveryStage = DeliveryStage.SIGNED))
        repo.upsertRecord(inTransitPdd.record)
        assertEquals(1, repo.clearPickedUpParcels())
        assertEquals(1, store.parcels().size)
        assertEquals(ParcelStatus.IN_TRANSIT, store.parcels().single().status)

        // 验证二级物流页 goods_express.html URL 运单号与 DOM innerText 解析（并截断推荐流）
        val domText = org.json.JSONObject.quote(
            """
            中通快递 : 79126955055649
            复制
            订单编号: 261127-1755001
            已签收2026-11-27 18:21:51
            您的快件已送达，签收人：菜鸟驿站代签
            展开
            即将恢复
            本店已拼10万+件
            券后 9.90
            """.trimIndent()
        )
        val express = PddWebCaptureParser.parseExpressPageResult(
            pageUrl = "https://mobile.yangkeduo.com/goods_express.html?tracking_number=79126955055649&order_sn=261127-1755001",
            rawEvalDomText = domText,
        )
        assertNotNull(express)
        assertEquals("79126955055649", express!!.trackingNo)
        assertEquals("中通快递", express.carrier)
        val latestTrace = express.latestTrace
        assertNotNull(latestTrace)
        assertTrue(latestTrace!!.contains("您的快件已送达"))
        assertFalse("Must truncate bottom recommendation feed", latestTrace.contains("本店已拼"))

        // 验证 0 单合法鉴权响应与 40001 失效响应的区分
        assertEquals(0, PddWebCaptureParser.authenticatedOrderCount("""{"server_time":1760000000,"orders":[]}"""))
        assertNull(PddWebCaptureParser.authenticatedOrderCount("""{"error_code":40001,"error_msg":"not login"}"""))
    }

    @Test
    fun pddOldCompletedOrdersAndNumericStatusFlags_areNeverMisclassifiedAsInTransitAndAutoPruned() {
        // 设定「当前时间」为 2026-11-27
        val nov27 = PddWebCaptureParser.parseOrderSnDateMillis("261127-000001")!!
        val captures = listOf(
            // 必须排除：非 order_list 的杂项接口即使含 order_sn 也不采纳
            "https://mobile.yangkeduo.com/proxy/api/api/order/remind_review?pdduid=123" to
                """{"data":{"order_sn":"260601-999999","goods_name":"半年前评价提醒不应入库"}}""",
            "https://mobile.yangkeduo.com/proxy/api/api/aristotle/order_list_v4?pdduid=123" to
                """
                {
                  "server_time": ${nov27 / 1000},
                  "orders": [
                    {
                      "order_sn": "260715-100001",
                      "order_status_prompt": "拼单成功",
                      "shipping_status": 2,
                      "comment_status": 1,
                      "order_goods": [{"goods_name": "4个月前已签收并评价的旧单"}]
                    },
                    {
                      "order_sn": "260620-100002",
                      "order_status_prompt": "已确认收货",
                      "order_goods": [{"goods_name": "5个月前已确认收货的旧单"}]
                    },
                    {
                      "order_sn": "260510-100003",
                      "order_status_prompt": "",
                      "order_goods": [{"goods_name": "半年前无状态文案的陈旧单"}]
                    },
                    {
                      "order_sn": "261125-200001",
                      "order_status_prompt": "待收货",
                      "shipping_status": 1,
                      "combined_order_status": 3,
                      "order_goods": [{"goods_name": "前天刚买的在途快递"}]
                    },
                    {
                      "order_sn": "261126-200002",
                      "order_status_prompt": "拼单成功，已发货",
                      "shipping_status": 1,
                      "combined_order_status": 3,
                      "after_sales": {"after_sales_status": 1},
                      "order_goods": [{"goods_name": "带价保记录的在途拼多多件"}]
                    },
                    {
                      "order_sn": "261120-200003",
                      "order_status_prompt": "待评价",
                      "shipping_status": 2,
                      "combined_order_status": 4,
                      "order_goods": [{"goods_name": "已收货待评价旧单不应入库"}]
                    }
                  ]
                }
                """.trimIndent(),
        )

        val parsed = PddWebCaptureParser.parseCapturedOrders(captures, nov27)
        assertTrue(parsed.none { it.orderSn == "260601-999999" })

        val filtered = ParcelRepository.filterIncomingForActiveSync(
            existing = emptyList(),
            incoming = parsed.map { it.record },
        )
        assertEquals(2, filtered.size)
        assertTrue(filtered.any { it.title == "前天刚买的在途快递" && it.status == ParcelStatus.IN_TRANSIT })
        assertTrue(filtered.any { it.title == "带价保记录的在途拼多多件" && it.status == ParcelStatus.IN_TRANSIT })
        assertTrue(filtered.none { it.title == "已收货待评价旧单不应入库" })
        // 拼多多 40002 为网络繁忙，不应误判为登录失效；仅 40001/401 才判定需重登
        assertFalse(PddWebCaptureParser.hasAuthExpiredError(listOf("u" to """{"error_code":40002,"error_msg":"手机网络繁忙"}""")))
        assertTrue(PddWebCaptureParser.hasAuthExpiredError(listOf("u" to """{"error_code":40001,"error_msg":"登录已过期"}""")))

        // 验证仓库自动清理此前误入库的超过 45 天纯拼多多陈旧占位记录，但保留近期拼多多单与手工/通知包裹
        val staleLegacy = ParcelRecord(
            id = "pdd_order_260715-100001",
            title = "4个月前旧占位",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.PDD),
            updatedAt = nov27,
        )
        val recentPdd = ParcelRecord(
            id = "pdd_order_261125-200001",
            title = "前天刚买的在途快递",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.PDD),
            updatedAt = nov27,
        )
        val manualOld = staleLegacy.copy(
            id = "pdd_order_260601-manual",
            sources = setOf(ParcelSource.PDD, ParcelSource.MANUAL),
        )
        val afterPrune = ParcelRepository.pruneStalePddOrderPlaceholders(
            existing = listOf(staleLegacy, recentPdd, manualOld),
            nowMillis = nov27,
        )
        assertEquals(2, afterPrune.size)
        assertTrue(afterPrune.none { it.id == staleLegacy.id })
        assertTrue(afterPrune.any { it.id == recentPdd.id })
        assertTrue(afterPrune.any { it.id == manualOld.id })
    }

    @Test
    fun pddUnreceivedSubTabsAndSsrRawData_combinesTransitAndDeliveringAndExtractsWaitPickup() {
        val nov27 = PddWebCaptureParser.parseOrderSnDateMillis("261127-000001")!!

        // 1. 验证 PollSnapshot 解码（含 caps / rawData / href / subTabs）
        val rawDataJson = """
            {
              "stores": {
                "orderListStore": {
                  "orders": [
                    {
                      "orderSn": "261126-300001",
                      "orderStatus": 1,
                      "payStatus": 2,
                      "shippingStatus": 1,
                      "combinedOrderStatus": 3,
                      "orderStatusPrompt": "已发货",
                      "orderGoods": [
                        {"goodsName": "SSR首屏渲染的无线静音鼠标", "thumbUrl": "//t00img.yangkeduo.com/goods/mouse.jpg"}
                      ]
                    },
                    {
                      "orderSn": "261125-300003",
                      "orderStatus": 1,
                      "payStatus": 2,
                      "shippingStatus": 1,
                      "combinedOrderStatus": 3,
                      "orderStatusPrompt": "待收货",
                      "orderGoods": [
                        {"goodsName": "宿舍收纳盒加厚款", "thumbUrl": "//t00img.yangkeduo.com/goods/box.jpg"}
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val unreceivedTabsBody = """
            {
              "count": 3,
              "tab_list": [
                {
                  "type": 1,
                  "tab_name": "运输中",
                  "orders": [
                    {
                      "type": 2,
                      "orders": [
                        {
                          "order_sn": "261126-300001",
                          "order_status_prompt": "运输中",
                          "order_goods": [
                            {"goods_name": "SSR首屏渲染的无线静音鼠标", "thumb_url": "//t00img.yangkeduo.com/goods/mouse.jpg"}
                          ]
                        }
                      ]
                    }
                  ]
                },
                {
                  "type": 1,
                  "tab_name": "派件中",
                  "orders": [
                    {
                      "order_sn": "261126-300002",
                      "order_status_prompt": "派件中",
                      "shipping_status": 1,
                      "tracking_number": "YT7788990011223",
                      "shipping_name": "圆通速递",
                      "order_goods": [
                        {"goods_name": "派件中的纯棉防臭短袜6双装", "thumb_url": "//t00img.yangkeduo.com/goods/socks.jpg"}
                      ]
                    }
                  ]
                },
                {
                  "type": 2,
                  "tab_name": "待取件",
                  "items": [
                    {
                      "pick_up_info": {
                        "company_name": "南区菜鸟驿站",
                        "address": "南区生活广场1楼"
                      },
                      "orders": [
                        {
                          "order_sn": "261125-300003",
                          "tracking_num": "ZT889900112233",
                          "thumb_url": "//t00img.yangkeduo.com/goods/box.jpg",
                          "pick_up_desc": [{"text": "取件码："}, {"text": "8-2-1045"}],
                          "additional_desc": [{"text": "请凭取件码前往南区菜鸟驿站取件"}],
                          "express_link_url": "goods_express.html?tracking_number=ZT889900112233&order_sn=261125-300003"
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val snapshotPayload = org.json.JSONObject()
            .put(
                "caps",
                org.json.JSONArray().put(
                    org.json.JSONObject()
                        .put("u", "api/aristotle/query_unreceived_tabs_express_orders")
                        .put("b", unreceivedTabsBody)
                ),
            )
            .put("rawData", rawDataJson)
            .put("href", "https://mobile.yangkeduo.com/orders.html?type=3")
            .put("subTabs", org.json.JSONArray().put("运输中").put("派件中").put("待取件"))
            .toString()

        val snapshot = PddWebCaptureParser.decodePollSnapshot(org.json.JSONObject.quote(snapshotPayload))
        assertEquals("https://mobile.yangkeduo.com/orders.html?type=3", snapshot.href)
        assertEquals(listOf("运输中", "派件中", "待取件"), snapshot.availableSubTabs)
        assertEquals(1, snapshot.captures.size)
        assertTrue(PddWebCaptureParser.looksRelevant(PddWebCaptureParser.WINDOW_RAW_DATA_SOURCE, snapshot.rawDataJson))
        assertTrue(PddWebCaptureParser.looksRelevant(snapshot.captures.single().first, snapshot.captures.single().second))

        // 2. 合并解析 SSR window.rawData 与 query_unreceived_tabs_express_orders
        val captures = listOf(
            PddWebCaptureParser.WINDOW_RAW_DATA_SOURCE to snapshot.rawDataJson,
            snapshot.captures.single(),
        )
        val parsed = PddWebCaptureParser.parseCapturedOrders(captures, nov27)
        assertEquals(3, parsed.size)

        // 运输中子页签 + SSR window.rawData 融合
        val transit = parsed.first { it.orderSn == "261126-300001" }
        assertEquals("SSR首屏渲染的无线静音鼠标", transit.record.title)
        assertEquals("https://t00img.yangkeduo.com/goods/mouse.jpg", transit.record.imageUrl)
        assertEquals(ParcelStatus.IN_TRANSIT, transit.record.status)
        assertEquals(DeliveryStage.IN_TRANSIT, transit.record.deliveryStage)
        assertTrue(transit.needsExpressLookup)

        // 派件中子页签综合归入运输中 (ParcelStatus.IN_TRANSIT) 并保留 DELIVERING 阶段
        val delivering = parsed.first { it.orderSn == "261126-300002" }
        assertEquals("派件中的纯棉防臭短袜6双装", delivering.record.title)
        assertEquals("YT7788990011223", delivering.record.trackingNo)
        assertEquals("圆通速递", delivering.record.carrier)
        assertEquals(ParcelStatus.IN_TRANSIT, delivering.record.status)
        assertEquals(DeliveryStage.DELIVERING, delivering.record.deliveryStage)
        assertFalse(delivering.needsExpressLookup)

        // 待取件子页签 (type=2 WAIT_PICKUP) 融合 SSR 商品名与驿站/取件码/真实运单号
        val waitPickup = parsed.first { it.orderSn == "261125-300003" }
        assertEquals("宿舍收纳盒加厚款", waitPickup.record.title)
        assertEquals("https://t00img.yangkeduo.com/goods/box.jpg", waitPickup.record.imageUrl)
        assertEquals("ZT889900112233", waitPickup.record.trackingNo)
        assertEquals("南区菜鸟驿站", waitPickup.record.station)
        assertEquals("8-2-1045", waitPickup.record.pickupCode)
        assertEquals(ParcelStatus.PENDING_PICKUP, waitPickup.record.status)
        assertEquals(DeliveryStage.ARRIVED_STATION, waitPickup.record.deliveryStage)
        assertFalse(waitPickup.needsExpressLookup)

        // 3. 验证空 tab_list 鉴权成功判定与 40001 错误捕获
        assertEquals(0, PddWebCaptureParser.authenticatedOrderCount("""{"count":0,"tab_list":[]}"""))
        assertTrue(
            PddWebCaptureParser.looksRelevant(
                "https://mobile.yangkeduo.com/proxy/api/api/aristotle/query_unreceived_tabs_express_orders",
                """{"error_code":40001,"error_msg":"会话过期"}""",
            )
        )
    }

    @Test
    fun pddSignedOrdersInsideUnreceivedTab_areStrictlyExcludedAndReconciledOutOnSync() = runBlocking {
        val nov27 = PddWebCaptureParser.parseOrderSnDateMillis("261127-000001")!!

        // 场景 A：拼多多「待收货」(type=3) 首屏 window.rawData 与 order_list_v4 中混入了
        // 多笔「物流已签收但买家尚未点确认收货」(shipping_status=1, combined_order_status=3) 的订单，
        // 以及「已签收」子页签中的订单；仅「运输中」「派件中」「待取件」3 笔应当保留为活跃包裹。
        val rawDataWithSigned = """
            {
              "stores": {
                "orderListStore": {
                  "orders": [
                    {
                      "orderSn": "261126-400001",
                      "shippingStatus": 1,
                      "combinedOrderStatus": 3,
                      "orderStatusPrompt": "已发货",
                      "orderGoods": [{"goodsName": "真正在途的蓝牙耳机"}]
                    },
                    {
                      "orderSn": "261124-400002",
                      "shippingStatus": 1,
                      "combinedOrderStatus": 3,
                      "orderStatusPrompt": "已签收",
                      "bottomLeftContent": "快件已签收，签收人：本人",
                      "orderGoods": [{"goodsName": "已签收但未点确认收货的单1"}]
                    },
                    {
                      "orderSn": "261123-400003",
                      "shippingStatus": 1,
                      "combinedOrderStatus": 3,
                      "orderStatusPrompt": "待收货",
                      "expressHint": {"message": "快件已签收"},
                      "orderGoods": [{"goodsName": "expressHint提示已签收的单2"}]
                    },
                    {
                      "orderSn": "261122-400004",
                      "shippingStatus": 1,
                      "combinedOrderStatus": 3,
                      "orderStatusPrompt": "待收货",
                      "orderGoods": [{"goodsName": "顶层无签收文案但不在三类子页签内的已签收单3"}]
                    },
                    {
                      "orderSn": "261121-400005",
                      "shippingStatus": 1,
                      "combinedOrderStatus": 3,
                      "orderStatusPrompt": "待收货",
                      "orderGoods": [{"goodsName": "在已签收子页签中的单4"}]
                    }
                  ],
                  "expressOrdersList": [
                    {
                      "orderSn": "261124-400002",
                      "shippingStatus": 1,
                      "combinedOrderStatus": 3,
                      "orderStatusPrompt": "已签收",
                      "orderGoods": [{"goodsName": "已签收但未点确认收货的单1"}]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val tabsWithSigned = """
            {
              "count": 2,
              "tab_list": [
                {
                  "type": 1,
                  "tab_name": "运输中",
                  "orders": [
                    {
                      "order_sn": "261126-400001",
                      "order_status_prompt": "运输中",
                      "order_goods": [{"goods_name": "真正在途的蓝牙耳机"}]
                    }
                  ]
                },
                {
                  "type": 1,
                  "tab_name": "派件中",
                  "orders": [
                    {
                      "order_sn": "261126-400006",
                      "order_status_prompt": "派件中",
                      "tracking_number": "SF100200300400",
                      "order_goods": [{"goods_name": "正在派件的保温杯"}]
                    }
                  ]
                },
                {
                  "type": 1,
                  "tab_name": "已签收",
                  "orders": [
                    {
                      "order_sn": "261121-400005",
                      "shipping_status": 1,
                      "combined_order_status": 3,
                      "order_status_prompt": "待收货",
                      "order_goods": [{"goods_name": "在已签收子页签中的单4"}]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsedWithTabs = PddWebCaptureParser.parseCapturedOrders(
            listOf(
                PddWebCaptureParser.WINDOW_RAW_DATA_SOURCE to rawDataWithSigned,
                "api/aristotle/query_unreceived_tabs_express_orders" to tabsWithSigned,
            ),
            nov27,
        )
        val activeWithTabs = parsedWithTabs.filter { it.record.status != ParcelStatus.PICKED_UP }
        assertEquals(setOf("261126-400001", "261126-400006"), activeWithTabs.map { it.orderSn }.toSet())
        assertTrue(activeWithTabs.all { it.record.status == ParcelStatus.IN_TRANSIT })

        // 场景 B：即使没有 tab_list，单靠 order_status_prompt / expressHint / bottomLeftContent 也能直接剔除已签收单
        val parsedWithoutTabs = PddWebCaptureParser.parseCapturedOrders(
            listOf(PddWebCaptureParser.WINDOW_RAW_DATA_SOURCE to rawDataWithSigned),
            nov27,
        )
        assertEquals(ParcelStatus.PICKED_UP, parsedWithoutTabs.first { it.orderSn == "261124-400002" }.record.status)
        assertEquals(ParcelStatus.PICKED_UP, parsedWithoutTabs.first { it.orderSn == "261123-400003" }.record.status)
        assertEquals(ParcelStatus.IN_TRANSIT, parsedWithoutTabs.first { it.orderSn == "261126-400001" }.record.status)

        // 场景 C：验证 goods_express.html 短日期(MM-dd HH:mm)与头部「已签收」DOM 识别
        val signedDom = org.json.JSONObject.quote(
            """
            圆通速递 : YT556677889900
            已签收
            11-26 15:30
            您的快件已送达，签收人：菜鸟驿站代签
            """.trimIndent()
        )
        val expressDetail = PddWebCaptureParser.parseExpressPageResult(
            pageUrl = "https://mobile.yangkeduo.com/goods_express.html?tracking_number=YT556677889900",
            rawEvalDomText = signedDom,
        )
        assertNotNull(expressDetail)
        assertTrue(expressDetail!!.signedInDom)

        // 场景 D：验证完整拼多多同步后：
        // 1) 未发货占位若已消失会被清理；
        // 2) 已到站的纯拼多多「待取件」若消失于完整待收货列表，平滑流转为「已取件」而非直接删除；
        // 3) 尚未到站的普通「运输中」、手动已取与多源融合记录保持原样，且未追踪的历史已签收单绝不灌入
        vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.PDD,
            domainCookies = mapOf("yangkeduo.com" to "PDDAccessToken=pdd_ok; pdd_user_id=9988"),
        ).getOrThrow()

        val staleUnshippedPdd = ParcelRecord(
            id = "pdd_order_261122-400004",
            title = "已取消的拼多多未发货占位",
            status = ParcelStatus.IN_TRANSIT,
            deliveryStage = DeliveryStage.UNSHIPPED,
            sources = setOf(ParcelSource.PDD),
            updatedAt = nov27,
            platformOrderId = "pdd_order_261122-400004",
        )
        val disappearedPendingPdd = ParcelRecord(
            id = "pdd_order_261122-400005",
            trackingNo = "YT776655443322",
            pickupCode = "5-2-1099",
            station = "南区菜鸟驿站",
            title = "已取件并确认收货的拼多多包裹",
            status = ParcelStatus.PENDING_PICKUP,
            deliveryStage = DeliveryStage.ARRIVED_STATION,
            sources = setOf(ParcelSource.PDD),
            updatedAt = nov27,
            platformOrderId = "pdd_order_261122-400005",
        )
        val missingInTransitPdd = ParcelRecord(
            id = "pdd_order_261125-400006",
            trackingNo = "YT776655443300",
            title = "仍在运输中的拼多多单",
            status = ParcelStatus.IN_TRANSIT,
            deliveryStage = DeliveryStage.IN_TRANSIT,
            sources = setOf(ParcelSource.PDD),
            updatedAt = nov27,
            platformOrderId = "pdd_order_261125-400006",
        )
        val userManualPickedPdd = ParcelRecord(
            id = "pdd_manual_001",
            title = "用户手动标记已取的拼多多单",
            status = ParcelStatus.PICKED_UP,
            manualPickedUp = true,
            sources = setOf(ParcelSource.PDD),
            updatedAt = nov27,
        )
        val fusedXiaomiPdd = ParcelRecord(
            id = "xm_YT999988887777",
            trackingNo = "YT999988887777",
            title = "小米与拼多多融合单",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI, ParcelSource.PDD),
            updatedAt = nov27,
        )
        store.saveParcels(
            listOf(
                staleUnshippedPdd,
                disappearedPendingPdd,
                missingInTransitPdd,
                userManualPickedPdd,
                fusedXiaomiPdd,
            )
        )

        val fakePddFetcher = object : PddWebOrderFetcher {
            override suspend fun fetchOrders(
                storedCookieMap: Map<String, String>,
                nowMillis: Long,
                activeLocalTrackings: Set<String>,
                activeLocalOrderIds: Set<String>,
            ): WebOrderCaptureResult = WebOrderCaptureResult.Success(
                parcels = activeWithTabs.map { it.record } + listOf(
                    // 即便底层不小心传入未在本地追踪的已签收单，PddSessionProvider 也会再次拦截
                    ParcelRecord(
                        id = "pdd_signed_should_drop",
                        title = "已签收不应入库",
                        status = ParcelStatus.PICKED_UP,
                        sources = setOf(ParcelSource.PDD),
                        updatedAt = nov27,
                    ),
                ),
            )
        }
        val pddProvider = PddSessionProvider(store = store, vault = vault, webFetcher = fakePddFetcher)
        val repo = ParcelRepository(store, listOf(pddProvider))
        repo.syncAll(nowMillis = nov27)

        val finalParcels = store.parcels()
        assertTrue("Disappeared pure-PDD UNSHIPPED placeholder must be removed", finalParcels.none { it.id == staleUnshippedPdd.id })
        val archivedPending = finalParcels.firstOrNull { it.id == disappearedPendingPdd.id }
        assertNotNull("Disappeared pure-PDD PENDING_PICKUP must transition to PICKED_UP instead of vanishing", archivedPending)
        assertEquals(ParcelStatus.PICKED_UP, archivedPending!!.status)
        assertEquals(DeliveryStage.SIGNED, archivedPending.deliveryStage)
        assertEquals("5-2-1099", archivedPending.pickupCode)
        assertFalse(archivedPending.manualPickedUp)
        val keptInTransit = finalParcels.firstOrNull { it.id == missingInTransitPdd.id }
        assertNotNull("In-transit pure-PDD parcel must be conservatively preserved", keptInTransit)
        assertEquals(ParcelStatus.IN_TRANSIT, keptInTransit!!.status)
        assertTrue("Untracked incoming signed PDD parcel must never be imported", finalParcels.none { it.id == "pdd_signed_should_drop" })
        assertTrue("User manual picked-up record must be preserved", finalParcels.any { it.id == userManualPickedPdd.id })
        assertTrue("Multi-source Xiaomi+PDD record must be preserved", finalParcels.any { it.id == fusedXiaomiPdd.id })
        assertTrue(finalParcels.any { it.title == "真正在途的蓝牙耳机" && it.status == ParcelStatus.IN_TRANSIT })
        assertTrue(finalParcels.any { it.trackingNo == "SF100200300400" && it.status == ParcelStatus.IN_TRANSIT })
    }

    @Test
    fun pddPickupTransition_handlesExplicitSignedDisappearedConfirmedAndRetentionSafely() = runBlocking {
        val nov28 = PddWebCaptureParser.parseOrderSnDateMillis("261128-000001")!!
        vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.PDD,
            domainCookies = mapOf("yangkeduo.com" to "PDDAccessToken=pdd_ok; pdd_user_id=9988"),
        ).getOrThrow()

        // 场景 1：本地待取拼多多单，在刷新时由拼多多显式返回「已签收」(PICKED_UP) -> 平滑转已取件，且拦截历史未追踪已签收单
        val explicitSignedLocal = ParcelRecord(
            id = "pdd_order_261128-500001",
            trackingNo = "YT112233445566",
            pickupCode = "3-1-2088",
            station = "南区菜鸟驿站",
            title = "拼多多蓝牙降噪耳机",
            carrier = "圆通速递",
            status = ParcelStatus.PENDING_PICKUP,
            deliveryStage = DeliveryStage.ARRIVED_STATION,
            sources = setOf(ParcelSource.PDD),
            updatedAt = nov28 - 3_600_000L,
            platformOrderId = "pdd_order_261128-500001",
        )
        // 场景 2：本地待取纯拼多多单，取件并确认收货后彻底离开待收货列表（甚至整页为空）-> 就地归档为已取件并落盘
        val disappearedLocal = ParcelRecord(
            id = "pdd_order_261128-500002",
            trackingNo = "YT665544332211",
            pickupCode = "6-2-4012",
            station = "北门驿站",
            title = "拼多多纯棉四件套",
            carrier = "圆通速递",
            status = ParcelStatus.PENDING_PICKUP,
            deliveryStage = DeliveryStage.ARRIVED_STATION,
            sources = setOf(ParcelSource.PDD),
            updatedAt = nov28 - 3_600_000L,
            platformOrderId = "pdd_order_261128-500002",
        )
        store.saveParcels(listOf(explicitSignedLocal, disappearedLocal))

        var capturedActiveTrackings: Set<String> = emptySet()
        var capturedActiveOrderIds: Set<String> = emptySet()
        var nextCaptureResult: WebOrderCaptureResult = WebOrderCaptureResult.Success(
            parcels = listOf(
                ParcelRecord(
                    id = "pdd_order_261128-500001",
                    trackingNo = "YT112233445566",
                    title = "拼多多蓝牙降噪耳机",
                    carrier = "圆通速递",
                    status = ParcelStatus.PICKED_UP,
                    deliveryStage = DeliveryStage.SIGNED,
                    latestTrace = "您的快件已签收，签收人：本人取件",
                    sources = setOf(ParcelSource.PDD),
                    updatedAt = nov28,
                    platformOrderId = "pdd_order_261128-500001",
                ),
                // 历史未追踪已签收单：绝不能混入已取件
                ParcelRecord(
                    id = "pdd_order_261001-999999",
                    trackingNo = "YT999900001111",
                    title = "两个月前的历史拼多多订单",
                    status = ParcelStatus.PICKED_UP,
                    deliveryStage = DeliveryStage.SIGNED,
                    sources = setOf(ParcelSource.PDD),
                    updatedAt = nov28,
                    platformOrderId = "pdd_order_261001-999999",
                ),
            ),
            listTruncated = false,
        )

        val dynamicFetcher = object : PddWebOrderFetcher {
            override suspend fun fetchOrders(
                storedCookieMap: Map<String, String>,
                nowMillis: Long,
                activeLocalTrackings: Set<String>,
                activeLocalOrderIds: Set<String>,
            ): WebOrderCaptureResult {
                capturedActiveTrackings = activeLocalTrackings
                capturedActiveOrderIds = activeLocalOrderIds
                return nextCaptureResult
            }
        }
        val repo = ParcelRepository(
            store = store,
            initialProviders = listOf(PddSessionProvider(store = store, vault = vault, webFetcher = dynamicFetcher)),
        )

        // 第 1 次同步：场景 1 显式转已取，场景 2 确认收货消失转已取，历史单被拦截
        repo.syncAll(nowMillis = nov28)
        assertTrue("YT112233445566" in capturedActiveTrackings)
        assertTrue("pdd_order_261128-500001" in capturedActiveOrderIds)

        val afterFirst = store.parcels()
        assertEquals(2, afterFirst.size)
        val rec1 = afterFirst.first { it.id == explicitSignedLocal.id }
        assertEquals(ParcelStatus.PICKED_UP, rec1.status)
        assertEquals(DeliveryStage.SIGNED, rec1.deliveryStage)
        assertEquals("3-1-2088", rec1.pickupCode)
        assertEquals("南区菜鸟驿站", rec1.station)
        assertEquals("您的快件已签收，签收人：本人取件", rec1.latestTrace)
        assertFalse(rec1.manualPickedUp)

        val rec2 = afterFirst.first { it.id == disappearedLocal.id }
        assertEquals(ParcelStatus.PICKED_UP, rec2.status)
        assertEquals(DeliveryStage.SIGNED, rec2.deliveryStage)
        assertEquals("6-2-4012", rec2.pickupCode)
        assertEquals("北门驿站", rec2.station)
        assertFalse(rec2.manualPickedUp)

        val firstLog = store.syncLogsFlow.first().first()
        assertTrue(firstLog.summary.contains("更新签收 1 笔"))
        assertTrue(firstLog.summary.contains("自动归档已取 1 笔"))

        // 第 2 次同步：拼多多返回空列表，已自动归档的两条纯拼多多已取件必须永久保留，绝不再次消失
        nextCaptureResult = WebOrderCaptureResult.Success(parcels = emptyList(), listTruncated = false)
        repo.syncAll(nowMillis = nov28 + 60_000L)
        val afterSecond = store.parcels()
        assertEquals(2, afterSecond.size)
        assertTrue(afterSecond.all { it.status == ParcelStatus.PICKED_UP })

        // 验证「恢复待取」：由于保留了取件码，撤销已取后应准确恢复为 PENDING_PICKUP
        assertTrue(repo.restoreFromPickedUp(disappearedLocal.id, nowMillis = nov28 + 120_000L))
        assertEquals(ParcelStatus.PENDING_PICKUP, store.parcels().first { it.id == disappearedLocal.id }.status)

        // 场景 3：分页截断 (listTruncated = true) 时，不得因列表不全而把待取件误判为已取；多源融合单也不得被纯 PDD 逻辑误翻
        val multiSourcePending = ParcelRecord(
            id = "xm_YT888877776666",
            trackingNo = "YT888877776666",
            pickupCode = "8-1-3033",
            station = "西门驿站",
            title = "小米与拼多多共同追踪的待取单",
            status = ParcelStatus.PENDING_PICKUP,
            deliveryStage = DeliveryStage.ARRIVED_STATION,
            sources = setOf(ParcelSource.XIAOMI, ParcelSource.PDD),
            updatedAt = nov28 + 120_000L,
        )
        store.saveParcels(store.parcels() + multiSourcePending)

        nextCaptureResult = WebOrderCaptureResult.Success(parcels = emptyList(), listTruncated = true)
        repo.syncAll(nowMillis = nov28 + 180_000L)
        assertEquals(ParcelStatus.PENDING_PICKUP, store.parcels().first { it.id == disappearedLocal.id }.status)
        assertEquals(ParcelStatus.PENDING_PICKUP, store.parcels().first { it.id == multiSourcePending.id }.status)

        // 非截断空同步（filteredIncoming 为空）：纯拼多多待取件就地转已取并成功持久化，多源融合单保持待取
        nextCaptureResult = WebOrderCaptureResult.Success(parcels = emptyList(), listTruncated = false)
        repo.syncAll(nowMillis = nov28 + 240_000L)
        assertEquals(ParcelStatus.PICKED_UP, store.parcels().first { it.id == disappearedLocal.id }.status)
        assertEquals(ParcelStatus.PENDING_PICKUP, store.parcels().first { it.id == multiSourcePending.id }.status)

        // 场景 4：删除已自动归档的拼多多已取件后，即便云端再次返回同单号，防复活标记仍彻底拦截
        assertTrue(repo.deleteParcel(explicitSignedLocal.id))
        nextCaptureResult = WebOrderCaptureResult.Success(
            parcels = listOf(explicitSignedLocal.copy(updatedAt = nov28 + 300_000L)),
            listTruncated = false,
        )
        repo.syncAll(nowMillis = nov28 + 300_000L)
        assertTrue(store.parcels().none { it.id == explicitSignedLocal.id })
    }

    @Test
    fun jdPartialTimeout_plusPddExpired_persistsPartialResultsAndLogsOutcomes() = runBlocking {
        val baseTime = 1_760_000_000_000L

        vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.JD,
            domainCookies = mapOf("jd.com" to "pt_key=jd_valid; pt_pin=student1"),
        ).getOrThrow()
        vault.savePlatformCookies(
            platform = EcommerceSessionPlatform.PDD,
            domainCookies = mapOf("yangkeduo.com" to "PDDAccessToken=expired_tok"),
        ).getOrThrow()

        val fakeJdFetcher = object : JdWebOrderFetcher {
            override suspend fun fetchOrders(
                storedCookieMap: Map<String, String>,
                nowMillis: Long,
                activeLocalTrackings: Set<String>,
                activeLocalOrderIds: Set<String>,
            ): WebOrderCaptureResult = WebOrderCaptureResult.Success(
                parcels = listOf(
                    ParcelRecord(
                        id = "jd_order_9001",
                        trackingNo = "JDVA000009001",
                        title = "京东京造 K8 机械键盘",
                        carrier = "京东快递",
                        status = ParcelStatus.IN_TRANSIT,
                        sources = setOf(ParcelSource.JD),
                        latestTrace = "已到达南昌分拨中心",
                        updatedAt = nowMillis,
                        titleSource = ParcelSource.JD,
                        platformOrderId = "jd_order_9001",
                    ),
                    ParcelRecord(
                        id = "jd_order_9004",
                        trackingNo = "JDVA000009004",
                        pickupCode = "739201",
                        station = "图书馆京东自提柜",
                        title = "绿联 100W 氮化镓充电器",
                        carrier = "京东快递",
                        status = ParcelStatus.PENDING_PICKUP,
                        sources = setOf(ParcelSource.JD),
                        updatedAt = nowMillis,
                        titleSource = ParcelSource.JD,
                        pickupSource = ParcelSource.JD,
                        platformOrderId = "jd_order_9004",
                    ),
                ),
                partialSkippedCount = 2,
            )
        }
        val fakePddFetcher = object : PddWebOrderFetcher {
            override suspend fun fetchOrders(
                storedCookieMap: Map<String, String>,
                nowMillis: Long,
                activeLocalTrackings: Set<String>,
                activeLocalOrderIds: Set<String>,
            ): WebOrderCaptureResult = WebOrderCaptureResult.NeedLogin("拼多多登录已失效，请在账号管理中重新登录")
        }

        val jdProvider = JdSessionProvider(
            store = store,
            vault = vault,
            webFetcher = fakeJdFetcher,
        )
        val pddProvider = PddSessionProvider(
            store = store,
            vault = vault,
            webFetcher = fakePddFetcher,
        )

        val repo = ParcelRepository(store, listOf(jdProvider, pddProvider))
        val report = repo.syncAll(nowMillis = baseTime)

        // 拼多多会话失效不阻断京东部分保存落盘
        assertEquals(listOf(ParcelSource.JD), report.syncedSources)
        assertEquals(2, report.totalParcels)

        val savedParcels = store.parcels()
        assertEquals(setOf("JDVA000009001", "JDVA000009004"), savedParcels.mapNotNull { it.trackingNo }.toSet())
        val lockerParcel = savedParcels.first { it.trackingNo == "JDVA000009004" }
        assertEquals("绿联 100W 氮化镓充电器", lockerParcel.title)
        assertEquals("739201", lockerParcel.pickupCode)
        assertEquals(ParcelStatus.PENDING_PICKUP, lockerParcel.status)

        // 验证日志明确区分 PARTIAL（部分保存）与 NEED_LOGIN（需重新登录）
        val logs = store.syncLogsFlow.first()
        val jdLog = logs.first { it.source == ParcelSource.JD }
        val pddLog = logs.first { it.source == ParcelSource.PDD }
        assertEquals(SyncOutcome.PARTIAL, jdLog.outcome)
        assertEquals(2, jdLog.itemCount)
        assertEquals(SyncOutcome.NEED_LOGIN, pddLog.outcome)

        // PDD 账号已被自动标记为 sessionExpired
        val pddAcc = store.accounts().first { it.source == ParcelSource.PDD }
        assertTrue(pddAcc.sessionExpired)
        val jdAcc = store.accounts().first { it.source == ParcelSource.JD }
        assertFalse(jdAcc.sessionExpired)
    }

    @Test
    fun webSessionVault_syncsSilentlyAndPreservesPerDomainCookiesEvenWhenSyncDisabled() = runBlocking {
        // 未登录态静默同步应直接忽略
        val guestChanged = vault.syncPlatformCookiesSilently(
            platform = EcommerceSessionPlatform.TAOBAO,
            domainCookies = mapOf("taobao.com" to "cna=guest_only"),
        )
        assertFalse(guestChanged)

        // 身份码面板完成登录后，静默回写保险箱并按原域分组保存
        val firstSync = vault.syncPlatformCookiesSilently(
            platform = EcommerceSessionPlatform.TAOBAO,
            domainCookies = mapOf(
                "taobao.com" to "unb=2200777; sgcookie=E100live",
                "cainiao.com" to "cn_token=CN_OK",
            ),
        )
        assertTrue(firstSync)

        // 相同 Cookie 再次触发不重复写入
        val duplicateSync = vault.syncPlatformCookiesSilently(
            platform = EcommerceSessionPlatform.TAOBAO,
            domainCookies = mapOf(
                "taobao.com" to "unb=2200777; sgcookie=E100live",
                "cainiao.com" to "cn_token=CN_OK",
            ),
        )
        assertFalse(duplicateSync)

        // 即使暂停后台订单同步，身份码恢复通道仍可按域读取有效 Cookie
        vault.setPlatformSyncEnabled(EcommerceSessionPlatform.TAOBAO, false)
        assertNull(vault.loadCookieJar(EcommerceSessionPlatform.TAOBAO))
        val webJar = vault.loadStoredCookieJarForWeb(EcommerceSessionPlatform.TAOBAO)
        assertNotNull(webJar)
        val byDomain = webJar!!.cookiesByDomain()
        assertEquals("E100live", byDomain["taobao.com"]?.get("sgcookie"))
        assertEquals("CN_OK", byDomain["cainiao.com"]?.get("cn_token"))
    }

    @Test
    fun allEcommercePlatforms_keepStablePlatformOrderIdFromUnshippedToShippedAndReconcileCancelledUnshipped() =
        runBlocking {
            val baseTime = 1_760_000_000_000L
            val baseUrl = server.url("/").toString().trimEnd('/')
            val http = OkHttpClient()
            var shipped = false
            var cancelledSecondOrder = false

            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path.startsWith("/h5/mtop.taobao.order.queryboughtlistv2/1.0/") -> {
                            if (!path.contains("sign=")) {
                                MockResponse()
                                    .addHeader("Set-Cookie", "_m_h5_tk=tokShip_1000; Path=/")
                                    .setBody("""{"ret":["FAIL_SYS_TOKEN_EMPTY::空"]}""")
                            } else {
                                val ordersJson = buildString {
                                    append("""{"mainOrders":[""")
                                    append(
                                        """{"id":"TB_LAUNDRY_1","extra":{"tradeStatus":"${if (shipped) "WAIT_BUYER_CONFIRM_GOODS" else "WAIT_SELLER_SEND_GOODS"}"},""" +
                                            """"statusInfo":{"text":"${if (shipped) "卖家已发货" else "买家已付款"}"},""" +
                                            """"subOrders":[{"itemInfo":{"title":"【小红书同款】山茶花香氛洗衣液","pic":"//img.alicdn.com/laundry.jpg"}}]}"""
                                    )
                                    if (!cancelledSecondOrder) {
                                        append(
                                            """,{"id":"TB_CANCEL_2","extra":{"tradeStatus":"WAIT_SELLER_SEND_GOODS"},""" +
                                                """"statusInfo":{"text":"买家已付款"},""" +
                                                """"subOrders":[{"itemInfo":{"title":"待发货后被取消的商品","pic":"//img.alicdn.com/cancel.jpg"}}]}"""
                                        )
                                    }
                                    append("""]}""")
                                }
                                val wrapper = org.json.JSONObject()
                                    .put("ret", org.json.JSONArray().put("SUCCESS::调用成功"))
                                    .put("data", org.json.JSONObject().put("result", ordersJson))
                                MockResponse().setBody("mtopjsonp1($wrapper)")
                            }
                        }
                        path.contains("/wow/z/app/mtb/logisticsV2/h5-detail") && path.contains("bizOrderId=TB_LAUNDRY_1") -> {
                            if (!shipped) {
                                // 未发货时无运单号，退回未发货占位
                                MockResponse().setBody("<html><body>暂无物流信息</body></html>")
                            } else {
                                val ssrJson = """
                                    {
                                      "result": {
                                        "data": {
                                          "newLogistics": {
                                            "fields": {
                                              "mailNo": "YT7659599117657",
                                              "logisticCompany": {"name": "圆通速递", "mailNo": "YT7659599117657"},
                                              "multiStage": [
                                                {"title": "已发货", "subtitle": "2026-11-30 14:49:00", "labelDesc": {"richContent": [{"text": "包裹正在等待揽收"}]}}
                                              ]
                                            }
                                          }
                                        }
                                      }
                                    }
                                """.trimIndent()
                                MockResponse().setBody("<html><script>window['__ICE_SUSPENSE_LOADER__']['undefined'] = $ssrJson;</script></html>")
                            }
                        }
                        path.contains("/wow/z/app/mtb/logisticsV2/h5-detail") -> {
                            MockResponse().setBody("<html><body>暂无物流信息</body></html>")
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            vault.savePlatformCookies(
                platform = EcommerceSessionPlatform.TAOBAO,
                domainCookies = mapOf("taobao.com" to "unb=22009988; sgcookie=E100ok; cookie2=tb_ok"),
            ).getOrThrow()

            val taobaoProvider = TaobaoSessionProvider(
                store = store,
                vault = vault,
                apiBaseUrl = baseUrl,
                allowLoopbackForTest = true,
                baseClient = http,
            )
            val repo = ParcelRepository(store, listOf(taobaoProvider))

            // 第一次刷新：两笔淘宝订单均处于「未发货」（买家已付款，暂无运单号）
            repo.syncAll(nowMillis = baseTime)
            val afterFirst = store.parcels()
            assertEquals(2, afterFirst.size)
            val unshippedLaundry = afterFirst.first { it.id == "tb_order_TB_LAUNDRY_1" }
            assertNull(unshippedLaundry.trackingNo)
            assertEquals(DeliveryStage.UNSHIPPED, unshippedLaundry.deliveryStage)
            assertEquals("tb_order_TB_LAUNDRY_1", unshippedLaundry.platformOrderId)

            // 第二次刷新：TB_LAUNDRY_1 发货拿到圆通单号，TB_CANCEL_2 在发货前取消退款
            shipped = true
            cancelledSecondOrder = true
            repo.syncAll(nowMillis = baseTime + 16 * 60_000L)

            val afterSecond = store.parcels()
            assertEquals("Unshipped and shipped states of the same Taobao order must merge into 1 card", 1, afterSecond.size)
            val finalLaundry = afterSecond.single()
            assertEquals("tb_order_TB_LAUNDRY_1", finalLaundry.id)
            assertEquals("tb_order_TB_LAUNDRY_1", finalLaundry.platformOrderId)
            assertEquals("YT7659599117657", finalLaundry.trackingNo)
            assertEquals("圆通速递", finalLaundry.carrier)
            assertEquals(DeliveryStage.SHIPPED, finalLaundry.deliveryStage)
            assertEquals("包裹正在等待揽收", finalLaundry.latestTrace)

            // 验证京东与拼多多同样保持确定性 platformOrderId，未发货/无单号升级出运单号时绝不分裂
            val jdUnshipped = JdWebCaptureParser.parseCapturedEntries(
                listOf(
                    "" to """{"body":{"orderList":[{"orderId":"88001122","orderStatusInfo":{"orderStatusName":"等待出库"},"wareInfoList":[{"wareName":"京东未发货商品"}]}]}}"""
                ),
                baseTime,
            ).single().record
            val jdShipped = JdWebCaptureParser.parseCapturedEntries(
                listOf(
                    "" to """{"body":{"orderList":[{"orderId":"88001122","orderStatusInfo":{"orderStatusName":"等待收货"},"waybillNo":"JDVA88001122","progressInfo":{"content":"快件已发往南昌分拨中心"},"wareInfoList":[{"wareName":"京东未发货商品"}]}]}}"""
                ),
                baseTime + 3_600_000L,
            ).single().record
            assertEquals("jd_order_88001122", jdUnshipped.id)
            assertEquals("jd_order_88001122", jdShipped.id)
            assertEquals("jd_order_88001122", jdShipped.platformOrderId)
            val jdMerged = ParcelMerger.mergeAll(listOf(jdUnshipped), listOf(jdShipped))
            assertEquals(1, jdMerged.size)
            assertEquals("JDVA88001122", jdMerged.single().trackingNo)

            val pddNoTracking = PddWebCaptureParser.parseCapturedOrders(
                listOf(
                    "https://mobile.yangkeduo.com/proxy/api/api/aristotle/order_list_v4" to
                        """{"orders":[{"order_sn":"261130-99001","order_status_prompt":"已发货","shipping_status":1,"order_goods":[{"goods_name":"拼多多刚发货商品"}]}]}"""
                ),
                baseTime,
            ).single().record
            val pddWithTracking = PddWebCaptureParser.parseCapturedOrders(
                listOf(
                    "api/aristotle/query_unreceived_tabs_express_orders" to
                        """{"tab_list":[{"type":2,"tab_name":"待取件","items":[{"pick_up_info":{"company_name":"南区菜鸟驿站"},"orders":[{"order_sn":"261130-99001","tracking_num":"ZT990011223344","pick_up_desc":[{"text":"取件码 2-1-3344"}]}]}]}]}"""
                ),
                baseTime + 3_600_000L,
            ).single().record
            assertEquals("pdd_order_261130-99001", pddNoTracking.id)
            assertEquals("pdd_order_261130-99001", pddWithTracking.id)
            assertEquals("pdd_order_261130-99001", pddWithTracking.platformOrderId)
            val pddMerged = ParcelMerger.mergeAll(listOf(pddNoTracking), listOf(pddWithTracking))
            assertEquals(1, pddMerged.size)
            assertEquals("ZT990011223344", pddMerged.single().trackingNo)
            assertEquals("拼多多刚发货商品", pddMerged.single().title)
            assertEquals("2-1-3344", pddMerged.single().pickupCode)
            assertEquals(ParcelStatus.PENDING_PICKUP, pddMerged.single().status)
        }

    @Test
    fun jdBrandNewOrdersWithWarehouseCompletionTracesAndPostClientAction_areNeverMisclassifiedAsSigned() {
        val nov30 = PddWebCaptureParser.parseOrderSnDateMillis("261130-000001")!!

        // 1. 验证 POST https://api.m.jd.com/client.action（functionId 在 POST body 中）以及空 window.orderListData 均不会丢单，
        //    且京东仓库常见新单轨迹（「打包完成」「分拣完成」「已完成出库」「已完成拣货」「再次购买按钮」）绝不被误判成已签收！
        val brandNewOrdersPayload = """
            {
              "body": {
                "totalNum": 3,
                "orderList": [
                  {
                    "orderId": "370100000001",
                    "dateSubmit": "2026-11-30 20:30:00",
                    "orderStatusInfo": {"orderStatusName": "等待收货", "showRemove": 0},
                    "progressInfo": {
                      "content": "您的订单在京东【华南亚一仓】分拣完成，准备发往【南昌分拨中心】",
                      "tip": "2026-11-30 20:42:00"
                    },
                    "wareInfoList": [{"wareName": "京东新下单分拣完成商品", "imageUrl": "//img10.360buyimg.com/n2/new1.jpg"}],
                    "buttonList": [{"id": "buyAgain", "name": "再次购买"}]
                  },
                  {
                    "orderId": "370100000002",
                    "dateSubmit": "2026-11-30 20:35:00",
                    "orderStatusInfo": {"orderStatusName": "正在出库", "showRemove": 0},
                    "progressInfo": {
                      "content": "您的订单已完成出库，等待快递员揽收",
                      "tip": "2026-11-30 20:45:00"
                    },
                    "wareInfoList": [{"wareName": "京东新下单已完成出库商品", "imageUrl": "//img10.360buyimg.com/n2/new2.jpg"}],
                    "buttonList": [{"id": "cancel", "name": "取消订单"}, {"id": "buyAgain", "name": "再次购买"}]
                  },
                  {
                    "orderId": "370100000003",
                    "dateSubmit": "2026-11-30 20:38:00",
                    "orderStatusInfo": {"orderStatusName": "配货中", "showRemove": 0},
                    "progressInfo": {
                      "content": "您的订单已完成支付，正在为您配货打包完成",
                      "tip": "2026-11-30 20:40:00"
                    },
                    "wareInfoList": [{"wareName": "京东新下单配货打包商品"}],
                    "buttonList": [{"id": "buyAgain", "name": "再次购买"}]
                  }
                ]
              }
            }
        """.trimIndent()

        // 即使同时存在空的 window://orderListData?tab=waitReceipt 与 POST client.action 响应，也必须完整解析 3 笔活跃单
        val captures = listOf(
            "${JdWebCaptureParser.WINDOW_ORDER_LIST_DATA_SOURCE}?tab=waitReceipt" to "[]",
            "https://api.m.jd.com/client.action" to brandNewOrdersPayload,
        )
        assertTrue(JdWebCaptureParser.isOrderListCapture("https://api.m.jd.com/client.action", brandNewOrdersPayload))

        val parsed = JdWebCaptureParser.parseCapturedEntries(captures, nov30)
        assertEquals(3, parsed.size)
        assertTrue(
            "Warehouse completion traces must stay IN_TRANSIT, not PICKED_UP",
            parsed.all { it.record.status == ParcelStatus.IN_TRANSIT },
        )
        assertEquals("京东新下单分拣完成商品", parsed[0].record.title)
        assertEquals("京东新下单已完成出库商品", parsed[1].record.title)
        assertEquals("京东新下单配货打包商品", parsed[2].record.title)

        // 2. 验证 XiaomiExpressProvider.mapXiaomiStatusAndStage 同样不会把「已完成出库 / 已完成拣货」误判为已签收，
        //    但仍能准确识别真正的「已完成」状态或「订单已完成，感谢您在京东购物」签收文案
        val (st1, _) = XiaomiExpressProvider.mapXiaomiStatusAndStage("", "", "您的订单已完成出库，正发往南昌分拨中心", false)
        assertEquals(ParcelStatus.IN_TRANSIT, st1)
        val (st2, _) = XiaomiExpressProvider.mapXiaomiStatusAndStage("", "", "您的订单已完成打包，等待揽收", false)
        assertEquals(ParcelStatus.IN_TRANSIT, st2)
        val (st3, _) = XiaomiExpressProvider.mapXiaomiStatusAndStage("", "已完成", null, false)
        assertEquals(ParcelStatus.PICKED_UP, st3)
        val (st4, _) = XiaomiExpressProvider.mapXiaomiStatusAndStage("", "", "您的订单已完成，感谢您在京东购物", false)
        assertEquals(ParcelStatus.PICKED_UP, st4)

        // 3. 验证嵌套在 body.errorCode="302" 中的京东未登录错误能被准确识别，且绝不会被误判为「已确认 0 单」
        val nestedLoginExpired = """{"code":"0","body":{"errorCode":"302","errorReason":"未登录","loginUrl":"https://plogin.m.jd.com/login/login"}}"""
        val expiredEntries = listOf("https://api.m.jd.com/client.action?functionId=order_list_m" to nestedLoginExpired)
        assertTrue(JdWebCaptureParser.hasLoginExpiredErrorEntries(expiredEntries))
        assertFalse(JdWebCaptureParser.hasConfirmedEmptyOrderListEntries(expiredEntries))

        // 4. 验证待收货(128) 返回空数组后，兜底捕获「全部」(4096) 第 1 页时：
        //    能拾取其中刚下单的新订单，同时依然彻底过滤掉老旧已完成订单
        val emptyWaitReceipt = """{"code":"0","body":{"totalNum":0,"orderList":[]}}"""
        val allTabPage1 = """
            {
              "code": "0",
              "body": {
                "totalNum": 2,
                "orderList": [
                  {
                    "orderId": "370200000001",
                    "dateSubmit": "2026-11-30 20:50:00",
                    "orderStatusInfo": {"orderStatusName": "等待收货", "showRemove": 0},
                    "progressInfo": {"content": "您的订单已由京东仓库打包完成，准备出库", "tip": "2026-11-30 20:52:00"},
                    "wareInfoList": [{"wareName": "全量第1页兜底抓到的京东新单"}]
                  },
                  {
                    "orderId": "370200000002",
                    "dateSubmit": "2026-11-20 10:00:00",
                    "orderStatusInfo": {"orderStatusName": "已完成", "showRemove": 1},
                    "wareInfoList": [{"wareName": "已完成旧单应过滤"}]
                  }
                ]
              }
            }
        """.trimIndent()
        val fallbackEntries = listOf(
            "https://api.m.jd.com/client.action?functionId=order_list_m&body=%7B%22orderListTag%22%3A128%7D" to emptyWaitReceipt,
            "https://api.m.jd.com/client.action?functionId=order_list_m&body=%7B%22orderListTag%22%3A4096%7D" to allTabPage1,
        )
        val fallbackParsed = JdWebCaptureParser.parseCapturedEntries(fallbackEntries, nov30)
        val fallbackActive = fallbackParsed.filter { it.record.status != ParcelStatus.PICKED_UP }
        assertEquals(1, fallbackActive.size)
        assertEquals("全量第1页兜底抓到的京东新单", fallbackActive.single().record.title)

        // 5. 验证 errId=13 登出码、非空业务错误（忽略 null/0）、decodePollSnapshot pageHint 及无隐私结构诊断摘要
        val errId13 = listOf("https://api.m.jd.com/client.action?functionId=order_list_m" to """{"errId":13,"errMsg":"未登录"}""")
        assertTrue(JdWebCaptureParser.hasLoginExpiredErrorEntries(errId13))

        val riskBlocked = listOf(
            "https://api.m.jd.com/client.action?functionId=order_list_m&body=%7B%7D" to """{"code":"10001","echo":"风控校验失败","body":null}""",
        )
        assertEquals("10001: 风控校验失败", JdWebCaptureParser.extractBusinessErrorSummary(riskBlocked))

        val nullCodeOnly = listOf(
            "https://api.m.jd.com/client.action?functionId=get_order_site_count_m" to """{"code":"0","body":{"errorCode":null}}""",
        )
        assertEquals(null, JdWebCaptureParser.extractBusinessErrorSummary(nullCodeOnly))

        val diag = JdWebCaptureParser.buildCaptureDiagnostic(
            captures = riskBlocked,
            orderListDataLen = 2,
            domCards = 0,
            activeTab = "待收货",
            pageHint = "  出错了 请稍后再试  ",
        )
        assertTrue(diag.contains("caps=1"))
        assertTrue(diag.contains("order_list_m(c=10001,l=-1,k=["))
        assertTrue(diag.contains("raw=2, dom=0, tab=待收货, tip=出错了 请稍后再试"))

        val snapJson = """{"caps":[],"orderListData":"[]","href":"https://trade.m.jd.com/order/orderlist_jdm.shtml","activeTab":"待收货","emptyDom":false,"domOrderCount":3,"pageHint":"我的订单"}"""
        val snap = JdWebCaptureParser.decodePollSnapshot(org.json.JSONObject.quote(snapJson))
        assertEquals(3, snap.domOrderCount)
        assertEquals("我的订单", snap.pageHint)
    }

    @Test
    fun jdNewOMJdComWait4DeliveryAndOrderMsgSchema_parsesActiveOrdersAndDropsCompleted() {
        val nov30 = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
            .parse("2026-11-30 22:50:00")!!.time

        // 1. 模拟新版 o.m.jd.com/list 实际抓到的 wait4Delivery 响应：
        //    顶层直接为 orderList（无 body 包装）、商品在 orderMsg.wareInfoList[].wname/imageurl、
        //    状态为 orderStatusShow、运单号在 waybillFloor.waybillNo、轨迹在 stepFloor / trackProgress
        val wait4DeliveryPayload = """
            {
              "code": "0",
              "showRecommend": true,
              "orderTabs": [{"functionId": "newUserAllOrderList", "name": "全部"}, {"functionId": "wait4Delivery", "name": "待收货"}],
              "pass": "opaque-pass-token",
              "orderListCount": 2,
              "orderList": [
                {
                  "orderId": "380100000001",
                  "orderStatusId": 2,
                  "orderStatusShow": "等待收货",
                  "dataSubmit": "2026-11-30 20:10:00",
                  "orderMsg": {
                    "wareInfoList": [
                      {
                        "wareId": "100012345678",
                        "wname": "京东新版o.m.jd.com测试耳机",
                        "imageurl": "//img10.360buyimg.com/n2/headset.jpg"
                      }
                    ]
                  },
                  "waybillFloor": {
                    "waybillNo": "JDVE00123456789",
                    "status": "运输中"
                  },
                  "stepFloor": {
                    "messageTitle": "运输中",
                    "message": "快件已从北京分拣中心发出，正发往南昌转运中心",
                    "messageTime": "2026-11-30 21:30:00",
                    "jumpUrl": "/track?orderId=380100000001"
                  },
                  "buttons": [
                    {"showLabelId": "10", "showLabel": "查看物流", "url": "openapp.jdmobile://virtual"},
                    {"showLabelId": "20", "showLabel": "再次购买"}
                  ]
                },
                {
                  "orderId": "380100000002",
                  "orderStatusId": 2,
                  "orderStatusShow": "等待收货",
                  "dataSubmit": "2026-11-29 18:00:00",
                  "orderMsg": {
                    "wareInfoList": [
                      {
                        "wareId": "100087654321",
                        "wname": "京东待取件测试键盘",
                        "imageurl": "https://img11.360buyimg.com/n2/kb.jpg"
                      }
                    ]
                  },
                  "trackProgress": {
                    "title": "待取件",
                    "message": "快件已到达菜鸟驿站，请凭取件码领取",
                    "messageTime": "2026-11-30 16:20:00",
                    "checkCode": "8-2-4091"
                  }
                }
              ]
            }
        """.trimIndent()

        // 同时伴随页面预拉的 newUserAllOrderList 历史已完成单，应被 hasNonEmptyWaitReceipt 自动剔除
        val allListPayload = """
            {
              "code": "0",
              "orderTabs": [{"functionId": "newUserAllOrderList", "name": "全部"}],
              "orderList": [
                {
                  "orderId": "380000000099",
                  "orderStatusId": 4,
                  "orderStatusShow": "已完成",
                  "dataSubmit": "2026-11-15 09:00:00",
                  "orderMsg": {
                    "wareInfoList": [{"wareId": "1000999", "wname": "历史已完成老订单"}]
                  },
                  "buttons": [{"showLabel": "评价晒单"}]
                }
              ]
            }
        """.trimIndent()

        val waitUrl = "https://api.m.jd.com/client.action?functionId=wait4Delivery&appid=o_m_jd"
        val allUrl = "https://api.m.jd.com/client.action?functionId=newUserAllOrderList&appid=o_m_jd"
        assertTrue(JdWebCaptureParser.isOrderListCapture(waitUrl, wait4DeliveryPayload))
        assertTrue(JdWebCaptureParser.isWaitReceiptCapture(waitUrl))
        assertTrue(JdWebCaptureParser.isAllTabCapture(allUrl))

        val parsed = JdWebCaptureParser.parseCapturedEntries(
            listOf(waitUrl to wait4DeliveryPayload, allUrl to allListPayload),
            nov30,
        )
        assertEquals(2, parsed.size)

        val transit = parsed.first { it.orderId == "380100000001" }
        assertEquals("京东新版o.m.jd.com测试耳机", transit.record.title)
        assertEquals("https://img10.360buyimg.com/n2/headset.jpg", transit.record.imageUrl)
        assertEquals("JDVE00123456789", transit.record.trackingNo)
        assertEquals("京东快递", transit.record.carrier)
        assertEquals(ParcelStatus.IN_TRANSIT, transit.record.status)
        assertTrue(transit.record.latestTrace!!.contains("北京分拣中心"))
        assertEquals("https://o.m.jd.com/track?orderId=380100000001", transit.trackLink)
        assertFalse(transit.needsTrackEnrichment)

        val pickup = parsed.first { it.orderId == "380100000002" }
        assertEquals("京东待取件测试键盘", pickup.record.title)
        assertEquals(ParcelStatus.PENDING_PICKUP, pickup.record.status)
        assertEquals("8-2-4091", pickup.record.pickupCode)

        // 2. 验证诊断函数能正确读取顶层 root.orderList 长度（l=2 而非 l=-1）
        val diag = JdWebCaptureParser.buildCaptureDiagnostic(
            captures = listOf(waitUrl to wait4DeliveryPayload),
            orderListDataLen = 0,
            domCards = 2,
            activeTab = "待收货",
            pageHint = "",
        )
        assertTrue("Expected root orderList length l=2 in diag: $diag", diag.contains("wait4Delivery(c=0,l=2,k=["))

        // 3. 验证 wait4Delivery 空响应（省略 orderList 字段，仅 code=0 + orderTabs + pass）被识别为确认空，
        //    并能通过 newUserAllOrderList 兜底抓出刚下单新单，同时过滤掉历史已完成单
        val emptyWait4Delivery = """{"code":"0","showRecommend":true,"orderTabs":[{"functionId":"wait4Delivery"}],"pass":"p1"}"""
        assertTrue(JdWebCaptureParser.hasConfirmedEmptyOrderListEntries(listOf(waitUrl to emptyWait4Delivery)))

        val allWithFreshOrder = """
            {
              "code": "0",
              "orderList": [
                {
                  "orderId": "380200000001",
                  "orderStatusId": 2,
                  "orderStatusShow": "正在出库",
                  "dataSubmit": "2026-11-30 22:45:00",
                  "orderMsg": {
                    "wareInfoList": [{"wareId": "20001", "wname": "刚下单正在出库的新品", "imageurl": "//img12.360buyimg.com/n2/new.jpg"}]
                  },
                  "stepFloor": {"messageTitle": "正在出库", "message": "您的订单已完成分拣，准备出库"}
                },
                {
                  "orderId": "380200000002",
                  "orderStatusId": 4,
                  "orderStatusShow": "已完成",
                  "dataSubmit": "2026-11-10 12:00:00",
                  "orderMsg": {
                    "wareInfoList": [{"wareId": "20002", "wname": "已完结旧单"}]
                  }
                }
              ]
            }
        """.trimIndent()
        val fallbackParsed = JdWebCaptureParser.parseCapturedEntries(
            listOf(waitUrl to emptyWait4Delivery, allUrl to allWithFreshOrder),
            nov30,
        )
        val fallbackActive = fallbackParsed.filter { it.record.status != ParcelStatus.PICKED_UP }
        assertEquals(1, fallbackActive.size)
        assertEquals("刚下单正在出库的新品", fallbackActive.single().record.title)
        assertEquals("https://img12.360buyimg.com/n2/new.jpg", fallbackActive.single().record.imageUrl)

        // 4. 验证新版 o.m.jd.com 登录过期码 code="3"
        assertTrue(JdWebCaptureParser.hasLoginExpiredErrorEntries(listOf(waitUrl to """{"code":"3","msg":"not login"}""")))

        // 5. 验证新版 o.m.jd.com/track（orderTrackBusiness）深层 floors[].data.carrierInfos[].waybillNumber 与 orderMessageList 解析
        val orderTrackBusinessPayload = """
            {
              "code": "0",
              "data": {
                "floors": [
                  {"mId": "mapFloor", "data": {}},
                  {"mId": "bannerFloor", "data": {}},
                  {"mId": "tipsFloor", "data": {}},
                  {"mId": "adFloor", "data": {}},
                  {
                    "mId": "logisticsTrackingFloor",
                    "data": {
                      "carrierInfos": [
                        {
                          "carrierName": "京东快递",
                          "waybillNumber": "JDVA98765432101-1-1-"
                        }
                      ],
                      "orderMessageList": [
                        {
                          "trackNodeState": "",
                          "message": "收货地址：江西新余市渝水区水西镇",
                          "time": ""
                        },
                        {
                          "trackNodeState": "运输中",
                          "message": "快件已到达南昌青山湖分拨中心",
                          "time": "2026-11-30 22:15:00"
                        }
                      ]
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val enriched = JdWebCaptureParser.parseTrackJsonPayloads(listOf(orderTrackBusinessPayload), orderId = "380200000001")
        assertNotNull(enriched)
        assertEquals("JDVA98765432101", enriched!!.waybillNo)
        assertEquals("京东快递", enriched.carrier)
        assertEquals("快件已到达南昌青山湖分拨中心", enriched.latestTrace)
    }
}
