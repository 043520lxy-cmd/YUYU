package com.fengkao.timetable.data

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class XycPortalClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun cipherEncryptsWith3DesEcbPkcs5AndHex() {
        val key = "AbCdEfGhIjKlMnOpQrStUvWx"
        val fields = PortalCipher.loginFields("2402255049", "Secret123!", key)

        fun decrypt(hex: String, k: String): String {
            val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val c = Cipher.getInstance("DESede/ECB/PKCS5Padding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(k.toByteArray(Charsets.UTF_8), "DESede"))
            return String(c.doFinal(bytes), Charsets.UTF_8)
        }

        val recoveredKey = decrypt(fields.getValue("key"), "dc651e062a92599aa1230153")
        assertEquals(key, recoveredKey)
        assertEquals("2402255049", decrypt(fields.getValue("loginName"), recoveredKey))
        assertEquals("Secret123!", decrypt(fields.getValue("passWord"), recoveredKey))
    }

    @Test
    fun fullLoginSsoAndScheduleFetchFlow() {
        val base = server.url("/")
        var sawGuestTicketHeader = false
        var sawScheduleSessionCookie = false

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path == "/api/v4/api/guest/bootstrap" -> MockResponse()
                        .setBody("""{"code":"200","data":{"ticket":"gt_test123","enabled":true}}""")

                    path == "/api/v4/api/login" -> {
                        sawGuestTicketHeader = request.getHeader("X-Guest-Ticket") == "gt_test123" &&
                            request.getHeader("Origin")?.startsWith("http://") == true &&
                            request.getHeader("Referer")?.endsWith("/mobile/login") == true
                        MockResponse()
                            .setBody("""{"code":"200","token":"tok_abc","data":{"CASTGC":"tgc_1","JSESSIONID":"js_1"}}""")
                    }

                    path == "/api/v4/api/app/getApplication" -> {
                        val ssoUrl = base.resolve("/sso/launch")!!.toString()
                        val apps = JSONArray()
                            .put(JSONObject().put("name", "校园一卡通").put("href", "https://card.xyc.edu.cn").put("isMobile", "1").put("hrefType", 1))
                            .put(JSONObject().put("name", "教务系统").put("href", ssoUrl).put("isMobile", "1").put("hrefType", 1))
                        MockResponse().setBody(JSONObject().put("code", "200").put("data", apps).toString())
                    }

                    path == "/sso/launch" -> {
                        assertEquals("tok_abc", request.requestUrl?.queryParameter("ticket"))
                        MockResponse()
                            .setResponseCode(302)
                            .setHeader("Location", "/jwglxt/xtgl/login_wapLogin.html?uid=2402255049&key=DEAD")
                    }

                    path == "/jwglxt/xtgl/login_wapLogin.html" -> MockResponse()
                        .setResponseCode(302)
                        .addHeader("Set-Cookie", "JSESSIONID=jw_sess_42; Path=/jwglxt")
                        .setHeader("Location", "/jwglxt/kbcx/xskbcxMobile_cxTimeTableIndex.html")

                    path == "/jwglxt/kbcx/xskbcxMobile_cxTimeTableIndex.html" -> MockResponse().setBody(
                        """
                        <html><body>
                        <input type="hidden" name="xnm" id="xnm_hide" value="2026">
                        <input type="hidden" name="xqm" id="xqm_hide" value="3">
                        </body></html>
                        """.trimIndent()
                    )

                    path == "/jwglxt/kbcx/xskbcxMobile_cxXsgrkb.html" -> {
                        val body = request.body.readUtf8()
                        sawScheduleSessionCookie = request.getHeader("Cookie").orEmpty().contains("JSESSIONID=jw_sess_42")
                        if (body.contains("kblx=2")) {
                            MockResponse().setBody(
                                """
                                {
                                  "xsxx":{"XH":"2402255049","XM":"张三","BJMC":"大数据2班","ZYMC":"数据科学","NJDM_ID":"2024"},
                                  "kbList":[{"kcmc":"Spark技术","cdmc":"大讲堂","xm":"李老师","xqmc":"新校区","xqj":"1","jcs":"1-4","zcd":"1-12周"}],
                                  "sjkList":[{"kcmc":"尔雅选修","qsjsz":"4-11周"}]
                                }
                                """.trimIndent()
                            )
                        } else {
                            MockResponse().setBody(
                                """{"zs":"1","rqazcList":[{"xqj":1,"rq":"2026-09-07"}]}"""
                            )
                        }
                    }

                    path == "/jwglxt/xsxxxggl/xsgrxxwh_cxXsgrxx.html" -> MockResponse().setBody(
                        """
                        <div class="col-sm-6" id="col_jg_id">
                            <div class="form-group">
                                <label class="col-sm-4 control-label">学院：</label>
                                <div class="col-sm-8"><p class="form-control-static">数学与计算机学院</p></div>
                            </div>
                        </div>
                        """.trimIndent()
                    )

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = XycPortalClient(portalBase = base, teachingBase = base)
        assertEquals("tok_abc", client.login("2402255049", "pw123"))
        assertTrue(sawGuestTicketHeader)

        val html = client.openTeaching()
        val raw = client.fetchSchedule(html)
        assertTrue(sawScheduleSessionCookie)

        val parsed = PortalSchedule.parse(raw)
        assertEquals(2026, parsed.schedule.xnm)
        assertEquals(1, parsed.schedule.term)
        assertEquals("2402255049", parsed.schedule.student.studentId)
        assertEquals("数学与计算机学院", parsed.schedule.student.department)
        assertEquals(1, parsed.schedule.courses.size)
        assertEquals("Spark技术", parsed.schedule.courses[0].name)
        assertEquals(LocalDate.of(2026, 9, 7), parsed.monday)
        assertEquals(listOf("尔雅选修 · 4-11周"), parsed.schedule.activities)
    }

    @Test
    fun loginErrorAndSmsFallback() {
        val base = server.url("/")
        server.enqueue(MockResponse().setBody("""{"code":"200","data":{"ticket":"gt_1"}}"""))
        server.enqueue(MockResponse().setBody("""{"code":"1022","message":"用户名或密码错误！"}"""))

        val client = XycPortalClient(portalBase = base, teachingBase = base)
        try {
            client.login("2402255049", "bad")
            fail("expected PortalSyncException")
        } catch (e: PortalSyncException) {
            assertEquals("用户名或密码错误！", e.message)
            assertFalse(e.needsWebImport)
        }

        server.enqueue(MockResponse().setBody("""{"code":"200","data":{"ticket":"gt_2"}}"""))
        server.enqueue(MockResponse().setBody("""{"code":"1111","message":"需要短信验证"}"""))
        try {
            client.login("2402255049", "good")
            fail("expected PortalSyncException")
        } catch (e: PortalSyncException) {
            assertTrue(e.needsWebImport)
        }
    }

    @Test
    fun pickTeachingAppAndScriptRedirect() {
        val apps = JSONArray()
            .put(JSONObject().put("name", "教务通知").put("href", "https://ehall.xyc.edu.cn/n").put("isMobile", "1"))
            .put(JSONObject().put("name", "教务系统").put("href", "http://zfjwxt.xyc.edu.cn/sso").put("isMobile", "1").put("hrefType", 1))
        val picked = XycPortalClient.pickTeachingApp(apps)
        assertNotNull(picked)
        assertEquals("教务系统", picked!!.getString("name"))
        assertEquals(
            "http://zfjwxt.xyc.edu.cn/sso?ticket=tk",
            XycPortalClient.launchUrl(picked, "tk").toString(),
        )
        assertEquals(
            "https://zfjwxt.xyc.edu.cn/jwglxt/xtgl/login_wapLogin.html?a=1&b=2",
            XycPortalClient.scriptRedirect("""<script>window.location.href="https://zfjwxt.xyc.edu.cn/jwglxt/xtgl/login_wapLogin.html?a=1&amp;b=2"</script>"""),
        )
        assertEquals(
            "数学与计算机学院",
            XycPortalClient.parseDepartmentFromUserCard(
                """<div class="media-body"><h4 class="media-heading">张三</h4><p class="fs1">数学与计算机学院 24数据科学与大数据专升本2班</p></div>""",
                "24数据科学与大数据专升本2班",
            ),
        )
        assertEquals(
            "机电工程学院",
            XycPortalClient.extractPortalDepartment(JSONObject().put("officeName", "机电工程学院")),
        )
    }
}

/**
 * 真实门户账号联调测试。默认跳过；本地验证时设置环境变量：
 * XYC_PORTAL_ACCOUNT / XYC_PORTAL_PASSWORD
 */
class XycPortalLiveTest {
    @Test
    fun loginAndFetchRealSchedule() {
        val account = System.getenv("XYC_PORTAL_ACCOUNT").orEmpty()
        val password = System.getenv("XYC_PORTAL_PASSWORD").orEmpty()
        assumeTrue("未提供真实门户账号，跳过联调", account.isNotBlank() && password.isNotBlank())

        val client = XycPortalClient()
        client.login(account, password)
        val landing = client.openTeaching()
        val raw = client.fetchSchedule(landing)
        val parsed = PortalSchedule.parse(raw)
        assertTrue("未获取到课程", parsed.schedule.courses.isNotEmpty() || parsed.schedule.activities.isNotEmpty())
        println("新余学院门户联调成功：${parsed.schedule.student.name} ${parsed.schedule.xnm}-${parsed.schedule.term} 共 ${parsed.schedule.courses.size} 门课")
    }
}
