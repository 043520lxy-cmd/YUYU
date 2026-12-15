package com.fengkao.timetable.data.parcel

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * 隐藏 WebView 抓取统一结果：用于将浏览器捕获层与 Provider 业务逻辑及单元测试彻底解耦。
 */
sealed class WebOrderCaptureResult {
    data class Success(
        val parcels: List<ParcelRecord>,
        val refreshedDomainCookies: Map<String, String> = emptyMap(),
        val partialSkippedCount: Int = 0,
        val listTruncated: Boolean = false,
    ) : WebOrderCaptureResult()

    data class NeedLogin(
        val message: String,
    ) : WebOrderCaptureResult()

    data class Failure(val message: String) : WebOrderCaptureResult()
}

interface JdWebOrderFetcher {
    suspend fun fetchOrders(
        storedCookieMap: Map<String, String>,
        nowMillis: Long,
        activeLocalTrackings: Set<String> = emptySet(),
        activeLocalOrderIds: Set<String> = emptySet(),
    ): WebOrderCaptureResult
}

interface PddWebOrderFetcher {
    suspend fun fetchOrders(
        storedCookieMap: Map<String, String>,
        nowMillis: Long,
        activeLocalTrackings: Set<String> = emptySet(),
        activeLocalOrderIds: Set<String> = emptySet(),
    ): WebOrderCaptureResult
}

/**
 * 隐藏 WebView 冷启动预热：进入校园快递页后在后台线程预加载 Chromium WebView Provider 与 CookieManager，
 * 避免首次下拉刷新时在主线程同步加载 WebView APK / 原生库造成 150–400ms 卡顿。
 */
object HiddenWebViewWarmup {
    @Volatile
    private var warmedUp = false

    suspend fun warmUpIfNeeded(context: Context) {
        if (warmedUp) return
        warmedUp = true
        withContext(Dispatchers.IO) {
            runCatching { WebSettings.getDefaultUserAgent(context.applicationContext) }
            runCatching { CookieManager.getInstance() }
        }
    }
}

/**
 * 全局串行锁：避免京东与拼多多同时挂载隐藏 WebView 争抢主线程与渲染内存，
 * 同时小米和淘宝（纯 OkHttp）继续在 IO 线程并行执行，互不阻塞。
 *
 * 前台触发下拉刷新时，将首个隐藏 WebView 创建/挂载稍延后约 280ms，
 * 让松手回弹弹簧动画在主线程满帧播完，避免 WebView() 构造与 DecorView 挂载抢占首帧导致松手卡顿。
 */
private object HiddenWebViewSyncCoordinator {
    val mutex = Mutex()
    private var lastSessionEndedAtMs: Long = 0L

    suspend fun <T> withForegroundYield(
        hasForegroundActivity: Boolean,
        block: suspend () -> T,
    ): T = mutex.withLock {
        if (hasForegroundActivity) {
            val nowMs = System.nanoTime() / 1_000_000L
            if (nowMs - lastSessionEndedAtMs > 1_000L) {
                delay(280L)
            }
        }
        try {
            block()
        } finally {
            lastSessionEndedAtMs = System.nanoTime() / 1_000_000L
        }
    }
}

// ============================================================================
// 一、纯 Kotlin 捕获与 DOM 解析层（与 Android WebView 零耦合，100% 可做 JVM 单元测试）
// ============================================================================

internal data class JdCapturedOrder(
    val orderId: String,
    val record: ParcelRecord,
    val trackLink: String?,
    val needsTrackEnrichment: Boolean,
)

internal data class JdTrackEnrichment(
    val waybillNo: String?,
    val carrier: String?,
    val latestTrace: String?,
    val latestTimeText: String?,
    val pickupCode: String?,
    val station: String?,
)

internal object JdWebCaptureParser {

    internal const val WINDOW_ORDER_LIST_DATA_SOURCE = "window://orderListData"

    private val SKIPPED_STATUS_KEYWORDS = listOf(
        "取消", "关闭", "退款", "售后", "待付款", "未支付", "已核销", "已使用", "充值成功", "已过期",
        "cancel", "closed", "refund", "waitpay", "unpaid",
    )

    private val ORDER_COMPLETED_STATUS_KEYWORDS = listOf(
        "已完成", "订单完成", "交易完成", "交易成功", "已完结", "已签收", "已自提", "已取件",
        "已收货", "确认收货", "待评价", "已评价", "去评价", "已送达",
        "accomplish", "completed", "finished", "signed", "delivered", "received",
    )

    // 轨迹文本严禁匹配「已完成出库 / 已完成支付 / 打包完成 / 分拣完成」等中间履约节点，
    // 「订单已完成」仅在后无汉字续词（如「您的订单已完成，感谢您在京东购物」）时才判为完结
    private val TRACE_SIGNED_REGEX = Regex(
        "已签收|本人签收|签收人|代签收|已取件|已取出|已自提|已妥投|感谢您在京东购物|(?:订单|交易)已完成(?![\\u4e00-\\u9fa5])|配送完成(?![\\u4e00-\\u9fa5])"
    )

    private val EXPLICIT_ACTIVE_STATUS_KEYWORDS = listOf(
        "待收货", "等待收货", "待发货", "等待发货", "待出库", "等待出库", "正在出库", "商品出库",
        "已出库", "已发货", "发货中", "配货中", "拣货中", "打包中", "已付款", "等待审核", "等待确认",
        "派送中", "正在派送", "配送中", "正在配送", "运输中", "运送中", "待自提", "等待自提",
        "waitreceipt", "waitreceive", "waitdelivery", "waitsend",
    )

    private val COMPLETED_ORIGIN_STATUS_CODES = setOf("1024", "4096", "107", "ACCOMPLISH", "COMPLETED", "FINISHED")

    private val NON_ORDER_LIST_URL_SEGMENTS = listOf(
        "recommend", "data_report", "site_count", "order_remind", "can_reminder",
        "verify_card", "order_recycle", "logistics_list", "get_map_track", "pay_info",
        "obtain_reward", "balance_", "loc_shop", "loc_consum", "reminder_detail",
        "sdk_version", "monitor", "beacon", "uranus", "userresearch",
    )

    private const val MAX_ACTIVE_ORDER_AGE_MS = PARCEL_ACTIVE_WINDOW_MS

    private val WAYBILL_IN_DOM_REGEX = Regex(
        "(?:运单号|运单编号|快递单号|物流单号|包裹单号)[：:\\s]*([A-Za-z]{0,5}\\d{8,18})"
    )

    private val STANDALONE_JD_WAYBILL_REGEX = Regex(
        "\\b(JD[A-Za-z0-9]{10,18})\\b",
        RegexOption.IGNORE_CASE,
    )

    private val CARRIER_IN_DOM_REGEX = Regex(
        "(?:国内承运人|承运商|快递公司)[：:\\s]*([^\\n\\r]{2,16})"
    )

    private val TRACE_TIME_LINE_REGEX = Regex(
        """^(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}(?::\d{2})?)"""
    )

    private val DOM_NOISE_LINES = setOf(
        "订单跟踪", "联系客服", "复制", "展开详细信息", "仓库", "签", "派", "等待收货", "已发货",
    )

    private val DOM_SKIP_REGEX = Regex("""(订单编号|运单号|国内承运人|联系电话|收货地址|送货地址|配送地址|^\d+件$|¥|评论|已售)""")

    private val DOM_DESC_KEYWORDS = listOf(
        "快件", "包裹", "派件", "揽收", "签收", "发往", "到达", "转运", "投递",
        "取件", "出库", "配送", "妥投", "物流", "运输", "营业部", "驿站", "自提",
    )

    internal data class JdPollSnapshot(
        val captures: List<Pair<String, String>>,
        val orderListData: String,
        val href: String,
        val activeTabText: String,
        val emptyDomConfirmed: Boolean = false,
        val domOrderCount: Int = 0,
        val pageHint: String = "",
    )

    fun decodePollSnapshot(rawEvalValue: String?): JdPollSnapshot {
        val text = decodeJsStringValue(rawEvalValue)
        if (text.isBlank()) return JdPollSnapshot(emptyList(), "", "", "")
        return runCatching {
            val root = JSONObject(text)
            val capsArr = root.optJSONArray("caps")
            val caps = ArrayList<Pair<String, String>>()
            if (capsArr != null) {
                for (i in 0 until capsArr.length()) {
                    when (val item = capsArr.opt(i)) {
                        is JSONObject -> {
                            val b = item.optString("b")
                            if (b.isNotBlank()) caps += item.optString("u") to b
                        }
                        is String -> if (item.isNotBlank()) caps += "" to item
                    }
                }
            }
            JdPollSnapshot(
                captures = caps,
                orderListData = root.optString("orderListData"),
                href = root.optString("href"),
                activeTabText = root.optString("activeTab"),
                emptyDomConfirmed = root.optBoolean("emptyDom", false),
                domOrderCount = root.optInt("domOrderCount", 0),
                pageHint = root.optString("pageHint"),
            )
        }.getOrElse {
            JdPollSnapshot(
                captures = decodeJsStringArray(rawEvalValue).map { "" to it },
                orderListData = "",
                href = "",
                activeTabText = "",
            )
        }
    }

    fun decodeJsStringArray(rawEvalValue: String?): List<String> {
        if (rawEvalValue.isNullOrBlank() || rawEvalValue == "null") return emptyList()
        return runCatching {
            val unwrapped = when (val first = JSONTokener(rawEvalValue).nextValue()) {
                is String -> first
                is JSONArray -> return (0 until first.length()).mapNotNull { first.optString(it).takeIf(String::isNotBlank) }
                else -> return emptyList()
            }
            val arr = JSONArray(unwrapped)
            (0 until arr.length()).mapNotNull { i ->
                arr.optString(i).takeIf(String::isNotBlank)
            }
        }.getOrDefault(emptyList())
    }

    fun isOrderListCapture(url: String, body: String): Boolean {
        if (body.isBlank()) return false
        val u = url.trim().lowercase()
        if (u.startsWith(WINDOW_ORDER_LIST_DATA_SOURCE.lowercase())) {
            val trimmed = body.trimStart()
            return trimmed.startsWith("[") || (trimmed.startsWith("{") && body.contains("orderId"))
        }
        if (u.isNotEmpty()) {
            if (NON_ORDER_LIST_URL_SEGMENTS.any { u.contains(it) }) return false
            val matchesListApi = u.contains("order_list_m") ||
                u.contains("common_order_list") ||
                u.contains("newuserallorderlist") ||
                u.contains("wait4delivery") ||
                u.contains("orderlist")
            val matchesJdClientPost = u.contains("api.m.jd.com") &&
                body.contains("orderList") &&
                (body.contains("wareInfoList") || body.contains("orderStatusInfo") || body.contains("orderStatusShow") || body.contains("orderMsg") || body.contains("orderId") || body.contains("totalNum") || body.contains("orderTabs"))
            if (!matchesListApi && !matchesJdClientPost) return false
        }
        return body.contains("orderList") || (u.contains("wait4delivery") && body.contains("orderTabs"))
    }

    fun isWaitReceiptCapture(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("wait4delivery") ||
            u.contains("waitreceipt") ||
            u.contains("orderlisttag%22%3a128") ||
            u.contains("\"orderlisttag\":128") ||
            u.contains("orderlisttag=128") ||
            u.contains("tab=waitreceipt")
    }

    fun isAllTabCapture(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("newuserallorderlist") ||
            u.contains("orderlisttag%22%3a4096") ||
            u.contains("\"orderlisttag\":4096") ||
            u.contains("orderlisttag=4096") ||
            u.contains("ordertype=all")
    }

    fun extractTotalNumEntries(captures: List<Pair<String, String>>): Int {
        for ((url, raw) in captures) {
            if (!isOrderListCapture(url, raw)) continue
            val total = runCatching {
                val cleaned = unwrapJsonpIfNeeded(raw)
                if (!cleaned.startsWith("{")) return@runCatching 0
                val root = JSONObject(cleaned)
                val body = root.optJSONObject("body") ?: root
                body.optInt("totalNum", 0)
                    .takeIf { it > 0 }
                    ?: body.optInt("orderListCount", 0).takeIf { it > 0 }
                    ?: body.optInt("totalItem", 0)
            }.getOrDefault(0)
            if (total > 0) return total
        }
        return 0
    }

    fun hasConfirmedEmptyOrderListEntries(captures: List<Pair<String, String>>): Boolean {
        if (hasLoginExpiredErrorEntries(captures)) return false
        return captures.any { (url, raw) ->
            if (!isOrderListCapture(url, raw)) return@any false
            runCatching {
                val cleaned = unwrapJsonpIfNeeded(raw)
                if (!cleaned.startsWith("{")) return@runCatching false
                val root = JSONObject(cleaned)
                val rootCode = root.optString("code").trim()
                if (rootCode.isNotEmpty() && rootCode != "0") return@runCatching false
                val body = root.optJSONObject("body") ?: root.optJSONObject("data") ?: root
                val nestedErr = body.optString("errorCode").takeIf { it.isNotBlank() && it != "null" && it != "0" }
                    ?: body.optString("errCode").takeIf { it.isNotBlank() && it != "null" && it != "0" }
                    ?: root.optString("errorType").takeIf { it.isNotBlank() && it != "null" && it != "0" }
                if (nestedErr != null) {
                    return@runCatching false
                }
                val arr = body.optJSONArray("orderList")
                if (arr != null) {
                    return@runCatching arr.length() == 0
                }
                // 新版 o.m.jd.com wait4Delivery / newUserAllOrderList 在无订单时可能省略 orderList 字段，仅返回 code="0" + orderTabs + pass
                val u = url.lowercase()
                val isNewOrderApi = u.contains("wait4delivery") || u.contains("newuserallorderlist")
                isNewOrderApi && rootCode == "0" && root.has("orderTabs") && root.optInt("orderListCount", 0) == 0
            }.getOrDefault(false)
        }
    }

    fun hasLoginExpiredErrorEntries(captures: List<Pair<String, String>>): Boolean =
        captures.any { (_, raw) ->
            runCatching {
                val cleaned = unwrapJsonpIfNeeded(raw)
                if (!cleaned.startsWith("{")) return@runCatching false
                val root = JSONObject(cleaned)
                val body = root.optJSONObject("body") ?: root.optJSONObject("data")
                val errCandidates = listOf(
                    root.optString("errorCode"),
                    root.optString("errCode"),
                    root.optString("errId"),
                    root.optString("code"),
                    body?.optString("errorCode").orEmpty(),
                    body?.optString("errCode").orEmpty(),
                    body?.optString("errId").orEmpty(),
                ).map { it.trim().lowercase() }.filter { it.isNotEmpty() && it != "null" }
                val msgCandidates = listOf(
                    root.optString("errorMessage"),
                    root.optString("errorReason"),
                    root.optString("errMsg"),
                    root.optString("msg"),
                    root.optString("message"),
                    body?.optString("errorReason").orEmpty(),
                    body?.optString("errReason").orEmpty(),
                    body?.optString("errorMessage").orEmpty(),
                    body?.optString("errMsg").orEmpty(),
                    body?.optString("msg").orEmpty(),
                ).filter { it.isNotBlank() && it != "null" }
                val hasLoginUrl = !body?.optString("loginUrl").isNullOrBlank() ||
                    !body?.optJSONObject("data")?.optString("loginUrl").isNullOrBlank()
                errCandidates.any { it in setOf("302", "3", "401", "13", "notlogin", "echo_not_login") } ||
                    root.optBoolean("notLogin", false) ||
                    (body?.optBoolean("notLogin", false) == true) ||
                    hasLoginUrl ||
                    msgCandidates.any { it.contains("未登录") || it.contains("登录失效") || it.contains("请登录") }
            }.getOrDefault(false)
        }

    fun extractBusinessErrorSummary(captures: List<Pair<String, String>>): String? {
        for ((_, raw) in captures) {
            val cleaned = unwrapJsonpIfNeeded(raw)
            if (!cleaned.startsWith("{")) continue
            val hit = runCatching {
                val root = JSONObject(cleaned)
                val body = root.optJSONObject("body") ?: root.optJSONObject("data")
                val errCode = body?.optString("errorCode")?.takeIf { it.isNotBlank() && it != "null" && it != "0" }
                    ?: body?.optString("errCode")?.takeIf { it.isNotBlank() && it != "null" && it != "0" }
                    ?: body?.optString("errId")?.takeIf { it.isNotBlank() && it != "null" && it != "0" }
                    ?: root.optString("errorCode").takeIf { it.isNotBlank() && it != "null" && it != "0" }
                    ?: root.optString("errId").takeIf { it.isNotBlank() && it != "null" && it != "0" }
                    ?: root.optString("subCode").takeIf { it.isNotBlank() && it != "null" && it != "0" }
                    ?: root.optString("code").takeIf { it.isNotBlank() && it != "null" && it != "0" }
                val reason = body?.optString("errorReason")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: body?.optString("errReason")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: body?.optString("errMsg")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: root.optString("errorMessage").takeIf { it.isNotBlank() && it != "null" }
                    ?: root.optString("errMsg").takeIf { it.isNotBlank() && it != "null" }
                    ?: root.optString("message").takeIf { it.isNotBlank() && it != "null" }
                    ?: root.optString("msg").takeIf { it.isNotBlank() && it != "null" }
                    ?: root.optString("echo").takeIf { it.isNotBlank() && it != "null" }
                if (errCode != null) {
                    if (reason != null) "$errCode: ${reason.take(40)}" else errCode
                } else null
            }.getOrNull()
            if (hit != null) return hit
        }
        return null
    }

    /**
     * 汇总未捕获到有效订单时的无隐私结构诊断摘要（仅记录接口名、状态码、顶层字段名与页面提示文案，不含 Cookie/订单隐私）。
     */
    fun buildCaptureDiagnostic(
        captures: List<Pair<String, String>>,
        orderListDataLen: Int,
        domCards: Int,
        activeTab: String,
        pageHint: String,
    ): String {
        val capTags = captures.take(3).map { (u, b) ->
            val baseUrl = u.substringBefore('#')
            val fn = Regex("functionId=([A-Za-z0-9_]+)").find(u)?.groupValues?.getOrNull(1)
                ?: baseUrl.substringBefore('?').substringAfterLast('/').take(24).ifBlank { "raw" }
            val cleaned = unwrapJsonpIfNeeded(b)
            val brief = if (cleaned.startsWith("{")) {
                runCatching {
                    val root = JSONObject(cleaned)
                    val code = root.optString("code").ifBlank { "-" }
                    val target = root.optJSONObject("body") ?: root
                    val bKeys = buildList {
                        val it = target.keys()
                        while (it.hasNext() && size < 6) add(it.next())
                    }.joinToString(",")
                    val listLen = target.optJSONArray("orderList")?.length() ?: -1
                    "c=$code,l=$listLen,k=[$bKeys]"
                }.getOrElse { "len=${b.length}" }
            } else {
                "len=${b.length}"
            }
            "$fn($brief)"
        }
        val parts = ArrayList<String>()
        parts += "caps=${captures.size}"
        if (capTags.isNotEmpty()) parts += capTags.joinToString(";")
        parts += "raw=$orderListDataLen"
        parts += "dom=$domCards"
        if (activeTab.isNotBlank()) parts += "tab=$activeTab"
        val hint = pageHint.replace(Regex("\\s+"), " ").trim().take(48)
        if (hint.isNotBlank()) parts += "tip=$hint"
        return parts.joinToString(", ")
    }

    /**
     * 校验京东真实快递运单号：严禁把京东 10–18 位纯数字订单号 (`orderId`) 冒充成快递单号。
     * 京东自营快递真实单号通常以 `JD` / `JDV` / `JDX` / `JDVA` 等字母开头，第三方商家快递单号也与 `orderId` 不同。
     */
    internal fun sanitizeJdWaybill(rawWaybill: String?, orderId: String?): String? {
        val norm = ParcelNormalizer.normalizeTrackingNo(rawWaybill) ?: return null
        val cleanOrderId = orderId?.filter(Char::isLetterOrDigit)?.uppercase().orEmpty()
        if (cleanOrderId.isNotEmpty() && norm == cleanOrderId && norm.all(Char::isDigit)) {
            return null
        }
        // 排除明显过短或纯数字短编码（如承运商 ID）
        if (norm.all(Char::isDigit) && norm.length < 10) return null
        return norm
    }

