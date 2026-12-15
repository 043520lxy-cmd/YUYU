package com.fengkao.timetable.data.parcel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 电商平台独立 Web 会话规格定义：严格限定各平台允许读写 Cookie 的根域名与登录态校验键。
 */
enum class EcommerceSessionPlatform(
    val source: ParcelSource,
    val accountId: String,
    val displayName: String,
    val loginUrl: String,
    val switchAccountUrl: String,
    val allowedRootDomains: Set<String>,
    val cookieHarvestHosts: List<String>,
    val authCookieKeys: Set<String>,
) {
    TAOBAO(
        source = ParcelSource.TAOBAO,
        accountId = "web_session_taobao",
        displayName = "淘宝 / 菜鸟会话",
        loginUrl = "https://main.m.taobao.com/mytaobao/index.html",
        switchAccountUrl = "https://login.m.taobao.com/login.htm?tpl_redirect_url=https%3A%2F%2Fmain.m.taobao.com%2Fmytaobao%2Findex.html",
        allowedRootDomains = setOf(
            "taobao.com",
            "cainiao.com",
            "tmall.com",
            "alipay.com",
            "alibaba.com",
            "alicdn.com",
        ),
        cookieHarvestHosts = listOf(
            "taobao.com",
            "m.taobao.com",
            "h5.m.taobao.com",
            "main.m.taobao.com",
            "pages-fast.m.taobao.com",
            "login.m.taobao.com",
            "passport.taobao.com",
            "havanalogin.taobao.com",
            "h5api.m.taobao.com",
            "acs.m.taobao.com",
            "cainiao.com",
            "page.cainiao.com",
            "tmall.com",
        ),
        // 严格校验真实已登录用户态标识（排除未登录访客即会下发的 _m_h5_tk / cookie2 / tracknick）
        authCookieKeys = setOf("unb", "sgcookie", "_l_g_"),
    ),
    JD(
        source = ParcelSource.JD,
        accountId = "web_session_jd",
        displayName = "京东会话",
        loginUrl = "https://home.m.jd.com/myJd/newhome.action",
        switchAccountUrl = "https://plogin.m.jd.com/login/login?appid=300&returnurl=https%3A%2F%2Fhome.m.jd.com%2FmyJd%2Fnewhome.action",
        allowedRootDomains = setOf("jd.com", "jd.hk", "360buyimg.com"),
        cookieHarvestHosts = listOf(
            "jd.com",
            "www.jd.com",
            "home.m.jd.com",
            "plogin.m.jd.com",
            "passport.jd.com",
            "m.jd.com",
            "convenient-h5.jd.com",
            "o.m.jd.com",
            "wq.jd.com",
            "wqs.jd.com",
            "trade.m.jd.com",
            "api.m.jd.com",
        ),
        authCookieKeys = setOf("pt_key", "wskey", "thor", "flash"),
    ),
    PDD(
        source = ParcelSource.PDD,
        accountId = "web_session_pdd",
        displayName = "拼多多会话",
        loginUrl = "https://mobile.yangkeduo.com/personal.html",
        switchAccountUrl = "https://mobile.yangkeduo.com/login.html",
        allowedRootDomains = setOf("yangkeduo.com", "pinduoduo.com", "pinduoduo.net", "pddpic.com"),
        cookieHarvestHosts = listOf(
            "mobile.yangkeduo.com",
            "yangkeduo.com",
            "api.pinduoduo.com",
            "mobile.pinduoduo.com",
            "pinduoduo.com",
            "m.pinduoduo.net",
            "pinduoduo.net",
        ),
        authCookieKeys = setOf("PDDAccessToken"),
    );

    fun allowsDomain(hostOrDomain: String): Boolean {
        val clean = hostOrDomain.trim().lowercase().trimStart('.')
        if (clean.isEmpty()) return false
        return allowedRootDomains.any { root ->
            clean == root || clean.endsWith(".$root")
        }
    }

    fun hasValidAuthCookies(cookiePairs: Map<String, String>): Boolean {
        val lowerKeys = cookiePairs.entries.associate { (k, v) -> k.lowercase() to v }
        return authCookieKeys.any { reqKey ->
            !lowerKeys[reqKey.lowercase()].isNullOrBlank()
        }
    }
}

/**
 * 严格按平台域名隔离的 Cookie 容器：
 * - 拒绝导入或保存不属于 [platform.allowedRootDomains] 的任何外部域名 Cookie；
 * - 拒绝向白名单以外的域名发送任何 Cookie；
 * - 每个电商平台拥有完全独立的 [ScopedPlatformCookieJar] 实例与加密持久化槽位，彻底杜绝跨站污染。
 */
class ScopedPlatformCookieJar(
    val platform: EcommerceSessionPlatform,
    initialJson: String = "",
    private val allowLoopbackForTest: Boolean = false,
) : CookieJar {

    private val cookies = mutableListOf<Cookie>()

    init {
        load(initialJson)
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!isPermitted(url.host)) return emptyList()
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        return if (allowLoopbackForTest && isLoopback(url.host)) {
            cookies.toList()
        } else {
            cookies.filter { it.matches(url) && isPermitted(it.domain) }
        }
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (!isPermitted(url.host)) return
        for (incoming in cookies) {
            if (!isPermitted(incoming.domain)) continue
            this.cookies.removeAll {
                it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path
            }
            this.cookies.add(incoming)
        }
    }

    /**
     * 从指定域名导入 `Cookie` 头字符串（如从独立登录 WebView 提取），非当前平台域直接丢弃。
     */
    @Synchronized
    fun importRawCookieHeader(originDomain: String, rawCookieHeader: String): Int {
        val cleanDomain = originDomain.trim().lowercase().trimStart('.')
        if (!platform.allowsDomain(cleanDomain)) return 0
        if (rawCookieHeader.isBlank()) return 0

        var imported = 0
        for ((name, value) in parseCookieHeaderEntries(rawCookieHeader)) {
            val cookie = Cookie.Builder()
                .name(name)
                .value(value)
                .domain(cleanDomain)
                .path("/")
                .secure()
                .build()
            cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
            cookies.add(cookie)
            imported++
        }
        return imported
    }

    @Synchronized
    fun cookieMap(): Map<String, String> =
        cookies.associate { it.name to it.value }

    @Synchronized
    fun cookiesByDomain(): Map<String, Map<String, String>> {
        val grouped = LinkedHashMap<String, LinkedHashMap<String, String>>()
        for (c in cookies) {
            if (!isPermitted(c.domain)) continue
            val bucket = grouped.getOrPut(c.domain) { LinkedHashMap() }
            bucket[c.name] = c.value
        }
        return grouped
    }

    @Synchronized
    fun hasValidLoginCookies(): Boolean =
        platform.hasValidAuthCookies(cookieMap())

    @Synchronized
    fun dump(): String {
        val arr = JSONArray()
        for (c in cookies) {
            if (!isPermitted(c.domain)) continue
            arr.put(
                JSONObject()
                    .put("name", c.name)
                    .put("value", c.value)
                    .put("domain", c.domain)
                    .put("path", c.path)
                    .put("expiresAt", c.expiresAt)
                    .put("secure", c.secure)
                    .put("httpOnly", c.httpOnly)
                    .put("hostOnly", c.hostOnly)
            )
        }
        return arr.toString()
    }

    @Synchronized
    fun load(rawJson: String) {
        cookies.clear()
        if (rawJson.isBlank()) return
        runCatching {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                val value = obj.optString("value")
                val domain = obj.optString("domain").trim().lowercase().trimStart('.')
                if (name.isEmpty() || domain.isEmpty() || !isPermitted(domain)) continue

                val builder = Cookie.Builder()
                    .name(name)
                    .value(value)
                    .path(obj.optString("path").ifBlank { "/" })
                    .expiresAt(obj.optLong("expiresAt", Long.MAX_VALUE))
                if (obj.optBoolean("hostOnly", false)) builder.hostOnlyDomain(domain)
                else builder.domain(domain)
                if (obj.optBoolean("secure", true)) builder.secure()
                if (obj.optBoolean("httpOnly", false)) builder.httpOnly()
                cookies.add(builder.build())
            }
        }
    }

    private fun isPermitted(hostOrDomain: String): Boolean =
        platform.allowsDomain(hostOrDomain) || (allowLoopbackForTest && isLoopback(hostOrDomain))

    private fun isLoopback(host: String): Boolean =
        host == "localhost" || host == "127.0.0.1"
}

