package com.fengkao.timetable.data.laundry

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.URLEncoder
import java.util.Base64

class LaundryRepositoryTest {

    private class InMemoryDataStore : DataStore<Preferences> {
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

    private val testCipher = object : LaundryCipher {
        override fun encrypt(plain: String): String =
            "ENC:" + Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))

        override fun decrypt(encoded: String): String {
            require(encoded.startsWith("ENC:")) { "Expected encrypted payload" }
            return String(Base64.getDecoder().decode(encoded.removePrefix("ENC:")), Charsets.UTF_8)
        }
    }

    private val nowMillis = 1_760_000_000_000L
    private lateinit var server: MockWebServer
    private lateinit var store: LaundryStore
    private lateinit var api: XiaolianApi
    private lateinit var repo: LaundryRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = LaundryStore(InMemoryDataStore(), testCipher)
        val base = server.url("/").toString()
        api = XiaolianApi(
            store = store,
            mBaseUrl = base,
            wBaseUrl = base,
            env = XiaolianDeviceEnv(systemVersion = "14", brand = "TestBrand", model = "TestModel"),
            clock = { nowMillis },
        )
        repo = LaundryRepository(store = store, api = api)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun loginAndTokenRotationAndOrderTypeFiltering() = runBlocking {
        val requests = mutableListOf<Pair<String, JSONObject>>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = JSONObject(request.body.readUtf8())
                requests += request.path.orEmpty() to body
                return when (request.path) {
                    "/mp/login" -> MockResponse()
                        .addHeader("accessToken", "acc_v1")
                        .addHeader("refreshToken", "ref_v1")
                        .setBody("""{"code":"00000","data":{"result":true,"user":{"nickName":"测试同学","mobile":"13800138000","schoolName":"新余学院","schoolId":101,"campusId":202}}}""")

                    "/mp/user/one" -> {
                        assertEquals("acc_v1", request.getHeader("accessToken"))
                        MockResponse()
                            .addHeader("accessToken", "acc_v2")
                            .setBody("""{"code":"00000","data":{"nickName":"测试同学","mobile":"13800138000","schoolName":"新余学院","schoolId":101,"campusId":202}}""")
                    }

                    "/mp/user/account/statement/balance" -> {
                        assertEquals("acc_v2", request.getHeader("accessToken"))
                        MockResponse().setBody("""{"code":"00000","data":{"balance":1250,"frozenAccount":0}}""")
                    }

                    "/mp/user/order/list" -> MockResponse().setBody(
                        """{
                          "code":"00000",
                          "data":{
                            "orderList":[
                              {"id":"9001","orderNo":"XL9001","deviceType":4,"status":2,"deviceId":"11","deviceName":"1号洗衣机","modeName":"标准洗","allConsume":400,"remainingTime":20},
                              {"id":"9002","orderNo":"XL9002","deviceType":1,"status":3,"deviceId":"12","deviceName":"淋浴头","modeName":"淋浴","allConsume":200},
                              {"id":"9003","orderNo":"XL9003","deviceType":11,"status":3,"deviceId":"13","deviceName":"1号洗鞋机","modeName":"快速洗鞋","allConsume":300}
                            ]
                          }
                        }""",
                    )

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val auth = repo.login("13800138000", "secret_pw")
        assertTrue(auth.loggedIn)
        assertEquals("新余学院", auth.schoolName)
        assertEquals(1250L, auth.balanceCents)
        assertEquals("acc_v2", store.loadTokens().accessToken)
        assertEquals("ref_v1", store.loadTokens().refreshToken)

        // 仅保留洗衣机(4)、烘干机(7)、洗鞋机(11)，过滤掉淋浴(1)
        val orders = store.orders()
        assertEquals(2, orders.size)
        assertEquals(listOf("9001", "9003"), orders.map { it.orderId })

        val loginPayload = requests.first { it.first == "/mp/login" }.second
        assertEquals("1.5.7", loginPayload.getString("appVersion"))
        assertEquals("2", loginPayload.getString("system"))
        assertEquals("1", loginPayload.getString("appSource"))
    }

    @Test
    fun generateOrder_dryerIncludesDryTimeAndVariablePrice_washerOmitsThem() = runBlocking {
        store.saveTokens(LaundryTokens("acc_1", "ref_1"))
        val capturedBodies = mutableListOf<JSONObject>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/stu/order/generateOrder") {
                    capturedBodies += JSONObject(request.body.readUtf8())
                    return MockResponse().setBody("""{"code":"00000","data":{"orderId":"55501"}}""")
                }
                return MockResponse().setBody("""{"code":"00000","data":{}}""")
            }
        }

        val washerMode = LaundryMode(id = "10", name = "标准洗", durationMinutes = 35, priceCents = 400)
        api.generateOrder(
            XiaolianOrderCreateRequest(
                deviceId = "1001",
                deviceType = LaundryDeviceType.WASHER,
                mode = washerMode,
                reservation = LaundryReservation.LIST_SELECT,
            ),
        )
        assertFalse(capturedBodies[0].has("dryTime"))
        assertFalse(capturedBodies[0].has("price"))
        assertEquals(5, capturedBodies[0].getInt("reservation"))

        val dryMode = LaundryMode(
            id = "20",
            name = "自定义烘干",
            durationMinutes = 30,
            priceCents = 300,
            isVariableDry = true,
            minDryMinutes = 20,
            maxDryMinutes = 60,
            stepMinutes = 10,
            unitPriceCents = 100,
        )
        api.generateOrder(
            XiaolianOrderCreateRequest(
                deviceId = "2002",
                deviceType = LaundryDeviceType.DRYER,
                mode = dryMode,
                reservation = LaundryReservation.QR_SCAN,
                dryMinutes = 40,
            ),
        )
        assertEquals(40, capturedBodies[1].getInt("dryTime"))
        assertEquals(400, capturedBodies[1].getInt("price"))
        assertEquals(0, capturedBodies[1].getInt("reservation"))
    }

    @Test
    fun alipayAmountVerificationAndOpenDeviceDualStatusGuard() = runBlocking {
        val validBiz = URLEncoder.encode("""{"total_amount":"4.00","subject":"洗衣"}""", "UTF-8")
        assertTrue(XiaolianApi.verifyAlipayReqArgsAmount("app_id=1&biz_content=$validBiz", 400))
        assertFalse(XiaolianApi.verifyAlipayReqArgsAmount("app_id=1&biz_content=$validBiz", 500))

        store.saveTokens(LaundryTokens("acc_1", "ref_1"))
        var deviceSideStatus = 0
        var opened = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/mp/user/order/detail" -> MockResponse().setBody(
                    """{"code":"00000","data":{"userOrderDetail":{"id":"8001","deviceType":4,"status":1,"allConsume":400,"pendingAmount":0}}}""",
                )
                "/stu/order/details" -> MockResponse().setBody(
                    """{"code":"00000","data":{"status":$deviceSideStatus,"remainingTime":0,"needButton":false,"verificationCodeStatus":0,"cleanSelfPhase":0,"selfCleaningStatus":0}}""",
                )
                "/stu/device/openDevice" -> {
                    opened = true
                    deviceSideStatus = 2
                    MockResponse().setBody("""{"code":"00000","data":{"result":true}}""")
                }
                "/mp/user/order/list" -> MockResponse().setBody("""{"code":"00000","data":{"orderList":[]}}""")
                else -> MockResponse().setBody("""{"code":"00000","data":{}}""")
            }
        }

        // 两侧状态不一致（平台 1 / 设备 0）时禁止启动
        try {
            repo.openDevice("8001")
            fail("Expected dual status guard to reject openDevice")
        } catch (_: LaundryApiException) {
            assertFalse(opened)
        }

        // 两侧均为 1（已支付）时允许启动
        deviceSideStatus = 1
        val after = repo.openDevice("8001")
        assertTrue(opened)
        assertEquals(LaundryOrderStatus.RUNNING, after.order.status)
    }

    @Test
    fun sessionExpiredCode1001_clearsSession() = runBlocking {
        store.saveTokens(LaundryTokens("old_acc", "old_ref"))
        store.saveAuthState(LaundryAuthState(loggedIn = true, mobile = "13800138000"))

        server.enqueue(MockResponse().setBody("""{"code":"1001","message":"token expired"}"""))
        try {
            api.fetchUserProfile()
            fail("Expected LaundrySessionExpiredException")
        } catch (_: LaundrySessionExpiredException) {
            assertFalse(store.loadTokens().valid)
            assertFalse(store.authState().loggedIn)
        }
    }

    @Test
    fun reminderPlanner_computesPreAlertAndFinishAlert() {
        val order = LaundryOrder(
            orderId = "ord_2",
            orderNo = "XL20261204002",
            status = LaundryOrderStatus.RUNNING,
            deviceId = "dev_2",
            deviceCode = "XL9902",
            deviceInfo = "2号烘干机",
            deviceType = LaundryDeviceType.DRYER,
            modeName = "标准烘干",
            durationMinutes = 30,
            createdAtMillis = nowMillis,
            expectedFinishAtMillis = nowMillis + 30 * 60_000L,
            reminderEnabled = true,
        )
        val prefs = LaundryReminderPrefs(enabled = true, preNotifyMinutes = 3, notifyOnFinish = true)

        assertEquals(
            nowMillis + 27 * 60_000L,
            LaundryReminderPlanner.computeNextTriggerMillis(listOf(order), prefs, nowMillis),
        )
        val preEvents = LaundryReminderPlanner.collectDueEvents(listOf(order), prefs, nowMillis + 27 * 60_000L)
        assertEquals(LaundryReminderKind.PRE_ALERT, preEvents.single().kind)

        val finishEvents = LaundryReminderPlanner.collectDueEvents(listOf(order), prefs, nowMillis + 30 * 60_000L)
        assertEquals(LaundryReminderKind.FINISHED, finishEvents.single().kind)

        assertNull(
            LaundryReminderPlanner.computeNextTriggerMillis(listOf(order), prefs.copy(enabled = false), nowMillis),
        )
    }
}