    fun parseCapturedEntries(
        captures: List<Pair<String, String>>,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<JdCapturedOrder> {
        // 仅当「待收货」页签已捕获到非空订单时才优先剔除「全部」历史页响应；
        // 若待收货页签为空（0 单）后主动兜底检查了「全部」第 1 页，则允许解析「全部」第 1 页（已完成单仍会被严格过滤）
        val hasNonEmptyWaitReceipt = captures.any { (u, b) ->
            isOrderListCapture(u, b) && isWaitReceiptCapture(u) &&
                extractOrderObjects(u, unwrapJsonpIfNeeded(b)).isNotEmpty()
        }
        val filteredCaptures = if (hasNonEmptyWaitReceipt) {
            captures.filter { (u, b) -> isOrderListCapture(u, b) && !isAllTabCapture(u) }
        } else {
            captures.filter { (u, b) -> isOrderListCapture(u, b) }
        }

        val byOrderId = LinkedHashMap<String, JdCapturedOrder>()
        for ((url, raw) in filteredCaptures) {
            val cleaned = unwrapJsonpIfNeeded(raw)
            if (cleaned.isBlank()) continue
            val orderObjects = extractOrderObjects(url, cleaned)
            for (o in orderObjects) {
                val parsed = parseSingleOrderObject(o, nowMillis) ?: continue
                val existing = byOrderId[parsed.orderId]
                byOrderId[parsed.orderId] = if (existing == null) {
                    parsed
                } else {
                    mergeCapturedOrder(existing, parsed)
                }
            }
        }
        return byOrderId.values.toList()
    }

    private fun extractOrderObjects(url: String, cleaned: String): List<JSONObject> {
        val result = ArrayList<JSONObject>()
        if (cleaned.startsWith("[")) {
            val arr = runCatching { JSONArray(cleaned) }.getOrNull() ?: return emptyList()
            for (i in 0 until arr.length()) {
                when (val elem = arr.opt(i)) {
                    is JSONObject -> result += elem
                    is JSONArray -> {
                        for (j in 0 until elem.length()) {
                            elem.optJSONObject(j)?.let { result += it }
                        }
                    }
                }
            }
            return result
        }

        val root = runCatching { JSONObject(cleaned) }.getOrNull() ?: return emptyList()
        val body = root.optJSONObject("body") ?: root.optJSONObject("data") ?: root
        val orderList = body.optJSONArray("orderList")
        if (orderList != null) {
            for (i in 0 until orderList.length()) {
                orderList.optJSONObject(i)?.let { result += it }
            }
            return result
        }
        if (url.startsWith(WINDOW_ORDER_LIST_DATA_SOURCE, ignoreCase = true)) {
            val iter = root.keys()
            while (iter.hasNext()) {
                val arr = root.optJSONArray(iter.next()) ?: continue
                for (i in 0 until arr.length()) {
                    when (val elem = arr.opt(i)) {
                        is JSONObject -> if (elem.has("orderId") || elem.has("id")) result += elem
                        is JSONArray -> {
                            for (j in 0 until elem.length()) {
                                elem.optJSONObject(j)?.takeIf { it.has("orderId") || it.has("id") }?.let { result += it }
                            }
                        }
                    }
                }
            }
        }
        return result
    }

    private fun parseSingleOrderObject(
        o: JSONObject,
        nowMillis: Long,
    ): JdCapturedOrder? {
        val orderId = o.optFirstString("orderId", "id") ?: return null
        val orderMsg = o.optJSONObject("orderMsg")
        val statusInfo = o.optJSONObject("orderStatusInfo")
        val prog = o.optJSONObject("progressInfo")
        val stepFloor = o.optJSONObject("stepFloor")
        val trackProgress = o.optJSONObject("trackProgress")
            ?: o.optJSONArray("trackProgressList")?.optJSONObject(0)
        val waybillFloor = o.optJSONObject("waybillFloor")
        val wares = orderMsg?.optJSONArray("wareInfoList")
            ?: o.optJSONArray("wareInfoList")
            ?: orderMsg?.optJSONArray("productList")
            ?: o.optJSONArray("productList")
            ?: o.optJSONArray("wareList")
            ?: o.optJSONArray("orderWareList")
            ?: o.optJSONArray("itemList")
            ?: o.optJSONArray("skuList")

        // 结构完整性校验：同时兼容新版 o.m.jd.com（orderMsg / orderStatusShow / stepFloor / trackProgress / waybillFloor）与旧版 trade.m.jd.com
        if (statusInfo == null &&
            wares == null &&
            prog == null &&
            orderMsg == null &&
            stepFloor == null &&
            trackProgress == null &&
            waybillFloor == null &&
            !o.has("orderStatusShow")
        ) {
            return null
        }

        val waybillFloorStatus = waybillFloor?.optFirstString("status")
        val isWaybillCard = o.optString("dataType") == "2"
        val statusName = (if (isWaybillCard) waybillFloorStatus else null)
            ?: o.optFirstString("orderStatusShow")
            ?: statusInfo?.optFirstString("orderStatusName", "statusName")
            ?: o.optFirstString("orderStatusName", "statusName", "orderStatus")
            ?: waybillFloorStatus
            ?: ""
        val stateTip = statusInfo?.optFirstString("stateTip") ?: o.optFirstString("stateTip").orEmpty()
        val stateCls = statusInfo?.optFirstString("stateCls").orEmpty()
        val originStatusCode = (statusInfo?.optFirstString("originOrderStatus", "dealState")
            ?: o.optFirstString("originOrderStatus", "dealState", "orderStatusId")).orEmpty().trim()

        val statusSignalLower = listOf(statusName, stateTip, stateCls, originStatusCode)
            .joinToString(" ")
            .lowercase()
        if (SKIPPED_STATUS_KEYWORDS.any { statusSignalLower.contains(it) }) return null

        fun formatFloorTrace(floor: JSONObject?): String? {
            if (floor == null) return null
            val head = floor.optFirstString("messageTitle", "title")
            val detail = floor.optFirstString("message", "subTitle", "content", "promiseText")
            return listOfNotNull(head, detail)
                .distinct()
                .joinToString(" · ")
                .takeIf { it.isNotBlank() }
        }

        val rawTrace = prog?.optFirstString("content", "msg")
            ?: formatFloorTrace(trackProgress)
            ?: formatFloorTrace(stepFloor)
            ?: waybillFloor?.optFirstString("desc", "content", "status")
            ?: stateTip.takeIf { it.isNotBlank() }
            ?: statusName.takeIf { it.isNotBlank() }
        val latestTimeText = prog?.optFirstString("tip", "time")
            ?: trackProgress?.optFirstString("messageTime", "time", "tip")
            ?: stepFloor?.optFirstString("messageTime", "time", "tip")

        val firstWare = wares?.optJSONObject(0)
        val goodsTitle = firstWare?.optFirstString(
            "wareName", "wname", "wName", "skuName", "productName", "goodsName", "title", "name",
        ) ?: orderMsg?.optFirstString("wareName", "wname", "title")
            ?: o.optFirstString("goodsTitle", "wareName", "wname", "title")
        val goodsImageUrl = ParcelNormalizer.normalizeImageUrl(
            firstWare?.optFirstString(
                "imageurl", "imageUrl", "wareImgUrl", "imgPath", "picUrl", "imagePath", "imgUrl", "pic", "skuImg",
            ) ?: orderMsg?.optFirstString("imageurl", "imageUrl", "imgPath", "picUrl")
                ?: o.optFirstString("imageurl", "imageUrl", "wareImgUrl", "imgPath", "picUrl")
        )

        val explicitWaybill = sanitizeJdWaybill(
            rawWaybill = waybillFloor?.optFirstString("waybillNo", "waybillCode", "carriageId")
                ?: o.optFirstString("waybillNo", "waybillCode", "carriageId", "waybill", "deliveryId", "mailNo", "trackingNo")
                ?: orderMsg?.optFirstString("waybillNo", "waybillCode", "carriageId", "waybill")
                ?: prog?.optFirstString("waybillCode", "carriageId", "waybill", "mailNo")
                ?: rawTrace?.let { extractJdWaybillFromText(it, orderId) },
            orderId = orderId,
        )

        val trackLink = listOfNotNull(
            prog?.optFirstString("progressLink"),
            trackProgress?.optFirstString("jumpUrl", "url"),
            stepFloor?.optFirstString("jumpUrl", "url"),
            extractLogisticsButtonUrl(o),
        ).firstNotNullOfOrNull(::normalizeHttpTrackLink)
            ?: buildFallbackTrackLink(o, orderId, firstWare, statusInfo)

        val submitTimeText = o.optFirstString("dateSubmit", "dataSubmit", "orderCreateTime", "createTime", "submitTime")
            ?: orderMsg?.optFirstString("dateSubmit", "dataSubmit")
        val parsedProgressTime = parseFlexibleTimestamp(latestTimeText, nowMillis)
        val parsedSubmitTime = parseFlexibleTimestamp(submitTimeText, nowMillis)
        val referenceTime = parsedProgressTime ?: parsedSubmitTime
        val isStaleOrder = referenceTime != null && (nowMillis - referenceTime) > MAX_ACTIVE_ORDER_AGE_MS

        val isExplicitActive = EXPLICIT_ACTIVE_STATUS_KEYWORDS.any { statusSignalLower.contains(it) }
        val showRemove = statusInfo?.optInt("showRemove", 0) == 1
        val finishedByButtons = hasFinishedOnlyButtons(o)
        val rawTraceLower = rawTrace.orEmpty().lowercase()
        val statusMarkedCompleted = ORDER_COMPLETED_STATUS_KEYWORDS.any { statusSignalLower.contains(it) }
        val traceMarkedSigned = TRACE_SIGNED_REGEX.containsMatchIn(rawTraceLower)
        val isSigned = traceMarkedSigned ||
            (!isExplicitActive && statusMarkedCompleted) ||
            (!isExplicitActive && originStatusCode.uppercase() in COMPLETED_ORIGIN_STATUS_CODES) ||
            (!isExplicitActive && showRemove) ||
            (!isExplicitActive && finishedByButtons) ||
            isStaleOrder

        // 无商品名、无真实运单号且无明确待收货/待发货状态的残缺幽灵对象直接跳过，绝不生成「仅数字订单号」垃圾卡片
        if (!isSigned && goodsTitle.isNullOrBlank() && explicitWaybill == null && !isExplicitActive) {
            return null
        }

        val latestTrace = when {
            rawTrace.isNullOrBlank() -> null
            rawTrace.trim().equals("accomplish", ignoreCase = true) -> "已完成"
            else -> rawTrace
        }

        val explicitCheckCode = (trackProgress?.optFirstString("checkCode")
            ?: stepFloor?.optFirstString("checkCode"))
            ?.let(ParcelNormalizer::normalizePickupCode)
        val (tracePickupCode, traceStation) = if (isSigned) {
            null to null
        } else {
            extractPickupInfoFromTrace(latestTrace)
        }
        val pickupCode = if (isSigned) null else (explicitCheckCode ?: tracePickupCode)
        val station = if (isSigned) null else traceStation

        val (status, stage) = when {
            isSigned -> ParcelStatus.PICKED_UP to DeliveryStage.SIGNED
            pickupCode != null -> ParcelStatus.PENDING_PICKUP to DeliveryStage.ARRIVED_STATION
            statusName.contains("待发货") || statusName.contains("等待出库") ->
                ParcelStatus.IN_TRANSIT to DeliveryStage.UNSHIPPED
            statusName.contains("出库") ->
                ParcelStatus.IN_TRANSIT to DeliveryStage.SHIPPED
            statusName.contains("派送") || statusName.contains("配送") ->
                ParcelStatus.IN_TRANSIT to DeliveryStage.DELIVERING
            else -> XiaomiExpressProvider.mapXiaomiStatusAndStage(
                rawStateCode = originStatusCode,
                rawStateDesc = statusName,
                latestTrace = latestTrace,
                hasPickupCode = false,
            )
        }

        val rawCarrier = o.optFirstString("carrierName", "expressCompany")
            ?: waybillFloor?.optFirstString("carrierName", "expressCompany", "carrier")
        val carrier = ParcelNormalizer.normalizeCarrier(rawCarrier)
            ?: if (explicitWaybill?.startsWith("JD", ignoreCase = true) == true) "京东快递" else null
        val updatedAt = referenceTime ?: nowMillis

        val record = ParcelRecord(
            id = "jd_order_$orderId",
            trackingNo = explicitWaybill,
            trackingTail = ParcelNormalizer.extractTrackingTail(explicitWaybill),
            pickupCode = pickupCode,
            station = station,
            title = goodsTitle,
            carrier = carrier,
            status = status,
            sources = setOf(ParcelSource.JD),
            latestTrace = latestTrace,
            updatedAt = updatedAt,
            titleSource = if (goodsTitle != null) ParcelSource.JD else null,
            pickupSource = if (pickupCode != null || station != null) ParcelSource.JD else null,
            deliveryStage = stage,
            imageUrl = goodsImageUrl,
            platformOrderId = "jd_order_$orderId",
        )

        val needsEnrich = !isSigned &&
            (explicitWaybill == null || latestTrace.isNullOrBlank() || latestTrace == statusName)
        return JdCapturedOrder(
            orderId = orderId,
            record = record,
            trackLink = trackLink,
            needsTrackEnrichment = needsEnrich,
        )
    }

    private fun normalizeHttpTrackLink(raw: String): String? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        return when {
            clean.startsWith("https://", ignoreCase = true) || clean.startsWith("http://", ignoreCase = true) -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> "https://o.m.jd.com$clean"
            else -> null
        }
    }

    private fun extractLogisticsButtonUrl(o: JSONObject): String? {
        val btns = o.optJSONArray("buttons") ?: o.optJSONArray("buttonList") ?: return null
        for (i in 0 until btns.length()) {
            val b = btns.optJSONObject(i) ?: continue
            val label = b.optFirstString("showLabel", "name", "title").orEmpty()
            if (label.contains("物流") || label.contains("跟踪") || label.contains("配送")) {
                val url = b.optFirstString("url", "jumpUrl", "link")
                if (!url.isNullOrBlank()) return url
            }
        }
        return null
    }

    private fun mergeCapturedOrder(
        existing: JdCapturedOrder,
        incoming: JdCapturedOrder,
    ): JdCapturedOrder {
        val left = existing.record
        val right = incoming.record
        val mergedStatus = if (right.status.stage >= left.status.stage) right.status else left.status
        val mergedStage = when {
            mergedStatus == ParcelStatus.PICKED_UP -> DeliveryStage.SIGNED
            left.deliveryStage == null -> right.deliveryStage
            right.deliveryStage == null -> left.deliveryStage
            right.deliveryStage.rank >= left.deliveryStage.rank -> right.deliveryStage
            else -> left.deliveryStage
        }
        val mergedTracking = right.trackingNo ?: left.trackingNo
        val mergedTitle = left.title ?: right.title
        val mergedImage = left.imageUrl ?: right.imageUrl
        val mergedRecord = left.copy(
            trackingNo = mergedTracking,
            trackingTail = ParcelNormalizer.extractTrackingTail(mergedTracking, right.trackingTail ?: left.trackingTail),
            pickupCode = if (mergedStatus == ParcelStatus.PICKED_UP) null else (right.pickupCode ?: left.pickupCode),
            station = right.station ?: left.station,
            title = mergedTitle,
            titleSource = if (mergedTitle != null) ParcelSource.JD else null,
            carrier = right.carrier ?: left.carrier,
            status = mergedStatus,
            deliveryStage = mergedStage,
            latestTrace = if (!right.latestTrace.isNullOrBlank() && right.latestTrace != "已完成") {
                right.latestTrace
            } else {
                left.latestTrace ?: right.latestTrace
            },
            updatedAt = maxOf(left.updatedAt, right.updatedAt),
            imageUrl = mergedImage,
        )
        return existing.copy(
            record = mergedRecord,
            trackLink = existing.trackLink ?: incoming.trackLink,
            needsTrackEnrichment = mergedStatus != ParcelStatus.PICKED_UP &&
                (mergedRecord.trackingNo == null || mergedRecord.latestTrace.isNullOrBlank()),
        )
    }

    private fun hasFinishedOnlyButtons(o: JSONObject): Boolean {
        val btns = o.optJSONArray("buttonList") ?: o.optJSONArray("buttons") ?: return false
        if (btns.length() == 0) return false
        var hasFinishedCue = false
        var hasActiveCue = false
        for (i in 0 until btns.length()) {
            val b = btns.optJSONObject(i) ?: continue
            val id = b.optFirstString("id", "showLabelId").orEmpty().lowercase()
            val name = b.optFirstString("name", "showLabel", "title").orEmpty().lowercase()
            if (id in setOf("confirmreceipt", "confirm_receipt", "remind", "viewlogistics", "track", "cancel", "modify") ||
                name.contains("确认收货") ||
                name.contains("催发货") ||
                name.contains("查看物流") ||
                name.contains("物流跟踪") ||
                name.contains("追踪物流") ||
                name.contains("取消订单") ||
                name.contains("修改地址")
            ) {
                hasActiveCue = true
            }
            // 注意：京东新下单未发货也会带「再次购买」，绝不能凭「再次购买」误判已完成；仅凭评价/晒单类按钮判定
            if (id in setOf("comment", "evaluate", "review") ||
                name.contains("评价") ||
                name.contains("晒单") ||
                name.contains("追评")
            ) {
                hasFinishedCue = true
            }
        }
        return hasFinishedCue && !hasActiveCue
    }

    private fun extractJdWaybillFromText(text: String, orderId: String?): String? {
        WAYBILL_IN_DOM_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { candidate ->
            sanitizeJdWaybill(candidate, orderId)?.let { return it }
        }
        STANDALONE_JD_WAYBILL_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { candidate ->
            sanitizeJdWaybill(candidate, orderId)?.let { return it }
        }
        return null
    }

    fun parseTrackPayloadsAndDom(
        jsonPayloads: List<String>,
        rawDomEvalValue: String?,
        orderId: String? = null,
    ): JdTrackEnrichment? {
        val fromJson = parseTrackJsonPayloads(jsonPayloads, orderId)
        val fromDom = parseTrackDom(rawDomEvalValue, orderId)
        if (fromJson == null) return fromDom
        if (fromDom == null) return fromJson
        return JdTrackEnrichment(
            waybillNo = fromJson.waybillNo ?: fromDom.waybillNo,
            carrier = fromJson.carrier ?: fromDom.carrier,
            latestTrace = fromJson.latestTrace ?: fromDom.latestTrace,
            latestTimeText = fromJson.latestTimeText ?: fromDom.latestTimeText,
            pickupCode = fromJson.pickupCode ?: fromDom.pickupCode,
            station = fromJson.station ?: fromDom.station,
        )
    }

    fun parseTrackJsonPayloads(
        jsonPayloads: List<String>,
        orderId: String? = null,
    ): JdTrackEnrichment? {
        var waybill: String? = null
        var carrier: String? = null
        var pickupCode: String? = null
        var latestTrace: String? = null
        var latestTime: String? = null

        for (raw in jsonPayloads) {
            val cleaned = unwrapJsonpIfNeeded(raw)
            if (!cleaned.startsWith("{")) continue
            val root = runCatching { JSONObject(cleaned) }.getOrNull() ?: continue
            val body = root.optJSONObject("body") ?: root.optJSONObject("data") ?: root

            if (waybill == null) {
                waybill = sanitizeJdWaybill(
                    findStringDeep(
                        body,
                        setOf("waybillNumber", "waybillNo", "carriageId", "waybill", "waybillCode", "expressNo", "mailNo", "deliveryId"),
                        7,
                    ),
                    orderId,
                )
            }
            if (carrier == null) {
                carrier = ParcelNormalizer.normalizeCarrier(
                    findStringDeep(body, setOf("carrierName", "carrier", "expressCompany", "carrierCompany", "shipperName"), 7)
                )
            }
            if (pickupCode == null) {
                pickupCode = ParcelNormalizer.normalizePickupCode(
                    findStringDeep(body, setOf("pickCode", "pickupCode", "selfPickCode", "checkCode"), 7)
                )
            }
            if (latestTrace == null) {
                val trackNodes = findArrayDeep(
                    body,
                    setOf("orderMessageList", "trackNodeVOList", "orderTrack", "traces", "traceList", "trackList"),
                    7,
                )
                if (trackNodes != null && trackNodes.length() > 0) {
                    // 过滤掉新版 o.m.jd.com/track 在 orderMessageList 顶部/底部插入的「收货地址：...」非物流节点
                    val validNodes = (0 until trackNodes.length()).mapNotNull { i ->
                        val node = trackNodes.optJSONObject(i) ?: return@mapNotNull null
                        val desc = node.optFirstString("content", "message", "opeRemark", "msg", "desc", "title")
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?: return@mapNotNull null
                        if (isAddressHintLine(desc)) {
                            return@mapNotNull null
                        }
                        val time = node.optFirstString("msgTime", "messageTime", "time", "opeTime", "createTime", "date").orEmpty()
                        desc to time
                    }
                    if (validNodes.isNotEmpty()) {
                        val first = validNodes.first()
                        val last = validNodes.last()
                        val chosen = pickNewerTraceEndpoint(first, first.second, last, last.second)
                        latestTrace = chosen.first
                        latestTime = chosen.second.takeIf { it.isNotBlank() }
                    }
                }
            }
        }

        val (tracePickup, traceStation) = extractPickupInfoFromTrace(latestTrace)
        val finalPickup = pickupCode ?: tracePickup
        val finalStation = traceStation
        if (waybill == null && carrier == null && latestTrace == null && finalPickup == null) return null
        return JdTrackEnrichment(
            waybillNo = waybill,
            carrier = carrier ?: if (waybill?.startsWith("JD", ignoreCase = true) == true) "京东快递" else null,
            latestTrace = latestTrace,
            latestTimeText = latestTime,
            pickupCode = finalPickup,
            station = finalStation,
        )
    }