/**
 * 多平台独立会话保险箱管理器：负责将各电商平台的隔离 CookieJar 与 ParcelStore 加密凭据槽绑定。
 */
class WebSessionVaultManager(private val store: ParcelStore) {

    suspend fun savePlatformCookies(
        platform: EcommerceSessionPlatform,
        domainCookies: Map<String, String>,
    ): Result<ParcelAccount> = withContext(Dispatchers.IO) {
        runCatching {
            val jar = ScopedPlatformCookieJar(platform)
            for ((domain, header) in domainCookies) {
                jar.importRawCookieHeader(domain, header)
            }
            if (!jar.hasValidLoginCookies()) {
                throw IOException("尚未检测到「${platform.displayName}」有效登录态，请先在页面中完成登录")
            }

            val cookieMap = jar.cookieMap()
            val inferredNick = inferAccountDisplayName(platform, cookieMap)
            val existing = store.accounts().firstOrNull { it.id == platform.accountId }
            val account = ParcelAccount(
                id = platform.accountId,
                source = platform.source,
                displayName = inferredNick,
                enabled = existing?.enabled ?: true,
                sessionExpired = false,
                lastSyncAt = existing?.lastSyncAt ?: 0L,
            )
            store.saveAccount(
                account = account,
                credentialSecret = jar.dump(),
            )
            account
        }
    }

    suspend fun loadCookieJar(
        platform: EcommerceSessionPlatform,
        allowLoopbackForTest: Boolean = false,
    ): ScopedPlatformCookieJar? {
        val account = store.accounts().firstOrNull { it.id == platform.accountId } ?: return null
        if (!account.enabled || account.sessionExpired) return null
        val dumped = store.loadCredential(platform.accountId) ?: return null
        val jar = ScopedPlatformCookieJar(
            platform = platform,
            initialJson = dumped,
            allowLoopbackForTest = allowLoopbackForTest,
        )
        return jar.takeIf { it.hasValidLoginCookies() }
    }

    /**
     * 专供身份码内嵌 WebView 恢复会话：即使该平台暂停了后台订单同步，仍允许回写已加密保存的有效 Cookie。
     */
    suspend fun loadStoredCookieJarForWeb(
        platform: EcommerceSessionPlatform,
    ): ScopedPlatformCookieJar? {
        val account = store.accounts().firstOrNull { it.id == platform.accountId } ?: return null
        if (account.sessionExpired) return null
        val dumped = store.loadCredential(platform.accountId) ?: return null
        val jar = ScopedPlatformCookieJar(
            platform = platform,
            initialJson = dumped,
        )
        return jar.takeIf { it.hasValidLoginCookies() }
    }

    /**
     * 当用户在身份码面板内直接完成登录后，静默将最新有效会话同步回加密保险箱，
     * 使账号管理页与身份码面板双向共享登录态，且避免重复写入相同 Cookie。
     */
    suspend fun syncPlatformCookiesSilently(
        platform: EcommerceSessionPlatform,
        domainCookies: Map<String, String>,
    ): Boolean = withContext(Dispatchers.IO) {
        val incoming = ScopedPlatformCookieJar(platform)
        for ((domain, header) in domainCookies) {
            incoming.importRawCookieHeader(domain, header)
        }
        if (!incoming.hasValidLoginCookies()) return@withContext false

        val existingAcc = store.accounts().firstOrNull { it.id == platform.accountId }
        val existingDumped = store.loadCredential(platform.accountId)
        val existingJar = existingDumped?.let { ScopedPlatformCookieJar(platform, it) }
        if (existingAcc != null && !existingAcc.sessionExpired && existingJar != null) {
            if (existingJar.cookieMap() == incoming.cookieMap()) return@withContext false
        }

        val cookieMap = incoming.cookieMap()
        val inferredNick = inferAccountDisplayName(platform, cookieMap)
        val account = ParcelAccount(
            id = platform.accountId,
            source = platform.source,
            displayName = inferredNick,
            enabled = existingAcc?.enabled ?: true,
            sessionExpired = false,
            lastSyncAt = existingAcc?.lastSyncAt ?: 0L,
        )
        store.saveAccount(
            account = account,
            credentialSecret = incoming.dump(),
        )
        true
    }

    suspend fun setPlatformSyncEnabled(platform: EcommerceSessionPlatform, enabled: Boolean) {
        val acc = store.accounts().firstOrNull { it.id == platform.accountId } ?: return
        store.saveAccount(account = acc.copy(enabled = enabled))
    }

    suspend fun logoutPlatform(platform: EcommerceSessionPlatform) {
        store.removeAccount(platform.accountId)
    }

    private fun inferAccountDisplayName(
        platform: EcommerceSessionPlatform,
        cookies: Map<String, String>,
    ): String {
        return when (platform) {
            EcommerceSessionPlatform.TAOBAO -> {
                val nick = cookies["tracknick"] ?: cookies["_nk_"] ?: cookies["lgc"]
                nick?.let(::decodeEscapedNick)?.takeIf(String::isNotBlank)?.let { "淘宝 · $it" }
                    ?: "淘宝已绑定账号"
            }
            EcommerceSessionPlatform.JD -> {
                val pin = cookies["pt_pin"] ?: cookies["pin"]
                pin?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
                    ?.takeIf(String::isNotBlank)
                    ?.let { "京东 · $it" }
                    ?: "京东已绑定账号"
            }
            EcommerceSessionPlatform.PDD -> {
                val uid = cookies["pdd_user_id"]?.takeLast(4)
                if (!uid.isNullOrBlank()) "拼多多账号(尾号$uid)" else "拼多多已绑定账号"
            }
        }
    }

    private fun decodeEscapedNick(raw: String): String {
        val urlDecoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        return Regex("\\\\u([0-9a-fA-F]{4})").replace(urlDecoded) { m ->
            m.groupValues[1].toInt(16).toChar().toString()
        }
    }
}

// ============================================================================
// 1. 淘宝 / 菜鸟独立会话同步器（两步 MTOP 续签 + 全量订单 + 免签 SSR 物流 + 菜鸟商品名补全）
// ============================================================================

