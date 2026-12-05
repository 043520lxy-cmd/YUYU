package com.fengkao.timetable.data

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** 门户登录/跳转/取课表过程中可展示给用户的失败原因。 */
class PortalSyncException(message: String, val needsWebImport: Boolean = false) : Exception(message)

/** 新余学院手机门户（ehallmobile）登录参数加密：与门户前端 reEncrypt 一致的 3DES-ECB + 十六进制密文。 */
internal object PortalCipher {
    private const val KEY_OF_KEY = "dc651e062a92599aa1230153"
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val random = SecureRandom()

    fun randomKey(): String = buildString { repeat(24) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    fun encrypt(text: String, key: String): String {
        val cipher = Cipher.getInstance("DESede/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "DESede"))
        return cipher.doFinal(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    /** 返回门户登录表单所需的 loginName / passWord / key 三个字段。 */
    fun loginFields(account: String, password: String, key: String = randomKey()) = mapOf(
        "loginName" to encrypt(account, key),
        "passWord" to encrypt(password, key),
        "key" to encrypt(key, KEY_OF_KEY),
    )
}

/**
 * 纯 HTTP 的门户课表同步：
 * 1. 手机门户 /api/v4/api/login（账号 + 密码，3DES 加密）拿到 token；
 * 2. /app/getApplication 找到「教务系统」应用，按门户前端规则拼 ticket 打开；
 * 3. 跟随跳转进入正方移动端（login_wapLogin → 个人课表页），复用会话请求课表 JSON。
 * 输出与 xyc_schedule.js 相同结构，交给 [PortalSchedule.parse] 解析。
 */
internal class XycPortalClient(
    private val portalBase: HttpUrl = "https://ehallmobile.xyc.edu.cn".toHttpUrl(),
    private val teachingBase: HttpUrl = "https://zfjwxt.xyc.edu.cn".toHttpUrl(),
    baseClient: OkHttpClient = OkHttpClient(),
) {
    private val cookies = MemoryCookieJar()
    private val http = baseClient.newBuilder()
        .cookieJar(cookies)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private var token = ""
    private var portalDepartment = ""

    private val api get() = portalBase.newBuilder().encodedPath("/api/v4/api").build()
    private val portalOrigin get() = originOf(portalBase)
    private val teachingOrigin get() = originOf(teachingBase)

    private fun originOf(url: HttpUrl): String {
        val defaultPort = (url.scheme == "https" && url.port == 443) || (url.scheme == "http" && url.port == 80)
        return if (defaultPort) "${url.scheme}://${url.host}" else "${url.scheme}://${url.host}:${url.port}"
    }

    /** 登录门户，成功后返回 token。 */
    fun login(account: String, password: String): String {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) throw PortalSyncException("请输入门户账号和密码")
        // 门户登录页挂载时先领取访客凭证；需要图形验证码时只能走网页。
        val guest = postJson(apiUrl("guest/bootstrap"), emptyMap())
        if (guest.optString("code") == "20010")
            throw PortalSyncException("门户要求图形验证码，请使用网页导入", needsWebImport = true)
        val guestTicket = guest.optJSONObject("data")?.optString("ticket").orEmpty()

        val form = PortalCipher.loginFields(user, password) + mapOf(
            "userDevice" to user + System.currentTimeMillis(),
            "loginType" to "2",
        )
        val headers = if (guestTicket.isNotBlank()) mapOf("X-Guest-Ticket" to guestTicket) else emptyMap()
        val result = postJson(apiUrl("login"), form, headers)
        when (result.optString("code")) {
            "200" -> Unit
            "1111" -> throw PortalSyncException("门户要求短信验证（非常用设备），请使用网页导入", needsWebImport = true)
            "402" -> throw PortalSyncException("门户维护中：" + result.optString("message"))
            else -> throw PortalSyncException(result.optString("message").ifBlank { "门户登录失败" })
        }
        val data = result.optJSONObject("data")
        token = result.optString("token").ifBlank { data?.optString("token").orEmpty() }
        if (token.isBlank()) throw PortalSyncException("门户未返回登录凭证")
        // 门户前端把这些值写进 ehallmobile 的 Cookie，后续跳转可能依赖它们。
        cookies.put(portalBase, "token", token, "/")
        data?.optString("CASTGC")?.takeIf { it.isNotBlank() }?.let { cookies.put(portalBase, "CASTGC", it, "/") }
        data?.optString("JSESSIONID")?.takeIf { it.isNotBlank() }?.let { cookies.put(portalBase, "JSESSIONID", it, "/") }
        portalDepartment = extractPortalDepartment(data?.optJSONObject("casUserInfo"))
        return token
    }

    /** 在门户应用列表中找到教务系统并完成单点登录，返回最终落地的教务页面 HTML。 */
    fun openTeaching(): String {
        check(token.isNotBlank()) { "login first" }
        val url = apiUrl("app/getApplication").newBuilder().addQueryParameter("Authorization", token).build()
        val request = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Authorization", token)
            .header("Origin", portalOrigin)
            .header("Referer", "$portalOrigin/mobile/third")
            .header("X-Requested-With", "XMLHttpRequest")
            .get().build()
        val apps = execute(request) { response ->
            val body = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()
                ?: throw PortalSyncException("门户应用列表读取失败")
            if (json.optString("code") == "401") throw PortalSyncException("门户登录已过期，请重试")
            json.optJSONArray("data") ?: JSONArray()
        }
        val app = pickTeachingApp(apps) ?: throw PortalSyncException("门户中未找到教务系统应用", needsWebImport = true)
        val start = launchUrl(app, token) ?: throw PortalSyncException("教务系统入口类型暂不支持，请使用网页导入", needsWebImport = true)
        return followToTeaching(start)
    }

    /** 读取一个学期的课表；xqm 为正方学期码（3 / 12 / 16），为空时用课表页默认学期。 */
    fun fetchSchedule(landingHtml: String, xnm: Int? = null, xqm: Int? = null): JSONObject {
        var html = landingHtml
        if (hiddenValue(html, "xnm_hide") == null) {
            html = execute(teachingGet(TIMETABLE_PATH)) { it.body?.string().orEmpty() }
        }
        val year = xnm ?: hiddenValue(html, "xnm_hide")?.toIntOrNull()
            ?: throw PortalSyncException("未能读取当前学年，请使用网页导入", needsWebImport = true)
        val term = xqm ?: hiddenValue(html, "xqm_hide")?.toIntOrNull()
            ?: throw PortalSyncException("未能读取当前学期，请使用网页导入", needsWebImport = true)
        if (term !in setOf(3, 12, 16)) throw PortalSyncException("学期参数异常")

        val data = scheduleRequest(year, term, mapOf("kblx" to "2"))
        val student = data.optJSONObject("xsxx") ?: throw PortalSyncException("课表数据缺少学生信息")
        val list = data.optJSONArray("kbList") ?: throw PortalSyncException("课表数据格式异常")
        val monday = runCatching {
            val week = scheduleRequest(year, term, mapOf("kblx" to "1", "zs" to "1"))
            if (week.optString("zs", "1") != "1") "" else {
                val days = week.optJSONArray("rqazcList") ?: JSONArray()
                (0 until days.length()).map { days.getJSONObject(it) }
                    .firstOrNull { it.optInt("xqj") == 1 }?.optString("rq").orEmpty()
            }
        }.getOrDefault("")
        val department = fetchDepartment(student)
        return toRaw(year, term, monday, student, list, data.optJSONArray("sjkList") ?: JSONArray(), department)
    }

    /**
     * 正方课表接口的 xsxx 不返回学院字段，需从正方学生个人信息接口补齐（失败静默回退，不影响课表同步）。
     */
    private fun fetchDepartment(xsxx: JSONObject): String {
        firstNonBlank(xsxx, "JGMC", "jgmc", "XYMC", "xymc")?.let { return it }
        val xh = xsxx.optString("XH").trim()
        val bjmc = xsxx.optString("BJMC").trim()
        // 1. 正方单个学生信息 JSON 接口
        runCatching {
            val url = teachingBase.resolve(STUDENT_JSON_PATH)!!.newBuilder()
                .addQueryParameter("gnmkdm", "N100801")
                .apply { if (xh.isNotEmpty()) addQueryParameter("su", xh) }
                .build()
            val req = Request.Builder().url(url)
                .header("User-Agent", UA)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", teachingBase.resolve(TIMETABLE_PATH).toString())
                .get().build()
            val text = execute(req) { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            val json = JSONObject(text)
            firstNonBlank(json, "jgmc", "JGMC", "xymc", "XYMC")?.let { return it }
        }
        // 2. 正方学生个人信息查询 HTML 页（#col_jg_id > p）
        runCatching {
            val url = teachingBase.resolve(STUDENT_HTML_PATH)!!.newBuilder()
                .addQueryParameter("gnmkdm", "N100801")
                .addQueryParameter("layout", "default")
                .apply { if (xh.isNotEmpty()) addQueryParameter("su", xh) }
                .build()
            val req = Request.Builder().url(url)
                .header("User-Agent", UA)
                .header("Referer", teachingBase.resolve(TIMETABLE_PATH).toString())
                .get().build()
            val html = execute(req) { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            parseDepartmentFromProfileHtml(html)?.let { return it }
        }
        // 3. 正方首页个人信息卡片（index_cxYhxxIndex.html）
        runCatching {
            val url = teachingBase.resolve(USER_CARD_PATH)!!.newBuilder()
                .addQueryParameter("xt", "jw")
                .addQueryParameter("localeKey", "zh_CN")
                .build()
            val req = Request.Builder().url(url)
                .header("User-Agent", UA)
                .header("Referer", teachingBase.resolve(TIMETABLE_PATH).toString())
                .get().build()
            val html = execute(req) { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            parseDepartmentFromUserCard(html, bjmc)?.let { return it }
        }
        return portalDepartment
    }

    // ------------------------------------------------------------------ 内部

    private fun scheduleRequest(xnm: Int, xqm: Int, extra: Map<String, String>): JSONObject {
        val form = FormBody.Builder().add("xnm", xnm.toString()).add("xqm", xqm.toString()).add("doType", "app")
        extra.forEach { (k, v) -> form.add(k, v) }
        val request = Request.Builder().url(teachingBase.resolve(SCHEDULE_PATH)!!)
            .header("User-Agent", UA)
            .header("Origin", teachingOrigin)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", teachingBase.resolve(TIMETABLE_PATH).toString())
            .post(form.build()).build()
        return execute(request) { response ->
            if (response.code in 300..399) throw PortalSyncException("教务会话已失效，请重试")
            val body = response.body?.string().orEmpty()
            runCatching { JSONObject(body) }.getOrNull() ?: throw PortalSyncException("教务未返回课表数据")
        }
    }

    private sealed interface Hop {
        data class Next(val url: HttpUrl) : Hop
        data class Landed(val html: String) : Hop
    }

    private fun followToTeaching(start: HttpUrl): String {
        var url = secure(start)
        var referer = "$portalOrigin/mobile/third"
        repeat(MAX_HOPS) {
            val current = url
            val request = Request.Builder().url(current)
                .header("User-Agent", UA)
                .header("Referer", referer)
                .get().build()
            val hop: Hop = execute(request) { response ->
                if (response.code in 300..399) {
                    val location = response.header("Location") ?: throw PortalSyncException("教务跳转缺少目标地址")
                    val target = current.resolve(location) ?: throw PortalSyncException("教务跳转地址无效")
                    return@execute Hop.Next(secure(target))
                }
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw PortalSyncException("教务系统访问失败（HTTP ${response.code}）")
                if (isTeachingPage(current) && !current.encodedPath.contains("login", ignoreCase = true))
                    return@execute Hop.Landed(body)
                val target = scriptRedirect(body)?.let { current.resolve(it) }
                    ?: throw PortalSyncException("未能自动进入教务系统，请使用网页导入", needsWebImport = true)
                Hop.Next(secure(target))
            }
            when (hop) {
                is Hop.Landed -> return hop.html
                is Hop.Next -> {
                    if (!hop.url.host.endsWith(SCHOOL_DOMAIN) && hop.url.host != portalBase.host &&
                        hop.url.host != teachingBase.host) throw PortalSyncException("跳转到了非学校地址，已停止")
                    referer = current.toString()
                    url = hop.url
                }
            }
        }
        throw PortalSyncException("教务跳转次数过多，请使用网页导入", needsWebImport = true)
    }

    private fun isTeachingPage(url: HttpUrl) = url.host == teachingBase.host && url.encodedPath.startsWith("/jwglxt/")

    /** 门户发布的教务链接是 HTTP，学校同时提供 HTTPS；与 WebView 导入一致地升级。 */
    private fun secure(url: HttpUrl): HttpUrl =
        if (url.scheme == "http" && url.host == teachingBase.host && teachingBase.scheme == "https")
            url.newBuilder().scheme("https").port(teachingBase.port).build()
        else url

    private fun teachingGet(path: String) = Request.Builder().url(teachingBase.resolve(path)!!)
        .header("User-Agent", UA).get().build()

    private fun apiUrl(path: String): HttpUrl = api.newBuilder().addPathSegments(path).build()

    private fun postJson(url: HttpUrl, form: Map<String, String>, extraHeaders: Map<String, String> = emptyMap()): JSONObject {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val builder = Request.Builder().url(url).header("User-Agent", UA)
            .header("Origin", portalOrigin)
            .header("Referer", "$portalOrigin/mobile/login")
            .header("X-Requested-With", "XMLHttpRequest")
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        val request = builder.post(body).build()
        return execute(request) { response ->
            val text = response.body?.string().orEmpty()
            runCatching { JSONObject(text) }.getOrNull()
                ?: throw PortalSyncException("门户响应异常（HTTP ${response.code}）")
        }
    }

    private fun <T> execute(request: Request, block: (Response) -> T): T = try {
        http.newCall(request).execute().use(block)
    } catch (e: PortalSyncException) {
        throw e
    } catch (e: java.io.IOException) {
        throw PortalSyncException("网络连接失败，请检查网络后重试")
    }

    companion object {
        const val UA = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"
        const val TIMETABLE_PATH = "/jwglxt/kbcx/xskbcxMobile_cxTimeTableIndex.html"
        const val SCHEDULE_PATH = "/jwglxt/kbcx/xskbcxMobile_cxXsgrkb.html"
        const val STUDENT_JSON_PATH = "/jwglxt/xsxxxggl/xsxxwh_cxCkDgxsxx.html"
        const val STUDENT_HTML_PATH = "/jwglxt/xsxxxggl/xsgrxxwh_cxXsgrxx.html"
        const val USER_CARD_PATH = "/jwglxt/xtgl/index_cxYhxxIndex.html"
        private const val SCHOOL_DOMAIN = "xyc.edu.cn"
        private const val MAX_HOPS = 12

        /** 应用列表中选「教务系统」：优先移动端可用、名称最贴近的条目。 */
        fun pickTeachingApp(apps: JSONArray): JSONObject? =
            (0 until apps.length()).mapNotNull { apps.optJSONObject(it) }
                .filter { it.optString("href").isNotBlank() && it.optString("name").contains("教务") }
                .filter { it.optInt("hrefType", 1) != 4 }
                .sortedWith(compareBy(
                    { if (it.optString("isMobile") in setOf("1", "3")) 0 else 1 },
                    { if (it.optString("name").trim() == "教务系统") 0 else 1 },
                    { if (it.optString("href").contains("zfjwxt", true) || it.optString("href").contains("jwglxt", true)) 0 else 1 },
                ))
                .firstOrNull()

        /** 与门户前端 openThirdPage 相同：hrefType 5 直接打开，3/4 为特殊类型，其余附加 ticket=token。 */
        fun launchUrl(app: JSONObject, token: String): HttpUrl? {
            val href = app.optString("href").trim()
            return when (app.optInt("hrefType", 1)) {
                5 -> href.toHttpUrlOrNull()
                3, 4 -> null
                else -> href.toHttpUrlOrNull()?.newBuilder()?.addQueryParameter("ticket", token)?.build()
            }
        }

        fun hiddenValue(html: String, id: String): String? {
            val tag = Regex("""<input\b[^>]*\bid\s*=\s*["']$id["'][^>]*>""", RegexOption.IGNORE_CASE).find(html)?.value
                ?: return null
            return Regex("""\bvalue\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
        }

        /** 识别 SSO 中间页常见的 meta refresh / location 跳转。 */
        fun scriptRedirect(html: String): String? {
            Regex("""<meta[^>]+http-equiv\s*=\s*["']?refresh["']?[^>]*content\s*=\s*["'][^"']*url\s*=\s*([^"'>]+)""",
                RegexOption.IGNORE_CASE).find(html)?.let { return it.groupValues[1].trim().decodeHtml() }
            Regex("""(?:window\.|top\.|self\.)?location(?:\.href)?\s*=\s*["']([^"']+)["']""")
                .find(html)?.let { return it.groupValues[1].decodeHtml() }
            Regex("""location\.replace\(\s*["']([^"']+)["']\s*\)""")
                .find(html)?.let { return it.groupValues[1].decodeHtml() }
            return null
        }

        private fun String.decodeHtml() = replace("&amp;", "&")

        private fun String.cleanHtmlText(): String = replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&#160;", " ")
            .replace("&amp;", "&")
            .replace(Regex("\\s+"), " ")
            .trim()

        internal fun firstNonBlank(json: JSONObject?, vararg keys: String): String? {
            if (json == null) return null
            for (k in keys) {
                val v = json.optString(k).trim()
                if (v.isNotEmpty() && v != "null") return v
            }
            return null
        }

        internal fun extractPortalDepartment(casUserInfo: JSONObject?): String {
            firstNonBlank(casUserInfo, "officeName", "deptName", "departmentName", "orgName")?.let { return it }
            firstNonBlank(casUserInfo?.optJSONObject("office"), "name")?.let { return it }
            return ""
        }

        /** 解析正方个人信息页（xsgrxxwh_cxXsgrxx.html）中的 #col_jg_id 或「学院：」静态段落。 */
        internal fun parseDepartmentFromProfileHtml(html: String): String? {
            Regex("""id\s*=\s*["']col_jg_id["'][\s\S]{0,800}?<p\b[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)?.cleanHtmlText()?.takeIf { it.isNotEmpty() }?.let { return it }
            Regex("""(?:学院|院系)[：:\s]*</label>[\s\S]{0,400}?<p\b[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)?.cleanHtmlText()?.takeIf { it.isNotEmpty() }?.let { return it }
            return null
        }

        /** 解析正方首页用户卡片（index_cxYhxxIndex.html）中的「学院 班级」文本。 */
        internal fun parseDepartmentFromUserCard(html: String, className: String = ""): String? {
            val raw = Regex("""class\s*=\s*["'][^"']*media-body[^"']*["'][^>]*>[\s\S]{0,600}?<p\b[^>]*>([\s\S]*?)</p>""",
                RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.cleanHtmlText()
                ?: Regex("""<p\b[^>]*class\s*=\s*["'][^"']*fs1[^"']*["'][^>]*>([\s\S]*?)</p>""",
                    RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.cleanHtmlText()
                ?: return null
            if (raw.isEmpty()) return null
            val cls = className.trim()
            if (cls.isNotEmpty() && raw.endsWith(cls)) {
                return raw.removeSuffix(cls).trim().takeIf { it.isNotEmpty() }
            }
            val first = raw.substringBefore(' ').trim()
            return first.takeIf { it.contains("学院") || it.contains("系") || it.contains("学部") }
        }

        fun toRaw(
            xnm: Int,
            xqm: Int,
            monday: String,
            student: JSONObject,
            list: JSONArray,
            other: JSONArray,
            department: String = "",
        ): JSONObject {
            val id = student.optString("XH").ifBlank { throw PortalSyncException("课表数据缺少学号") }
            val dept = department.ifBlank { firstNonBlank(student, "JGMC", "jgmc", "XYMC", "xymc").orEmpty() }
            val rows = JSONArray()
            for (i in 0 until list.length()) {
                val r = list.optJSONObject(i) ?: continue
                rows.put(JSONObject()
                    .put("name", r.optString("kcmc"))
                    .put("place", r.optString("cdmc"))
                    .put("teacher", r.optString("xm"))
                    .put("campus", r.optString("xqmc"))
                    .put("day", r.optString("xqj"))
                    .put("sections", r.optString("jcs"))
                    .put("weeks", r.optString("zcd")))
            }
            val activities = JSONArray()
            for (i in 0 until other.length()) {
                val r = other.optJSONObject(i) ?: continue
                activities.put(listOf(r.optString("kcmc"), r.optString("qsjsz")).filter { it.isNotBlank() }.joinToString(" · "))
            }
            return JSONObject()
                .put("xnm", xnm.toString())
                .put("xqm", xqm.toString())
                .put("monday", monday)
                .put("student", JSONObject()
                    .put("id", id)
                    .put("name", student.optString("XM"))
                    .put("group", student.optString("BJMC"))
                    .put("department", dept)
                    .put("major", student.optString("ZYMC"))
                    .put("grade", student.optString("NJDM_ID")))
                .put("rows", rows)
                .put("activities", activities)
        }
    }
}

/** 单次同步用的内存 CookieJar，不落盘。 */
private class MemoryCookieJar : CookieJar {
    private val store = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { c ->
            store.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
            store.add(c)
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        store.removeAll { it.expiresAt < now }
        return store.filter { it.matches(url) }
    }

    @Synchronized
    fun put(base: HttpUrl, name: String, value: String, path: String) {
        // 已有服务端下发的同名 Cookie 时以服务端为准。
        if (store.any { it.name == name && it.matches(base) }) return
        store.add(Cookie.Builder().name(name).value(value).hostOnlyDomain(base.host).path(path).build())
    }
}