    private fun findStringDeep(obj: JSONObject, keys: Set<String>, depth: Int): String? {
        if (depth <= 0) return null
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val v = obj.opt(k)
            if (v is String) {
                val clean = v.trim()
                if (clean.isNotEmpty() && !clean.equals("null", ignoreCase = true)) return clean
            }
        }
        val iter = obj.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            when (val child = obj.opt(k)) {
                is JSONObject -> findStringDeep(child, keys, depth - 1)?.let { return it }
                is JSONArray -> {
                    for (i in 0 until minOf(child.length(), 24)) {
                        val elem = child.opt(i)
                        if (elem is JSONObject) findStringDeep(elem, keys, depth - 1)?.let { return it }
                    }
                }
            }
        }
        return null
    }

    private fun findArrayDeep(obj: JSONObject, keys: Set<String>, depth: Int): JSONArray? {
        if (depth <= 0) return null
        for (k in keys) {
            obj.optJSONArray(k)?.takeIf { it.length() > 0 }?.let { return it }
        }
        val iter = obj.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            when (val child = obj.opt(k)) {
                is JSONObject -> findArrayDeep(child, keys, depth - 1)?.let { return it }
                is JSONArray -> {
                    for (i in 0 until minOf(child.length(), 24)) {
                        val elem = child.opt(i)
                        if (elem is JSONObject) findArrayDeep(elem, keys, depth - 1)?.let { return it }
                    }
                }
            }
        }
        return null
    }

    fun parseTrackDom(rawEvalValue: String?, orderId: String? = null): JdTrackEnrichment? {
        val text = decodeJsStringValue(rawEvalValue)
        if (text.isBlank()) return null

        val waybill = extractJdWaybillFromText(text, orderId)
        val carrier = CARRIER_IN_DOM_REGEX.find(text)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let(ParcelNormalizer::normalizeCarrier)
            ?: if (waybill?.startsWith("JD", ignoreCase = true) == true) "京东快递" else null

        var pendingDesc: StringBuilder? = null
        var firstDesc: String? = null
        var firstTime: String? = null

        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val timeMatch = TRACE_TIME_LINE_REGEX.find(line)
            if (timeMatch != null && line.length <= 26) {
                val timeStr = timeMatch.groupValues[1]
                val desc = pendingDesc?.toString()?.trim().orEmpty()
                if (desc.length >= 4 && firstDesc == null) {
                    firstDesc = desc
                    firstTime = timeStr
                    break
                }
                pendingDesc = null
                continue
            }
            if (line in DOM_NOISE_LINES || DOM_SKIP_REGEX.containsMatchIn(line)) continue
            if (pendingDesc == null) {
                if (line.contains("【") || DOM_DESC_KEYWORDS.any { line.contains(it) }) {
                    pendingDesc = StringBuilder(line)
                }
            } else if (pendingDesc.length < 300) {
                pendingDesc.append(' ').append(line)
            }
        }

        val (pickupCode, station) = extractPickupInfoFromTrace(firstDesc)
        if (waybill == null && firstDesc == null && carrier == null) return null
        return JdTrackEnrichment(
            waybillNo = waybill,
            carrier = carrier,
            latestTrace = firstDesc,
            latestTimeText = firstTime,
            pickupCode = pickupCode,
            station = station,
        )
    }

    private fun buildFallbackTrackLink(
        orderObj: JSONObject,
        orderId: String,
        firstWare: JSONObject?,
        statusInfo: JSONObject?,
    ): String {
        // 新版 o.m.jd.com 订单直达新版物流页（orderTrackBusiness 接口直接下发 carrierInfos.waybillNumber）
        if (orderObj.has("orderStatusShow") || orderObj.has("orderMsg")) {
            return "https://o.m.jd.com/track?orderId=$orderId"
        }
        val skuId = firstWare?.optFirstString("skuId", "wareId").orEmpty()
        val shopId = orderObj.optJSONObject("shopInfo")?.optFirstString("shopId")
            ?: orderObj.optFirstString("shopId").orEmpty()
        val dealState = statusInfo?.optFirstString("originOrderStatus")
            ?: orderObj.optFirstString("orderStatusId", "originOrderStatus").orEmpty()
        val orderType = orderObj.optString("orderType")
        return "https://trade.m.jd.com/order/deal_wuliu_jdm.shtml?from=orderdetail" +
            "&dealState=$dealState&dealId=$orderId&orderType=$orderType" +
            "&skuid=$skuId&shopid=$shopId&source=m_inner_orderList.track_orderTrack"
    }
}

// ============================================================================
// 二、拼多多纯 Kotlin 捕获与 DOM 解析层
// ============================================================================

internal data class PddCapturedOrder(
    val orderSn: String,
    val orderLinkUrl: String,
    val record: ParcelRecord,
    val needsExpressLookup: Boolean,
    val explicitlySigned: Boolean = false,
    val fromWantedSubTab: Boolean = false,
)

internal data class PddExpressDetail(
    val trackingNo: String?,
    val carrier: String?,
    val latestTrace: String?,
    val latestTimeText: String?,
    val pickupCode: String?,
    val station: String?,
    val signedInDom: Boolean = false,
)

internal object PddWebCaptureParser {

    internal const val WINDOW_RAW_DATA_SOURCE = "window://pddRawData"

    private enum class UnreceivedSubTabHint {
        NONE,
        IN_TRANSIT,
        DELIVERING,
        WAIT_PICKUP,
        SIGNED,
    }

    private class SubTabTrackingState {
        val activeSubTabOrderSns = HashSet<String>()
        val signedSubTabOrderSns = HashSet<String>()
        var sawExplicitSubTab = false
        var hasIncompleteActiveSubTab = false
    }

    private val ORDER_KEYS = setOf(
        "order_sn", "orderSn", "order_id", "orderId", "mall_order_sn", "order_no",
    )
    private val TRACK_KEYS = setOf(
        "tracking_number", "trackingNumber", "tracking_num", "trackingNum", "tracking_no",
        "mailNo", "mail_no", "express_no", "logistics_no", "waybill_no", "waybillCode",
        "logistics_sn", "delivery_no",
    )
    private val COMPANY_KEYS = setOf(
        "logistics_company_short_name", "logisticsCompanyName", "logistics_company_name",
        "shipping_company", "shipping_name", "shippingName", "express_company_name",
        "expressCompanyName", "company_name", "companyName", "express_company",
    )
    private val STATUS_KEYS = setOf(
        "order_status_prompt", "orderStatusPrompt", "order_prompt", "orderPrompt",
        "status_prompt_text", "statusPromptText", "order_status_text", "orderStatusText",
        "combined_order_status_prompt", "combinedOrderStatusPrompt",
        "status_desc", "statusDesc", "order_status_desc", "status_text", "statusText",
    )
    private val TRACE_DESC_KEYS = setOf(
        "bottom_left_content", "bottomLeftContent", "logistics_desc", "logisticsDesc",
        "tracking_desc", "trackingDesc", "logistics_desc_text", "express_desc",
        "latest_status_text", "status_desc", "statusDesc", "order_status_prompt", "orderStatusPrompt",
    )
    private val TRACE_TIME_KEYS = setOf(
        "logistics_update_time", "logisticsUpdateTime", "latest_time", "latestTime",
        "tracking_time", "update_time", "updateTime", "status_change_time",
        "last_update_time", "order_time", "orderTime", "create_time", "createTime",
    )
    private val GOODS_NAME_KEYS = setOf(
        "goods_name", "goodsName", "goods_title", "goodsTitle", "goods_brief",
        "product_name", "productName", "item_name", "sku_name", "skuName",
    )
    private val GOODS_PIC_KEYS = setOf(
        "thumb_url", "thumbUrl", "hd_thumb_url", "hdThumbUrl", "goods_image_url", "goodsImageUrl",
        "image_url", "imageUrl", "thumbnail", "pic", "image", "goods_img", "goodsImg", "goods_thumb_url",
    )
    private val SKIPPED_ORDER_KEYWORDS = listOf(
        "取消", "关闭", "退款", "退货", "售后", "待付款", "未支付", "已取消", "交易关闭",
        "已核销", "已使用", "充值成功", "直充成功", "发放成功",
    )

    private val COMPLETED_ORDER_KEYWORDS = listOf(
        "签收", "已取件", "已收货", "确认收货", "收货成功", "已完成", "交易成功", "交易完成",
        "订单完成", "待评价", "已评价", "去评价", "追评", "评价晒单",
    )

    private val SIGNED_LOGISTICS_KEYWORDS = listOf(
        "已签收", "快件已签收", "签收成功", "本人签收", "签收人", "已取件", "已从驿站取出",
        "已出库签收", "已妥投", "已收货", "确认收货", "收货成功", "已完成", "交易成功",
        "交易完成", "订单完成", "待评价", "已评价", "去评价", "追评", "评价晒单",
    )

    private val SIGNAL_CONTAINER_KEYS = listOf(
        "express_hint", "expressHint", "shipping", "express_info", "expressInfo",
        "logistics_info", "logisticsInfo", "order_hint", "orderHint",
        "order_tags", "orderTags", "status_tags", "statusTags",
        "bottom_left_content", "bottomLeftContent",
    )

    private val PDD_ORDER_SN_DATE_REGEX = Regex("""^(\d{2})(\d{2})(\d{2})-""")
    private const val MAX_ACTIVE_ORDER_AGE_MS = PARCEL_ACTIVE_WINDOW_MS

    private val URL_TRACKING_PARAM_REGEX = Regex("[?&](?:tracking_number|tracking_no|mailNo)=([A-Za-z0-9]{6,24})")
    private val DOM_CARRIER_AND_TRACKING_REGEX = Regex(
        """([\u4e00-\u9fa5A-Za-z]{2,10}(?:快递|速运|速递|物流|邮政|EMS|快运))\s*[:：]\s*([A-Za-z]{0,4}\d{8,18})"""
    )
    private val DOM_DATE_REGEX = Regex("""((?:\d{4}-)?\d{2}-\d{2}\s+\d{2}:\d{2}(?::\d{2})?)""")
    private val DOM_NOISE_LINES = setOf(
        "复制", "展开", "物流服务", "在App打开", "顶部", "打赏快递员", "拨打电话", "货物跟踪", "包裹追踪",
    )
    private val DOM_REC_STOP_REGEX = Regex(
        """(即将恢复|本店已拼|全店总售|已抢|券后|立减|未发货秒退|24小时发货|限1件|退货包运费|¥\s*\d+|\d+\.\d{2}$)"""
    )
    private val DOM_SKIP_REGEX = Regex(
        """(订单编号|收货地址|网点电话|投诉电话|联系电话|微信公众号|^：$|^\d+$)"""
    )
    private val DOM_TRACE_KEYWORDS = listOf(
        "快件", "包裹", "派件", "揽收", "签收", "发往", "到达", "转运", "投递",
        "取件", "出库", "配送", "妥投", "物流", "运输", "发出", "已投", "送达",
        "快递", "签收人", "配送至", "快递员", "网点", "驿站", "代收", "自提",
    )
    private val DIRECT_PICKUP_CODE_REGEX = Regex("""^[A-Za-z0-9]{1,4}(?:-[A-Za-z0-9]{1,5}){1,3}$|^\d{4,10}$""")

    internal data class PddPollSnapshot(
        val captures: List<Pair<String, String>>,
        val rawDataJson: String,
        val href: String,
        val availableSubTabs: List<String> = emptyList(),
    )

    fun decodePollSnapshot(rawEvalValue: String?): PddPollSnapshot {
        val text = decodeJsStringValue(rawEvalValue)
        if (text.isBlank()) return PddPollSnapshot(emptyList(), "", "")
        return runCatching {
            val root = JSONObject(text)
            val capsArr = root.optJSONArray("caps")
            val caps = ArrayList<Pair<String, String>>()
            if (capsArr != null) {
                for (i in 0 until capsArr.length()) {
                    val obj = capsArr.optJSONObject(i) ?: continue
                    val body = obj.optString("b")
                    if (body.isNotBlank()) caps += obj.optString("u") to body
                }
            }
            val subTabsArr = root.optJSONArray("subTabs")
            val subTabs = ArrayList<String>()
            if (subTabsArr != null) {
                for (i in 0 until subTabsArr.length()) {
                    val label = subTabsArr.optString(i).trim()
                    if (label.isNotEmpty() && label !in subTabs) subTabs += label
                }
            }
            PddPollSnapshot(
                captures = caps,
                rawDataJson = root.optString("rawData"),
                href = root.optString("href"),
                availableSubTabs = subTabs,
            )
        }.getOrElse {
            PddPollSnapshot(
                captures = decodeCaptures(rawEvalValue),
                rawDataJson = "",
                href = "",
            )
        }
    }