class TaobaoSessionProvider(
    private val store: ParcelStore,
    private val vault: WebSessionVaultManager = WebSessionVaultManager(store),
    private val apiBaseUrl: String = DEFAULT_TAOBAO_API_BASE,
    private val ssrBaseUrl: String = if (apiBaseUrl == DEFAULT_TAOBAO_API_BASE) DEFAULT_TAOBAO_SSR_BASE else apiBaseUrl,
    private val cainiaoApiBaseUrl: String = if (apiBaseUrl == DEFAULT_TAOBAO_API_BASE) DEFAULT_CAINIAO_API_BASE else apiBaseUrl,
    private val allowLoopbackForTest: Boolean = false,
    private val baseClient: OkHttpClient? = null,
) : ParcelSyncProvider {

    private val httpClient: OkHttpClient by lazy { baseClient ?: defaultEcommerceClient() }

    override val source: ParcelSource = ParcelSource.TAOBAO
    override val displayName: String = "淘宝/菜鸟会话"

    override suspend fun isConfigured(): Boolean =
        vault.loadCookieJar(EcommerceSessionPlatform.TAOBAO, allowLoopbackForTest) != null

    override suspend fun sync(): ProviderSyncResult = withContext(Dispatchers.IO) {
        val jar = vault.loadCookieJar(EcommerceSessionPlatform.TAOBAO, allowLoopbackForTest)
            ?: return@withContext ProviderSyncResult.NeedLogin("淘宝会话未登录或已失效")

        // MTOP 接口严禁挂 OkHttp CookieJar（双 _m_h5_tk 会被服务端判为游客），改用显式单值 Cookie 头
        val rawClient = httpClient.newBuilder()
            .followRedirects(false)
            .build()
        val cookieMap = LinkedHashMap(jar.cookieMap())
        val now = System.currentTimeMillis()

        try {
            val activeLocal = store.parcels().filter {
                it.status != ParcelStatus.PICKED_UP && !it.manualPickedUp
            }
            val activeLocalTrackings = activeLocal
                .mapNotNull { ParcelNormalizer.normalizeTrackingNo(it.trackingNo) }
                .toHashSet()
            val activeLocalOrderIds = activeLocal
                .flatMap { listOfNotNull(it.id, it.platformOrderId) }
                .filter { it.startsWith("tb_order_") }
                .toHashSet()
            val activeLocalBareTails = activeLocal
                .filter { it.trackingNo == null }
                .mapNotNull { it.trackingTail }
                .toHashSet()

            // 1. 拉取淘宝订单列表并仅保留在途/待发货/待取件订单（已签收/交易成功历史单直接跳过，不拉取旧历史）
            val page1Body = executeMtopCall(
                client = rawClient,
                cookieMap = cookieMap,
                mtopBaseUrl = apiBaseUrl,
                api = API_BOUGHT_LIST,
                version = "1.0",
                dataRaw = buildBoughtListDataJson(page = 1),
                origin = ORIGIN_TAOBAO_H5,
                responseType = "jsonp",
                forceTokenHandshake = true,
            )
            val page1Orders = parseTaobaoBoughtList(page1Body)

            val allOrders = LinkedHashMap<String, TaobaoOrderSummary>()
            page1Orders.forEach { allOrders[it.orderId] = it }

            fun isOrderWanted(order: TaobaoOrderSummary): Boolean {
                if (isSkippedTaobaoOrder(order)) return false
                if (!isFinishedTaobaoOrder(order)) return true
                return "tb_order_${order.orderId}" in activeLocalOrderIds
            }

            // 仅当第一页几乎全是活跃单（尚未碰到历史已签收）时才翻第二页
            val page1SawFinished = page1Orders.any { !isSkippedTaobaoOrder(it) && isFinishedTaobaoOrder(it) }
            if (page1Orders.size >= 10 && !page1SawFinished) {
                runCatching {
                    val page2Body = executeMtopCall(
                        client = rawClient,
                        cookieMap = cookieMap,
                        mtopBaseUrl = apiBaseUrl,
                        api = API_BOUGHT_LIST,
                        version = "1.0",
                        dataRaw = buildBoughtListDataJson(page = 2),
                        origin = ORIGIN_TAOBAO_H5,
                        responseType = "jsonp",
                        forceTokenHandshake = false,
                    )
                    parseTaobaoBoughtList(page2Body).forEach { allOrders.putIfAbsent(it.orderId, it) }
                }
            }

            val targetOrders = allOrders.values.filter(::isOrderWanted).take(MAX_ORDERS_PER_SYNC)

            // 2. 并发拉取每笔活跃订单的免签 SSR 物流详情页（解析真实运单号、承运商、最新轨迹、取件码与封面图）
            val semaphore = Semaphore(SSR_CONCURRENCY)
            val cookieHeaderForSsr = buildCookieHeader(cookieMap)
            var ssrTimeoutOrErrorCount = 0

            val resolvedOrders: List<ParcelRecord?> = coroutineScope {
                targetOrders.map { order ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val html = withTimeoutOrNull(SSR_ORDER_TIMEOUT_MS) {
                                runCatching {
                                    fetchSsrLogisticsHtml(rawClient, order.orderId, cookieHeaderForSsr)
                                }.getOrNull()
                            }
                            if (html == null) {
                                ssrTimeoutOrErrorCount++
                                buildOrderFallbackIfActive(order, now)
                            } else {
                                parseTaobaoSsrDetail(html, order, now)
                                    ?: buildOrderFallbackIfActive(order, now)
                            }
                        }
                    }
                }.awaitAll()
            }

            val collected = resolvedOrders.filterNotNull().filter { rec ->
                if (rec.status != ParcelStatus.PICKED_UP) return@filter true
                val normNo = ParcelNormalizer.normalizeTrackingNo(rec.trackingNo)
                val tail = ParcelNormalizer.extractTrackingTail(normNo, rec.trackingTail)
                val recOrderId = rec.platformOrderId ?: rec.id
                (normNo != null && normNo in activeLocalTrackings) ||
                    rec.id in activeLocalOrderIds ||
                    recOrderId in activeLocalOrderIds ||
                    (normNo != null && tail != null && tail in activeLocalBareTails)
            }.toMutableList()
            val coveredTrackings = collected.mapNotNull { ParcelNormalizer.normalizeTrackingNo(it.trackingNo) }.toHashSet()

            // 3. 菜鸟 queryalltrace 跨源补全：仅为本地「在途/待取」且缺商品名或封面图的运单（如小米全网件）反查补齐
            var cainiaoEnrichedCount = 0
            val untitledTargets = activeLocal
                .filter { rec ->
                    val tn = ParcelNormalizer.normalizeTrackingNo(rec.trackingNo)
                    tn != null &&
                        tn !in coveredTrackings &&
                        (rec.title.isNullOrBlank() ||
                            rec.titleSource == null ||
                            rec.titleSource == ParcelSource.XIAOMI ||
                            rec.imageUrl.isNullOrBlank())
                }
                .sortedByDescending { it.updatedAt }
                .take(MAX_CAINIAO_ENRICH_PER_SYNC)

            if (untitledTargets.isNotEmpty()) {
                val cainiaoSem = Semaphore(3)
                val enrichedList = coroutineScope {
                    untitledTargets.map { target ->
                        async(Dispatchers.IO) {
                            cainiaoSem.withPermit {
                                val mailNo = target.trackingNo ?: return@withPermit null
                                withTimeoutOrNull(6_000L) {
                                    runCatching {
                                        val localMap = LinkedHashMap(cookieMap)
                                        val traceBody = executeMtopCall(
                                            client = rawClient,
                                            cookieMap = localMap,
                                            mtopBaseUrl = cainiaoApiBaseUrl,
                                            api = API_CAINIAO_QUERY_TRACE,
                                            version = "1.0",
                                            dataRaw = buildCainiaoQueryTraceDataJson(mailNo),
                                            origin = ORIGIN_CAINIAO,
                                            responseType = "originaljson",
                                            forceTokenHandshake = false,
                                        )
                                        parseCainiaoTraceResult(traceBody, mailNo, now)
                                    }.getOrNull()
                                }
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                cainiaoEnrichedCount = enrichedList.size
                collected += enrichedList
            }

            // 将刷新后的 _m_h5_tk / _m_h5_tk_enc 回存到隔离 CookieJar 与加密保险箱
            persistRefreshedTokens(jar, cookieMap)
            store.markAccountSynced(EcommerceSessionPlatform.TAOBAO.accountId)

            val activeCount = collected.count { it.status != ParcelStatus.PICKED_UP }
            val transitionedCount = collected.size - activeCount
            val enrichHint = if (cainiaoEnrichedCount > 0) "，菜鸟反查补全 $cainiaoEnrichedCount 件商品" else ""
            val summary = when {
                collected.isEmpty() ->
                    "淘宝/菜鸟同步完成（当前无在途或待取包裹）"
                transitionedCount > 0 ->
                    "淘宝/菜鸟同步成功（在途/待取 $activeCount 笔，更新签收 $transitionedCount 笔$enrichHint）"
                else ->
                    "淘宝/菜鸟同步成功（共 $activeCount 笔在途/待取包裹$enrichHint）"
            }

            if (ssrTimeoutOrErrorCount > 0 && collected.isNotEmpty()) {
                ProviderSyncResult.PartialSuccess(
                    parcels = collected,
                    summary = "$summary；$ssrTimeoutOrErrorCount 笔物流详情超时跳过",
                )
            } else {
                ProviderSyncResult.Success(
                    parcels = collected,
                    summary = summary,
                )
            }
        } catch (expired: EcommerceSessionExpiredException) {
            ProviderSyncResult.NeedLogin(expired.message ?: "淘宝登录已过期，请重新授权")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            ProviderSyncResult.Failure("淘宝同步失败：${e.message ?: "请求异常"}")
        }
    }

    private fun executeMtopCall(
        client: OkHttpClient,
        cookieMap: LinkedHashMap<String, String>,
        mtopBaseUrl: String,
        api: String,
        version: String,
        dataRaw: String,
        origin: String,
        responseType: String,
        forceTokenHandshake: Boolean,
    ): String {
        val endpointBase = "${mtopBaseUrl.trimEnd('/')}/h5/$api/$version/"
        if (forceTokenHandshake || cookieMap["_m_h5_tk"].isNullOrBlank()) {
            refreshMtopToken(client, cookieMap, endpointBase, origin)
        }

        for (attempt in 0..1) {
            val token = extractMtopToken(cookieMap["_m_h5_tk"])
            if (token.isBlank()) {
                if (attempt == 0) {
                    refreshMtopToken(client, cookieMap, endpointBase, origin)
                    continue
                }
                throw IOException("未能获取淘宝 MTOP 令牌(_m_h5_tk)，请重新打开淘宝页面刷新会话")
            }

            val t = System.currentTimeMillis().toString()
            val sign = computeMd5Hex("$token&$t&$DEFAULT_MTOP_APP_KEY&$dataRaw")
            val encodedData = URLEncoder.encode(dataRaw, "UTF-8")
            val url = if (responseType == "originaljson") {
                "$endpointBase?jsv=2.3.18&appKey=$DEFAULT_MTOP_APP_KEY&t=$t&sign=$sign&type=originaljson&data=$encodedData"
            } else {
                "$endpointBase?jsv=2.3.18&appKey=$DEFAULT_MTOP_APP_KEY&t=$t&sign=$sign&type=jsonp&dataType=jsonp&data=$encodedData"
            }

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DEFAULT_MOBILE_CHROME_UA)
                .header("Origin", origin)
                .header("Referer", "$origin/")
                .header("Accept", "application/json, text/plain, */*")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .header("Cookie", buildCookieHeader(cookieMap))
                .get()
                .build()

            val (bodyText, setCookies) = client.newCall(req).execute().use { resp ->
                if (resp.code in listOf(301, 302, 401, 403)) {
                    val loc = resp.header("Location").orEmpty()
                    if (resp.code in listOf(401, 403) || loc.contains("login", ignoreCase = true)) {
                        throw EcommerceSessionExpiredException("淘宝登录已过期，请重新登录")
                    }
                }
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code}")
                }
                resp.body?.string().orEmpty() to resp.headers("Set-Cookie")
            }

            applyMtopSetCookies(cookieMap, setCookies)

            val retCheck = inspectMtopRetStatus(bodyText)
            when (retCheck) {
                MtopRetStatus.Success -> return bodyText
                MtopRetStatus.TokenExpired -> {
                    if (attempt == 0) {
                        if (setCookies.none { it.contains("_m_h5_tk=") }) {
                            refreshMtopToken(client, cookieMap, endpointBase, origin)
                        }
                        continue
                    }
                    throw IOException("淘宝 MTOP 令牌刷新后仍失效，请重新登录")
                }
                MtopRetStatus.SessionExpired ->
                    throw EcommerceSessionExpiredException("淘宝登录已失效，请重新登录")
                MtopRetStatus.RiskBlocked ->
                    throw IOException("淘宝触发安全滑块验证（RGV587），请先打开淘宝身份码刷新页面后再同步")
                is MtopRetStatus.Error ->
                    throw IOException("淘宝接口异常：${retCheck.message}")
            }
        }
        error("Unreachable")
    }

    private fun refreshMtopToken(
        client: OkHttpClient,
        cookieMap: LinkedHashMap<String, String>,
        endpointBase: String,
        origin: String,
    ) {
        val req = Request.Builder()
            .url("$endpointBase?appKey=$DEFAULT_MTOP_APP_KEY")
            .header("User-Agent", DEFAULT_MOBILE_CHROME_UA)
            .header("Origin", origin)
            .header("Referer", "$origin/")
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Cookie", buildCookieHeader(cookieMap))
            .get()
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                applyMtopSetCookies(cookieMap, resp.headers("Set-Cookie"))
            }
        }
    }

    private fun fetchSsrLogisticsHtml(
        client: OkHttpClient,
        orderId: String,
        cookieHeader: String,
    ): String? {
        val url = "${ssrBaseUrl.trimEnd('/')}/wow/z/app/mtb/logisticsV2/h5-detail?x-ssr=true&bizOrderId=$orderId"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_MOBILE_CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("Cookie", cookieHeader)
            .get()
            .build()

        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.string().orEmpty()
        }
    }

    private suspend fun persistRefreshedTokens(
        jar: ScopedPlatformCookieJar,
        cookieMap: Map<String, String>,
    ) {
        val refreshedParts = listOfNotNull(
            cookieMap["_m_h5_tk"]?.takeIf(String::isNotBlank)?.let { "_m_h5_tk=$it" },
            cookieMap["_m_h5_tk_enc"]?.takeIf(String::isNotBlank)?.let { "_m_h5_tk_enc=$it" },
        )
        if (refreshedParts.isNotEmpty()) {
            jar.importRawCookieHeader("taobao.com", refreshedParts.joinToString("; "))
            val acc = store.accounts().firstOrNull { it.id == EcommerceSessionPlatform.TAOBAO.accountId } ?: return
            store.saveAccount(account = acc, credentialSecret = jar.dump())
        }
    }

    internal data class TaobaoOrderSummary(
        val orderId: String,
        val tradeStatus: String,
        val statusText: String,
        val goodsName: String = "",
        val goodsPic: String = "",
    )

    internal sealed class MtopRetStatus {
        data object Success : MtopRetStatus()
        data object TokenExpired : MtopRetStatus()
        data object SessionExpired : MtopRetStatus()
        data object RiskBlocked : MtopRetStatus()
        data class Error(val message: String) : MtopRetStatus()
    }

    companion object {
        const val DEFAULT_TAOBAO_API_BASE = "https://h5api.m.taobao.com"
        const val DEFAULT_TAOBAO_SSR_BASE = "https://pages-g.m.taobao.com"
        const val DEFAULT_CAINIAO_API_BASE = "https://acs.m.taobao.com"
        private const val DEFAULT_MTOP_APP_KEY = "12574478"
        private const val API_BOUGHT_LIST = "mtop.taobao.order.queryboughtlistv2"
        private const val API_CAINIAO_QUERY_TRACE = "mtop.taobao.logisticstracedetailservice.queryalltrace"
        private const val ORIGIN_TAOBAO_H5 = "https://h5.m.taobao.com"
        private const val ORIGIN_CAINIAO = "https://page.cainiao.com"
        private const val MAX_ORDERS_PER_SYNC = 25
        private const val MAX_CAINIAO_ENRICH_PER_SYNC = 6
        private const val SSR_CONCURRENCY = 4
        private const val SSR_ORDER_TIMEOUT_MS = 8_000L

        private val ICE_LOADER_REGEX =
            Regex("""__ICE_SUSPENSE_LOADER__['"]?\]\[['"]undefined['"]\]\s*=\s*""")

        private val SKIPPED_ORDER_KEYWORDS = listOf(
            "交易关闭", "已关闭", "已取消", "取消", "退款成功", "已退款", "等待买家付款", "待付款", "未支付",
        )

        internal fun extractMtopToken(rawMh5Tk: String?): String =
            rawMh5Tk?.substringBefore('_')?.trim().orEmpty()

        internal fun buildBoughtListDataJson(page: Int): String = JSONObject()
            .put("tabCode", "all")
            .put("page", page)
            .put("OrderType", "OrderList")
            .put("templateConfigVersion", "0")
            .put("appName", "tborder")
            .put("appVersion", "3.0")
            .put("condition", """{"version":"1.0.0","appChannel":""}""")
            .put("ttid", "201200@taobao_h5_9.18.0")
            .put("requestIdentity", "#t#ip#h5")
            .toString()

        internal fun buildCainiaoQueryTraceDataJson(mailNo: String): String = JSONObject()
            .put("mailNo", mailNo)
            .put("appName", "GUOGUO")
            .put("actor", "RECEIVER")
            .put("isAccoutOut", true)
            .put("isShowConsignDetail", true)
            .put("ignoreInvalidNode", true)
            .put("isUnique", true)
            .put("isStandard", true)
            .put("isShowItem", true)
            .put("isShowTemporalityService", true)
            .put("isShowCommonService", true)
            .put("isStandardActionCode", true)
            .put("isOrderByAction", true)
            .put("isShowExpressMan", true)
            .put("isShowProgressbar", true)
            .put("isShowLastOneService", true)
            .put("isShowServiceProvider", true)
            .put("isShowDeliveryProgress", true)
            .toString()

        internal fun applyMtopSetCookies(
            cookieMap: LinkedHashMap<String, String>,
            setCookieHeaders: List<String>,
        ) {
            for (header in setCookieHeaders) {
                val firstPair = header.substringBefore(';').trim()
                val idx = firstPair.indexOf('=')
                if (idx <= 0) continue
                val name = firstPair.substring(0, idx).trim()
                val value = firstPair.substring(idx + 1).trim()
                if (name == "_m_h5_tk" || name == "_m_h5_tk_enc") {
                    if (value.isNotEmpty()) cookieMap[name] = value
                }
            }
        }

        internal fun inspectMtopRetStatus(rawBody: String): MtopRetStatus {
            val cleaned = unwrapJsonpIfNeeded(rawBody)
            if (cleaned.isBlank()) return MtopRetStatus.Error("空响应")
            val root = runCatching { JSONObject(cleaned) }.getOrNull()
                ?: return MtopRetStatus.Error("非 JSON 响应")

            if (root.optInt("code", 0) in listOf(401, 10001)) {
                return MtopRetStatus.SessionExpired
            }
            val retArr = root.optJSONArray("ret") ?: return MtopRetStatus.Success
            if (retArr.length() == 0) return MtopRetStatus.Success

            val retItems = (0 until retArr.length()).map { retArr.optString(it) }
            if (retItems.any { it.uppercase().startsWith("SUCCESS") }) {
                return MtopRetStatus.Success
            }
            val upperJoined = retItems.joinToString(" | ").uppercase()
            return when {
                upperJoined.contains("SESSION_EXPIRED") ||
                    upperJoined.contains("NOT_LOGIN") ||
                    upperJoined.contains("SID_INVALID") -> MtopRetStatus.SessionExpired
                upperJoined.contains("TOKEN_EXOIRED") ||
                    upperJoined.contains("TOKEN_EXPIRED") ||
                    upperJoined.contains("TOKEN_EMPTY") ||
                    upperJoined.contains("ILLEGAL_ACCESS") -> MtopRetStatus.TokenExpired
                upperJoined.contains("RGV587") ||
                    upperJoined.contains("USER_VALIDATE") ||
                    upperJoined.contains("TRAFFIC_LIMIT") -> MtopRetStatus.RiskBlocked
                else -> MtopRetStatus.Error(retItems.firstOrNull().orEmpty())
            }
        }

        internal fun isSkippedTaobaoOrder(order: TaobaoOrderSummary): Boolean {
            val ts = order.tradeStatus.uppercase()
            if (ts in setOf("WAIT_BUYER_PAY", "TRADE_CLOSED", "TRADE_CLOSED_BY_TAOBAO")) return true
            val st = order.statusText
            return SKIPPED_ORDER_KEYWORDS.any { st.contains(it) }
        }

        internal fun isFinishedTaobaoOrder(order: TaobaoOrderSummary): Boolean {
            val ts = order.tradeStatus.uppercase()
            if (ts == "TRADE_FINISHED") return true
            val st = order.statusText
            return st.contains("交易成功") ||
                st.contains("交易完成") ||
                st.contains("已完成") ||
                st.contains("已签收") ||
                st.contains("已取件") ||
                st.contains("已收货") ||
                st.contains("确认收货") ||
                st.contains("待评价") ||
                st.contains("已评价") ||
                st.contains("已核销") ||
                st.contains("充值成功")
        }

        internal fun parseTaobaoBoughtList(rawBody: String): List<TaobaoOrderSummary> {
            val cleaned = unwrapJsonpIfNeeded(rawBody)
            if (cleaned.isBlank()) return emptyList()
            val root = runCatching { JSONObject(cleaned) }.getOrNull() ?: return emptyList()
            val data = root.optJSONObject("data") ?: return emptyList()

            val inner: JSONObject? = runCatching {
                val resStr = data.optString("result")
                if (resStr.isNotBlank() && resStr.trimStart().startsWith("{")) JSONObject(resStr) else null
            }.getOrNull() ?: data.optJSONObject("data")

            val orders = ArrayList<TaobaoOrderSummary>()
            val mainOrders = inner?.optJSONArray("mainOrders")
            if (mainOrders != null) {
                for (i in 0 until mainOrders.length()) {
                    val o = mainOrders.optJSONObject(i) ?: continue
                    val id = o.optFirstString("id", "orderId") ?: continue
                    val tradeStatus = o.optJSONObject("extra")?.optString("tradeStatus").orEmpty()
                    val statusText = o.optJSONObject("statusInfo")?.optString("text").orEmpty()
                    val item = o.optJSONArray("subOrders")?.optJSONObject(0)?.optJSONObject("itemInfo")
                    val goodsName = item?.optString("title").orEmpty().trim()
                    val goodsPic = item?.optString("pic").orEmpty().trim().let { pic ->
                        if (pic.startsWith("//")) "https:$pic" else pic
                    }
                    orders += TaobaoOrderSummary(
                        orderId = id,
                        tradeStatus = tradeStatus,
                        statusText = statusText,
                        goodsName = goodsName,
                        goodsPic = goodsPic,
                    )
                }
                return orders
            }

            // 旧格式 Main_* 兜底
            val keys = inner?.keys() ?: return emptyList()
            while (keys.hasNext()) {
                val k = keys.next()
                if (!k.startsWith("Main_")) continue
                val fields = inner.optJSONObject(k)?.optJSONObject("fields") ?: continue
                val id = fields.optString("orderId").ifBlank { k.removePrefix("Main_") }
                val status = fields.optString("orderStatus")
                if (id.isNotBlank()) {
                    orders += TaobaoOrderSummary(orderId = id, tradeStatus = "", statusText = status)
                }
            }
            return orders
        }

        internal fun parseTaobaoSsrDetail(
            html: String,
            order: TaobaoOrderSummary,
            nowMillis: Long = System.currentTimeMillis(),
        ): ParcelRecord? {
            val logistics = extractSsrLogisticsObject(html) ?: return null
            val company = logistics.optJSONObject("logisticCompany")
            val rawMailNo = logistics.optFirstString("mailNo", "waybillNo")
                ?: company?.optFirstString("mailNo", "waybillNo")
            val trackingNo = ParcelNormalizer.normalizeTrackingNo(rawMailNo) ?: return null
            val carrier = ParcelNormalizer.normalizeCarrier(
                company?.optFirstString("name", "cpName") ?: logistics.optFirstString("cpName")
            )

            val stages = logistics.optJSONArray("multiStage") ?: JSONArray()
            var stateLabel = ""
            var latestTime = ""
            var latestTrace = ""
            var extractedPickup: String? = null
            var extractedStation: String? = null

            for (i in 0 until stages.length()) {
                val st = stages.optJSONObject(i) ?: continue
                val text = extractStageText(st)
                if (i == 0) {
                    stateLabel = st.optString("title").trim()
                    latestTime = st.optFirstString("subtitle", "time").orEmpty()
                    latestTrace = text
                }
                if (i < 3 && (extractedPickup == null || extractedStation == null) && text.isNotBlank()) {
                    val (code, station) = extractPickupInfoFromTrace(text)
                    if (extractedPickup == null) extractedPickup = code
                    if (extractedStation == null) extractedStation = station
                }
            }

            val combinedStatusLabel = listOf(stateLabel, order.statusText)
                .filter(String::isNotBlank)
                .joinToString(" ")
            val isExplicitPending = stateLabel.contains("待取") ||
                stateLabel.contains("已到站") ||
                stateLabel.contains("已入柜") ||
                stateLabel.contains("待自提")
            val isSigned = !isExplicitPending && (
                stateLabel.contains("已签收") ||
                    stateLabel.contains("已取件") ||
                    order.tradeStatus.equals("TRADE_FINISHED", ignoreCase = true) ||
                    order.statusText.contains("交易成功") ||
                    order.statusText.contains("已签收") ||
                    order.statusText.contains("已完成")
                )

            val (status, stage) = if (isSigned) {
                ParcelStatus.PICKED_UP to DeliveryStage.SIGNED
            } else {
                XiaomiExpressProvider.mapXiaomiStatusAndStage(
                    rawStateCode = order.tradeStatus,
                    rawStateDesc = combinedStatusLabel,
                    latestTrace = latestTrace.ifBlank { null },
                    hasPickupCode = extractedPickup != null,
                )
            }

            val title = order.goodsName.takeIf { it.isNotBlank() }
            val imageUrl = ParcelNormalizer.normalizeImageUrl(order.goodsPic)
            val updatedAt = parseFlexibleTimestamp(latestTime, nowMillis) ?: nowMillis

            val orderKey = order.orderId.takeIf { it.isNotBlank() }?.let { "tb_order_$it" }
            return ParcelRecord(
                id = orderKey ?: "tb_$trackingNo",
                trackingNo = trackingNo,
                trackingTail = ParcelNormalizer.extractTrackingTail(trackingNo),
                pickupCode = if (isSigned) null else extractedPickup,
                station = extractedStation,
                title = title,
                carrier = carrier,
                status = status,
                sources = setOf(ParcelSource.TAOBAO),
                latestTrace = latestTrace.ifBlank { combinedStatusLabel.ifBlank { null } },
                updatedAt = updatedAt,
                titleSource = if (title != null) ParcelSource.TAOBAO else null,
                pickupSource = if ((!isSigned && extractedPickup != null) || extractedStation != null) ParcelSource.TAOBAO else null,
                deliveryStage = stage,
                imageUrl = imageUrl,
                platformOrderId = orderKey,
            )
        }

        private fun buildOrderFallbackIfActive(
            order: TaobaoOrderSummary,
            nowMillis: Long,
        ): ParcelRecord? {
            if (order.goodsName.isBlank()) return null
            val finished = isFinishedTaobaoOrder(order)
            // 已交易成功却没有任何物流信息的订单多为话费/会员等虚拟商品，不污染包裹列表
            if (finished) return null

            val isUnshipped = order.statusText.contains("待发货") ||
                order.statusText.contains("等待卖家发货") ||
                order.statusText.contains("买家已付款")
            val orderKey = "tb_order_${order.orderId}"
            return ParcelRecord(
                id = orderKey,
                trackingNo = null,
                trackingTail = null,
                title = order.goodsName,
                status = ParcelStatus.IN_TRANSIT,
                sources = setOf(ParcelSource.TAOBAO),
                latestTrace = order.statusText.ifBlank { "等待卖家发货" },
                updatedAt = nowMillis,
                titleSource = ParcelSource.TAOBAO,
                deliveryStage = if (isUnshipped) DeliveryStage.UNSHIPPED else DeliveryStage.SHIPPED,
                imageUrl = ParcelNormalizer.normalizeImageUrl(order.goodsPic),
                platformOrderId = orderKey,
            )
        }

        internal fun parseCainiaoTraceResult(
            rawJson: String,
            mailNo: String,
            nowMillis: Long = System.currentTimeMillis(),
        ): ParcelRecord? {
            val cleaned = unwrapJsonpIfNeeded(rawJson)
            if (cleaned.isBlank()) return null
            val root = runCatching { JSONObject(cleaned) }.getOrNull() ?: return null
            val resultArr = root.optJSONObject("data")?.optJSONArray("result") ?: return null
            if (resultArr.length() == 0) return null
            val r0 = resultArr.optJSONObject(0) ?: return null

            val normTracking = ParcelNormalizer.normalizeTrackingNo(mailNo) ?: return null
            val firstItem = r0.optJSONArray("packageItems")?.optJSONObject(0)
            val goodsName = firstItem?.optFirstString("goodsName", "itemName", "title")
            val goodsPic = ParcelNormalizer.normalizeImageUrl(
                firstItem?.optFirstString("itemPic", "allPicUrl", "pic", "goodsPic")
            )
            val traces = r0.optJSONArray("fullTraceDetail")
            val latestNode = if (traces != null && traces.length() > 0) {
                val first = traces.optJSONObject(0)
                val last = traces.optJSONObject(traces.length() - 1)
                pickNewerTraceEndpoint(
                    first = first,
                    firstTime = first?.optString("time").orEmpty(),
                    last = last,
                    lastTime = last?.optString("time").orEmpty(),
                )
            } else null

            val latestTrace = latestNode?.optFirstString("desc", "standerdDesc")
            val latestTime = latestNode?.optFirstString("time")
            val carrier = ParcelNormalizer.normalizeCarrier(
                r0.optFirstString("cpName", "partnerName", "logisticsCompanyName")
            )
            if (goodsName == null && latestTrace == null && goodsPic == null) return null

            val (pickupCode, station) = extractPickupInfoFromTrace(latestTrace)
            val (status, stage) = XiaomiExpressProvider.mapXiaomiStatusAndStage(
                rawStateCode = r0.optFirstString("status", "logisticsStatus").orEmpty(),
                rawStateDesc = r0.optFirstString("statusDesc").orEmpty(),
                latestTrace = latestTrace,
                hasPickupCode = pickupCode != null,
            )

            return ParcelRecord(
                id = "tb_$normTracking",
                trackingNo = normTracking,
                trackingTail = ParcelNormalizer.extractTrackingTail(normTracking),
                pickupCode = if (status == ParcelStatus.PICKED_UP) null else pickupCode,
                station = station,
                title = goodsName,
                carrier = carrier,
                status = status,
                sources = setOf(ParcelSource.TAOBAO),
                latestTrace = latestTrace,
                updatedAt = parseFlexibleTimestamp(latestTime, nowMillis) ?: nowMillis,
                titleSource = if (goodsName != null) ParcelSource.TAOBAO else null,
                pickupSource = if ((status != ParcelStatus.PICKED_UP && pickupCode != null) || station != null) ParcelSource.TAOBAO else null,
                deliveryStage = stage,
                imageUrl = goodsPic,
            )
        }

        internal fun extractSsrLogisticsObject(html: String): JSONObject? {
            if (html.isBlank()) return null
            val match = ICE_LOADER_REGEX.find(html) ?: return null
            val startIdx = match.range.last + 1
            if (startIdx >= html.length) return null
            return runCatching {
                val obj = JSONTokener(html.substring(startIdx)).nextValue() as? JSONObject ?: return null
                val data = obj.optJSONObject("result")?.optJSONObject("data") ?: return null
                data.optJSONObject("newLogistics")?.optJSONObject("fields")
                    ?: data.optJSONObject("logisticsDetailH5")?.optJSONObject("fields")
            }.getOrNull()
        }

        private fun extractStageText(stage: JSONObject): String {
            val sb = StringBuilder()
            val ld = stage.optJSONObject("labelDesc")
            if (ld != null) {
                val rich = ld.optJSONArray("richContent")
                if (rich != null) {
                    for (r in 0 until rich.length()) {
                        sb.append(rich.optJSONObject(r)?.optString("text").orEmpty())
                    }
                } else {
                    sb.append(ld.optString("text"))
                }
            }
            if (sb.isEmpty()) {
                val raw = stage.optString("labelDesc")
                if (!raw.startsWith("{")) sb.append(raw)
            }
            if (sb.isEmpty()) sb.append(stage.optString("text"))
            return sb.toString().trim()
        }
    }
}

