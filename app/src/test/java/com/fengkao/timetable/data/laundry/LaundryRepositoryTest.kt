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
    fun fetchDeviceContent_parsesDryerWashModesAsVariableDurationAndRecommendedPresets() = runBlocking {
        store.saveTokens(LaundryTokens("acc_dry", "ref_dry"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/stu/device/deviceContent" -> MockResponse().setBody(
                    """{
                      "code":"00000",
                      "data":{
                        "deviceName":"1号烘干机",
                        "washModes":[
                          {"id":101,"modeName":"低温烘干","modeTime":10,"minimumModeTime":0,"maximumModeTime":0,"price":100,"openStatus":1},
                          {"id":102,"modeName":"高温烘干","modeTime":15,"minimumModeTime":30,"maximumModeTime":90,"price":150,"activityId":99,"activityPrice":120,"activityLimitTimes":3,"activityTimes":1,"openStatus":1},
                          {"id":103,"modeName":"暂未开放","modeTime":10,"price":100,"openStatus":0}
                        ],
                        "dryVariableModes":[
                          {"id":201,"modeName":"推荐快烘","modeTime":40,"price":380,"openStatus":1}
                        ]
                      }
                    }""",
                )
                else -> MockResponse().setBody("""{"code":"00000","data":{}}""")
            }
        }

        val content = api.fetchDeviceContent("3001", LaundryDeviceType.DRYER, LaundryReservation.LIST_SELECT)
        assertEquals(4, content.modes.size)

        // 官方接口中干衣机 washModes 为自定义温度 + 可调时长（modeTime=10，min/max 为 0 时默认 10~120 分钟）
        val lowTemp = content.modes[0]
        assertEquals("低温烘干", lowTemp.name)
        assertTrue(lowTemp.isVariableDry)
        assertEquals(10, lowTemp.stepMinutes)
        assertEquals(10, lowTemp.minDryMinutes)
        assertEquals(120, lowTemp.maxDryMinutes)
        assertEquals((10..120 step 10).toList(), lowTemp.validDryMinutes())
        assertEquals(400, lowTemp.priceForDryMinutes(40))

        // 带活动价与自定义范围的高温烘干
        val highTemp = content.modes[1]
        assertEquals("高温烘干", highTemp.name)
        assertTrue(highTemp.isVariableDry)
        assertEquals("99", highTemp.activityId)
        assertEquals(120, highTemp.unitPriceCents)
        assertEquals(listOf(30, 45, 60, 75, 90), highTemp.validDryMinutes())
        assertEquals(360, highTemp.priceForDryMinutes(45))
        assertEquals(30, highTemp.snapDryMinutes(10))

        val disabled = content.modes[2]
        assertFalse(disabled.enabled)

        // dryVariableModes 无范围时作为推荐固定时长预设
        val recommended = content.modes[3]
        assertEquals("推荐快烘", recommended.name)
        assertFalse(recommended.isVariableDry)
        assertEquals(40, recommended.durationMinutes)
        assertEquals(380, recommended.priceCents)
    }

    @Test
    fun fetchDeviceContentAndGenerateOrder_parsesAndSubmitsDetergentAndDisinfectantAddOns() = runBlocking {
        store.saveTokens(LaundryTokens("acc_dd", "ref_dd"))
        var capturedOrderBody: JSONObject? = null
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/stu/device/deviceContent" -> MockResponse().setBody(
                    """{
                      "code":"00000",
                      "data":{
                        "deviceName":"10栋2层2004号机",
                        "ddInfo":{
                          "has":true,
                          "disabled":false,
                          "mustUse":2,
                          "cleanModesV2":{
                            "type":2,"brand":14,"desc":"99%用户选择",
                            "modes":[{"id":238050,"type":2,"modeName":"标准量","injectionVolume":10.0,"injectionVolumeUnit":"ml","price":99,"label":"投放除菌液，清洁更彻底","way":2}]
                          }
                        },
                        "washModes":[
                          {
                            "id":234373,"modeName":"大物洗","price":400,"modeTime":50,"openStatus":1,"dropperAvailable":true,
                            "ddModes":[
                              {
                                "type":1,"brand":14,"desc":"99%用户选择",
                                "modes":[
                                  {"id":238045,"type":1,"modeName":"标准量","injectionVolume":10.0,"injectionVolumeUnit":"ml","price":99,"activityId":501,"activityPrice":79,"label":"1/3桶衣物，洗涤效果最佳","way":1}
                                ]
                              },
                              {
                                "type":2,"brand":14,"desc":"99%用户选择",
                                "modes":[
                                  {"id":238051,"type":2,"modeName":"标准量","injectionVolume":10.0,"injectionVolumeUnit":"ml","price":99,"label":"1/3桶衣物，除菌效果最佳","way":1}
                                ]
                              }
                            ]
                          },
                          {
                            "id":234375,"modeName":"单脱水","price":100,"modeTime":8,"openStatus":1,"dropperAvailable":false,
                            "ddModes":[{"type":1,"brand":14,"modes":[{"id":238045,"type":1,"modeName":"标准量","price":99,"way":1}]}]
                          }
                        ]
                      }
                    }""",
                )
                "/stu/order/generateOrder" -> {
                    capturedOrderBody = JSONObject(request.body.readUtf8())
                    MockResponse().setBody("""{"code":"00000","data":{"orderId":"88001"}}""")
                }
                else -> MockResponse().setBody("""{"code":"00000","data":{}}""")
            }
        }

        val content = api.fetchDeviceContent("174775", LaundryDeviceType.WASHER, LaundryReservation.QR_SCAN)
        assertEquals(2, content.mustUseDispenser)
        val bigWash = content.modes[0]
        val spinOnly = content.modes[1]
        assertEquals(2, bigWash.addOnGroups.size)
        // 单脱水屏蔽洗衣液（type=1），但仍可投放除菌液（type=2）
        assertEquals(1, spinOnly.addOnGroups.size)
        assertEquals(2, spinOnly.addOnGroups.single().type)
        assertEquals("除菌液", spinOnly.addOnGroups.single().title)
        assertEquals("238051", spinOnly.addOnGroups.single().items.single().id)
        assertFalse(content.isAddOnGroupRequired(spinOnly.addOnGroups.single()))

        val detergentGroup = bigWash.addOnGroups[0]
        val disinfectantGroup = bigWash.addOnGroups[1]
        assertEquals("洗衣液", detergentGroup.title)
        assertEquals("除菌液", disinfectantGroup.title)
        assertTrue(content.isAddOnGroupRequired(detergentGroup))
        assertFalse(content.isAddOnGroupRequired(disinfectantGroup))

        val detergent = detergentGroup.items.single()
        val disinfectant = disinfectantGroup.items.single()
        assertEquals("10ml", detergent.volumeText)
        assertEquals(79, detergent.priceCents)
        assertEquals("501", detergent.activityId)

        // 开启桶自洁时额外带出 cleanModesV2（除菌液（桶自洁））
        val withCleanGroups = content.addOnGroupsFor(bigWash, useCleanSelf = true)
        assertEquals(3, withCleanGroups.size)
        assertEquals("除菌液（桶自洁）", withCleanGroups[2].title)

        api.generateOrder(
            XiaolianOrderCreateRequest(
                deviceId = "174775",
                deviceType = LaundryDeviceType.WASHER,
                mode = bigWash,
                reservation = LaundryReservation.QR_SCAN,
                addOns = listOf(detergent, disinfectant),
            ),
        )
        val ddModes = capturedOrderBody!!.getJSONArray("ddModes")
        val ddActivityIds = capturedOrderBody!!.getJSONArray("ddActivityIds")
        assertEquals(2, ddModes.length())
        assertEquals(238045L, ddModes.getLong(0))
        assertEquals(238051L, ddModes.getLong(1))
        assertEquals(1, ddActivityIds.length())
        assertEquals(501L, ddActivityIds.getLong(0))

        // 单脱水携带除菌液下单
        api.generateOrder(
            XiaolianOrderCreateRequest(
                deviceId = "174775",
                deviceType = LaundryDeviceType.WASHER,
                mode = spinOnly,
                reservation = LaundryReservation.QR_SCAN,
                addOns = listOf(spinOnly.addOnGroups.single().items.single()),
            ),
        )
        val spinDdModes = capturedOrderBody!!.getJSONArray("ddModes")
        assertEquals(234375L, capturedOrderBody!!.getLong("washMode"))
        assertEquals(1, spinDdModes.length())
        assertEquals(238051L, spinDdModes.getLong(0))
    }

    @Test
    fun fetchDeviceContent_spinOnlyKeepsOwnDisinfectantAndRespectsDispenserDisabled() = runBlocking {
        store.saveTokens(LaundryTokens("acc_spin", "ref_spin"))
        var disabledFlag = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/stu/device/deviceContent" -> MockResponse().setBody(
                    """{
                      "code":"00000",
                      "data":{
                        "deviceName":"10栋2层2005号机",
                        "ddInfo":{"has":true,"disabled":$disabledFlag,"mustUse":0},
                        "washModes":[
                          {
                            "id":234375,"modeName":"单脱","price":100,"modeTime":8,"openStatus":1,"dropperAvailable":false,
                            "ddModes":[
                              {"type":1,"brand":14,"modes":[{"id":238045,"type":1,"modeName":"标准量","price":99,"way":1}]},
                              {"type":2,"brand":14,"modes":[{"id":238099,"type":2,"modeName":"标准量","injectionVolume":10.0,"injectionVolumeUnit":"ml","price":99,"label":"除菌更安心","way":1}]}
                            ]
                          }
                        ]
                      }
                    }""",
                )
                else -> MockResponse().setBody("""{"code":"00000","data":{}}""")
            }
        }

        val enabledContent = api.fetchDeviceContent("174776", LaundryDeviceType.WASHER, LaundryReservation.QR_SCAN)
        val spinMode = enabledContent.modes.single()
        assertEquals(1, spinMode.addOnGroups.size)
        assertEquals(2, spinMode.addOnGroups.single().type)
        assertEquals("238099", spinMode.addOnGroups.single().items.single().id)

        disabledFlag = true
        val disabledContent = api.fetchDeviceContent("174776", LaundryDeviceType.WASHER, LaundryReservation.QR_SCAN)
        assertTrue(disabledContent.modes.single().addOnGroups.isEmpty())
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
    fun alipayFullFlow_channelsFundsReqArgsAndParseReceipt() = runBlocking {
        store.saveTokens(LaundryTokens("acc_pay", "ref_pay"))
        val recordedBodies = mutableMapOf<String, JSONObject>()
        val encodedBiz = URLEncoder.encode("""{"total_amount":"4.00","subject":"洗衣机订单"}""", "UTF-8")
        val signedArgs = "app_id=20210001&biz_content=$encodedBiz&sign=MOCK_SIGN"

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                recordedBodies[path] = JSONObject(request.body.readUtf8())
                return when (path) {
                    // 测试省略 jumpType 与字符串 channel/status 的容错解析
                    "/mp/recharge/type/list" -> MockResponse().setBody(
                        """{"code":"00000","data":{"rechargeList":[{"channel":"1","channelName":"支付宝","status":"1"},{"channel":2,"channelName":"微信","status":1,"jumpType":0}]}}""",
                    )
                    "/mp/funds/recharge" -> MockResponse().setBody(
                        """{"code":"00000","data":{"fundsIds":["880099"]}}""",
                    )
                    "/mp/aliPay/app/pay/req/args" -> MockResponse().setBody(
                        """{"code":"00000","data":{"reqArgs":"$signedArgs"}}""",
                    )
                    "/mp/aliPay/app/pay/resp/result/parse" -> MockResponse().setBody(
                        """{"code":"00000","data":{"result":true}}""",
                    )
                    "/mp/user/one" -> MockResponse().setBody(
                        """{"code":"00000","data":{"nickName":"测试","mobile":"13800138000","schoolName":"新余学院","schoolId":1,"campusId":2}}""",
                    )
                    "/mp/user/account/statement/balance" -> MockResponse().setBody(
                        """{"code":"00000","data":{"balance":0,"frozenAccount":0}}""",
                    )
                    "/mp/user/order/detail" -> MockResponse().setBody(
                        """{"code":"00000","data":{"userOrderDetail":{"id":"77001","deviceType":4,"status":1,"allConsume":400,"pendingAmount":0}}}""",
                    )
                    "/stu/order/details" -> MockResponse().setBody(
                        """{"code":"00000","data":{"status":1,"remainingTime":0,"needButton":false,"verificationCodeStatus":0}}""",
                    )
                    "/mp/user/order/list" -> MockResponse().setBody("""{"code":"00000","data":{"orderList":[]}}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val channels = repo.loadPaymentChannels("77001")
        assertEquals(2, channels.size)
        assertTrue(channels.first { it.isAlipay }.isAlipayAppSupported)

        val prepared = repo.prepareAlipay(orderId = "77001", amountFen = 400, knownChannels = channels)
        assertEquals("880099", prepared.fundsId)
        assertEquals(signedArgs, prepared.reqArgs)

        val fundsBody = recordedBodies["/mp/funds/recharge"]!!
        assertEquals("400", fundsBody.getString("amount"))
        assertEquals(1, fundsBody.getInt("thirdAccountType"))
        assertEquals("77001", fundsBody.getString("tradeOrderId"))
        assertEquals(1, fundsBody.getInt("paySource"))
        assertEquals(1, fundsBody.getInt("envType"))
        assertEquals("", fundsBody.getString("bonusId"))
        assertEquals("", fundsBody.getString("storeValueId"))
        assertEquals(0, fundsBody.getInt("storeValueAmount"))
        assertEquals("", fundsBody.getString("type"))

        val afterPay = repo.finishAlipayAndQueryOrder(
            orderId = "77001",
            fundsId = prepared.fundsId,
            resultStatus = "9000",
            memo = "",
            result = """{"alipay_trade_app_pay_response":{"code":"10000"}}""",
        )
        assertEquals(880099L, recordedBodies["/mp/aliPay/app/pay/resp/result/parse"]!!.getLong("fundsId"))
        assertTrue(afterPay.bothSidesPaid)
    }

    @Test
    fun reminderPlanner_schedulesAtCountdownEndAndPollsEvery45sUpTo20Minutes() {
        val finishAt = nowMillis + 25 * 60_000L
        val order = LaundryOrder(
            orderId = "ord_2",
            orderNo = "XL20261204002",
            status = LaundryOrderStatus.RUNNING,
            deviceId = "dev_2",
            deviceCode = "XL9902",
            deviceInfo = "2号洗衣机",
            deviceType = LaundryDeviceType.WASHER,
            modeName = "标准洗",
            durationMinutes = 25,
            createdAtMillis = nowMillis,
            expectedFinishAtMillis = finishAt,
            reminderEnabled = true,
        )
        val prefs = LaundryReminderPrefs(enabled = true, notifyBeforeFinish = true, notifyOnFinish = true)

        // 倒计时未结束前：仅预约到倒计时归零时刻，前期不轮询
        assertEquals(
            finishAt,
            LaundryReminderPlanner.computeNextTriggerMillis(listOf(order), prefs, nowMillis),
        )
        assertTrue(LaundryReminderPlanner.collectOrdersNeedingCheck(listOf(order), prefs, nowMillis + 20 * 60_000L).isEmpty())

        // 倒计时归零但服务端仍为 RUNNING：UI 保持 isRunningAt=true 且标记 isCountdownEndedAt=true
        assertTrue(order.isRunningAt(finishAt + 60_000L))
        assertTrue(order.isCountdownEndedAt(finishAt + 60_000L))
        assertEquals(1, LaundryReminderPlanner.collectOrdersNeedingCheck(listOf(order), prefs, finishAt).size)

        // 进入归零后轮询阶段：按 45 秒间隔安排下次查单
        val pollingOrder = order.copy(preReminderSent = true, finishPollStartedAtMillis = finishAt)
        assertEquals(
            finishAt + LaundryReminderPlanner.POLL_INTERVAL_MILLIS,
            LaundryReminderPlanner.computeNextTriggerMillis(listOf(pollingOrder), prefs, finishAt),
        )

        // 超过 20 分钟超时窗口：自动停止轮询
        val afterTimeout = finishAt + LaundryReminderPlanner.MAX_POLL_WINDOW_MILLIS + 1_000L
        assertNull(LaundryReminderPlanner.computeNextTriggerMillis(listOf(pollingOrder), prefs, afterTimeout))
        assertTrue(LaundryReminderPlanner.collectOrdersNeedingCheck(listOf(pollingOrder), prefs, afterTimeout).isEmpty())

        assertNull(
            LaundryReminderPlanner.computeNextTriggerMillis(listOf(order), prefs.copy(enabled = false), nowMillis),
        )
    }

    @Test
    fun checkDueOrdersForReminders_twoStageFlowAlmostFinishedThenCompleted() = runBlocking {
        store.saveTokens(LaundryTokens("acc_rem", "ref_rem"))
        store.saveAuthState(LaundryAuthState(loggedIn = true, mobile = "13800138000"))
        store.saveReminderPrefs(LaundryReminderPrefs(enabled = true, notifyBeforeFinish = true, notifyOnFinish = true))

        val finishAt = nowMillis + 25 * 60_000L
        val runningOrder = LaundryOrder(
            orderId = "ord_poll_1",
            orderNo = "XL20261209001",
            status = LaundryOrderStatus.RUNNING,
            deviceId = "dev_10",
            deviceCode = "XL10",
            deviceInfo = "10栋2层1号机",
            deviceType = LaundryDeviceType.WASHER,
            modeName = "标准洗",
            durationMinutes = 25,
            createdAtMillis = nowMillis,
            expectedFinishAtMillis = finishAt,
            reminderEnabled = true,
        )
        store.saveOrders(listOf(runningOrder))

        var remotePlatformStatus = 2 // 进行中
        var remoteDeviceStatus = 2
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/mp/user/order/detail" -> MockResponse().setBody(
                    """{"code":"00000","data":{"userOrderDetail":{"id":"ord_poll_1","orderNo":"XL20261209001","deviceType":4,"status":$remotePlatformStatus,"deviceId":"dev_10","deviceName":"10栋2层1号机","modeName":"标准洗","allConsume":300}}}""",
                )
                "/stu/order/details" -> MockResponse().setBody(
                    """{"code":"00000","data":{"status":$remoteDeviceStatus,"remainingTime":0}}""",
                )
                else -> MockResponse().setBody("""{"code":"00000","data":{}}""")
            }
        }

        val emitted = mutableListOf<Pair<String, LaundryReminderKind>>()
        val reminderRepo = LaundryRepository(
            store = store,
            api = api,
            onReminderEvent = { order, kind -> emitted += order.orderId to kind },
        )

        // 1. 倒计时归零，但设备仍在洗：发一次 ALMOST_FINISHED（「预计约 3 分钟后洗好」），绝不发 FINISHED
        val firstEvents = reminderRepo.checkDueOrdersForReminders(finishAt)
        assertEquals(listOf(LaundryReminderKind.ALMOST_FINISHED), firstEvents.map { it.second })
        val afterFirst = store.orders().single()
        assertTrue(afterFirst.preReminderSent)
        assertFalse(afterFirst.finishReminderSent)
        assertEquals(finishAt, afterFirst.finishPollStartedAtMillis)

        // 2. 45 秒后再次轮询仍在进行中：不重复发 ALMOST_FINISHED
        val secondEvents = reminderRepo.checkDueOrdersForReminders(finishAt + 45_000L)
        assertTrue(secondEvents.isEmpty())

        // 3. 3 分钟后服务端变为已完成（status=3）：立即发 FINISHED 并停止轮询
        remotePlatformStatus = 3
        remoteDeviceStatus = 3
        val thirdEvents = reminderRepo.checkDueOrdersForReminders(finishAt + 3 * 60_000L)
        assertEquals(listOf(LaundryReminderKind.FINISHED), thirdEvents.map { it.second })
        val afterFinish = store.orders().single()
        assertEquals(LaundryOrderStatus.COMPLETED, afterFinish.status)
        assertTrue(afterFinish.finishReminderSent)
        assertNull(afterFinish.finishPollStartedAtMillis)
        assertNull(
            LaundryReminderPlanner.computeNextTriggerMillis(
                store.orders(),
                store.reminderPrefs(),
                finishAt + 3 * 60_000L,
            ),
        )
        assertEquals(
            listOf(
                "ord_poll_1" to LaundryReminderKind.ALMOST_FINISHED,
                "ord_poll_1" to LaundryReminderKind.FINISHED,
            ),
            emitted,
        )
    }

    @Test
    fun checkDueOrdersForReminders_skipsAlmostFinishedWhenAlreadyCompletedAndHandlesAbnormal() = runBlocking {
        store.saveTokens(LaundryTokens("acc_rem2", "ref_rem2"))
        store.saveAuthState(LaundryAuthState(loggedIn = true, mobile = "13800138000"))
        store.saveReminderPrefs(LaundryReminderPrefs(enabled = true, notifyBeforeFinish = true, notifyOnFinish = true))

        val finishAt = nowMillis + 25 * 60_000L
        val completedOrder = LaundryOrder(
            orderId = "ord_done",
            orderNo = "XL20261209002",
            status = LaundryOrderStatus.RUNNING,
            deviceId = "dev_11",
            deviceCode = "XL11",
            deviceInfo = "1号烘干机",
            deviceType = LaundryDeviceType.DRYER,
            modeName = "标准烘干",
            durationMinutes = 25,
            createdAtMillis = nowMillis,
            expectedFinishAtMillis = finishAt,
            reminderEnabled = true,
        )
        val abnormalOrder = completedOrder.copy(
            orderId = "ord_err",
            orderNo = "XL20261209003",
            deviceInfo = "2号洗衣机",
            deviceType = LaundryDeviceType.WASHER,
        )
        store.saveOrders(listOf(completedOrder, abnormalOrder))

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                return when (request.path) {
                    "/mp/user/order/detail" -> {
                        val isDone = body.contains("ord_done")
                        val id = if (isDone) "ord_done" else "ord_err"
                        val status = if (isDone) 3 else 9 // 3=已完成, 9=异常
                        MockResponse().setBody(
                            """{"code":"00000","data":{"userOrderDetail":{"id":"$id","orderNo":"$id","deviceType":4,"status":$status,"deviceId":"dev_11","deviceName":"设备","modeName":"标准洗","allConsume":300}}}""",
                        )
                    }
                    "/stu/order/details" -> {
                        val isDone = body.contains("ord_done")
                        val status = if (isDone) 3 else 9
                        MockResponse().setBody("""{"code":"00000","data":{"status":$status,"remainingTime":0}}""")
                    }
                    else -> MockResponse().setBody("""{"code":"00000","data":{}}""")
                }
            }
        }

        val emitted = mutableListOf<Pair<String, LaundryReminderKind>>()
        val reminderRepo = LaundryRepository(
            store = store,
            api = api,
            onReminderEvent = { order, kind -> emitted += order.orderId to kind },
        )

        reminderRepo.checkDueOrdersForReminders(finishAt)
        assertEquals(
            setOf(
                "ord_done" to LaundryReminderKind.FINISHED,
                "ord_err" to LaundryReminderKind.STATUS_CHANGED,
            ),
            emitted.toSet(),
        )
        assertNull(LaundryReminderPlanner.computeNextTriggerMillis(store.orders(), store.reminderPrefs(), finishAt))
    }

    @Test
    fun refreshOrders_emitsFinishedOnceOnRunningToCompletedTransition() = runBlocking {
        store.saveTokens(LaundryTokens("acc_fg", "ref_fg"))
        store.saveAuthState(LaundryAuthState(loggedIn = true, mobile = "13800138000"))
        store.saveReminderPrefs(LaundryReminderPrefs(enabled = true, notifyBeforeFinish = true, notifyOnFinish = true))

        val running = LaundryOrder(
            orderId = "ord_fg_1",
            orderNo = "XL20261209010",
            status = LaundryOrderStatus.RUNNING,
            deviceId = "dev_12",
            deviceCode = "XL12",
            deviceInfo = "3号洗衣机",
            deviceType = LaundryDeviceType.WASHER,
            modeName = "大物洗",
            durationMinutes = 40,
            createdAtMillis = nowMillis,
            expectedFinishAtMillis = nowMillis + 40 * 60_000L,
            reminderEnabled = true,
        )
        store.saveOrders(listOf(running))

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/mp/user/order/list" -> MockResponse().setBody(
                    """{"code":"00000","data":{"orderList":[{"id":"ord_fg_1","orderNo":"XL20261209010","deviceType":4,"status":3,"deviceId":"dev_12","deviceName":"3号洗衣机","modeName":"大物洗","allConsume":400}]}}""",
                )
                else -> MockResponse().setBody("""{"code":"00000","data":{}}""")
            }
        }

        val emitted = mutableListOf<LaundryReminderKind>()
        val reminderRepo = LaundryRepository(
            store = store,
            api = api,
            onReminderEvent = { _, kind -> emitted += kind },
        )

        reminderRepo.refreshOrders(page = 1)
        reminderRepo.refreshOrders(page = 1)
        assertEquals(listOf(LaundryReminderKind.FINISHED), emitted)
    }

    @Test
    fun liveMonitorPlanner_tracksActiveOrdersCalibratesAndWakesAtZero() {
        val finishAt = nowMillis + 10 * 60_000L
        val running = LaundryOrder(
            orderId = "ord_live_1",
            orderNo = "XL20261215001",
            status = LaundryOrderStatus.RUNNING,
            deviceId = "dev_20",
            deviceCode = "XL20",
            deviceInfo = "1号洗衣机",
            deviceType = LaundryDeviceType.WASHER,
            modeName = "快洗",
            durationMinutes = 15,
            createdAtMillis = nowMillis,
            expectedFinishAtMillis = finishAt,
            reminderEnabled = true,
        )
        val prefs = LaundryReminderPrefs(enabled = true, notifyBeforeFinish = true, notifyOnFinish = true, liveMonitorEnabled = true)

        assertTrue(LaundryReminderPlanner.shouldRunLiveMonitor(listOf(running), prefs, nowMillis))
        assertFalse(
            LaundryReminderPlanner.shouldRunLiveMonitor(
                listOf(running),
                prefs.copy(liveMonitorEnabled = false),
                nowMillis,
            ),
        )
        assertFalse(
            LaundryReminderPlanner.shouldRunLiveMonitor(
                listOf(running),
                prefs,
                nowMillis,
                dismissedOrderIds = setOf("ord_live_1"),
            ),
        )

        // 刚启动时：不立即校准，30 秒后刷新倒计时
        val initial = LaundryReminderPlanner.computeNextLiveLoopDecision(
            orders = listOf(running),
            prefs = prefs,
            nowMillis = nowMillis,
            lastServerSyncMillis = 0L,
            serviceStartedAtMillis = nowMillis,
        )
        assertEquals(LaundryLiveSyncKind.NONE, initial.syncKind)
        assertEquals(LaundryReminderPlanner.LIVE_UI_TICK_MILLIS, initial.delayMillis)

        // 3 分钟后：触发轻度校准，防止洗衣机提前结束
        val atThreeMin = LaundryReminderPlanner.computeNextLiveLoopDecision(
            orders = listOf(running),
            prefs = prefs,
            nowMillis = nowMillis + LaundryReminderPlanner.LIVE_CALIBRATION_INTERVAL_MILLIS,
            lastServerSyncMillis = 0L,
            serviceStartedAtMillis = nowMillis,
        )
        assertEquals(LaundryLiveSyncKind.CALIBRATE, atThreeMin.syncKind)

        // 距离归零仅剩 22 秒（未进入 15 秒 GRACE 宽限）：下一次休眠精准踩点到 22 秒
        val nearZero = LaundryReminderPlanner.computeNextLiveLoopDecision(
            orders = listOf(running),
            prefs = prefs,
            nowMillis = finishAt - 22_000L,
            lastServerSyncMillis = finishAt - 60_000L,
            serviceStartedAtMillis = nowMillis,
        )
        assertEquals(LaundryLiveSyncKind.NONE, nearZero.syncKind)
        assertEquals(22_000L, nearZero.delayMillis)

        // 倒计时归零：立即核对服务端状态并切为 30 秒间隔
        val atZero = LaundryReminderPlanner.computeNextLiveLoopDecision(
            orders = listOf(running),
            prefs = prefs,
            nowMillis = finishAt,
            lastServerSyncMillis = finishAt - 60_000L,
            serviceStartedAtMillis = nowMillis,
        )
        assertEquals(LaundryLiveSyncKind.DUE_CHECK, atZero.syncKind)
        assertEquals(LaundryReminderPlanner.LIVE_POLL_INTERVAL_MILLIS, atZero.delayMillis)
    }
}