    fun decodeCaptures(rawEvalValue: String?): List<Pair<String, String>> {
        val text = decodeJsStringValue(rawEvalValue)
        if (text.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val body = obj.optString("b")
                if (body.isBlank()) null else obj.optString("u") to body
            }
        }.getOrDefault(emptyList())
    }

    fun looksRelevant(url: String, body: String): Boolean {
        val u = url.lowercase()
        if (u.startsWith(WINDOW_RAW_DATA_SOURCE.lowercase())) {
            return body.isNotBlank() && (
                body.contains("order_sn") ||
                    body.contains("orderSn") ||
                    body.contains("tabList") ||
                    body.contains("tab_list") ||
                    body.contains("\"orders\"") ||
                    body.contains("\"initOrders\"") ||
                    body.contains("\"expressOrdersList\"")
                )
        }
        // 严格限定仅捕获拼多多真实买家订单列表与待收货子页签（运输中 / 派件中 / 待取件）接口，排除推荐流与杂项接口
        if (u.contains("track/status") ||
            u.contains("my_order_group") ||
            u.contains("order_detail_group") ||
            u.contains("remind_review") ||
            u.contains("caterham")
        ) {
            return false
        }
        val hasErrorField = body.contains("\"error_code\"") || body.contains("\"errorCode\"")
        val isUnreceivedTabsUrl = u.contains("query_unreceived_tabs_express_orders") ||
            (u.contains("aristotle/") && (u.contains("unreceived") || u.contains("express_order")))
        if (isUnreceivedTabsUrl) {
            return body.contains("tab_list") ||
                body.contains("tabList") ||
                body.contains("\"orders\"") ||
                hasErrorField
        }
        val isOrderListUrl = u.contains("aristotle/order_list") ||
            (u.contains("proxy/api") && u.contains("/order_list"))
        return isOrderListUrl && (
            body.contains("\"orders\"") ||
                body.contains("express_tab") ||
                body.contains("tab_list") ||
                body.contains("tabList") ||
                hasErrorField
            )
    }

    /**
     * 区分「已鉴权但确为 0 单」与「未登录/错误响应」：
     * - 返回 0 表示服务端正常响应且 orders / tab_list 为空；
     * - 返回 null 表示非订单响应或包含鉴权错误。
     */
    fun authenticatedOrderCount(body: String): Int? = runCatching {
        val root = JSONObject(unwrapJsonpIfNeeded(body))
        if (root.optInt("error_code", 0) != 0 ||
            root.optInt("errorCode", 0) != 0 ||
            !root.optBoolean("success", true)
        ) {
            return null
        }
        var foundStructuredField = false
        var total = 0
        val tabList = root.optJSONArray("tab_list")
            ?: root.optJSONArray("tabList")
            ?: root.optJSONObject("express_tab")?.optJSONArray("tab_list")
            ?: root.optJSONObject("expressTab")?.optJSONArray("tabList")
        if (tabList != null) {
            foundStructuredField = true
            for (i in 0 until tabList.length()) {
                val tab = tabList.optJSONObject(i) ?: continue
                total += tab.optJSONArray("orders")?.length() ?: 0
                val items = tab.optJSONArray("items")
                if (items != null) {
                    for (j in 0 until items.length()) {
                        total += items.optJSONObject(j)?.optJSONArray("orders")?.length() ?: 0
                    }
                }
            }
        }
        val ordersArr = root.optJSONArray("orders")
            ?: root.optJSONArray("initOrders")
            ?: root.optJSONArray("expressOrdersList")
            ?: root.optJSONObject("result")?.optJSONArray("orders")
            ?: root.optJSONObject("data")?.optJSONArray("orders")
        if (ordersArr != null) {
            foundStructuredField = true
            total = maxOf(total, ordersArr.length())
        }
        if (foundStructuredField) total else null
    }.getOrNull()

    fun hasAuthExpiredError(captures: List<Pair<String, String>>): Boolean =
        captures.any { (_, body) ->
            runCatching {
                val root = JSONObject(unwrapJsonpIfNeeded(body))
                val code = root.optInt("error_code", 0).takeIf { it != 0 } ?: root.optInt("errorCode", 0)
                // 拼多多 40001/401 为登录过期；40002 为「手机网络繁忙，请稍后再试」，不能误判为失效
                code in setOf(40001, 401)
            }.getOrDefault(false)
        }

    fun parseCapturedOrders(
        captures: List<Pair<String, String>>,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<PddCapturedOrder> {
        val byKey = LinkedHashMap<String, PddCapturedOrder>()
        val tabTracker = SubTabTrackingState()

        fun putMerged(parsed: PddCapturedOrder) {
            val existing = byKey[parsed.orderSn]
            byKey[parsed.orderSn] = if (existing == null) parsed else mergeCapturedOrder(existing, parsed)
        }

        for ((url, body) in captures) {
            if (!looksRelevant(url, body)) continue
            val root = runCatching { JSONObject(unwrapJsonpIfNeeded(body)) }.getOrNull() ?: continue
            val errCode = root.optInt("error_code", 0).takeIf { it != 0 } ?: root.optInt("errorCode", 0)
            if (errCode in setOf(40001, 401)) {
                throw EcommerceSessionExpiredException("拼多多会话已过期，请重新登录")
            }

            if (url.startsWith(WINDOW_RAW_DATA_SOURCE, ignoreCase = true)) {
                collectFromRawDataNode(root, nowMillis, tabTracker, ::putMerged)
                continue
            }

            // 1. 解析待收货子页签（query_unreceived_tabs_express_orders 或 order_list_v4.express_tab.tab_list）
            //    将「运输中」与「派件中」统一归入运输中（IN_TRANSIT），「待取件」归入待取件（PENDING_PICKUP），「已签收」排除
            val tabArrays = listOfNotNull(
                root.optJSONArray("tab_list"),
                root.optJSONArray("tabList"),
                root.optJSONObject("result")?.optJSONArray("tab_list"),
                root.optJSONObject("data")?.optJSONArray("tab_list"),
                root.optJSONObject("express_tab")?.optJSONArray("tab_list"),
                root.optJSONObject("expressTab")?.optJSONArray("tabList"),
            )
            for (tabs in tabArrays) {
                parseExpressTabList(tabs, nowMillis, tabTracker, ::putMerged)
            }

            // 2. 解析 order_list 顶层 orders[] 数组（支持单订单与 type==2 合单子订单，并补全子页签订单的商品名与封面图）
            val ordersArr = root.optJSONArray("orders")
                ?: root.optJSONObject("result")?.optJSONArray("orders")
                ?: root.optJSONObject("data")?.optJSONArray("orders")
            if (ordersArr != null) {
                parseOrdersArray(ordersArr, UnreceivedSubTabHint.NONE, nowMillis, ::putMerged)
            }
        }

        // 若已捕获到完整的「待收货」物流子页签结构（运输中 / 派件中 / 待取件 / 已签收），
        // 则不在「运输中 / 派件中 / 待取件」三类子页签内的顶层待收货订单（如已签收但未点确认收货）一律标记为已签收并排除。
        val authoritativeSubTabs = tabTracker.sawExplicitSubTab && !tabTracker.hasIncompleteActiveSubTab
        if (authoritativeSubTabs || tabTracker.signedSubTabOrderSns.isNotEmpty()) {
            for ((sn, entry) in byKey) {
                val forceSigned = (sn in tabTracker.signedSubTabOrderSns && sn !in tabTracker.activeSubTabOrderSns) ||
                    (authoritativeSubTabs && sn !in tabTracker.activeSubTabOrderSns)
                if (forceSigned && entry.record.status != ParcelStatus.PICKED_UP) {
                    byKey[sn] = entry.copy(
                        record = entry.record.copy(
                            status = ParcelStatus.PICKED_UP,
                            deliveryStage = DeliveryStage.SIGNED,
                            pickupCode = null,
                        ),
                        needsExpressLookup = false,
                        explicitlySigned = true,
                    )
                }
            }
        }
        return byKey.values.toList()
    }

    private fun collectFromRawDataNode(
        node: JSONObject,
        nowMillis: Long,
        tabTracker: SubTabTrackingState,
        onOrder: (PddCapturedOrder) -> Unit,
        depth: Int = 5,
    ) {
        if (depth <= 0) return
        node.optJSONArray("orders")?.let { parseOrdersArray(it, UnreceivedSubTabHint.NONE, nowMillis, onOrder) }
        node.optJSONArray("initOrders")?.let { parseOrdersArray(it, UnreceivedSubTabHint.NONE, nowMillis, onOrder) }
        node.optJSONArray("orderList")?.let { parseOrdersArray(it, UnreceivedSubTabHint.NONE, nowMillis, onOrder) }
        node.optJSONArray("order_list")?.let { parseOrdersArray(it, UnreceivedSubTabHint.NONE, nowMillis, onOrder) }
        node.optJSONArray("expressOrdersList")?.let { parseOrdersArray(it, UnreceivedSubTabHint.NONE, nowMillis, onOrder) }
        node.optJSONArray("express_orders_list")?.let { parseOrdersArray(it, UnreceivedSubTabHint.NONE, nowMillis, onOrder) }
        node.optJSONArray("tab_list")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }
        node.optJSONArray("tabList")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }
        node.optJSONArray("tabListV2")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }
        node.optJSONArray("tab_list_v2")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }
        node.optJSONArray("mergedTabList")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }
        node.optJSONArray("merged_tab_list")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }
        node.optJSONArray("unreceivedTabs")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }
        node.optJSONArray("unreceived_tabs")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }
        node.optJSONObject("express_tab")?.optJSONArray("tab_list")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }
        node.optJSONObject("expressTab")?.optJSONArray("tabList")?.let { parseExpressTabList(it, nowMillis, tabTracker, onOrder) }

        val iter = node.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            if (k in RAW_DATA_SKIP_KEYS) continue
            val child = node.optJSONObject(k) ?: continue
            collectFromRawDataNode(child, nowMillis, tabTracker, onOrder, depth - 1)
        }
    }

    private val RAW_DATA_SKIP_KEYS = setOf(
        "goods_list", "goodsList", "recommend_list", "recommendList", "recGoodsList",
        "mallList", "banners", "express_tab", "expressTab", "userInfo", "user_info",
    )

    private fun parseExpressTabList(
        tabList: JSONArray,
        nowMillis: Long,
        tabTracker: SubTabTrackingState,
        onOrder: (PddCapturedOrder) -> Unit,
    ) {
        for (i in 0 until tabList.length()) {
            val tab = tabList.optJSONObject(i) ?: continue
            val tabType = tab.optInt("type", 1)
            val tabName = tab.optFirstString("tab_name", "tabName", "title", "name").orEmpty()
            val tabId = tab.optFirstString("tab_id", "tabId").orEmpty().lowercase()
            val hint = when {
                tabName.contains("签收") ||
                    tabName.contains("已取") ||
                    tabName.contains("已收") ||
                    tabName.contains("完成") ||
                    tabId.contains("sign") ||
                    tabId.contains("received") ->
                    UnreceivedSubTabHint.SIGNED
                tabType == 2 || tabName.contains("待取") || tabName.contains("取件") || tabId.contains("pickup") ->
                    UnreceivedSubTabHint.WAIT_PICKUP
                tabName.contains("派件") || tabName.contains("派送") || tabName.contains("配送") || tabId.contains("deliver") ->
                    UnreceivedSubTabHint.DELIVERING
                tabName.contains("运输") || tabName.contains("在途") || tabName.contains("已发") || tabId.contains("transit") ->
                    UnreceivedSubTabHint.IN_TRANSIT
                else -> UnreceivedSubTabHint.NONE
            }

            val isWantedActiveTab = hint in setOf(
                UnreceivedSubTabHint.IN_TRANSIT,
                UnreceivedSubTabHint.DELIVERING,
                UnreceivedSubTabHint.WAIT_PICKUP,
            )
            if (isWantedActiveTab || hint == UnreceivedSubTabHint.SIGNED) {
                tabTracker.sawExplicitSubTab = true
            }

            var tabParsedCount = 0
            val trackAndEmit: (PddCapturedOrder) -> Unit = { parsed ->
                tabParsedCount++
                when {
                    hint == UnreceivedSubTabHint.SIGNED -> tabTracker.signedSubTabOrderSns += parsed.orderSn
                    isWantedActiveTab && !parsed.explicitlySigned -> tabTracker.activeSubTabOrderSns += parsed.orderSn
                }
                onOrder(parsed)
            }

            tab.optJSONArray("orders")?.let { ordersArr ->
                parseOrdersArray(ordersArr, hint, nowMillis, trackAndEmit)
            }

            // 待取件子页签 (WAIT_PICKUP, type==2) 的驿站分组包裹列表：items[].{ pick_up_info, orders[] }
            tab.optJSONArray("items")?.let { itemsArr ->
                for (j in 0 until itemsArr.length()) {
                    val group = itemsArr.optJSONObject(j) ?: continue
                    val groupPickupInfo = group.optJSONObject("pick_up_info") ?: group.optJSONObject("pickUpInfo")
                    val groupStation = groupPickupInfo?.optFirstString(
                        "company_name", "companyName", "station_name", "stationName", "site_name", "siteName"
                    ) ?: groupPickupInfo?.optFirstString("address")
                    val subOrders = group.optJSONArray("orders") ?: continue
                    for (k in 0 until subOrders.length()) {
                        val sub = subOrders.optJSONObject(k) ?: continue
                        parseWaitPickupSubOrder(sub, groupStation, nowMillis)?.let(trackAndEmit)
                    }
                }
            }

            if (isWantedActiveTab) {
                val declaredCount = tab.optFirstInt("count", "tab_count", "tabCount", "order_count", "orderCount", "num")
                val hasMore = tab.optBoolean("has_more", false) || tab.optBoolean("hasMore", false)
                if (hasMore || (declaredCount > 0 && tabParsedCount < declaredCount)) {
                    tabTracker.hasIncompleteActiveSubTab = true
                }
            }
        }
    }

    private fun parseWaitPickupSubOrder(
        obj: JSONObject,
        groupStation: String?,
        nowMillis: Long,
    ): PddCapturedOrder? {
        val orderSn = firstScalar(obj, ORDER_KEYS) ?: return null
        val trackingNo = ParcelNormalizer.normalizeTrackingNo(firstScalar(obj, TRACK_KEYS))
        val imageUrl = extractGoodsImageUrl(obj)
        val goodsName = extractGoodsName(obj)

        val pickupDescText = extractRichTextValue(obj.opt("pick_up_desc") ?: obj.opt("pickUpDesc"))
        val additionalText = extractRichTextValue(obj.opt("additional_desc") ?: obj.opt("additionalDesc"))
        val itemPickupInfo = obj.optJSONObject("pick_up_info") ?: obj.optJSONObject("pickUpInfo")
        val itemAddress = itemPickupInfo?.optFirstString(
            "company_name", "companyName", "station_name", "stationName", "address"
        )

        val combinedPickupText = listOfNotNull(pickupDescText, additionalText).joinToString(" ").trim()
        val (parsedCode, parsedStation) = extractPickupInfoFromTrace(combinedPickupText)
        val directCode = if (parsedCode == null && !pickupDescText.isNullOrBlank()) {
            val compact = pickupDescText.replace("取件码", "").replace(":", "").replace("：", "").trim()
            if (DIRECT_PICKUP_CODE_REGEX.matches(compact)) ParcelNormalizer.normalizePickupCode(compact) else null
        } else null
        val pickupCode = parsedCode ?: directCode
        val station = groupStation ?: itemAddress ?: parsedStation
        val carrier = ParcelNormalizer.normalizeCarrier(firstScalar(obj, COMPANY_KEYS))

        val rawLink = obj.optFirstString("express_link_url", "expressLinkUrl", "order_link_url", "orderLinkUrl")
        val linkUrl = resolvePddUrl(rawLink, orderSn)
        val latestTrace = listOfNotNull(
            station?.let { "已到达 $it" },
            pickupCode?.let { "取件码 $it" },
            additionalText?.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifBlank { "包裹已到站待取件" }

        val orderKey = "pdd_order_$orderSn"
        val record = ParcelRecord(
            id = orderKey,
            trackingNo = trackingNo,
            trackingTail = ParcelNormalizer.extractTrackingTail(trackingNo),
            pickupCode = pickupCode,
            station = station,
            title = goodsName,
            carrier = carrier,
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.PDD),
            latestTrace = latestTrace,
            updatedAt = parseOrderSnDateMillis(orderSn)?.let { maxOf(it, nowMillis) } ?: nowMillis,
            titleSource = if (goodsName != null) ParcelSource.PDD else null,
            pickupSource = if (pickupCode != null || station != null) ParcelSource.PDD else null,
            deliveryStage = DeliveryStage.ARRIVED_STATION,
            imageUrl = imageUrl,
            platformOrderId = orderKey,
        )
        return PddCapturedOrder(
            orderSn = orderSn,
            orderLinkUrl = linkUrl,
            record = record,
            needsExpressLookup = trackingNo == null,
            explicitlySigned = false,
            fromWantedSubTab = true,
        )
    }

    private fun extractRichTextValue(raw: Any?): String? = when (raw) {
        is JSONArray -> {
            val sb = StringBuilder()
            for (i in 0 until raw.length()) {
                when (val elem = raw.opt(i)) {
                    is JSONObject -> elem.optFirstString("text", "content", "value")?.let { sb.append(it) }
                    is String -> sb.append(elem)
                }
            }
            sb.toString().trim().takeIf { it.isNotEmpty() }
        }
        is JSONObject -> raw.optFirstString("text", "content", "value")
        is String -> raw.trim().takeIf { it.isNotEmpty() }
        else -> null
    }

    private fun parseOrdersArray(
        ordersArr: JSONArray,
        subTabHint: UnreceivedSubTabHint,
        nowMillis: Long,
        onOrder: (PddCapturedOrder) -> Unit,
    ) {
        for (i in 0 until ordersArr.length()) {
            val orderObj = ordersArr.optJSONObject(i) ?: continue
            // 兼容拼多多合单（type == 2 MULTI_ORDER，子订单位于 orderObj.orders[]）
            val nestedOrders = orderObj.optJSONArray("orders")
            if (nestedOrders != null && nestedOrders.length() > 0 && firstScalar(orderObj, ORDER_KEYS) == null) {
                parseOrdersArray(nestedOrders, subTabHint, nowMillis, onOrder)
                continue
            }
            parseSingleOrder(orderObj, nowMillis, subTabHint)?.let(onOrder)
            if (nestedOrders != null && nestedOrders.length() > 0) {
                parseOrdersArray(nestedOrders, subTabHint, nowMillis, onOrder)
            }
        }
    }

    private fun mergeCapturedOrder(
        existing: PddCapturedOrder,
        incoming: PddCapturedOrder,
    ): PddCapturedOrder {
        val left = existing.record
        val right = incoming.record
        val mergedTracking = right.trackingNo ?: left.trackingNo
        val mergedTitle = left.title ?: right.title
        val mergedImage = left.imageUrl ?: right.imageUrl
        val mergedCarrier = right.carrier ?: left.carrier
        val mergedPickup = right.pickupCode ?: left.pickupCode
        val mergedStation = right.station ?: left.station

        val mergedExplicitSigned = existing.explicitlySigned || incoming.explicitlySigned
        val mergedFromWantedSubTab = existing.fromWantedSubTab || incoming.fromWantedSubTab

        // 明确签收状态优先级最高，绝不允许待收货顶层列表的模糊「待收货」状态把已签收单洗回在途；
        // 活跃状态内按 IN_TRANSIT -> PENDING_PICKUP 推进
        val mergedStatus = when {
            mergedExplicitSigned -> ParcelStatus.PICKED_UP
            left.status == ParcelStatus.PENDING_PICKUP || right.status == ParcelStatus.PENDING_PICKUP ->
                ParcelStatus.PENDING_PICKUP
            left.status == ParcelStatus.IN_TRANSIT || right.status == ParcelStatus.IN_TRANSIT ->
                ParcelStatus.IN_TRANSIT
            else -> ParcelStatus.PICKED_UP
        }
        val mergedStage = when {
            mergedStatus == ParcelStatus.PICKED_UP -> DeliveryStage.SIGNED
            mergedStatus == ParcelStatus.PENDING_PICKUP -> DeliveryStage.ARRIVED_STATION
            left.deliveryStage == null -> right.deliveryStage
            right.deliveryStage == null -> left.deliveryStage
            right.deliveryStage.rank >= left.deliveryStage.rank -> right.deliveryStage
            else -> left.deliveryStage
        }
        val mergedTrace = when {
            !right.latestTrace.isNullOrBlank() && (left.latestTrace.isNullOrBlank() || mergedStatus == ParcelStatus.PENDING_PICKUP) ->
                right.latestTrace
            else -> left.latestTrace ?: right.latestTrace
        }
        val preferredLink = when {
            incoming.orderLinkUrl.contains("goods_express", ignoreCase = true) -> incoming.orderLinkUrl
            existing.orderLinkUrl.contains("goods_express", ignoreCase = true) -> existing.orderLinkUrl
            else -> existing.orderLinkUrl
        }

        val orderKey = "pdd_order_${existing.orderSn}"
        val mergedRecord = left.copy(
            id = orderKey,
            trackingNo = mergedTracking,
            trackingTail = ParcelNormalizer.extractTrackingTail(mergedTracking, right.trackingTail ?: left.trackingTail),
            pickupCode = if (mergedStatus == ParcelStatus.PICKED_UP) null else mergedPickup,
            station = mergedStation,
            title = mergedTitle,
            titleSource = if (mergedTitle != null) ParcelSource.PDD else null,
            carrier = mergedCarrier,
            status = mergedStatus,
            latestTrace = mergedTrace,
            updatedAt = maxOf(left.updatedAt, right.updatedAt),
            pickupSource = if ((mergedStatus != ParcelStatus.PICKED_UP && mergedPickup != null) || mergedStation != null) {
                ParcelSource.PDD
            } else {
                left.pickupSource
            },
            deliveryStage = mergedStage,
            imageUrl = mergedImage,
            platformOrderId = orderKey,
        )
        return existing.copy(
            orderLinkUrl = preferredLink,
            record = mergedRecord,
            needsExpressLookup = mergedTracking == null &&
                mergedStatus != ParcelStatus.PICKED_UP &&
                mergedStage != DeliveryStage.UNSHIPPED,
            explicitlySigned = mergedExplicitSigned,
            fromWantedSubTab = mergedFromWantedSubTab,
        )
    }

    /**
     * 从拼多多订单号前缀 `YYMMDD-...`（如 `260729-1755...`）解析真实下单日期毫秒值。
     */
    internal fun parseOrderSnDateMillis(orderSn: String): Long? {
        val m = PDD_ORDER_SN_DATE_REGEX.find(orderSn.trim()) ?: return null
        val year = 2000 + (m.groupValues[1].toIntOrNull() ?: return null)
        val month = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val day = m.groupValues[3].toIntOrNull()?.takeIf { it in 1..31 } ?: return null
        return runCatching {
            java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.YEAR, year)
                set(java.util.Calendar.MONTH, month - 1)
                set(java.util.Calendar.DAY_OF_MONTH, day)
                set(java.util.Calendar.HOUR_OF_DAY, 12)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
        }.getOrNull()
    }

    private fun JSONObject.optFirstInt(vararg keys: String): Int {
        for (k in keys) {
            if (!has(k) || isNull(k)) continue
            when (val v = opt(k)) {
                is Number -> return v.toInt()
                is String -> v.trim().toIntOrNull()?.let { return it }
            }
        }
        return -1
    }

    private fun resolvePddUrl(rawLink: String?, orderSn: String): String = when {
        rawLink.isNullOrBlank() -> "https://mobile.yangkeduo.com/order.html?order_sn=$orderSn"
        rawLink.startsWith("http") -> rawLink
        rawLink.startsWith("//") -> "https:$rawLink"
        rawLink.startsWith("/") -> "https://mobile.yangkeduo.com$rawLink"
        else -> "https://mobile.yangkeduo.com/$rawLink"
    }

    private fun parseSingleOrder(
        obj: JSONObject,
        nowMillis: Long,
        subTabHint: UnreceivedSubTabHint = UnreceivedSubTabHint.NONE,
    ): PddCapturedOrder? {
        val orderSn = firstScalar(obj, ORDER_KEYS) ?: return null
        val statusPrompt = firstScalar(obj, STATUS_KEYS).orEmpty()
        if (SKIPPED_ORDER_KEYWORDS.any { statusPrompt.contains(it) }) return null

        val orderStatusNum = obj.optFirstInt("order_status", "orderStatus")
        val payStatusNum = obj.optFirstInt("pay_status", "payStatus")
        val shippingStatusNum = obj.optFirstInt("shipping_status", "shippingStatus")
        val commentStatusNum = obj.optFirstInt("comment_status", "commentStatus")
        val rateStatusNum = obj.optFirstInt("rate_status", "rateStatus")
        val combinedStatusNum = obj.optFirstInt("combined_order_status", "combinedOrderStatus")
        // 拼多多真实枚举：OrderStatus(0=待确认,1=已确认,2=已取消)、PaymentStatus(0=未付,2=已付,4=已退款)、
        // OrderCombinedStatus(0=待付款,1=待成团,2=待发货,3=待收货,4=已签收,5=已取消,7/9/12/14=已退款,10=已过期,15=已删除)
        if (orderStatusNum == 2 || payStatusNum == 0 || payStatusNum == 4 ||
            combinedStatusNum in setOf(0, 5, 7, 9, 10, 12, 14, 15)
        ) {
            return null
        }

        val trackingNo = ParcelNormalizer.normalizeTrackingNo(
            firstScalar(obj, TRACK_KEYS)
                ?: obj.optJSONObject("shipping")?.let { firstScalar(it, TRACK_KEYS) }
                ?: obj.optJSONObject("express_info")?.let { firstScalar(it, TRACK_KEYS) }
                ?: obj.optJSONObject("expressInfo")?.let { firstScalar(it, TRACK_KEYS) }
        )
        val goodsName = extractGoodsName(obj)
        val goodsImageUrl = extractGoodsImageUrl(obj)
        val carrier = ParcelNormalizer.normalizeCarrier(
            firstScalar(obj, COMPANY_KEYS)
                ?: obj.optJSONObject("shipping")?.let { firstScalar(it, COMPANY_KEYS) }
                ?: obj.optJSONObject("express_info")?.let { firstScalar(it, COMPANY_KEYS) }
                ?: obj.optJSONObject("expressInfo")?.let { firstScalar(it, COMPANY_KEYS) }
        )
        val latestTrace = firstStringDeep(obj, TRACE_DESC_KEYS, 3)
            ?.takeIf { it.isNotBlank() }
            ?: statusPrompt.takeIf { it.isNotBlank() }
            ?: when (subTabHint) {
                UnreceivedSubTabHint.DELIVERING -> "派件中"
                UnreceivedSubTabHint.IN_TRANSIT -> "运输中"
                UnreceivedSubTabHint.WAIT_PICKUP -> "待取件"
                UnreceivedSubTabHint.SIGNED -> "已签收"
                UnreceivedSubTabHint.NONE -> null
            }
        val latestTimeVal = firstStringDeep(obj, TRACE_TIME_KEYS, 3)
        val orderSnDateMillis = parseOrderSnDateMillis(orderSn)
        val parsedTime = parseFlexibleTimestamp(latestTimeVal, nowMillis)
        val updatedAt = parsedTime ?: orderSnDateMillis ?: nowMillis

        val signalText = collectOrderSignalText(obj, statusPrompt, latestTrace)
        val (candidatePickupCode, candidateStation) = extractPickupInfoFromTrace(latestTrace ?: signalText)

        // 拼多多买家未点「确认收货」前，即使物流早已「已签收」，shipping_status 仍为 1、combined_order_status 仍为 3；
        // 因此明确的「已签收/已取件/已妥投/交易成功/待评价」物流文案与「已签收」子页签必须优先于数字状态位！
        val isFromWantedSubTab = subTabHint in setOf(
            UnreceivedSubTabHint.IN_TRANSIT,
            UnreceivedSubTabHint.DELIVERING,
            UnreceivedSubTabHint.WAIT_PICKUP,
        )
        val hasDirectPickupPrompt = candidatePickupCode != null &&
            !signalText.contains("已取件") &&
            !signalText.contains("本人签收")
        val hasExplicitSignedText = subTabHint != UnreceivedSubTabHint.WAIT_PICKUP &&
            !hasDirectPickupPrompt && (
                COMPLETED_ORDER_KEYWORDS.any { statusPrompt.contains(it) } ||
                    SIGNED_LOGISTICS_KEYWORDS.any { signalText.contains(it) }
                )

        // ShipmentStatus(0=Unshipped, 1=Shipping, 2=Received)；OrderCombinedStatus(1/2/3=活跃, 4=已签收)
        val isExplicitActivePrompt = !hasExplicitSignedText && (
            statusPrompt.contains("待收货") ||
                statusPrompt.contains("等待收货") ||
                statusPrompt.contains("待发货") ||
                statusPrompt.contains("等待卖家发货") ||
                statusPrompt.contains("已发货") ||
                statusPrompt.contains("已发出") ||
                statusPrompt.contains("已揽收") ||
                statusPrompt.contains("待揽收") ||
                statusPrompt.contains("揽件") ||
                statusPrompt.contains("派送") ||
                statusPrompt.contains("派件") ||
                statusPrompt.contains("配送") ||
                statusPrompt.contains("运输中") ||
                statusPrompt.contains("运送中") ||
                statusPrompt.contains("待取件") ||
                statusPrompt.contains("待取货") ||
                statusPrompt.contains("待成团") ||
                statusPrompt.contains("待分享")
            )
        val isActiveByNumeric = shippingStatusNum in setOf(0, 1) || combinedStatusNum in setOf(1, 2, 3)
        val isExplicitSigned = subTabHint == UnreceivedSubTabHint.SIGNED ||
            hasExplicitSignedText ||
            shippingStatusNum == 2 ||
            commentStatusNum == 1 ||
            rateStatusNum == 1 ||
            combinedStatusNum == 4
        val isSigned = isExplicitSigned || (
            !isExplicitActivePrompt &&
                !isActiveByNumeric &&
                !isFromWantedSubTab &&
                // 若下单日期已超过 45 天且没有任何「待收货/待发货」明确提示，视为历史已结束旧单
                orderSnDateMillis != null &&
                nowMillis - orderSnDateMillis > MAX_ACTIVE_ORDER_AGE_MS
            )
        val isUnshipped = !isSigned && !isFromWantedSubTab && (
            statusPrompt.contains("待发货") ||
                statusPrompt.contains("未发货") ||
                statusPrompt.contains("等待卖家发货") ||
                statusPrompt.contains("待成团") ||
                statusPrompt.contains("待分享") ||
                combinedStatusNum in setOf(1, 2) ||
                (shippingStatusNum == 0 && !statusPrompt.contains("待收货") && !statusPrompt.contains("已发货"))
            )

        val pickupCode = if (isSigned) null else candidatePickupCode
        val station = if (isSigned) null else candidateStation

        // 「运输中」与「派件中」子页签综合归为运输中 (IN_TRANSIT)；「待取件」子页签归为待取件 (PENDING_PICKUP)
        val (status, stage) = when {
            isSigned -> ParcelStatus.PICKED_UP to DeliveryStage.SIGNED
            subTabHint == UnreceivedSubTabHint.WAIT_PICKUP || pickupCode != null ->
                ParcelStatus.PENDING_PICKUP to DeliveryStage.ARRIVED_STATION
            subTabHint == UnreceivedSubTabHint.DELIVERING ||
                statusPrompt.contains("派送") || statusPrompt.contains("配送") || statusPrompt.contains("派件") ->
                ParcelStatus.IN_TRANSIT to DeliveryStage.DELIVERING
            subTabHint == UnreceivedSubTabHint.IN_TRANSIT ->
                ParcelStatus.IN_TRANSIT to DeliveryStage.IN_TRANSIT
            isUnshipped -> ParcelStatus.IN_TRANSIT to DeliveryStage.UNSHIPPED
            else -> XiaomiExpressProvider.mapXiaomiStatusAndStage(
                rawStateCode = "",
                rawStateDesc = statusPrompt,
                latestTrace = latestTrace,
                hasPickupCode = false,
            )
        }

        val rawLink = obj.optFirstString("express_link_url", "expressLinkUrl", "order_link_url", "orderLinkUrl")
        val orderLinkUrl = resolvePddUrl(rawLink, orderSn)

        val orderKey = "pdd_order_$orderSn"
        val record = ParcelRecord(
            id = orderKey,
            trackingNo = trackingNo,
            trackingTail = ParcelNormalizer.extractTrackingTail(trackingNo),
            pickupCode = pickupCode,
            station = station,
            title = goodsName,
            carrier = carrier,
            status = status,
            sources = setOf(ParcelSource.PDD),
            latestTrace = latestTrace,
            updatedAt = updatedAt,
            titleSource = if (goodsName != null) ParcelSource.PDD else null,
            pickupSource = if (pickupCode != null || station != null) ParcelSource.PDD else null,
            deliveryStage = stage,
            imageUrl = goodsImageUrl,
            platformOrderId = orderKey,
        )

        return PddCapturedOrder(
            orderSn = orderSn,
            orderLinkUrl = orderLinkUrl,
            record = record,
            needsExpressLookup = trackingNo == null && !isUnshipped,
            explicitlySigned = isExplicitSigned || status == ParcelStatus.PICKED_UP,
            fromWantedSubTab = isFromWantedSubTab,
        )
    }

    /**
     * 汇总拼多多订单对象中的状态/物流提示文本（严格排除 `order_goods` 商品名称，避免商品标题误触签收关键词）。
     */
    private fun collectOrderSignalText(
        obj: JSONObject,
        statusPrompt: String,
        latestTrace: String?,
    ): String {
        val parts = ArrayList<String>(8)
        if (statusPrompt.isNotBlank()) parts += statusPrompt
        if (!latestTrace.isNullOrBlank()) parts += latestTrace
        fun collectNode(v: Any?, depth: Int) {
            if (v == null || depth <= 0) return
            when (v) {
                is String -> v.trim().takeIf { it.isNotEmpty() && !it.startsWith("http") }?.let { parts += it }
                is JSONObject -> {
                    val iter = v.keys()
                    while (iter.hasNext()) {
                        val k = iter.next()
                        if (k == "order_goods" || k == "orderGoods" || k in GOODS_NAME_KEYS || k in GOODS_PIC_KEYS) continue
                        collectNode(v.opt(k), depth - 1)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until minOf(v.length(), 10)) {
                        collectNode(v.opt(i), depth - 1)
                    }
                }
            }
        }
        for (key in SIGNAL_CONTAINER_KEYS) {
            if (obj.has(key) && !obj.isNull(key)) {
                collectNode(obj.opt(key), 3)
            }
        }
        return parts.joinToString(" ")
    }

    /**
     * 解析拼多多 `goods_express.html?tracking_number=...` 页面 URL 与渲染后的 DOM innerText：
     * - 真实运单号优先从 URL `tracking_number` 参数提取，其次从首部 `中通快递 : 79126955055649` 提取；
     * - 轨迹行采用「状态+时间粘连行 + 描述行」解析，遇到底部推荐流立即截断，绝不混入商品广告。
     */
    fun parseExpressPageResult(
        pageUrl: String,
        rawEvalDomText: String?,
    ): PddExpressDetail? {
        val urlTracking = URL_TRACKING_PARAM_REGEX.find(pageUrl)?.groupValues?.getOrNull(1)
            ?.let(ParcelNormalizer::normalizeTrackingNo)
        val text = decodeJsStringValue(rawEvalDomText)

        var domCarrier: String? = null
        var domTracking: String? = null
        if (text.isNotBlank()) {
            DOM_CARRIER_AND_TRACKING_REGEX.find(text)?.let { m ->
                domCarrier = ParcelNormalizer.normalizeCarrier(m.groupValues[1])
                domTracking = ParcelNormalizer.normalizeTrackingNo(m.groupValues[2])
            }
        }

        val points = parseExpressDomPoints(text)
        val latest = points.firstOrNull()
        val finalTracking = urlTracking ?: domTracking
        val headerBeforeRec = extractExpressHeaderBeforeRec(text)
        val signedInDom = listOfNotNull(latest?.first, headerBeforeRec).any(::containsPddSignedKeyword)
        if (finalTracking == null && latest == null && domCarrier == null && !signedInDom) return null

        val (pickupCode, station) = extractPickupInfoFromTrace(latest?.first)
        return PddExpressDetail(
            trackingNo = finalTracking,
            carrier = domCarrier,
            latestTrace = latest?.first ?: if (signedInDom) "快件已签收" else null,
            latestTimeText = latest?.second,
            pickupCode = if (signedInDom) null else pickupCode,
            station = station,
            signedInDom = signedInDom,
        )
    }

    private fun extractExpressHeaderBeforeRec(text: String): String {
        if (text.isBlank()) return ""
        val sb = StringBuilder()
        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty() || line in DOM_NOISE_LINES) continue
            if (DOM_REC_STOP_REGEX.containsMatchIn(line)) break
            if (DOM_SKIP_REGEX.containsMatchIn(line)) continue
            sb.append(line).append(' ')
            if (sb.length >= 600) break
        }
        return sb.toString()
    }

    internal fun parseExpressDomPoints(text: String): List<Pair<String, String>> {
        if (text.isBlank()) return emptyList()
        val points = ArrayList<Pair<String, String>>()
        var pending: StringBuilder? = null
        var pendingTime = ""
        var inRec = false

        fun flushPending() {
            val d = pending?.toString()?.trim().orEmpty()
            if (d.length >= 4 && pendingTime.isNotBlank()) {
                points += d.take(360) to pendingTime
            }
            pending = null
        }

        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val dm = DOM_DATE_REGEX.find(line)
            if (dm != null) {
                val timeStr = dm.groupValues[1]
                val statusPrefix = line.substring(0, dm.range.first).trim()
                flushPending()
                pendingTime = timeStr
                inRec = false
                pending = if (statusPrefix.isNotBlank() && statusPrefix !in DOM_NOISE_LINES) {
                    StringBuilder(statusPrefix)
                } else {
                    StringBuilder()
                }
                continue
            }
            if (line in DOM_NOISE_LINES || inRec) continue

            val looksLikeDesc = line.length >= 6 && DOM_TRACE_KEYWORDS.any { line.contains(it) }
            if (looksLikeDesc) {
                if (pending == null) pending = StringBuilder()
                if (pending!!.length < 360) {
                    if (pending!!.isNotEmpty()) pending!!.append(' ')
                    pending!!.append(line)
                }
                continue
            }
            if (DOM_REC_STOP_REGEX.containsMatchIn(line)) {
                flushPending()
                inRec = true
                continue
            }
            if (DOM_SKIP_REGEX.containsMatchIn(line)) continue
            if (pending == null && pendingTime.isNotBlank() && line.length >= 4 && !line.all(Char::isDigit)) {
                pending = StringBuilder(line)
            }
        }
        flushPending()
        return points
    }

    private fun extractGoodsName(obj: JSONObject): String? {
        val orderGoods = (obj.optJSONArray("order_goods") ?: obj.optJSONArray("orderGoods"))?.optJSONObject(0)
        val direct = orderGoods?.let { firstScalar(it, GOODS_NAME_KEYS) }
            ?: firstScalar(obj, GOODS_NAME_KEYS)
        return (direct ?: firstStringDeep(obj, GOODS_NAME_KEYS, 4))
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.take(200)
    }

    private fun extractGoodsImageUrl(obj: JSONObject): String? {
        val orderGoods = (obj.optJSONArray("order_goods") ?: obj.optJSONArray("orderGoods"))?.optJSONObject(0)
        val direct = orderGoods?.let { firstScalar(it, GOODS_PIC_KEYS) }
            ?: firstScalar(obj, GOODS_PIC_KEYS)
            ?: firstStringDeep(obj, GOODS_PIC_KEYS, 4)
        return ParcelNormalizer.normalizeImageUrl(direct)
    }

    private fun firstScalar(obj: JSONObject, keys: Set<String>): String? {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val v = obj.opt(k)
            when (v) {
                is String -> v.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }?.let { return it }
                is Number -> return v.toString()
            }
        }
        return null
    }

    private fun firstStringDeep(obj: JSONObject, keys: Set<String>, depth: Int): String? {
        if (depth <= 0) return null
        firstScalar(obj, keys)?.let { return it }
        val iter = obj.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            if (k == "goods_list" || k == "recommend_list") continue
            when (val v = obj.opt(k)) {
                is JSONObject -> firstStringDeep(v, keys, depth - 1)?.let { return it }
                is JSONArray -> for (i in 0 until v.length()) {
                    val elem = v.opt(i)
                    if (elem is JSONObject) firstStringDeep(elem, keys, depth - 1)?.let { return it }
                }
            }
        }
        return null
    }
}