// ============================================================================
// 2. 京东独立会话同步器（隐藏 WebView Hook 绕开 h5st + 单笔超时跳过 + 部分结果落盘）
// ============================================================================

class JdSessionProvider(
    private val store: ParcelStore,
    private val vault: WebSessionVaultManager = WebSessionVaultManager(store),
    private val webFetcher: JdWebOrderFetcher,
    private val allowLoopbackForTest: Boolean = false,
) : ParcelSyncProvider {

    override val source: ParcelSource = ParcelSource.JD
    override val displayName: String = "京东会话"

    override suspend fun isConfigured(): Boolean =
        vault.loadCookieJar(EcommerceSessionPlatform.JD, allowLoopbackForTest) != null

    override suspend fun sync(): ProviderSyncResult = withContext(Dispatchers.IO) {
        val jar = vault.loadCookieJar(EcommerceSessionPlatform.JD, allowLoopbackForTest)
            ?: return@withContext ProviderSyncResult.NeedLogin("京东会话未登录或已过期")

        val now = System.currentTimeMillis()
        val activeLocal = store.parcels().filter { it.status != ParcelStatus.PICKED_UP && !it.manualPickedUp }
        val activeTrackings = activeLocal.mapNotNull { ParcelNormalizer.normalizeTrackingNo(it.trackingNo) }.toHashSet()
        val activeOrderIds = activeLocal
            .flatMap { listOfNotNull(it.id, it.platformOrderId) }
            .filter { it.startsWith("jd_order_") }
            .toHashSet()
        try {
            when (val outcome = webFetcher.fetchOrders(jar.cookieMap(), now, activeTrackings, activeOrderIds)) {
                is WebOrderCaptureResult.NeedLogin -> ProviderSyncResult.NeedLogin(
                    summary = outcome.message,
                )
                is WebOrderCaptureResult.Failure -> ProviderSyncResult.Failure(outcome.message)
                is WebOrderCaptureResult.Success -> {
                    if (outcome.refreshedDomainCookies.isNotEmpty()) {
                        runCatching {
                            vault.syncPlatformCookiesSilently(
                                EcommerceSessionPlatform.JD,
                                outcome.refreshedDomainCookies,
                            )
                        }
                    }
                    store.markAccountSynced(EcommerceSessionPlatform.JD.accountId)
                    val parcels = outcome.parcels.filter { rec ->
                        val recOrderId = rec.platformOrderId ?: rec.id
                        rec.status != ParcelStatus.PICKED_UP ||
                            (ParcelNormalizer.normalizeTrackingNo(rec.trackingNo)?.let { it in activeTrackings } == true) ||
                            rec.id in activeOrderIds ||
                            recOrderId in activeOrderIds
                    }
                    val activeCount = parcels.count { it.status != ParcelStatus.PICKED_UP }
                    val transitionedCount = parcels.size - activeCount
                    val baseSummary = when {
                        parcels.isEmpty() -> "京东同步完成（当前无在途或待取包裹）"
                        transitionedCount > 0 -> "京东同步成功（在途/待取 $activeCount 笔，更新签收 $transitionedCount 笔）"
                        else -> "京东同步成功（共 $activeCount 笔在途/待取包裹）"
                    }
                    if (outcome.partialSkippedCount > 0 && parcels.isNotEmpty()) {
                        ProviderSyncResult.PartialSuccess(
                            parcels = parcels,
                            summary = "$baseSummary；${outcome.partialSkippedCount} 笔轨迹详情超时已保留订单概要",
                        )
                    } else {
                        ProviderSyncResult.Success(
                            parcels = parcels,
                            summary = baseSummary,
                        )
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            ProviderSyncResult.Failure("京东同步失败：${e.message ?: "页面捕获异常"}")
        }
    }
}

// ============================================================================
// 3. 拼多多独立会话同步器（防互踢：小号关联大号收件手机号方案）
// ============================================================================

data class PddAntiKickGuideStep(
    val stepNumber: Int,
    val title: String,
    val description: String,
)

class PddSessionProvider(
    private val store: ParcelStore,
    private val vault: WebSessionVaultManager = WebSessionVaultManager(store),
    private val webFetcher: PddWebOrderFetcher,
    private val allowLoopbackForTest: Boolean = false,
) : ParcelSyncProvider {

    override val source: ParcelSource = ParcelSource.PDD
    override val displayName: String = "拼多多会话"

    override suspend fun isConfigured(): Boolean =
        vault.loadCookieJar(EcommerceSessionPlatform.PDD, allowLoopbackForTest) != null

    override suspend fun sync(): ProviderSyncResult = withContext(Dispatchers.IO) {
        val jar = vault.loadCookieJar(EcommerceSessionPlatform.PDD, allowLoopbackForTest)
            ?: return@withContext ProviderSyncResult.NeedLogin("拼多多会话未登录或已过期")

        val now = System.currentTimeMillis()
        val activeLocal = store.parcels().filter { it.status != ParcelStatus.PICKED_UP && !it.manualPickedUp }
        val activeTrackings = activeLocal.mapNotNull { ParcelNormalizer.normalizeTrackingNo(it.trackingNo) }.toHashSet()
        val activeOrderIds = activeLocal
            .flatMap { listOfNotNull(it.id, it.platformOrderId) }
            .filter { it.startsWith("pdd_order_") }
            .toHashSet()
        try {
            when (val outcome = webFetcher.fetchOrders(jar.cookieMap(), now, activeTrackings, activeOrderIds)) {
                is WebOrderCaptureResult.NeedLogin -> ProviderSyncResult.NeedLogin(
                    summary = outcome.message,
                )
                is WebOrderCaptureResult.Failure -> ProviderSyncResult.Failure(outcome.message)
                is WebOrderCaptureResult.Success -> {
                    if (outcome.refreshedDomainCookies.isNotEmpty()) {
                        runCatching {
                            vault.syncPlatformCookiesSilently(
                                EcommerceSessionPlatform.PDD,
                                outcome.refreshedDomainCookies,
                            )
                        }
                    }
                    store.markAccountSynced(EcommerceSessionPlatform.PDD.accountId, now)
                    // 仅放行「运输中 / 派件中 / 待取件」活跃包裹，以及本地原本在追踪中、最新刚签收的流转包裹；
                    // 严禁将历史已签收或待发货订单灌入列表
                    val parcels = outcome.parcels.filter { rec ->
                        if (rec.deliveryStage == DeliveryStage.UNSHIPPED) return@filter false
                        val recOrderId = rec.platformOrderId ?: rec.id
                        rec.status != ParcelStatus.PICKED_UP ||
                            (ParcelNormalizer.normalizeTrackingNo(rec.trackingNo)?.let { it in activeTrackings } == true) ||
                            rec.id in activeOrderIds ||
                            recOrderId in activeOrderIds
                    }
                    val activeCount = parcels.count { it.status != ParcelStatus.PICKED_UP }
                    val transitionedCount = parcels.size - activeCount
                    val resolvedTrackCount = parcels.count { !it.trackingNo.isNullOrBlank() }
                    val baseSummary = when {
                        parcels.isEmpty() ->
                            "拼多多同步完成（当前无运输中或待取包裹）"
                        transitionedCount > 0 ->
                            "拼多多同步成功（在途/待取 $activeCount 笔，更新签收 $transitionedCount 笔，已解析单号 $resolvedTrackCount 笔）"
                        else ->
                            "拼多多同步成功（共 $activeCount 笔运输中/待取包裹，已解析单号 $resolvedTrackCount 笔）"
                    }
                    if (outcome.partialSkippedCount > 0 && parcels.isNotEmpty()) {
                        ProviderSyncResult.PartialSuccess(
                            parcels = parcels,
                            summary = "$baseSummary；${outcome.partialSkippedCount} 笔物流页超时已保留订单概要",
                        )
                    } else {
                        ProviderSyncResult.Success(
                            parcels = parcels,
                            summary = baseSummary,
                            listTruncated = outcome.listTruncated,
                        )
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            ProviderSyncResult.Failure("拼多多同步失败：${e.message ?: "页面捕获异常"}")
        }
    }

    companion object {
        const val PDD_PHONE_BIND_WEB_URL = "https://mobile.yangkeduo.com/personal.html"

        val SUB_ACCOUNT_GUIDE_STEPS: List<PddAntiKickGuideStep> = listOf(
            PddAntiKickGuideStep(
                stepNumber = 1,
                title = "准备拼多多副号（防顶掉主力 App）",
                description = "拼多多网页端登录与手机客户端存在互踢限制。建议使用备用手机号或副微信号注册一个拼多多小号，专门用于本应用内登录。",
            ),
            PddAntiKickGuideStep(
                stepNumber = 2,
                title = "在官方号码管理页关联主力收件手机号",
                description = "用小号打开拼多多「个人中心 → 多多买菜/快递代收点 → 收件手机号管理」，输入您日常网购使用的「大号收件手机号」并完成一次短信验证。",
            ),
            PddAntiKickGuideStep(
                stepNumber = 3,
                title = "无感同步商品名与取件码",
                description = "关联完成后，小号即可同步该收件手机号下的驿站包裹信息，同时您的主力拼多多客户端保持在线、互不干扰。",
            ),
        )
    }
}

class EcommerceSessionExpiredException(message: String) : IOException(message)

private fun defaultEcommerceClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(12, TimeUnit.SECONDS)
    .writeTimeout(10, TimeUnit.SECONDS)
    .build()

internal fun buildCookieHeader(cookies: Map<String, String>): String =
    cookies.entries
        .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
        .joinToString("; ") { (k, v) -> "$k=$v" }

private val GENERIC_PICKUP_CODE_REGEX = Regex(
    "(?:取件码|取货码|提货码|自提码|驿站码|取件验证码|开箱码)[：:\\s【\\[「（(]*([A-Za-z0-9][A-Za-z0-9-]{1,12})"
)

internal fun extractPickupInfoFromTrace(trace: String?): Pair<String?, String?> {
    if (trace.isNullOrBlank()) return null to null
    val parsed = NotificationParser.parseNotification(trace)
    val fallbackCode = if (parsed?.pickupCode == null) {
        GENERIC_PICKUP_CODE_REGEX.find(trace)?.groupValues?.getOrNull(1)
            ?.let(ParcelNormalizer::normalizePickupCode)
    } else null
    return (parsed?.pickupCode ?: fallbackCode) to parsed?.station
}

internal fun parseFlexibleTimestamp(raw: String?, nowMillis: Long = System.currentTimeMillis()): Long? {
    val clean = raw?.trim().orEmpty()
    if (clean.isEmpty()) return null
    if (clean.matches(Regex("^\\d{10,13}$"))) {
        val v = clean.toLongOrNull() ?: return null
        return if (v > 1_000_000_000_000L) v else v * 1_000L
    }
    val patterns = listOf(
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy/MM/dd HH:mm:ss",
        "yyyy/MM/dd HH:mm",
    )
    for (p in patterns) {
        val parsed = runCatching {
            SimpleDateFormat(p, Locale.CHINA).apply { isLenient = false }.parse(clean)?.time
        }.getOrNull()
        if (parsed != null) return parsed
    }
    // 支持 "MM-dd HH:mm" / "MM-dd HH:mm:ss"
    val mdMatch = Regex("^(\\d{1,2})-(\\d{1,2})\\s+(\\d{1,2}:\\d{2}(?::\\d{2})?)$").find(clean)
    if (mdMatch != null) {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
        val year = cal.get(java.util.Calendar.YEAR)
        val month = mdMatch.groupValues[1].padStart(2, '0')
        val day = mdMatch.groupValues[2].padStart(2, '0')
        val timePart = mdMatch.groupValues[3]
        val fullPattern = if (timePart.length == 5) "yyyy-MM-dd HH:mm" else "yyyy-MM-dd HH:mm:ss"
        val candidate = runCatching {
            SimpleDateFormat(fullPattern, Locale.CHINA).apply { isLenient = false }
                .parse("$year-$month-$day $timePart")?.time
        }.getOrNull()
        if (candidate != null) {
            return if (candidate > nowMillis + 2L * 24L * 3600L * 1000L) {
                runCatching {
                    SimpleDateFormat(fullPattern, Locale.CHINA).apply { isLenient = false }
                        .parse("${year - 1}-$month-$day $timePart")?.time
                }.getOrDefault(candidate)
            } else {
                candidate
            }
        }
    }
    return null
}

internal fun computeMd5Hex(input: String): String {
    val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

internal fun unwrapJsonpIfNeeded(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) return trimmed
    val start = trimmed.indexOf('(')
    val end = trimmed.lastIndexOf(')')
    return if (start in 1 until end) {
        trimmed.substring(start + 1, end).trim()
    } else {
        trimmed
    }
}

internal fun JSONObject.optFirstString(vararg keys: String): String? {
    for (k in keys) {
        if (!has(k) || isNull(k)) continue
        val v = optString(k).trim()
        if (v.isNotEmpty() && !v.equals("null", ignoreCase = true)) return v
    }
    return null
}