private val PDD_SIGNED_KEYWORDS = listOf(
    "已签收", "已取件", "签收人", "已妥投", "本人签收", "代签收", "签收成功",
)

private fun containsPddSignedKeyword(sample: String): Boolean =
    PDD_SIGNED_KEYWORDS.any { sample.contains(it) }

internal fun decodeJsStringValue(rawEvalValue: String?): String {
    if (rawEvalValue.isNullOrBlank() || rawEvalValue == "null") return ""
    return runCatching {
        when (val v = JSONTokener(rawEvalValue).nextValue()) {
            is String -> v
            else -> rawEvalValue
        }
    }.getOrElse {
        rawEvalValue.trim().removeSurrounding("\"")
            .replace("\\n", "\n")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }
}

// ============================================================================
// 三、Android 隐藏 WebView 抓取实现（京东 + 拼多多）
// ============================================================================

class HiddenWebViewJdFetcher(
    private val appContext: Context,
    private val foregroundActivityProvider: () -> Activity? = { null },
) : JdWebOrderFetcher {

    private val mainHandler = Handler(Looper.getMainLooper())

    override suspend fun fetchOrders(
        storedCookieMap: Map<String, String>,
        nowMillis: Long,
        activeLocalTrackings: Set<String>,
        activeLocalOrderIds: Set<String>,
    ): WebOrderCaptureResult = HiddenWebViewSyncCoordinator.withForegroundYield(
        hasForegroundActivity = foregroundActivityProvider() != null,
    ) {
        val listOutcome = withTimeoutOrNull(LIST_TOTAL_TIMEOUT_MS) {
            captureJdOrderListOnMain(storedCookieMap, nowMillis)
        } ?: return@withForegroundYield WebOrderCaptureResult.Failure("京东订单页加载超时，请稍后重试")

        when (listOutcome) {
            is InternalJdListResult.NeedLogin ->
                WebOrderCaptureResult.NeedLogin(listOutcome.message)
            is InternalJdListResult.Failure ->
                WebOrderCaptureResult.Failure(listOutcome.message)
            is InternalJdListResult.Captured -> {
                // 仅保留在途/待取件订单，以及本地原本在追踪中、最新刚签收的流转订单
                val wantedOrders = listOutcome.orders.filter { entry ->
                    if (entry.record.status != ParcelStatus.PICKED_UP) return@filter true
                    val normNo = ParcelNormalizer.normalizeTrackingNo(entry.record.trackingNo)
                    (normNo != null && normNo in activeLocalTrackings) || entry.record.id in activeLocalOrderIds
                }

                val finalRecords = mutableListOf<ParcelRecord>()
                var skippedTrack = 0
                val enrichBudget = wantedOrders
                    .filter { it.needsTrackEnrichment && !it.trackLink.isNullOrBlank() }
                    .take(MAX_TRACK_ENRICH_COUNT)
                    .map { it.orderId }
                    .toSet()

                for (entry in wantedOrders) {
                    val resolved = if (entry.orderId in enrichBudget && !entry.trackLink.isNullOrBlank()) {
                        val enriched = withTimeoutOrNull(PER_ORDER_TRACK_TIMEOUT_MS) {
                            runCatching {
                                fetchJdTrackDomOnMain(entry.trackLink, entry.orderId)
                            }.getOrNull()
                        }
                        if (enriched != null) {
                            mergeJdTrackEnrichment(entry.record, enriched, nowMillis)
                        } else {
                            skippedTrack++
                            entry.record
                        }
                    } else {
                        entry.record
                    }
                    // 若二级轨迹 JSON / DOM 核实该京东单其实已签收且不在本地活跃追踪列表，坚决丢弃不入库
                    val keepResolved = resolved.status != ParcelStatus.PICKED_UP ||
                        (ParcelNormalizer.normalizeTrackingNo(resolved.trackingNo)?.let { it in activeLocalTrackings } == true) ||
                        resolved.id in activeLocalOrderIds
                    if (keepResolved) {
                        finalRecords += resolved
                    }
                }

                WebOrderCaptureResult.Success(
                    parcels = finalRecords,
                    refreshedDomainCookies = listOutcome.refreshedCookies,
                    partialSkippedCount = skippedTrack,
                )
            }
        }
    }

    private sealed class InternalJdListResult {
        data class Captured(
            val orders: List<JdCapturedOrder>,
            val refreshedCookies: Map<String, String>,
        ) : InternalJdListResult()

        data class NeedLogin(val message: String) : InternalJdListResult()
        data class Failure(val message: String) : InternalJdListResult()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun captureJdOrderListOnMain(
        storedCookieMap: Map<String, String>,
        nowMillis: Long,
    ): InternalJdListResult {
        // 先在 IO 线程完成 150+ 次 Cookie 清理/回写与磁盘刷新，避免在主线程产生长时间 Binder/JNI 阻塞
        withContext(Dispatchers.IO) {
            hydrateJdCookiesIsolated(storedCookieMap)
        }
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val hostActivity = foregroundActivityProvider()
                val webContext: Context = hostActivity ?: appContext
                val webView = runCatching { WebView(webContext) }.getOrElse { err ->
                    if (cont.isActive) {
                        cont.resume(InternalJdListResult.Failure("无法初始化京东隐藏浏览器：${err.message ?: "环境受限"}"))
                    }
                    return@suspendCancellableCoroutine
                }

                val captures = ArrayList<Pair<String, String>>()
                var scrollStarted = false
                var loginChallengeDetectedAt = 0L
                var redirectedToWaitReceipt = false
                var tappedWaitReceiptTab = false
                var tappedAllFallbackTab = false
                var lastOrderListData = ""
                var lastActiveTab = ""
                var lastEmptyDom = false
                var lastPageHint = ""
                var lastDomCards = 0

                configureHiddenWebView(webView, resolveJdUserAgent(webView))
                attachOrLayoutHiddenWebView(hostActivity, webView)

            val session = HiddenWebViewSession(webView, mainHandler, cont)
            fun postDelayedManaged(delayMs: Long, action: () -> Unit) = session.postDelayed(delayMs, action)
            fun complete(result: InternalJdListResult) = session.complete(result)

            fun pollAndScroll(round: Int, lastOrderCount: Int, stableStreak: Int) {
                if (session.finished) return
                webView.evaluateJavascript(JD_POLL_SNAPSHOT_JS) { raw ->
                    if (session.finished) return@evaluateJavascript
                    val snapshot = JdWebCaptureParser.decodePollSnapshot(raw)
                    if (snapshot.activeTabText.isNotBlank()) lastActiveTab = snapshot.activeTabText
                    lastEmptyDom = snapshot.emptyDomConfirmed
                    if (snapshot.pageHint.isNotBlank()) lastPageHint = snapshot.pageHint
                    lastDomCards = snapshot.domOrderCount
                    for ((u, b) in snapshot.captures) {
                        val uLower = u.lowercase()
                        val isTelemetry = uLower.contains("sdk_version") ||
                            uLower.contains("beacon") ||
                            uLower.contains("monitor") ||
                            uLower.contains("uranus") ||
                            uLower.contains("userresearch")
                        if (isTelemetry) continue
                        val isOrderListUrl = uLower.contains("order_list") ||
                            uLower.contains("common_order_list") ||
                            uLower.contains("newuserallorderlist") ||
                            uLower.contains("wait4delivery")
                        val relevant = isOrderListUrl ||
                            JdWebCaptureParser.isOrderListCapture(u, b) ||
                            b.contains("errorCode") ||
                            b.contains("errorReason") ||
                            b.contains("notLogin")
                        if (relevant && captures.none { it.first == u && it.second == b }) {
                            captures += u to b
                        }
                    }

                    // 优先立即识别核心订单列表接口中的京东登录过期（code="3" / errId=13 / body.errorCode="302"），避免静默返回 0 单
                    val coreListCaptures = captures.filter { (u, b) ->
                        val ul = u.lowercase()
                        ul.contains("wait4delivery") ||
                            ul.contains("newuserallorderlist") ||
                            ul.contains("order_list") ||
                            ul.contains("common_order_list") ||
                            JdWebCaptureParser.isOrderListCapture(u, b)
                    }
                    if (JdWebCaptureParser.hasLoginExpiredErrorEntries(coreListCaptures)) {
                        complete(InternalJdListResult.NeedLogin("京东登录态已失效，请在账号管理中重新登录"))
                        return@evaluateJavascript
                    }

                    // 优先以已捕获到的 wait4Delivery/待收货接口或页面实际激活页签为准，不再被 URL 参数误导
                    val capturedWaitReceipt = captures.any { (u, _) -> JdWebCaptureParser.isWaitReceiptCapture(u) }
                    val capturedAllTab = captures.any { (u, _) -> JdWebCaptureParser.isAllTabCapture(u) }
                    val onWaitReceiptPage = capturedWaitReceipt || if (snapshot.activeTabText.isNotBlank()) {
                        snapshot.activeTabText.contains("待收货")
                    } else {
                        snapshot.href.contains("waitReceipt", ignoreCase = true) ||
                            snapshot.href.contains("wait4Delivery", ignoreCase = true) ||
                            snapshot.href.contains("daishouhuo", ignoreCase = true)
                    }

                    // 若页面回跳后落在了「全部」页签且尚未尝试待收货，主动切回「待收货」
                    if (!onWaitReceiptPage && !tappedWaitReceiptTab && !tappedAllFallbackTab && round <= 2) {
                        tappedWaitReceiptTab = true
                        captures.removeAll { (u, _) -> JdWebCaptureParser.isAllTabCapture(u) }
                        webView.evaluateJavascript(JD_TAP_WAIT_RECEIPT_JS, null)
                        postDelayedManaged(2_600L) {
                            pollAndScroll(round + 1, lastOrderCount = -1, stableStreak = 0)
                        }
                        return@evaluateJavascript
                    }

                    // 将京东前端自身渲染的 window.orderListData 作为干净兜底源（注意：React 初次挂载即写入 "[]"，绝不能把 "[]" 当成接口已返回空列表！）
                    val effectiveCaptures = ArrayList(captures)
                    val listData = snapshot.orderListData.trim()
                    if ((listData.startsWith("[") || listData.startsWith("{")) && listData.length > 2) {
                        lastOrderListData = listData
                        val listDataSource = if (onWaitReceiptPage && !tappedAllFallbackTab) {
                            "${JdWebCaptureParser.WINDOW_ORDER_LIST_DATA_SOURCE}?tab=waitReceipt"
                        } else {
                            JdWebCaptureParser.WINDOW_ORDER_LIST_DATA_SOURCE
                        }
                        if (effectiveCaptures.none { it.second == listData }) {
                            effectiveCaptures += listDataSource to listData
                        }
                    }

                    val parsedOrders = JdWebCaptureParser.parseCapturedEntries(effectiveCaptures, nowMillis)
                    val total = JdWebCaptureParser.extractTotalNumEntries(effectiveCaptures)
                    val activeCount = parsedOrders.count { it.record.status != ParcelStatus.PICKED_UP }
                    val signedCount = parsedOrders.size - activeCount
                    val nextStreak = if (activeCount == lastOrderCount) stableStreak + 1 else 0

                    // 只有真正捕获到 order_list_m 返回空 orderList[] 或页面渲染出「您暂时没有相关订单」才确认空列表；
                    // 绝不再把 React 初始化的 window.orderListData == "[]" 误判为已加载完成！
                    val hasConfirmedEmpty = JdWebCaptureParser.hasConfirmedEmptyOrderListEntries(effectiveCaptures) ||
                        (snapshot.emptyDomConfirmed && round >= 2)

                    // 若「待收货」确认 0 单且尚未捕获过「全部」页数据，顺手点一次「全部」第 1 页兜底（不翻页、已完成单严格过滤）
                    if (hasConfirmedEmpty && parsedOrders.isEmpty() && !tappedAllFallbackTab && !capturedAllTab && round < MAX_SCROLL_ROUNDS) {
                        tappedAllFallbackTab = true
                        webView.evaluateJavascript(JD_TAP_ALL_TAB_JS, null)
                        postDelayedManaged(2_600L) {
                            pollAndScroll(round + 1, lastOrderCount = -1, stableStreak = 0)
                        }
                        return@evaluateJavascript
                    }

                    val confirmedZeroAfterAllCheck = parsedOrders.isEmpty() && hasConfirmedEmpty && (tappedAllFallbackTab || (capturedAllTab && round >= 2))
                    val reachedHistoryTail = signedCount >= 2 && (round >= 2 || nextStreak >= 1)
                    val waitReceiptActiveSettled = !tappedAllFallbackTab && activeCount > 0 && nextStreak >= 1 && round >= 2
                    val allFallbackDone = tappedAllFallbackTab && (parsedOrders.isNotEmpty() || round >= 4)
                    val reachedGoal = confirmedZeroAfterAllCheck ||
                        (total > 0 && parsedOrders.size >= total && (!tappedAllFallbackTab || parsedOrders.isNotEmpty())) ||
                        waitReceiptActiveSettled ||
                        allFallbackDone ||
                        reachedHistoryTail ||
                        activeCount >= MAX_JD_ORDERS ||
                        round >= MAX_SCROLL_ROUNDS

                    if (reachedGoal) {
                        if (parsedOrders.isEmpty() && JdWebCaptureParser.hasLoginExpiredErrorEntries(effectiveCaptures)) {
                            complete(InternalJdListResult.NeedLogin("京东登录态已失效，请在账号管理中重新登录"))
                        } else if (parsedOrders.isEmpty() && !hasConfirmedEmpty) {
                            val bizErr = JdWebCaptureParser.extractBusinessErrorSummary(effectiveCaptures)
                            val diag = JdWebCaptureParser.buildCaptureDiagnostic(
                                captures = captures,
                                orderListDataLen = listData.length,
                                domCards = snapshot.domOrderCount,
                                activeTab = lastActiveTab,
                                pageHint = lastPageHint,
                            )
                            val detail = if (bizErr != null) "接口错误 $bizErr | $diag" else diag
                            complete(InternalJdListResult.Failure("京东订单页未返回有效订单列表（$detail）"))
                        } else {
                            val freshCookies = harvestPlatformCookiesIfStillValid(EcommerceSessionPlatform.JD, storedCookieMap)
                            complete(InternalJdListResult.Captured(parsedOrders, freshCookies))
                        }
                        return@evaluateJavascript
                    }

                    if (!tappedAllFallbackTab) {
                        swipeUpHiddenWebView(webView)
                    }
                    postDelayedManaged(2_400L) {
                        pollAndScroll(round + 1, activeCount, nextStreak)
                    }
                }
            }

            webView.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    if (!session.finished && view != null) {
                        view.evaluateJavascript(JD_HOOK_JS, null)
                    }
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (session.finished) return
                    val lower = url.lowercase()
                    if (lower.contains("plogin") || lower.contains("nopasswordcmcc") || lower.contains("passport.jd.com")) {
                        if (loginChallengeDetectedAt == 0L) {
                            loginChallengeDetectedAt = System.currentTimeMillis()
                            // 给京东无感登录/自动跳转留出短暂缓冲，若仍停留在登录页且无订单捕获则明确报 NEED_LOGIN
                            postDelayedManaged(6_500L) {
                                val currentUrl = webView.url.orEmpty().lowercase()
                                val stillOnLogin = currentUrl.contains("plogin") ||
                                    currentUrl.contains("nopasswordcmcc") ||
                                    currentUrl.contains("passport.jd.com")
                                if (stillOnLogin && captures.isEmpty()) {
                                    complete(InternalJdListResult.NeedLogin("京东登录态已失效或触发安全验证，请在账号管理中重新登录"))
                                }
                            }
                        }
                        return
                    }

                    val isJdOrderListPage = (lower.contains("orderlist") ||
                        lower.contains("order_list") ||
                        lower.contains("o.m.jd.com/list")) && !lower.contains("ordertype=search")
                    if (isJdOrderListPage) {
                        // 若登录跳转后丢失了 waitReceipt / wait4Delivery 参数，立即重定回「待收货」页签，避免拉取历史全部订单
                        val hasWaitReceiptParam = lower.contains("waitreceipt") ||
                            lower.contains("wait4delivery") ||
                            lower.contains("daishouhuo")
                        if (!hasWaitReceiptParam && !redirectedToWaitReceipt) {
                            redirectedToWaitReceipt = true
                            view.loadUrl(JD_ORDER_CENTER_URL)
                            return
                        }
                        if (!scrollStarted) {
                            scrollStarted = true
                            postDelayedManaged(2_800L) {
                                pollAndScroll(round = 1, lastOrderCount = -1, stableStreak = 0)
                            }
                        }
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val scheme = request.url?.scheme?.lowercase()
                    return scheme !in setOf("https", "http", "about")
                }
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(
                        webView,
                        JD_HOOK_JS,
                        JD_ALLOWED_ORIGINS,
                    )
                }
            }

            webView.loadUrl(JD_ORDER_CENTER_URL)

            postDelayedManaged(28_000L) {
                val timeoutCaptures = ArrayList(captures)
                if (lastOrderListData.length > 2) {
                    timeoutCaptures += JdWebCaptureParser.WINDOW_ORDER_LIST_DATA_SOURCE to lastOrderListData
                }
                val parsed = JdWebCaptureParser.parseCapturedEntries(timeoutCaptures, nowMillis)
                val hasEmpty = JdWebCaptureParser.hasConfirmedEmptyOrderListEntries(timeoutCaptures) || lastEmptyDom
                if (parsed.isNotEmpty()) {
                    complete(InternalJdListResult.Captured(parsed, harvestPlatformCookiesIfStillValid(EcommerceSessionPlatform.JD, storedCookieMap)))
                } else if (JdWebCaptureParser.hasLoginExpiredErrorEntries(timeoutCaptures) || loginChallengeDetectedAt > 0L) {
                    complete(InternalJdListResult.NeedLogin("京东登录态已失效，请在账号管理中重新登录"))
                } else if (hasEmpty) {
                    complete(InternalJdListResult.Captured(emptyList(), harvestPlatformCookiesIfStillValid(EcommerceSessionPlatform.JD, storedCookieMap)))
                } else {
                    val bizErr = JdWebCaptureParser.extractBusinessErrorSummary(timeoutCaptures)
                    val diag = JdWebCaptureParser.buildCaptureDiagnostic(
                        captures = captures,
                        orderListDataLen = lastOrderListData.length,
                        domCards = lastDomCards,
                        activeTab = lastActiveTab,
                        pageHint = lastPageHint,
                    )
                    val detail = if (bizErr != null) "接口错误 $bizErr | $diag" else diag
                    complete(InternalJdListResult.Failure("京东订单页响应超时（$detail）"))
                }
            }
        }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchJdTrackDomOnMain(
        trackUrl: String,
        orderId: String,
    ): JdTrackEnrichment? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val hostActivity = foregroundActivityProvider()
                val webContext: Context = hostActivity ?: appContext
                val webView = runCatching { WebView(webContext) }.getOrNull() ?: run {
                    if (cont.isActive) cont.resume(null)
                    return@suspendCancellableCoroutine
                }

                configureHiddenWebView(webView, resolveJdUserAgent(webView))
                attachOrLayoutHiddenWebView(hostActivity, webView)

                val session = HiddenWebViewSession(webView, mainHandler, cont)
                fun postDelayedManaged(delayMs: Long, action: () -> Unit) = session.postDelayed(delayMs, action)
                fun complete(res: JdTrackEnrichment?) = session.complete(res)

                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    runCatching {
                        WebViewCompat.addDocumentStartJavaScript(
                            webView,
                            JD_TRACK_HOOK_JS,
                            JD_ALLOWED_ORIGINS,
                        )
                    }
                }

                var trackPollScheduled = false
                fun evaluateTrackOnce(view: WebView, allowRetry: Boolean) {
                    if (session.finished) return
                    view.evaluateJavascript(JD_TRACK_POLL_JS) { raw ->
                        if (session.finished) return@evaluateJavascript
                        val decoded = decodeJsStringValue(raw)
                        val result = runCatching {
                            val obj = JSONObject(decoded)
                            val capsArr = obj.optJSONArray("caps")
                            val payloads = if (capsArr != null) {
                                (0 until capsArr.length()).mapNotNull { capsArr.optString(it).takeIf(String::isNotBlank) }
                            } else {
                                emptyList()
                            }
                            val domText = obj.optString("dom")
                            JdWebCaptureParser.parseTrackPayloadsAndDom(
                                jsonPayloads = payloads,
                                rawDomEvalValue = JSONObject.quote(domText),
                                orderId = orderId,
                            )
                        }.getOrElse {
                            JdWebCaptureParser.parseTrackDom(raw, orderId)
                        }
                        if (result?.waybillNo != null || !allowRetry) {
                            complete(result)
                        } else {
                            // 首次轮询尚未拿到真实运单号时再给 orderTrackBusiness 一轮异步加载窗口
                            postDelayedManaged(2_600L) {
                                evaluateTrackOnce(view, allowRetry = false)
                            }
                        }
                    }
                }

                webView.webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                        if (!session.finished && view != null) {
                            view.evaluateJavascript(JD_TRACK_HOOK_JS, null)
                        }
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        if (session.finished) return
                        val lower = url.lowercase()
                        val isLoginRedirect = lower.contains("plogin") || lower.contains("passport.jd.com")
                        if (isLoginRedirect) return
                        if (!trackPollScheduled && (
                                lower.contains("deal_wuliu") ||
                                    lower.contains("/track") ||
                                    lower.contains("logistics") ||
                                    lower.contains("wuliu") ||
                                    lower.contains("/detail") ||
                                    lower.contains("/parcels") ||
                                    lower.contains("/multiple")
                                )
                        ) {
                            trackPollScheduled = true
                            postDelayedManaged(2_300L) {
                                evaluateTrackOnce(view, allowRetry = true)
                            }
                        }
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        return request.url?.scheme?.lowercase() !in setOf("https", "http", "about")
                    }
                }

                webView.loadUrl(trackUrl)
                postDelayedManaged(PER_ORDER_TRACK_TIMEOUT_MS - 500L) {
                    complete(null)
                }
            }
        }

    private fun mergeJdTrackEnrichment(
        base: ParcelRecord,
        enrichment: JdTrackEnrichment,
        nowMillis: Long,
    ): ParcelRecord {
        val resolvedTracking = enrichment.waybillNo ?: base.trackingNo
        val resolvedCarrier = enrichment.carrier ?: base.carrier
        val resolvedTrace = enrichment.latestTrace ?: base.latestTrace
        val resolvedPickup = base.pickupCode ?: enrichment.pickupCode
        val resolvedStation = base.station ?: enrichment.station
        val resolvedTime = parseFlexibleTimestamp(enrichment.latestTimeText, nowMillis) ?: base.updatedAt
        val (status, stage) = XiaomiExpressProvider.mapXiaomiStatusAndStage(
            rawStateCode = "",
            rawStateDesc = "",
            latestTrace = resolvedTrace,
            hasPickupCode = resolvedPickup != null,
        )
        return base.copy(
            // 保持确定性订单 ID (`jd_order_$orderId`)，由 ParcelMerger 一级匹配真实运单号并平滑吸附占位记录
            id = base.id,
            trackingNo = resolvedTracking,
            trackingTail = ParcelNormalizer.extractTrackingTail(resolvedTracking, base.trackingTail),
            carrier = resolvedCarrier,
            latestTrace = resolvedTrace,
            pickupCode = if (status == ParcelStatus.PICKED_UP) null else resolvedPickup,
            station = resolvedStation,
            status = status,
            deliveryStage = stage,
            updatedAt = maxOf(base.updatedAt, resolvedTime),
            pickupSource = if ((status != ParcelStatus.PICKED_UP && resolvedPickup != null) || resolvedStation != null) {
                ParcelSource.JD
            } else {
                base.pickupSource
            },
        )
    }

    private fun resolveJdUserAgent(webView: WebView): String =
        runCatching {
            webView.settings.userAgentString
                ?.replace("; wv", "")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: DEFAULT_MOBILE_CHROME_UA

    private fun hydrateJdCookiesIsolated(storedCookieMap: Map<String, String>) {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        cm.setAcceptCookie(true)

        val liveRoot = cm.getCookie("https://jd.com").orEmpty()
        val liveHome = cm.getCookie("https://home.m.jd.com").orEmpty()
        val liveTrade = cm.getCookie("https://trade.m.jd.com").orEmpty()
        // liveRoot 放在最后，确保 .jd.com 根域最新登录态（pt_key/pt_pin）始终优先于子域残留的旧 host-only Cookie
        val liveCombined = parseCookieHeaderMap("$liveTrade; $liveHome; $liveRoot")
        val sourceCookies = if (EcommerceSessionPlatform.JD.hasValidAuthCookies(liveCombined)) {
            liveCombined
        } else {
            storedCookieMap
        }
        if (sourceCookies.isEmpty()) return

        // 先清除各子域可能残留的旧版 host-only Cookie，避免与 .jd.com 根域形成双份冲突 Cookie 头
        val keysToPurge = LinkedHashSet<String>(sourceCookies.keys).apply {
            addAll(listOf("pt_key", "pt_pin", "thor", "pin"))
        }
        for (host in JD_COOKIE_HOSTS) {
            for (k in keysToPurge) {
                if (k.isBlank() || k.startsWith("__Host-", ignoreCase = true)) continue
                cm.setCookie(host, "$k=; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Secure")
            }
        }
        // 统一写入根域 .jd.com（SameSite=None; Secure），一次覆盖 trade.m.jd.com / api.m.jd.com / wqs.jd.com 且绝不重复
        for ((k, v) in sourceCookies) {
            if (k.isBlank() || v.isBlank() || k.startsWith("__Host-", ignoreCase = true)) continue
            cm.setCookie("https://jd.com", "$k=$v; Domain=.jd.com; Path=/; Secure; SameSite=None")
        }
        runCatching { cm.flush() }
    }

    companion object {
        // 直达京东 H5「待收货」页签（同时带 orderType 与 orderListType 兼容不同路由版本），避免加载「全部」历史已完成订单
        private const val JD_ORDER_CENTER_URL =
            "https://trade.m.jd.com/order/orderlist_jdm.shtml?orderType=waitReceipt&orderListType=waitReceipt&source=m_outer_jx_order"
        private const val LIST_TOTAL_TIMEOUT_MS = 34_000L
        private const val PER_ORDER_TRACK_TIMEOUT_MS = 9_000L
        private const val MAX_JD_ORDERS = 20
        private const val MAX_SCROLL_ROUNDS = 6
        private const val MAX_TRACK_ENRICH_COUNT = 12

        private val JD_ALLOWED_ORIGINS = setOf(
            "https://o.m.jd.com",
            "https://trade.m.jd.com",
            "https://wqs.jd.com",
            "https://wq.jd.com",
            "https://home.m.jd.com",
            "https://m.jd.com",
        )

        private const val JD_POLL_SNAPSHOT_JS = """
            (function(){
              var a = (window.__yuJdCaps || []).slice();
              if (window.name && window.name.charAt(0) === '[') {
                try {
                  var n = JSON.parse(window.name);
                  for (var i = 0; i < n.length; i++) a.push(n[i]);
                } catch(e) {}
              }
              var activeTab = '';
              try {
                var tabNames = ['全部', '待付款', '待收货', '已完成', '待评价', '已取消'];
                var candidates = document.querySelectorAll('[class*="cur"],[class*="active"],[class*="selected"],[aria-selected="true"]');
                var bestTabArea = 1e9;
                for (var j = 0; j < candidates.length; j++) {
                  var el = candidates[j];
                  if (!el || el.offsetParent === null) continue;
                  var r = el.getBoundingClientRect();
                  if (r.top < 0 || r.top > 240 || r.height < 12 || r.height > 80 || r.width < 16 || r.width > 180) continue;
                  var txt = (el.innerText || '').replace(/\s+/g, '');
                  if (!txt || txt.length > 10) continue;
                  for (var k = 0; k < tabNames.length; k++) {
                    if (txt.indexOf(tabNames[k]) === 0) {
                      var area = r.width * r.height;
                      if (area < bestTabArea) {
                        bestTabArea = area;
                        activeTab = txt;
                      }
                      break;
                    }
                  }
                }
              } catch(e) {}
              var listDataStr = '';
              try {
                if (typeof window.orderListData === 'string') {
                  listDataStr = window.orderListData;
                } else if (window.orderListData && typeof window.orderListData === 'object') {
                  listDataStr = JSON.stringify(window.orderListData);
                }
              } catch(e) {}
              var emptyDom = false;
              var domOrderCount = 0;
              var pageHint = '';
              try {
                var bodyTxt = document.body ? (document.body.innerText || '') : '';
                emptyDom = bodyTxt.indexOf('您暂时没有相关订单') >= 0 || bodyTxt.indexOf('暂无相关订单') >= 0;
                domOrderCount = document.querySelectorAll('[data-id],[class*="order_box"]').length;
                pageHint = bodyTxt.replace(/\s+/g, ' ').trim().slice(0, 80);
              } catch(e) {}
              return JSON.stringify({
                caps: a,
                orderListData: listDataStr,
                href: String(location.href || ''),
                activeTab: activeTab,
                emptyDom: emptyDom,
                domOrderCount: domOrderCount,
                pageHint: pageHint
              });
            })()
        """

        private val JD_TAP_ALL_TAB_JS = buildTapTopTabJs(
            label = "全部",
            maxTop = 240,
            maxHeight = 72,
            minWidth = 20,
            maxWidth = 160,
            exactOnly = true,
        )

        private val JD_TAP_WAIT_RECEIPT_JS = buildTapTopTabJs(
            label = "待收货",
            maxTop = 240,
            maxHeight = 72,
            minWidth = 24,
            maxWidth = 220,
            maxTotalLength = 10,
            requireNumericSuffix = false,
        )

        private val JD_COOKIE_HOSTS = listOf(
            "https://www.jd.com",
            "https://m.jd.com",
            "https://o.m.jd.com",
            "https://wqs.jd.com",
            "https://wq.jd.com",
            "https://trade.m.jd.com",
            "https://api.m.jd.com",
            "https://home.m.jd.com",
            "https://jingfen.jd.com",
        )

        /**
         * 构造京东 JSONP / XHR / fetch 网络响应拦截脚本：
         * 优先原地包装页面 JSONP callback（不改写 script.src 以免破坏 h5st 签名），并同步拦截 XHR / fetch。
         */
        private fun buildJdInterceptHookJs(
            guardFlag: String,
            capsInitJs: String,
            pushBodyJs: String,
            wrapPrefix: String,
            inPlaceFlag: String,
            xhrFilterExpr: String? = null,
            includeReqHint: Boolean = false,
        ): String {
            val reqHintHelper = if (includeReqHint) {
                """
                  function formatReqHint(body){
                    try {
                      if (!body) return '';
                      if (typeof body === 'string') return body.slice(0, 260);
                      if (typeof URLSearchParams !== 'undefined' && body instanceof URLSearchParams) return body.toString().slice(0, 260);
                    } catch(e) {}
                    return '';
                  }
                """.trimIndent()
            } else {
                ""
            }
            val xhrSendHead = if (includeReqHint) "var hint = formatReqHint(body);" else ""
            val xhrUrlLine = if (includeReqHint) {
                "var u = String(self.__yuUrl || ''); var tagged = hint ? (u + '#req=' + hint) : u;"
            } else {
                "var tagged = String(self.__yuUrl || '');"
            }
            val xhrConditionOpen = if (xhrFilterExpr != null) "if ($xhrFilterExpr) {" else ""
            val xhrConditionClose = if (xhrFilterExpr != null) "}" else ""
            val fetchHead = if (includeReqHint) {
                "var reqUrl = (typeof input === 'string') ? input : (input && input.url ? String(input.url) : ''); var hint = formatReqHint(init && init.body);"
            } else {
                "var reqUrl = (typeof input === 'string') ? input : (input && input.url ? String(input.url) : '');"
            }
            val fetchTagged = if (includeReqHint) {
                "var baseU = reqUrl || (r && r.url) || ''; var tagged = hint ? (baseU + '#req=' + hint) : baseU;"
            } else {
                "var tagged = reqUrl || (r && r.url) || '';"
            }
            return """
                (function(){
                  if (window.$guardFlag) return;
                  window.$guardFlag = true;
                  $capsInitJs
                  function pushCap(u, s){
                    try {
                      $pushBodyJs
                    } catch(e) {}
                  }
                  $reqHintHelper
                  function hookScriptUrl(v){
                    try {
                      var s = String(v || '');
                      var m = s.match(/([?&](?:callback|jsonp)=)([a-zA-Z0-9_.$]+)/);
                      if (m && m[2] && m[2].indexOf('$wrapPrefix') !== 0) {
                        var origName = m[2];
                        var existing = window[origName];
                        if (typeof existing === 'function') {
                          if (!existing.$inPlaceFlag) {
                            var inPlace = function(data){
                              try { pushCap(s, JSON.stringify(data)); } catch(e) {}
                              return existing.apply(this, arguments);
                            };
                            inPlace.$inPlaceFlag = true;
                            window[origName] = inPlace;
                          }
                          return v;
                        }
                        var wrapName = '$wrapPrefix' + origName.replace(/[^a-zA-Z0-9_]/g, '_');
                        if (!window[wrapName]) {
                          window[wrapName] = function(data){
                            try { pushCap(s, JSON.stringify(data)); } catch(e) {}
                            try {
                              var fn = window[origName];
                              if (typeof fn === 'function') return fn.apply(this, arguments);
                            } catch(e) {}
                          };
                        }
                        return s.replace(m[1] + origName, m[1] + wrapName);
                      }
                    } catch(e) {}
                    return v;
                  }
                  var origCreate = document.createElement.bind(document);
                  document.createElement = function(tag){
                    var el = origCreate(tag);
                    if (String(tag).toLowerCase() === 'script') {
                      var origSet = el.setAttribute.bind(el);
                      el.setAttribute = function(k, v){ if (k === 'src') { v = hookScriptUrl(v); } return origSet(k, v); };
                    }
                    return el;
                  };
                  try {
                    var desc = Object.getOwnPropertyDescriptor(HTMLScriptElement.prototype, 'src');
                    if (desc && desc.set) {
                      Object.defineProperty(HTMLScriptElement.prototype, 'src', {
                        get: function(){ return desc.get.call(this); },
                        set: function(v){ return desc.set.call(this, hookScriptUrl(v)); },
                        configurable: true
                      });
                    }
                  } catch(e) {}
                  var oo = XMLHttpRequest.prototype.open;
                  var os = XMLHttpRequest.prototype.send;
                  XMLHttpRequest.prototype.open = function(m, u){ this.__yuUrl = String(u || ''); return oo.apply(this, arguments); };
                  XMLHttpRequest.prototype.send = function(body){
                    var self = this;
                    $xhrSendHead
                    this.addEventListener('load', function(){
                      try {
                        $xhrUrlLine
                        $xhrConditionOpen
                        var respText = (!self.responseType || self.responseType === 'text')
                          ? self.responseText
                          : (self.response != null ? (typeof self.response === 'string' ? self.response : JSON.stringify(self.response)) : '');
                        pushCap(tagged, respText);
                        $xhrConditionClose
                      } catch(e) {}
                    });
                    return os.apply(this, arguments);
                  };
                  var of = window.fetch;
                  if (of) {
                    window.fetch = function(input, init){
                      $fetchHead
                      var p = of.apply(this, arguments);
                      if (p && p.then) {
                        p.then(function(r){
                          $fetchTagged
                          try { r.clone().text().then(function(t){ pushCap(tagged, t); }, function(){}); } catch(e) {}
                        }, function(){});
                      }
                      return p;
                    };
                  }
                })();
            """.trimIndent()
        }

        internal val JD_HOOK_JS = buildJdInterceptHookJs(
            guardFlag = "__yuJdHooked",
            capsInitJs = "window.__yuJdCaps = window.__yuJdCaps || [];",
            pushBodyJs = """
                var str = String(s || '');
                var url = String(u || '');
                if (!str) return;
                if (/sdk_version|beacon|monitor|uranus|userresearch/i.test(url)) return;
                var isListEndpoint = /order_list|common_order_list|newUserAllOrderList|wait4Delivery/i.test(url);
                if (!isListEndpoint && str.indexOf('orderList') < 0 && str.indexOf('errorCode') < 0 && str.indexOf('errorReason') < 0 && str.indexOf('notLogin') < 0) return;
                var entry = { u: url.slice(0, 600), b: str };
                if (window.__yuJdCaps.length < 60) window.__yuJdCaps.push(entry);
                var arr = [];
                if (window.name && window.name.charAt(0) === '[') { try { arr = JSON.parse(window.name); } catch(e){ arr = []; } }
                arr.push(entry);
                if (arr.length > 12) arr = arr.slice(arr.length - 12);
                window.name = JSON.stringify(arr);
            """.trimIndent(),
            wrapPrefix = "__yuJdWrap_",
            inPlaceFlag = "__yuWrapped",
            xhrFilterExpr = "!u || /order_list|common_order_list|newUserAllOrderList|wait4Delivery|api\\.m\\.jd\\.com|wq\\.jd\\.com/i.test(tagged)",
            includeReqHint = true,
        )

        /**
         * 二级物流页 (`deal_wuliu_jdm.shtml`) 钩子：同时捕获 `get_logistics_list_by_order_m` / `orderTrackBusiness` JSON，
         * 配合 DOM 文本兜底。
         */
        private val JD_TRACK_HOOK_JS = buildJdInterceptHookJs(
            guardFlag = "__yuJdTrackHooked",
            capsInitJs = "window.__yuJdTrackCaps = [];",
            pushBodyJs = """
                var str = String(s || '');
                if (!str) return;
                if (str.indexOf('carriageId') < 0 && str.indexOf('waybill') < 0 && str.indexOf('carrierInfos') < 0 && str.indexOf('orderMessageList') < 0 && str.indexOf('trackNodeVOList') < 0 && str.indexOf('orderTrack') < 0 && str.indexOf('trackList') < 0 && str.indexOf('checkCode') < 0) return;
                if (window.__yuJdTrackCaps.length < 20) window.__yuJdTrackCaps.push(str);
            """.trimIndent(),
            wrapPrefix = "__yuJdTrWrap_",
            inPlaceFlag = "__yuTrWrapped",
        )

        private const val JD_TRACK_POLL_JS = """
            (function(){
              return JSON.stringify({
                caps: window.__yuJdTrackCaps || [],
                dom: document.body ? document.body.innerText.slice(0, 18000) : ''
              });
            })()
        """
    }
}

class HiddenWebViewPddFetcher(
    private val appContext: Context,
    private val foregroundActivityProvider: () -> Activity? = { null },
) : PddWebOrderFetcher {

    private val mainHandler = Handler(Looper.getMainLooper())

    override suspend fun fetchOrders(
        storedCookieMap: Map<String, String>,
        nowMillis: Long,
        activeLocalTrackings: Set<String>,
        activeLocalOrderIds: Set<String>,
    ): WebOrderCaptureResult = HiddenWebViewSyncCoordinator.withForegroundYield(
        hasForegroundActivity = foregroundActivityProvider() != null,
    ) {
        val listOutcome = withTimeoutOrNull(LIST_TOTAL_TIMEOUT_MS) {
            capturePddOrderListOnMain(storedCookieMap, nowMillis)
        } ?: return@withForegroundYield WebOrderCaptureResult.Failure("拼多多订单页加载超时，请稍后重试")

        fun isTrackedLocally(rec: ParcelRecord): Boolean {
            val normNo = ParcelNormalizer.normalizeTrackingNo(rec.trackingNo)
            val recOrderId = rec.platformOrderId ?: rec.id
            return (normNo != null && normNo in activeLocalTrackings) ||
                rec.id in activeLocalOrderIds ||
                recOrderId in activeLocalOrderIds
        }

        when (listOutcome) {
            is InternalPddListResult.NeedLogin ->
                WebOrderCaptureResult.NeedLogin(listOutcome.message)
            is InternalPddListResult.Failure ->
                WebOrderCaptureResult.Failure(listOutcome.message)
            is InternalPddListResult.Captured -> {
                // 仅保留拼多多「运输中 / 派件中 / 待取件」活跃订单，以及本地原本在追踪中、最新刚签收的流转订单；
                // 彻底拦截未在本地追踪的历史已签收单与待发货单
                val wantedOrders = listOutcome.orders.filter { entry ->
                    entry.record.deliveryStage != DeliveryStage.UNSHIPPED &&
                        (entry.record.status != ParcelStatus.PICKED_UP || isTrackedLocally(entry.record))
                }

                // 将二级物流页查找预算仅用于活跃订单：
                // 1) 无单号的活跃订单（提取真实运单号与快递轨迹）；
                // 2) 未经子页签归类且轨迹文案模糊的顶层订单（核实是否其实已签收，既防历史混入又能驱动本地活跃单转已取）
                val lookupTargets = wantedOrders
                    .filter { entry ->
                        if (entry.record.status == ParcelStatus.PICKED_UP) return@filter false
                        val ambiguousUnclassified = !entry.fromWantedSubTab &&
                            entry.record.status != ParcelStatus.PENDING_PICKUP &&
                            entry.record.deliveryStage != DeliveryStage.DELIVERING
                        entry.needsExpressLookup || ambiguousUnclassified
                    }
                    .sortedByDescending { it.record.updatedAt }
                    .take(MAX_EXPRESS_LOOKUP_COUNT)
                    .map { it.orderSn }
                    .toSet()

                val finalRecords = mutableListOf<ParcelRecord>()
                var skippedExpress = 0

                for (entry in wantedOrders) {
                    val resolved = if (entry.orderSn in lookupTargets) {
                        val detail = withTimeoutOrNull(PER_ORDER_EXPRESS_TIMEOUT_MS) {
                            runCatching {
                                fetchPddExpressDetailOnMain(entry.orderLinkUrl)
                            }.getOrNull()
                        }
                        if (detail != null) {
                            mergePddExpressDetail(entry.record, detail, nowMillis)
                        } else {
                            skippedExpress++
                            entry.record
                        }
                    } else {
                        entry.record
                    }
                    // 若二级物流页核实该订单已签收：仅放行命中本地活跃追踪列表的记录（平滑流转至已取件），其余历史单坚决丢弃
                    if (resolved.status != ParcelStatus.PICKED_UP || isTrackedLocally(resolved)) {
                        finalRecords += resolved
                    }
                }

                WebOrderCaptureResult.Success(
                    parcels = finalRecords,
                    refreshedDomainCookies = listOutcome.refreshedCookies,
                    partialSkippedCount = skippedExpress,
                    listTruncated = listOutcome.listTruncated,
                )
            }
        }
    }

    private sealed class InternalPddListResult {
        data class Captured(
            val orders: List<PddCapturedOrder>,
            val refreshedCookies: Map<String, String>,
            val listTruncated: Boolean = false,
        ) : InternalPddListResult()

        data class NeedLogin(val message: String) : InternalPddListResult()
        data class Failure(val message: String) : InternalPddListResult()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun capturePddOrderListOnMain(
        storedCookieMap: Map<String, String>,
        nowMillis: Long,
    ): InternalPddListResult {
        // 先在 IO 线程读取 UA 并完成 Cookie 卫生回写，避免在主线程触发 IPC 与磁盘 flush 阻塞
        val ua = withContext(Dispatchers.IO) {
            hydratePddCookiesSafe(storedCookieMap)
            buildCleanPddUserAgent(appContext)
        }
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val hostActivity = foregroundActivityProvider()
                val webContext: Context = hostActivity ?: appContext
                val webView = runCatching { WebView(webContext) }.getOrElse { err ->
                    if (cont.isActive) {
                        cont.resume(InternalPddListResult.Failure("无法初始化拼多多隐藏浏览器：${err.message ?: "环境受限"}"))
                    }
                    return@suspendCancellableCoroutine
                }

                val captures = ArrayList<Pair<String, String>>()
                val tappedSubTabs = HashSet<String>()
                var collecting = false
                var redirectedToUnreceived = false
                var sawRawData = false
                var lastHref = ""

                configureHiddenWebView(webView, ua)
                attachOrLayoutHiddenWebView(hostActivity, webView)

            val session = HiddenWebViewSession(webView, mainHandler, cont)
            fun postDelayedManaged(delayMs: Long, action: () -> Unit) = session.postDelayed(delayMs, action)
            fun complete(res: InternalPddListResult) = session.complete(res)

            fun pollAndScroll(round: Int) {
                if (session.finished) return
                webView.evaluateJavascript(PDD_POLL_SNAPSHOT_JS) { raw ->
                    if (session.finished) return@evaluateJavascript
                    val snapshot = PddWebCaptureParser.decodePollSnapshot(raw)
                    if (snapshot.href.isNotBlank()) lastHref = snapshot.href

                    if (snapshot.rawDataJson.isNotBlank() &&
                        PddWebCaptureParser.looksRelevant(
                            PddWebCaptureParser.WINDOW_RAW_DATA_SOURCE,
                            snapshot.rawDataJson,
                        )
                    ) {
                        sawRawData = true
                        if (captures.none {
                                it.first == PddWebCaptureParser.WINDOW_RAW_DATA_SOURCE &&
                                    it.second == snapshot.rawDataJson
                            }
                        ) {
                            captures += PddWebCaptureParser.WINDOW_RAW_DATA_SOURCE to snapshot.rawDataJson
                        }
                    }

                    for ((u, b) in snapshot.captures) {
                        if (PddWebCaptureParser.looksRelevant(u, b) &&
                            captures.none { it.first == u && it.second == b }
                        ) {
                            captures += u to b
                        }
                    }

                    if (PddWebCaptureParser.hasAuthExpiredError(captures)) {
                        complete(InternalPddListResult.NeedLogin("拼多多登录态已失效，请在账号管理中重新登录"))
                        return@evaluateJavascript
                    }

                    val parsed = runCatching {
                        PddWebCaptureParser.parseCapturedOrders(captures, nowMillis)
                    }.getOrElse { err ->
                        if (err is EcommerceSessionExpiredException) {
                            complete(InternalPddListResult.NeedLogin(err.message ?: "拼多多会话已失效"))
                            return@evaluateJavascript
                        }
                        emptyList()
                    }

                    val activeCount = parsed.count {
                        it.record.status != ParcelStatus.PICKED_UP &&
                            it.record.deliveryStage != DeliveryStage.UNSHIPPED
                    }
                    val nextSubTab = PDD_UNRECEIVED_SUB_TABS.firstOrNull { tab ->
                        tab in snapshot.availableSubTabs && tab !in tappedSubTabs
                    }
                    val hasStructuredAuthResp = captures.any { (u, b) ->
                        (u.startsWith(PddWebCaptureParser.WINDOW_RAW_DATA_SOURCE) ||
                            u.contains("query_unreceived_tabs_express_orders", ignoreCase = true) ||
                            u.contains("order_list", ignoreCase = true)) &&
                            PddWebCaptureParser.authenticatedOrderCount(b) != null
                    }

                    // 严格停留在「待收货」(type=3) 并依次扫描「运输中 / 派件中 / 待取件」三类子页签，不点击「待发货」「已签收」或「全部」
                    val finishedUnreceivedTabs = nextSubTab == null &&
                        ((hasStructuredAuthResp && round >= 2) || (activeCount > 0 && round >= 2))
                    if (activeCount >= MAX_PDD_ORDERS ||
                        finishedUnreceivedTabs ||
                        round >= MAX_SCROLL_ROUNDS
                    ) {
                        if (parsed.isEmpty() && !hasStructuredAuthResp) {
                            val pathHint = lastHref.substringBefore('?').takeLast(28).ifBlank { "-" }
                            complete(
                                InternalPddListResult.Failure(
                                    "拼多多待收货页面未返回有效订单数据（rawData=$sawRawData，捕获=${captures.size}，path=$pathHint）"
                                )
                            )
                        } else {
                            val truncated = activeCount >= MAX_PDD_ORDERS || nextSubTab != null
                            complete(
                                InternalPddListResult.Captured(
                                    orders = parsed,
                                    refreshedCookies = harvestPlatformCookiesIfStillValid(
                                        EcommerceSessionPlatform.PDD,
                                        storedCookieMap,
                                    ),
                                    listTruncated = truncated,
                                )
                            )
                        }
                        return@evaluateJavascript
                    }

                    val onOrdersList = lastHref.contains("orders.html", ignoreCase = true)
                    val onUnreceivedTab = lastHref.contains("type=3", ignoreCase = true)
                    if (round == 1 && onOrdersList && !onUnreceivedTab) {
                        webView.evaluateJavascript(PDD_TAP_RECEIVING_TAB_JS, null)
                    } else if (nextSubTab != null) {
                        // 依次点击「待收货」下的「运输中」「派件中」「待取件」子页签，确保懒加载接口也能全部捕获
                        tappedSubTabs += nextSubTab
                        webView.evaluateJavascript(buildTapPddSubTabJs(nextSubTab), null)
                    }
                    webView.evaluateJavascript(PDD_TAP_MORE_JS, null)
                    swipeUpHiddenWebView(webView)

                    postDelayedManaged(2_100L) {
                        pollAndScroll(round + 1)
                    }
                }
            }

            webView.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    if (!session.finished && view != null) {
                        view.evaluateJavascript(PDD_HOOK_JS, null)
                    }
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (session.finished) return
                    lastHref = url
                    val lower = url.lowercase()
                    val isRealLoginPage = lower.contains("login.html") ||
                        lower.contains("passport") ||
                        lower.contains("/login") ||
                        lower.contains("login?")
                    if (isRealLoginPage) {
                        complete(InternalPddListResult.NeedLogin("拼多多登录已失效，请在账号管理中重新登录"))
                        return
                    }
                    if (lower.contains("orders.html") && !lower.contains("type=3") && !redirectedToUnreceived && !collecting) {
                        redirectedToUnreceived = true
                        view.loadUrl(PDD_ORDERS_PAGE_URL)
                        return
                    }
                    if (lower.contains("order") && !lower.contains("proxy") && !collecting) {
                        collecting = true
                        postDelayedManaged(3_000L) {
                            pollAndScroll(round = 1)
                        }
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    // 严禁拼多多跳出到 pinduoduo:// / xunmeng:// App Deep Link
                    return request.url?.scheme?.lowercase() !in setOf("https", "http", "about")
                }
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(
                        webView,
                        PDD_HOOK_JS,
                        PDD_ALLOWED_ORIGINS,
                    )
                }
            }

            webView.loadUrl(PDD_ORDERS_PAGE_URL)

            postDelayedManaged(32_000L) {
                val parsed = runCatching {
                    PddWebCaptureParser.parseCapturedOrders(captures, nowMillis)
                }.getOrDefault(emptyList())
                val hasAuthZero = captures.any { (_, b) ->
                    PddWebCaptureParser.authenticatedOrderCount(b) == 0
                }
                if (parsed.isNotEmpty()) {
                    complete(
                        InternalPddListResult.Captured(
                            orders = parsed,
                            refreshedCookies = harvestPlatformCookiesIfStillValid(
                                EcommerceSessionPlatform.PDD,
                                storedCookieMap,
                            ),
                            listTruncated = true,
                        )
                    )
                } else if (PddWebCaptureParser.hasAuthExpiredError(captures)) {
                    complete(InternalPddListResult.NeedLogin("拼多多会话已失效，请重新登录"))
                } else if (hasAuthZero) {
                    complete(
                        InternalPddListResult.Captured(
                            orders = emptyList(),
                            refreshedCookies = harvestPlatformCookiesIfStillValid(
                                EcommerceSessionPlatform.PDD,
                                storedCookieMap,
                            ),
                            listTruncated = false,
                        )
                    )
                } else {
                    complete(
                        InternalPddListResult.Failure(
                            "拼多多订单页加载超时（未捕获到待收货订单数据，rawData=$sawRawData，捕获=${captures.size}）"
                        )
                    )
                }
            }
        }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchPddExpressDetailOnMain(
        orderLinkUrl: String,
    ): PddExpressDetail? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val hostActivity = foregroundActivityProvider()
            val webContext: Context = hostActivity ?: appContext
            val webView = runCatching { WebView(webContext) }.getOrNull() ?: run {
                if (cont.isActive) cont.resume(null)
                return@suspendCancellableCoroutine
            }

            var pollingStarted = false
            var currentPageUrl = ""

            configureHiddenWebView(webView, buildCleanPddUserAgent(webContext))
            attachOrLayoutHiddenWebView(hostActivity, webView)

            val session = HiddenWebViewSession(webView, mainHandler, cont)
            fun postDelayedManaged(delayMs: Long, action: () -> Unit) = session.postDelayed(delayMs, action)
            fun complete(res: PddExpressDetail?) = session.complete(res)

            fun pollExpressPage(round: Int) {
                if (session.finished) return
                val curUrl = webView.url ?: currentPageUrl
                val onOrderPage = curUrl.contains("order.html", ignoreCase = true) ||
                    curUrl.contains("orders.html", ignoreCase = true) ||
                    curUrl.isBlank()
                // 仅在订单页时点击「查看物流」，一旦跳入 goods_express.html 立即停止点击，避免误触进入客服聊天页
                if (onOrderPage && round <= 2) {
                    webView.evaluateJavascript(PDD_CLICK_VIEW_LOGISTICS_JS, null)
                }

                webView.evaluateJavascript(
                    "(function(){return document.body?document.body.innerText.slice(0,24000):'';})()"
                ) { domValue ->
                    if (session.finished) return@evaluateJavascript
                    val latestUrl = webView.url ?: curUrl
                    val detail = PddWebCaptureParser.parseExpressPageResult(latestUrl, domValue)
                    val onExpressPage = latestUrl.contains("goods_express", ignoreCase = true)
                    if (detail != null && (detail.trackingNo != null || (onExpressPage && detail.latestTrace != null))) {
                        complete(detail)
                        return@evaluateJavascript
                    }
                    if (round >= 4) {
                        complete(detail)
                    } else {
                        postDelayedManaged(1_800L) { pollExpressPage(round + 1) }
                    }
                }
            }

            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (session.finished) return
                    currentPageUrl = url
                    val lower = url.lowercase()
                    if (lower.contains("login.html") || lower.contains("passport") || lower.contains("/login")) {
                        complete(null)
                        return
                    }
                    if (!pollingStarted && (lower.contains("order") || lower.contains("goods_express"))) {
                        pollingStarted = true
                        postDelayedManaged(1_800L) { pollExpressPage(round = 1) }
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    return request.url?.scheme?.lowercase() !in setOf("https", "http", "about")
                }
            }

            webView.loadUrl(orderLinkUrl)
            postDelayedManaged(PER_ORDER_EXPRESS_TIMEOUT_MS - 500L) {
                complete(null)
            }
        }
    }

    private fun mergePddExpressDetail(
        base: ParcelRecord,
        detail: PddExpressDetail,
        nowMillis: Long,
    ): ParcelRecord {
        val resolvedTracking = detail.trackingNo ?: base.trackingNo
        val resolvedCarrier = detail.carrier ?: base.carrier
        val resolvedTrace = detail.latestTrace ?: base.latestTrace
        val resolvedTime = parseFlexibleTimestamp(detail.latestTimeText, nowMillis) ?: base.updatedAt
        // 仅当拼多多「待取件」子页签已明确判定为待取件时，才豁免「菜鸟驿站代签」字样；
        // 对普通在途/未归类订单，物流详情页出现「已签收 / 签收人 / 代签收」一律视为已签收并丢弃
        val isStationProxySign = base.status == ParcelStatus.PENDING_PICKUP &&
            resolvedTrace != null &&
            (resolvedTrace.contains("驿站") ||
                resolvedTrace.contains("代收") ||
                resolvedTrace.contains("快递柜") ||
                resolvedTrace.contains("丰巢") ||
                resolvedTrace.contains("菜鸟") ||
                resolvedTrace.contains("兔喜") ||
                resolvedTrace.contains("自提")) &&
            !resolvedTrace.contains("已取件") &&
            !resolvedTrace.contains("本人签收")
        val isSigned = !isStationProxySign && (
            detail.signedInDom || (resolvedTrace != null && containsPddSignedKeyword(resolvedTrace))
            )
        val resolvedPickup = if (isSigned) null else (base.pickupCode ?: detail.pickupCode)
        val resolvedStation = base.station ?: detail.station

        val (status, stage) = when {
            isSigned -> ParcelStatus.PICKED_UP to DeliveryStage.SIGNED
            base.status == ParcelStatus.PENDING_PICKUP || resolvedPickup != null ->
                ParcelStatus.PENDING_PICKUP to DeliveryStage.ARRIVED_STATION
            else -> {
                val (mappedStatus, mappedStage) = XiaomiExpressProvider.mapXiaomiStatusAndStage(
                    rawStateCode = "",
                    rawStateDesc = "",
                    latestTrace = resolvedTrace,
                    hasPickupCode = false,
                )
                val finalStage = if (base.deliveryStage != null && base.deliveryStage.rank > mappedStage.rank) {
                    base.deliveryStage
                } else {
                    mappedStage
                }
                mappedStatus to finalStage
            }
        }

        return base.copy(
            // 保持原 id 以便 ParcelMerger 按确定性订单 ID 或真实运单号平滑升级合并
            trackingNo = resolvedTracking,
            trackingTail = ParcelNormalizer.extractTrackingTail(resolvedTracking, base.trackingTail),
            carrier = resolvedCarrier,
            latestTrace = resolvedTrace,
            pickupCode = resolvedPickup,
            station = resolvedStation,
            status = status,
            deliveryStage = stage,
            updatedAt = maxOf(base.updatedAt, resolvedTime),
            pickupSource = if (resolvedPickup != null || resolvedStation != null) ParcelSource.PDD else base.pickupSource,
        )
    }

    /**
     * 拼多多 Cookie 卫生回写（与 IdentityWebCookieSync 规则完全对齐）：
     * - 绝不向 `.yangkeduo.com` 写入冲突 `PDDAccessToken`；
     * - 实时优先：若 `mobile.yangkeduo.com` 已持有效 `PDDAccessToken` 则直接复用并镜像至 `.pinduoduo.com`；
     * - 冷启动仅向 host-only `https://mobile.yangkeduo.com` 回写并镜像至 `https://api.pinduoduo.com`。
     */
    private fun hydratePddCookiesSafe(storedCookieMap: Map<String, String>) {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        cm.setAcceptCookie(true)

        val liveMobileRaw = cm.getCookie("https://mobile.yangkeduo.com").orEmpty()
        val liveRootRaw = cm.getCookie("https://yangkeduo.com").orEmpty()

        val mobileEntries = parseCookieHeaderEntries(liveMobileRaw)
        val rootToken = parseCookieHeaderEntries(liveRootRaw).firstOrNull { it.first == "PDDAccessToken" }?.second
        val mobileTokens = mobileEntries.filter { it.first == "PDDAccessToken" }.map { it.second }.distinct()

        if (mobileTokens.size > 1 && rootToken != null && rootToken in mobileTokens) {
            cm.setCookie(
                "https://yangkeduo.com",
                "PDDAccessToken=; Domain=.yangkeduo.com; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure",
            )
            cm.setCookie(
                "https://yangkeduo.com",
                "PDDAccessToken=; Domain=.yangkeduo.com; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure; SameSite=None",
            )
        }

        val liveMerged = parseCookieHeaderMap("$liveRootRaw; $liveMobileRaw")
        val effective = if (!liveMerged["PDDAccessToken"].isNullOrBlank()) {
            liveMerged
        } else {
            for ((k, v) in storedCookieMap) {
                if (k.isBlank() || v.isBlank()) continue
                cm.setCookie("https://mobile.yangkeduo.com", "$k=$v; Path=/; Secure; SameSite=None")
            }
            storedCookieMap
        }

        for (key in listOf("PDDAccessToken", "pdd_user_id", "pdd_user_uin", "api_uid", "ua", "ETag")) {
            val value = effective[key]?.takeIf(String::isNotBlank) ?: continue
            cm.setCookie(
                "https://api.pinduoduo.com",
                "$key=$value; Domain=.pinduoduo.com; Path=/; Secure; SameSite=None",
            )
        }
        runCatching { cm.flush() }
    }

    private fun buildCleanPddUserAgent(context: Context): String =
        runCatching {
            WebSettings.getDefaultUserAgent(context)
                .replace("; wv", "")
                .replace("Version/4.0 ", "")
        }.getOrDefault(DEFAULT_MOBILE_CHROME_UA)

    companion object {
        // 拼多多 H5 官方 PATH_TYPE：0=全部, 1=待付款, 2=待发货, 3=待收货, 4=待评价, 5=待分享
        // 直达「待收货」(type=3)，避免落入待评价(type=4)或全部(type=0)历史已完成订单
        private const val PDD_ORDERS_PAGE_URL = "https://mobile.yangkeduo.com/orders.html?type=3"
        private const val LIST_TOTAL_TIMEOUT_MS = 38_000L
        private const val PER_ORDER_EXPRESS_TIMEOUT_MS = 9_500L
        private const val MAX_PDD_ORDERS = 20
        private const val MAX_SCROLL_ROUNDS = 6
        private const val MAX_EXPRESS_LOOKUP_COUNT = 8
        private val PDD_UNRECEIVED_SUB_TABS = listOf("运输中", "派件中", "待取件")

        private val PDD_ALLOWED_ORIGINS = setOf(
            "https://mobile.yangkeduo.com",
            "https://yangkeduo.com",
            "https://pinduoduo.com",
            "https://mobile.pinduoduo.com",
            "https://api.pinduoduo.com",
        )

        internal const val PDD_HOOK_JS = """
            (function(){
              if (window.__yuPddHooked) return;
              window.__yuPddHooked = true;
              window.__yuPddCaps = window.__yuPddCaps || [];
              function pushCap(u, s){
                try {
                  var body = String(s || '');
                  if (!body) return;
                  var item = {u: String(u || '').slice(0, 320), b: body};
                  window.__yuPddCaps.push(item);
                  if (window.__yuPddCaps.length > 160) window.__yuPddCaps = window.__yuPddCaps.slice(window.__yuPddCaps.length - 160);
                  var arr = [];
                  if (window.name && window.name.charAt(0) === '[') { try { arr = JSON.parse(window.name); } catch(e){ arr = []; } }
                  arr.push(item);
                  if (arr.length > 160) arr = arr.slice(arr.length - 160);
                  window.name = JSON.stringify(arr);
                } catch(e) {}
              }
              var urlRe = /proxy\/api|aristotle\/|order_list|unreceived|express_order|yangkeduo|pinduoduo/i;
              var oo = XMLHttpRequest.prototype.open;
              var os = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function(m, u){ this.__yuUrl = u; return oo.apply(this, arguments); };
              XMLHttpRequest.prototype.send = function(){
                var self = this;
                if (self.__yuUrl && urlRe.test(String(self.__yuUrl))) {
                  this.addEventListener('load', function(){ try { pushCap(self.__yuUrl, self.responseText); } catch(e) {} });
                }
                return os.apply(this, arguments);
              };
              var of = window.fetch;
              if (of) {
                window.fetch = function(input, init){
                  var url = (typeof input === 'string') ? input : (input && input.url) || '';
                  var p = of.apply(this, arguments);
                  if (p && p.then && urlRe.test(url)) {
                    p.then(function(r){
                      try { r.clone().text().then(function(t){ pushCap(url, t); }); } catch(e) {}
                    });
                  }
                  return p;
                };
              }
            })();
        """

        internal const val PDD_POLL_SNAPSHOT_JS = """
            (function(){
              var caps = [];
              try {
                if (Array.isArray(window.__yuPddCaps) && window.__yuPddCaps.length) {
                  caps = caps.concat(window.__yuPddCaps);
                  window.__yuPddCaps = [];
                }
              } catch(e) {}
              try {
                var s = window.name || '';
                if (s && s.charAt(0) === '[') {
                  var arr = JSON.parse(s);
                  if (Array.isArray(arr) && arr.length) caps = caps.concat(arr);
                  window.name = '';
                }
              } catch(e) {}

              var rawDataStr = '';
              try {
                var extracted = {};
                var hasExtracted = false;
                var extraIdx = 0;
                var targetKeys = {
                  orders:1, initOrders:1, orderList:1, order_list:1,
                  expressOrdersList:1, express_orders_list:1,
                  tabList:1, tab_list:1, tabListV2:1, tab_list_v2:1,
                  mergedTabList:1, merged_tab_list:1,
                  expressTab:1, express_tab:1, unreceivedTabs:1, unreceived_tabs:1
                };
                var skipKeys = {
                  goods_list:1, goodsList:1, recommend_list:1, recommendList:1,
                  recGoodsList:1, mallList:1, banners:1, userInfo:1, user_info:1
                };
                var visited = [];
                function walk(obj, depth) {
                  if (!obj || typeof obj !== 'object' || depth <= 0) return;
                  if (visited.indexOf(obj) >= 0) return;
                  visited.push(obj);
                  if (Array.isArray(obj)) return;
                  var keys = Object.keys(obj);
                  for (var i = 0; i < keys.length; i++) {
                    var k = keys[i];
                    if (skipKeys[k]) continue;
                    var v;
                    try { v = obj[k]; } catch(e) { continue; }
                    if (!v || typeof v !== 'object') continue;
                    if (targetKeys[k]) {
                      if (!extracted[k]) {
                        extracted[k] = v;
                      } else {
                        var box = {};
                        box[k] = v;
                        extracted['extra_' + (++extraIdx)] = box;
                      }
                      hasExtracted = true;
                    } else if (!Array.isArray(v)) {
                      walk(v, depth - 1);
                    }
                  }
                }
                if (window.rawData && typeof window.rawData === 'object') walk(window.rawData, 6);
                if (!hasExtracted && window.__INITIAL_STATE__ && typeof window.__INITIAL_STATE__ === 'object') walk(window.__INITIAL_STATE__, 6);
                if (!hasExtracted && window.__PRELOADED_STATE__ && typeof window.__PRELOADED_STATE__ === 'object') walk(window.__PRELOADED_STATE__, 6);
                if (hasExtracted) {
                  var json = '';
                  try {
                    json = JSON.stringify(extracted);
                  } catch(e) {
                    var seenJson = [];
                    json = JSON.stringify(extracted, function(key, val) {
                      if (val && typeof val === 'object') {
                        if (seenJson.indexOf(val) >= 0) return undefined;
                        seenJson.push(val);
                      }
                      return val;
                    });
                  }
                  if (json && json.length <= 360000) rawDataStr = json;
                }
              } catch(e) {}

              var subTabs = [];
              try {
                var targets = ['运输中', '派件中', '待取件'];
                var els = document.querySelectorAll('div,span,button,a,li');
                for (var i = 0; i < els.length; i++) {
                  var el = els[i];
                  if (!el || el.offsetParent === null) continue;
                  var r = el.getBoundingClientRect();
                  if (r.top < 0 || r.top > 360 || r.height < 12 || r.height > 68 || r.width < 24 || r.width > 200) continue;
                  var t = (el.innerText || '').replace(/\s+/g, '');
                  for (var j = 0; j < targets.length; j++) {
                    var kw = targets[j];
                    if (subTabs.indexOf(kw) < 0 && t.indexOf(kw) === 0 && t.length <= kw.length + 6) {
                      var rest = t.slice(kw.length).replace(/[()（）\d+]/g, '');
                      if (rest.length === 0) subTabs.push(kw);
                    }
                  }
                }
              } catch(e) {}

              return JSON.stringify({
                caps: caps,
                rawData: rawDataStr,
                href: String(window.location ? window.location.href : ''),
                subTabs: subTabs
              });
            })()
        """

        private fun buildTapPddSubTabJs(label: String): String = buildTapTopTabJs(
            label = label,
            maxTop = 360,
            maxHeight = 68,
            minWidth = 24,
            maxWidth = 200,
            maxTotalLength = label.length + 6,
            requireNumericSuffix = true,
        )

        private val PDD_TAP_RECEIVING_TAB_JS = buildTapTopTabJs(
            label = "待收货",
            maxTop = 240,
            maxHeight = 68,
            minWidth = 0,
            maxWidth = 9999,
            maxTotalLength = 24,
            requireNumericSuffix = true,
        )

        private const val PDD_TAP_MORE_JS = """
            (function(){
              try {
                var els = document.querySelectorAll('div,span,button,a');
                for (var i = 0; i < els.length; i++) {
                  var t = (els[i].innerText || '').trim();
                  if (t === '加载更多' || t === '查看更多' || t === '下一页' || t === '查看全部') {
                    els[i].click();
                    return true;
                  }
                }
              } catch(e) {}
              return false;
            })()
        """

        private const val PDD_CLICK_VIEW_LOGISTICS_JS = """
            (function(){
              try {
                var els = document.querySelectorAll('div,span,button,a');
                var best = null;
                for (var i = 0; i < els.length; i++) {
                  var t = (els[i].innerText || '').trim();
                  var r = els[i].getBoundingClientRect();
                  if ((t === '查看物流' || t === '查物流' || t === '物流详情' || t === '物流信息' ||
                       (t.indexOf('物流') >= 0 && t.length <= 12)) && r.height > 0 && r.width > 0) {
                    if (!best || r.height < best.getBoundingClientRect().height) best = els[i];
                  }
                }
                if (best) {
                  best.scrollIntoView();
                  best.click();
                  return true;
                }
              } catch(e) {}
              return false;
            })()
        """
    }
}

// ============================================================================
// 四、隐藏 WebView 公共基础方法
// ============================================================================

@SuppressLint("SetJavaScriptEnabled")
private fun configureHiddenWebView(webView: WebView, userAgent: String) {
    webView.setBackgroundColor(0x00000000)
    webView.alpha = 0.01f
    webView.isFocusable = false
    webView.isFocusableInTouchMode = false
    webView.isClickable = false
    webView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        @Suppress("DEPRECATION")
        databaseEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        useWideViewPort = true
        loadWithOverviewMode = true
        // 隐藏捕获页只读取接口 JSON 与 DOM 文本/URL，禁载网络图片可大幅减轻主线程解码与 GPU 合成负担
        loadsImagesAutomatically = false
        blockNetworkImage = true
        userAgentString = userAgent
    }
    runCatching {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)
    }
}

private fun attachOrLayoutHiddenWebView(hostActivity: Activity?, webView: WebView) {
    val decor = runCatching { hostActivity?.window?.decorView as? ViewGroup }.getOrNull()
    if (decor != null) {
        runCatching {
            decor.addView(
                webView,
                0,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            return
        }
    }
    // 后台无窗口时执行离屏测量与布局，确保虚拟列表与视口尺寸可用
    val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
    val hSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
    webView.measure(wSpec, hSpec)
    webView.layout(0, 0, 1080, 1920)
}

private fun detachHiddenWebView(webView: WebView) {
    runCatching { webView.stopLoading() }
    runCatching { (webView.parent as? ViewGroup)?.removeView(webView) }
    runCatching { webView.destroy() }
}

private fun swipeUpHiddenWebView(webView: WebView) {
    val width = (webView.width.takeIf { it > 0 } ?: 1080).toFloat()
    val height = (webView.height.takeIf { it > 0 } ?: 1920).toFloat()
    val x = width / 2f
    val downTime = SystemClock.uptimeMillis()
    val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, height * 0.88f, 0)
    try {
        webView.dispatchTouchEvent(down)
        var t = downTime
        for (i in 1..7) {
            t += 28L
            val move = MotionEvent.obtain(
                downTime,
                t,
                MotionEvent.ACTION_MOVE,
                x,
                height * 0.88f - height * 0.11f * i,
                0,
            )
            try {
                webView.dispatchTouchEvent(move)
            } finally {
                move.recycle()
            }
        }
        val up = MotionEvent.obtain(downTime, t + 28L, MotionEvent.ACTION_UP, x, height * 0.10f, 0)
        try {
            webView.dispatchTouchEvent(up)
        } finally {
            up.recycle()
        }
    } finally {
        down.recycle()
    }
}

private class HiddenWebViewSession<T>(
    private val webView: WebView,
    private val mainHandler: Handler,
    private val cont: CancellableContinuation<T>,
) {
    private val pendingRunnables = ArrayList<Runnable>()
    var finished: Boolean = false
        private set

    init {
        cont.invokeOnCancellation {
            mainHandler.post {
                finished = true
                cleanup()
            }
        }
    }

    fun postDelayed(delayMs: Long, action: () -> Unit) {
        val r = Runnable { if (!finished) action() }
        pendingRunnables += r
        mainHandler.postDelayed(r, delayMs)
    }

    fun complete(result: T) {
        if (finished) return
        finished = true
        cleanup()
        if (cont.isActive) cont.resume(result)
    }

    private fun cleanup() {
        pendingRunnables.forEach(mainHandler::removeCallbacks)
        pendingRunnables.clear()
        detachHiddenWebView(webView)
    }
}

private fun harvestPlatformCookiesIfStillValid(
    platform: EcommerceSessionPlatform,
    storedCookieMap: Map<String, String>,
): Map<String, String> {
    val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return emptyMap()
    val harvested = LinkedHashMap<String, String>()
    val merged = LinkedHashMap<String, String>()
    for (host in platform.cookieHarvestHosts) {
        val raw = cm.getCookie("https://$host")?.takeIf(String::isNotBlank) ?: continue
        harvested[host] = raw
        merged.putAll(parseCookieHeaderMap(raw))
    }
    if (platform.hasValidAuthCookies(storedCookieMap) && !platform.hasValidAuthCookies(merged)) {
        return emptyMap()
    }
    return if (platform.hasValidAuthCookies(merged)) harvested else emptyMap()
}

private fun buildTapTopTabJs(
    label: String,
    maxTop: Int,
    maxHeight: Int,
    minWidth: Int,
    maxWidth: Int,
    exactOnly: Boolean = false,
    maxTotalLength: Int = label.length + 6,
    requireNumericSuffix: Boolean = false,
): String {
    val quoted = JSONObject.quote(label)
    val matchExpr = when {
        exactOnly -> "t === kw"
        requireNumericSuffix ->
            "t.indexOf(kw) === 0 && t.length <= $maxTotalLength && t.slice(kw.length).replace(/[()（）\\d+]/g, '').length === 0"
        else ->
            "t === kw || (t.indexOf(kw) === 0 && t.length <= $maxTotalLength)"
    }
    return """
        (function(){
          try {
            var kw = $quoted;
            var els = document.querySelectorAll('div,span,button,a,li');
            var best = null;
            var bestArea = 1e9;
            for (var i = 0; i < els.length; i++) {
              var el = els[i];
              if (!el || el.offsetParent === null) continue;
              var r = el.getBoundingClientRect();
              if (r.top < 0 || r.top > $maxTop || r.height < 12 || r.height > $maxHeight || r.width < $minWidth || r.width > $maxWidth) continue;
              var t = (el.innerText || '').replace(/\s+/g, '');
              if ($matchExpr) {
                var area = r.width * r.height;
                if (area < bestArea) { best = el; bestArea = area; }
              }
            }
            if (best) { best.click(); return true; }
          } catch(e) {}
          return false;
        })()
    """.trimIndent()
}
