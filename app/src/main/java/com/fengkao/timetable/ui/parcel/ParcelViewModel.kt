package com.fengkao.timetable.ui.parcel

import android.app.Application
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInbox
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fengkao.timetable.TimetableApp
import com.fengkao.timetable.data.parcel.EcommerceSessionPlatform
import com.fengkao.timetable.data.parcel.HiddenWebViewJdFetcher
import com.fengkao.timetable.data.parcel.HiddenWebViewPddFetcher
import com.fengkao.timetable.data.parcel.IdentityCodePrefs
import com.fengkao.timetable.data.parcel.IdentityPlatform
import com.fengkao.timetable.data.parcel.JdSessionProvider
import com.fengkao.timetable.data.parcel.ParcelAccount
import com.fengkao.timetable.data.parcel.ParcelBatchSyncReport
import com.fengkao.timetable.data.parcel.ParcelRecord
import com.fengkao.timetable.data.parcel.ParcelRefreshTime
import com.fengkao.timetable.data.parcel.ParcelRepository
import com.fengkao.timetable.data.parcel.ParcelSource
import com.fengkao.timetable.data.parcel.ParcelStatus
import com.fengkao.timetable.data.parcel.ParcelSyncLog
import com.fengkao.timetable.data.parcel.ParcelSyncScheduler
import com.fengkao.timetable.data.parcel.PddSessionProvider
import com.fengkao.timetable.data.parcel.TaobaoSessionProvider
import com.fengkao.timetable.data.parcel.WebSessionVaultManager
import com.fengkao.timetable.data.parcel.XiaomiExpressProvider
import com.fengkao.timetable.data.parcel.XiaomiQrLoginTicket
import com.fengkao.timetable.data.parcel.XiaomiQrPollState
import com.fengkao.timetable.data.parcel.parseCookieHeaderEntries
import com.fengkao.timetable.data.parcel.parseCookieHeaderMap
import com.fengkao.timetable.ui.water.ServiceTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 校园快递首页两态 Tab（仅保留待取件与已取件，全部平台在途/订单统一收敛至「订单」页）。
 */
enum class ParcelTab(val label: String) {
    PENDING_PICKUP("待取件"),
    PICKED_UP("已取件"),
}

/**
 * 订单页平台分组枚举（按电商平台优先归类，避免同运单在电商源与小米全网源重复出现）。
 */
enum class OrderPlatformGroup(
    val label: String,
) {
    TAOBAO("淘宝"),
    JD("京东"),
    PDD("拼多多"),
    XIAOMI("小米快递");

    val badgeIcon: ImageVector?
        get() = if (this == XIAOMI) Icons.Rounded.AllInbox else null

    val serviceTone: ServiceTone
        get() = when (this) {
            TAOBAO -> ServiceTone.Amber
            JD -> ServiceTone.Indigo
            PDD -> ServiceTone.Coral
            XIAOMI -> ServiceTone.Blue
        }

    val ecommercePlatform: EcommerceSessionPlatform?
        get() = when (this) {
            TAOBAO -> EcommerceSessionPlatform.TAOBAO
            JD -> EcommerceSessionPlatform.JD
            PDD -> EcommerceSessionPlatform.PDD
            XIAOMI -> null
        }
}

/**
 * 按平台分组的订单区块。
 */
data class PlatformOrderSection(
    val platform: OrderPlatformGroup,
    val orders: List<ParcelRecord>,
)

/**
 * 平台订单分组与全局搜索纯逻辑（与 Android 框架解耦，便于单元测试）。
 */
object ParcelOrderClassifier {

    private val ORDER_SORT = compareBy<ParcelRecord>(
        {
            when (it.status) {
                ParcelStatus.PENDING_PICKUP -> 0
                ParcelStatus.IN_TRANSIT -> 1
                ParcelStatus.PICKED_UP -> 2
            }
        },
        { -it.updatedAt },
    )

    fun primaryPlatformOf(record: ParcelRecord): OrderPlatformGroup? = when {
        ParcelSource.TAOBAO in record.sources -> OrderPlatformGroup.TAOBAO
        ParcelSource.JD in record.sources -> OrderPlatformGroup.JD
        ParcelSource.PDD in record.sources -> OrderPlatformGroup.PDD
        ParcelSource.XIAOMI in record.sources -> OrderPlatformGroup.XIAOMI
        else -> null
    }

    fun groupOrdersByPlatform(
        allParcels: List<ParcelRecord>,
        selectedPlatform: OrderPlatformGroup? = null,
    ): List<PlatformOrderSection> {
        val visibleParcels = allParcels.filter { it.status != ParcelStatus.PICKED_UP && !it.manualPickedUp }
        if (selectedPlatform != null) {
            val matched = visibleParcels
                .filter { primaryPlatformOf(it) == selectedPlatform }
                .sortedWith(ORDER_SORT)
            return if (matched.isEmpty()) emptyList() else listOf(PlatformOrderSection(selectedPlatform, matched))
        }

        val buckets = LinkedHashMap<OrderPlatformGroup, MutableList<ParcelRecord>>()
        for (group in OrderPlatformGroup.entries) {
            buckets[group] = mutableListOf()
        }
        for (record in visibleParcels) {
            val primary = primaryPlatformOf(record) ?: continue
            buckets[primary]?.add(record)
        }
        return buckets.entries
            .filter { it.value.isNotEmpty() }
            .map { (platform, list) ->
                PlatformOrderSection(
                    platform = platform,
                    orders = list.sortedWith(ORDER_SORT),
                )
            }
    }

    /**
     * 按唯一主平台统计各渠道订单数（淘宝 > 京东 > 拼多多 > 小米快递），确保各平台计数之和严格等于「全部」总数，
     * 已被电商平台认领的订单不再重复计入「小米快递」兜底渠道。
     */
    fun countOrdersByPrimaryPlatform(
        allParcels: List<ParcelRecord>,
    ): Map<OrderPlatformGroup, Int> {
        val visibleParcels = allParcels.filter { it.status != ParcelStatus.PICKED_UP && !it.manualPickedUp }
        val counts = LinkedHashMap<OrderPlatformGroup, Int>()
        for (group in OrderPlatformGroup.entries) {
            counts[group] = 0
        }
        for (record in visibleParcels) {
            val primary = primaryPlatformOf(record) ?: continue
            counts[primary] = (counts[primary] ?: 0) + 1
        }
        return counts
    }

    /**
     * 订单页扁平列表（含待取件、运输中及近期已取件），统一按「待取件 → 运输中 → 已取件」及更新时间倒序排列。
     */
    fun listFlatOrders(
        allParcels: List<ParcelRecord>,
        selectedPlatform: OrderPlatformGroup? = null,
    ): List<ParcelRecord> = allParcels
        .filter { record ->
            val primary = primaryPlatformOf(record) ?: return@filter false
            selectedPlatform == null || primary == selectedPlatform
        }
        .sortedWith(ORDER_SORT)

    /**
     * 统计订单页各主平台订单数量（含待取件、运输中与已取件，用于筛选胶囊计数与隐藏空平台）。
     */
    fun countFlatOrdersByPrimaryPlatform(
        allParcels: List<ParcelRecord>,
    ): Map<OrderPlatformGroup, Int> {
        val counts = LinkedHashMap<OrderPlatformGroup, Int>()
        for (group in OrderPlatformGroup.entries) {
            counts[group] = 0
        }
        for (record in allParcels) {
            val primary = primaryPlatformOf(record) ?: continue
            counts[primary] = (counts[primary] ?: 0) + 1
        }
        return counts
    }

    fun searchParcels(
        allParcels: List<ParcelRecord>,
        rawQuery: String,
    ): List<ParcelRecord> {
        val q = rawQuery.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return allParcels
            .filter { rec ->
                val platformNames = rec.sources.joinToString(" ") { src ->
                    when (src) {
                        ParcelSource.TAOBAO -> "淘宝 菜鸟"
                        ParcelSource.JD -> "京东"
                        ParcelSource.PDD -> "拼多多 多多"
                        ParcelSource.XIAOMI -> "小米 智能助理"
                        ParcelSource.NOTIFICATION -> "通知 短信"
                        ParcelSource.CLIPBOARD -> "剪贴板"
                        ParcelSource.MANUAL -> "手动"
                    }
                }
                val haystack = listOfNotNull(
                    rec.title,
                    rec.trackingNo,
                    rec.trackingTail,
                    rec.pickupCode,
                    rec.station,
                    rec.carrier,
                    rec.latestTrace,
                    rec.deliveryStage?.label,
                    platformNames,
                ).joinToString(" ").lowercase()
                haystack.contains(q)
            }
            .sortedWith(ORDER_SORT)
    }
}

/**
 * 按驿站聚合分组的待取件单元。
 */
data class StationParcelGroup(
    val stationName: String,
    val parcels: List<ParcelRecord>,
)

/**
 * 身份码平台的视觉规范与隔离域名配置。
 */
val IdentityPlatform.serviceTone: ServiceTone
    get() = when (this) {
        IdentityPlatform.CAINIAO -> ServiceTone.Blue
        IdentityPlatform.TAOBAO -> ServiceTone.Amber
        IdentityPlatform.PDD -> ServiceTone.Coral
        IdentityPlatform.JD -> ServiceTone.Coral
    }

val IdentityPlatform.appPackageName: String
    get() = when (this) {
        IdentityPlatform.CAINIAO -> "com.cainiao.wireless"
        IdentityPlatform.TAOBAO -> "com.taobao.taobao"
        IdentityPlatform.PDD -> "com.xunmeng.pinduoduo"
        IdentityPlatform.JD -> "com.jingdong.app.mall"
    }

val IdentityPlatform.isolatedDomains: List<String>
    get() = when (this) {
        IdentityPlatform.CAINIAO -> listOf(
            "cainiao.com",
            "m.cainiao.com",
            "page.cainiao.com",
            "guoguo-app.cainiao.com",
        )
        IdentityPlatform.TAOBAO -> listOf(
            "taobao.com",
            "m.taobao.com",
            "h5.m.taobao.com",
            "main.m.taobao.com",
            "market.m.taobao.com",
            "pages-fast.m.taobao.com",
            "login.m.taobao.com",
            "login.taobao.com",
            "passport.taobao.com",
            "havanalogin.taobao.com",
            "h5api.m.taobao.com",
            "acs.m.taobao.com",
            "tmall.com",
            "login.tmall.com",
            "cainiao.com",
            "page.cainiao.com",
        )
        IdentityPlatform.PDD -> listOf(
            "yangkeduo.com",
            "mobile.yangkeduo.com",
            "pinduoduo.com",
            "api.pinduoduo.com",
            "mdkd.pinduoduo.com",
            "pinduoduo.net",
            "m.pinduoduo.net",
        )
        IdentityPlatform.JD -> listOf(
            "jd.com",
            "m.jd.com",
            "plogin.m.jd.com",
            "home.m.jd.com",
            "convenient-h5.jd.com",
            "lop-proxy.jd.com",
            "o.m.jd.com",
            "trade.m.jd.com",
            "api.m.jd.com",
            "wq.jd.com",
        )
    }

val IdentityPlatform.parcelSourceOrNull: ParcelSource?
    get() = when (this) {
        IdentityPlatform.CAINIAO -> null
        IdentityPlatform.TAOBAO -> ParcelSource.TAOBAO
        IdentityPlatform.PDD -> ParcelSource.PDD
        IdentityPlatform.JD -> ParcelSource.JD
    }

internal fun EcommerceSessionPlatform.toIdentityPlatform(): IdentityPlatform = when (this) {
    EcommerceSessionPlatform.TAOBAO -> IdentityPlatform.TAOBAO
    EcommerceSessionPlatform.JD -> IdentityPlatform.JD
    EcommerceSessionPlatform.PDD -> IdentityPlatform.PDD
}

internal fun IdentityPlatform.toEcommercePlatform(): EcommerceSessionPlatform = when (this) {
    IdentityPlatform.TAOBAO, IdentityPlatform.CAINIAO -> EcommerceSessionPlatform.TAOBAO
    IdentityPlatform.PDD -> EcommerceSessionPlatform.PDD
    IdentityPlatform.JD -> EcommerceSessionPlatform.JD
}

/**
 * 站点级 Cookie / WebStorage 隔离清理工具：
 * 退出或切换指定平台账号时，彻底令该平台所有关联子域与根域下的 Cookie 立即过期并清理 WebStorage，
 * 绝不影响其他电商平台或校园门户会话。
 */
object PlatformSessionCleaner {

    fun extractRegistrableDomain(host: String): String {
        val clean = host.trim().lowercase().trimStart('.')
        val parts = clean.split('.')
        return if (parts.size >= 2) {
            "${parts[parts.size - 2]}.${parts.last()}"
        } else {
            clean
        }
    }

    fun buildExpiredSetCookieHeaders(
        rawCookieHeader: String?,
        rootDomain: String,
        hostDomain: String? = null,
    ): List<String> {
        if (rawCookieHeader.isNullOrBlank()) return emptyList()
        val cleanRoot = rootDomain.trim().lowercase().trimStart('.')
        val cleanHost = hostDomain?.trim()?.lowercase()?.trimStart('.')
        val names = rawCookieHeader.split(';')
            .mapNotNull { seg -> seg.substringBefore('=', "").trim().takeIf(String::isNotEmpty) }
            .distinct()

        return buildList {
            for (name in names) {
                add("$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
                add("$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure; SameSite=None")
                add("$name=; Domain=$cleanRoot; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
                add("$name=; Domain=.$cleanRoot; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
                add("$name=; Domain=.$cleanRoot; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure")
                add("$name=; Domain=.$cleanRoot; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure; SameSite=None")
                if (!cleanHost.isNullOrBlank() && cleanHost != cleanRoot) {
                    add("$name=; Domain=$cleanHost; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
                    add("$name=; Domain=.$cleanHost; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
                    add("$name=; Domain=.$cleanHost; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure; SameSite=None")
                }
            }
        }
    }

    fun clearDomainCookies(
        hosts: Iterable<String>,
        includeHttp: Boolean = false,
        clearWebStorage: Boolean = false,
    ) {
        val cookieManager = runCatching { CookieManager.getInstance() }.getOrNull()
        val webStorage = if (clearWebStorage) runCatching { WebStorage.getInstance() }.getOrNull() else null

        for (host in hosts) {
            val rootDomain = extractRegistrableDomain(host)
            val httpsOrigin = "https://$host"
            val httpOrigin = "http://$host"
            if (cookieManager != null) {
                for (header in buildExpiredSetCookieHeaders(cookieManager.getCookie(httpsOrigin), rootDomain, host)) {
                    cookieManager.setCookie(httpsOrigin, header)
                }
                if (includeHttp) {
                    for (header in buildExpiredSetCookieHeaders(cookieManager.getCookie(httpOrigin), rootDomain, host)) {
                        cookieManager.setCookie(httpOrigin, header)
                    }
                }
            }
            if (clearWebStorage) {
                webStorage?.deleteOrigin(httpsOrigin)
                if (includeHttp) webStorage?.deleteOrigin(httpOrigin)
            }
        }
        runCatching { cookieManager?.flush() }
    }

    fun clearPlatformWebSession(platform: IdentityPlatform) {
        clearDomainCookies(
            hosts = platform.isolatedDomains,
            includeHttp = true,
            clearWebStorage = true,
        )
    }
}

/**
 * 身份码跨站 WebView Cookie 同步与桥接策略（纯逻辑可单测）：
 * 1. 实时优先（Live-first）：若 WebView CookieManager 已持有有效登录态，绝不用本地保险箱旧快照覆盖；
 * 2. 淘宝/菜鸟身份码（page.cainiao.com → h5api.m.taobao.com）：跨站 MTOP 请求在 Chromium 80+ 下必须携带
 *    `SameSite=None; Secure`，否则会静默丢弃 `.taobao.com` 登录 Cookie 触发重复登录；
 * 3. 拼多多身份码（mobile.yangkeduo.com/mdkd/identificationCode → api.pinduoduo.com）：
 *    登录页将 `PDDAccessToken` 写入 `mobile.yangkeduo.com`，而身份码页前端以 `withCredentials: true`
 *    请求 `api.pinduoduo.com`（不同根域）。本桥接自动清理旧版残留的 `.yangkeduo.com` 冲突副本，
 *    并将最新 `PDDAccessToken` 等认证 Cookie 以 `Domain=.pinduoduo.com; Path=/; Secure; SameSite=None`
 *    同步至 `api.pinduoduo.com`，彻底消除「闪现取件码后被 40001 踢回登录页」死循环。
 */
internal data class CookieWriteOp(
    val url: String,
    val setCookieHeader: String,
)

internal object IdentityWebCookieSync {

    private val PDD_BRIDGE_KEYS = listOf(
        "PDDAccessToken",
        "pdd_user_id",
        "pdd_user_uin",
        "api_uid",
        "ua",
        "ETag",
    )

    fun parseCookieEntries(rawHeader: String?): List<Pair<String, String>> =
        parseCookieHeaderEntries(rawHeader)

    fun parseCookieMap(rawHeader: String?): LinkedHashMap<String, String> =
        parseCookieHeaderMap(rawHeader)

    fun planTaobaoBridgeWrites(
        liveRootRaw: String?,
        liveSubdomainRaws: List<String> = emptyList(),
        liveCainiaoRaw: String? = null,
        vaultCookiesByDomain: Map<String, Map<String, String>> = emptyMap(),
    ): List<CookieWriteOp> {
        val liveRootMap = parseCookieMap(liveRootRaw)
        val liveMerged = LinkedHashMap<String, String>()
        for (sub in liveSubdomainRaws) {
            liveMerged.putAll(parseCookieMap(sub))
        }
        liveMerged.putAll(liveRootMap)

        val ops = mutableListOf<CookieWriteOp>()
        val hasLiveRootAuth = EcommerceSessionPlatform.TAOBAO.hasValidAuthCookies(liveRootMap)
        val hasLiveAnyAuth = hasLiveRootAuth || EcommerceSessionPlatform.TAOBAO.hasValidAuthCookies(liveMerged)

        val effectiveTaobaoCookies: Map<String, String> = when {
            // 优先仅升级 .taobao.com 根域自身持有的实时 Cookie，避免把子域 host-only Cookie 扩散到根域
            hasLiveRootAuth -> liveRootMap
            hasLiveAnyAuth -> liveMerged
            else -> {
                val fromVault = LinkedHashMap<String, String>()
                for ((domain, pairs) in vaultCookiesByDomain) {
                    val clean = domain.lowercase().trimStart('.')
                    if (clean == "taobao.com" || clean.endsWith(".taobao.com")) {
                        fromVault.putAll(pairs)
                    }
                }
                if (!EcommerceSessionPlatform.TAOBAO.hasValidAuthCookies(fromVault)) {
                    val allVault = LinkedHashMap<String, String>()
                    vaultCookiesByDomain.values.forEach(allVault::putAll)
                    if (EcommerceSessionPlatform.TAOBAO.hasValidAuthCookies(allVault)) allVault else emptyMap()
                } else {
                    fromVault
                }
            }
        }

        if (effectiveTaobaoCookies.isNotEmpty()) {
            for ((name, value) in effectiveTaobaoCookies) {
                if (name.isBlank() || value.isBlank()) continue
                ops += CookieWriteOp(
                    url = "https://taobao.com",
                    setCookieHeader = "$name=$value; Domain=.taobao.com; Path=/; Secure; SameSite=None",
                )
            }
        }

        if (liveCainiaoRaw.isNullOrBlank()) {
            for ((domain, pairs) in vaultCookiesByDomain) {
                val clean = domain.lowercase().trimStart('.')
                if (clean == "cainiao.com" || clean.endsWith(".cainiao.com")) {
                    for ((name, value) in pairs) {
                        if (name.isBlank() || value.isBlank()) continue
                        ops += CookieWriteOp(
                            url = "https://cainiao.com",
                            setCookieHeader = "$name=$value; Domain=.cainiao.com; Path=/; Secure; SameSite=None",
                        )
                    }
                }
            }
        }
        return ops
    }

    fun planPddBridgeWrites(
        liveMobileRaw: String?,
        liveRootRaw: String?,
        vaultCookies: Map<String, String> = emptyMap(),
    ): List<CookieWriteOp> {
        val mobileEntries = parseCookieEntries(liveMobileRaw)
        val rootEntries = parseCookieEntries(liveRootRaw)
        val ops = mutableListOf<CookieWriteOp>()

        // 1. 识别并清除旧版本注入 `.yangkeduo.com` 造成的 `PDDAccessToken` 双重 Cookie 冲突
        val mobileTokens = mobileEntries
            .filter { it.first == "PDDAccessToken" }
            .map { it.second }
            .distinct()
        val rootToken = rootEntries.firstOrNull { it.first == "PDDAccessToken" }?.second

        val canonicalLive = LinkedHashMap<String, String>()
        for ((k, v) in rootEntries) {
            canonicalLive[k] = v
        }
        for ((k, v) in mobileEntries) {
            canonicalLive[k] = v
        }
        if (mobileTokens.size > 1 && rootToken != null && rootToken in mobileTokens) {
            val freshHostToken = mobileTokens.first { it != rootToken }
            canonicalLive["PDDAccessToken"] = freshHostToken
            ops += CookieWriteOp(
                url = "https://yangkeduo.com",
                setCookieHeader = "PDDAccessToken=; Domain=.yangkeduo.com; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure",
            )
            ops += CookieWriteOp(
                url = "https://yangkeduo.com",
                setCookieHeader = "PDDAccessToken=; Domain=.yangkeduo.com; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure; SameSite=None",
            )
        }

        // 2. 实时优先：仅当 WebView 自身缺少 `PDDAccessToken` 时才从加密保险箱回写至 host-only `mobile.yangkeduo.com`
        val hasLiveToken = !canonicalLive["PDDAccessToken"].isNullOrBlank()
        val effectiveCookies: Map<String, String> = when {
            hasLiveToken -> canonicalLive
            !vaultCookies["PDDAccessToken"].isNullOrBlank() -> {
                for ((name, value) in vaultCookies) {
                    if (name.isBlank() || value.isBlank()) continue
                    ops += CookieWriteOp(
                        url = "https://mobile.yangkeduo.com",
                        setCookieHeader = "$name=$value; Path=/; Secure; SameSite=None",
                    )
                }
                vaultCookies
            }
            else -> return ops
        }

        // 3. 将认证 Cookie 镜像同步至 `.pinduoduo.com`（SameSite=None; Secure），供 api.pinduoduo.com 跨站鉴权
        for (key in PDD_BRIDGE_KEYS) {
            val value = effectiveCookies[key]?.takeIf { it.isNotBlank() } ?: continue
            ops += CookieWriteOp(
                url = "https://api.pinduoduo.com",
                setCookieHeader = "$key=$value; Domain=.pinduoduo.com; Path=/; Secure; SameSite=None",
            )
        }
        return ops
    }

    fun planJdBridgeWrites(
        liveRootRaw: String?,
        liveHomeRaw: String?,
        vaultCookies: Map<String, String> = emptyMap(),
    ): List<CookieWriteOp> {
        val liveRoot = parseCookieMap(liveRootRaw)
        // 仅当根域 `.jd.com` 已具备有效登录态时无需桥接（确保 convenient-h5.jd.com 与 lop-proxy.jd.com 都能直接带上 pt_key）
        if (EcommerceSessionPlatform.JD.hasValidAuthCookies(liveRoot)) {
            return emptyList()
        }
        val liveHome = parseCookieMap(liveHomeRaw)
        val sourceCookies = when {
            EcommerceSessionPlatform.JD.hasValidAuthCookies(liveHome) -> liveHome
            EcommerceSessionPlatform.JD.hasValidAuthCookies(vaultCookies) -> vaultCookies
            else -> return emptyList()
        }
        return sourceCookies.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() && !k.startsWith("__Host-", ignoreCase = true) }
            .map { (k, v) ->
                CookieWriteOp(
                    url = "https://jd.com",
                    setCookieHeader = "$k=$v; Domain=.jd.com; Path=/; Secure; SameSite=None",
                )
            }
    }

    fun applyBridgeSync(
        platform: IdentityPlatform,
        vaultCookiesByDomain: Map<String, Map<String, String>> = emptyMap(),
    ) {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        val ops = when (platform) {
            IdentityPlatform.TAOBAO, IdentityPlatform.CAINIAO -> planTaobaoBridgeWrites(
                liveRootRaw = cm.getCookie("https://taobao.com"),
                liveSubdomainRaws = listOfNotNull(
                    cm.getCookie("https://main.m.taobao.com"),
                    cm.getCookie("https://m.taobao.com"),
                    cm.getCookie("https://h5.m.taobao.com"),
                    cm.getCookie("https://pages-fast.m.taobao.com"),
                    cm.getCookie("https://h5api.m.taobao.com"),
                ),
                liveCainiaoRaw = cm.getCookie("https://cainiao.com"),
                vaultCookiesByDomain = vaultCookiesByDomain,
            )
            IdentityPlatform.PDD -> {
                val mergedVault = LinkedHashMap<String, String>()
                vaultCookiesByDomain.values.forEach(mergedVault::putAll)
                planPddBridgeWrites(
                    liveMobileRaw = cm.getCookie("https://mobile.yangkeduo.com"),
                    liveRootRaw = cm.getCookie("https://yangkeduo.com"),
                    vaultCookies = mergedVault,
                )
            }
            IdentityPlatform.JD -> {
                val mergedVault = LinkedHashMap<String, String>()
                vaultCookiesByDomain.values.forEach(mergedVault::putAll)
                planJdBridgeWrites(
                    liveRootRaw = cm.getCookie("https://jd.com"),
                    liveHomeRaw = cm.getCookie("https://home.m.jd.com"),
                    vaultCookies = mergedVault,
                )
            }
        }
        if (ops.isEmpty()) return
        for (op in ops) {
            cm.setCookie(op.url, op.setCookieHeader)
        }
        runCatching { cm.flush() }
    }

    fun harvestLiveDomainCookies(
        platform: EcommerceSessionPlatform,
        syncBridgeFirst: Boolean = true,
    ): Map<String, String> {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return emptyMap()
        if (syncBridgeFirst) {
            applyBridgeSync(platform.toIdentityPlatform())
        }
        val map = LinkedHashMap<String, String>()
        for (host in platform.cookieHarvestHosts) {
            val raw = cm.getCookie("https://$host")?.takeIf { it.isNotBlank() } ?: continue
            map[host] = raw
        }
        return map
    }
}

data class XiaomiQrDialogState(
    val open: Boolean = false,
    val loadingQr: Boolean = false,
    val ticket: XiaomiQrLoginTicket? = null,
    val statusHint: String = "",
    val expired: Boolean = false,
    val error: String? = null,
)

data class ParcelSnackbarEvent(
    val message: String,
    val actionLabel: String? = null,
    val undoParcelIds: List<String> = emptyList(),
    val seq: Long = System.nanoTime(),
)

data class ParcelTransientState(
    val selectedTab: ParcelTab = ParcelTab.PENDING_PICKUP,
    val activeIdentityPlatform: IdentityPlatform? = null,
    val snackbarEvent: ParcelSnackbarEvent? = null,
    /** 用于通知内嵌 WebView 在指定平台执行退出后强制重载 */
    val webSessionClearedVersion: Map<IdentityPlatform, Int> = emptyMap(),
    val xiaomiQrDialog: XiaomiQrDialogState = XiaomiQrDialogState(),
    val showXiaomiPhoneDialog: Boolean = false,
    val xiaomiPhoneBusy: Boolean = false,
    val xiaomiPhoneRefreshing: Boolean = false,
    val activeEcommerceLoginPlatform: EcommerceSessionPlatform? = null,
    val showPddSubAccountGuide: Boolean = false,
)

data class ParcelUiState(
    val allParcels: List<ParcelRecord> = emptyList(),
    val pendingParcels: List<ParcelRecord> = emptyList(),
    val pendingGroups: List<StationParcelGroup> = emptyList(),
    val inTransitParcels: List<ParcelRecord> = emptyList(),
    val pickedUpParcels: List<ParcelRecord> = emptyList(),
    val pickedUpGroups: List<StationParcelGroup> = emptyList(),
    val selectedTab: ParcelTab = ParcelTab.PENDING_PICKUP,
    val isSyncing: Boolean = false,
    val backgroundSyncEnabled: Boolean = true,
    val autoRefreshTimes: List<ParcelRefreshTime> = ParcelRefreshTime.DEFAULTS,
    val syncLogs: List<ParcelSyncLog> = emptyList(),
    val manualPickupMarkCount: Int = 0,
    val stationAliases: Map<String, String> = emptyMap(),
    val xiaomiAccount: ParcelAccount? = null,
    val xiaomiPhones: List<String> = emptyList(),
    val ecommerceAccounts: Map<EcommerceSessionPlatform, ParcelAccount?> = emptyMap(),
    val identityPrefs: IdentityCodePrefs = IdentityCodePrefs(),
    val activeIdentityPlatform: IdentityPlatform? = null,
    val snackbarEvent: ParcelSnackbarEvent? = null,
    val webSessionClearedVersion: Map<IdentityPlatform, Int> = emptyMap(),
    val xiaomiQrDialog: XiaomiQrDialogState = XiaomiQrDialogState(),
    val showXiaomiPhoneDialog: Boolean = false,
    val xiaomiPhoneBusy: Boolean = false,
    val xiaomiPhoneRefreshing: Boolean = false,
    val activeEcommerceLoginPlatform: EcommerceSessionPlatform? = null,
    val showPddSubAccountGuide: Boolean = false,
) {
    val snackbarMessage: String?
        get() = snackbarEvent?.message

    val visiblePlatforms: List<IdentityPlatform>
        get() = identityPrefs.visiblePlatforms()

    val hasAnyConfiguredSyncAccount: Boolean
        get() = (xiaomiAccount != null && xiaomiAccount.enabled && !xiaomiAccount.sessionExpired) ||
            ecommerceAccounts.values.any { it != null && it.enabled && !it.sessionExpired }

    fun isOrderPlatformBound(group: OrderPlatformGroup): Boolean = when (group) {
        OrderPlatformGroup.XIAOMI -> xiaomiAccount != null && !xiaomiAccount.sessionExpired
        OrderPlatformGroup.TAOBAO -> ecommerceAccounts[EcommerceSessionPlatform.TAOBAO]?.let { !it.sessionExpired } == true
        OrderPlatformGroup.JD -> ecommerceAccounts[EcommerceSessionPlatform.JD]?.let { !it.sessionExpired } == true
        OrderPlatformGroup.PDD -> ecommerceAccounts[EcommerceSessionPlatform.PDD]?.let { !it.sessionExpired } == true
    }
}

private data class DerivedStoreState(
    val allParcels: List<ParcelRecord>,
    val pendingParcels: List<ParcelRecord>,
    val pendingGroups: List<StationParcelGroup>,
    val inTransitParcels: List<ParcelRecord>,
    val pickedUpParcels: List<ParcelRecord>,
    val pickedUpGroups: List<StationParcelGroup>,
    val backgroundSyncEnabled: Boolean,
    val autoRefreshTimes: List<ParcelRefreshTime>,
    val syncLogs: List<ParcelSyncLog>,
    val manualPickupMarkCount: Int,
    val stationAliases: Map<String, String>,
    val xiaomiAccount: ParcelAccount?,
    val xiaomiPhones: List<String>,
    val ecommerceAccounts: Map<EcommerceSessionPlatform, ParcelAccount?>,
    val identityPrefs: IdentityCodePrefs,
)

class ParcelViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository: ParcelRepository =
        (appContext as? TimetableApp)?.container?.parcel ?: ParcelRepository(appContext)
    private val store = repository.store
    private val xiaomiProvider: XiaomiExpressProvider =
        (appContext as? TimetableApp)?.container?.xiaomiExpress
            ?: (repository.registeredProviders().filterIsInstance<XiaomiExpressProvider>().firstOrNull()
                ?: XiaomiExpressProvider(store, appContext).also(repository::registerProvider))
    private val webVault: WebSessionVaultManager =
        (appContext as? TimetableApp)?.container?.webSessionVault
            ?: WebSessionVaultManager(store)

    init {
        val tracker = (appContext as? TimetableApp)?.container?.activityTracker
        if (repository.registeredProviders().none { it is TaobaoSessionProvider }) {
            repository.registerProvider(TaobaoSessionProvider(store, webVault))
        }
        if (repository.registeredProviders().none { it is JdSessionProvider }) {
            repository.registerProvider(
                JdSessionProvider(
                    store = store,
                    vault = webVault,
                    webFetcher = HiddenWebViewJdFetcher(appContext) { tracker?.currentActivity() },
                )
            )
        }
        if (repository.registeredProviders().none { it is PddSessionProvider }) {
            repository.registerProvider(
                PddSessionProvider(
                    store = store,
                    vault = webVault,
                    webFetcher = HiddenWebViewPddFetcher(appContext) { tracker?.currentActivity() },
                )
            )
        }
    }

    private var qrPollJob: Job? = null

    private val transient = MutableStateFlow(ParcelTransientState())

    private val derivedStoreFlow = combine(
        combine(
            repository.parcelsFlow,
            store.backgroundSyncEnabledFlow,
            store.autoRefreshTimesFlow,
            repository.syncLogsFlow,
        ) { parcels, bgEnabled, refreshTimes, logs ->
            listOf(parcels, bgEnabled, refreshTimes, logs)
        },
        combine(
            store.stationAliasesFlow,
            store.accountsFlow,
            store.identityPrefsFlow,
            repository.manualPickupsFlow,
        ) { aliases, accounts, idPrefs, manualPickups ->
            listOf(aliases, accounts, idPrefs, manualPickups.size)
        },
    ) { firstGroup, secondGroup ->
        @Suppress("UNCHECKED_CAST")
        val parcels = firstGroup[0] as List<ParcelRecord>
        val backgroundSyncEnabled = firstGroup[1] as Boolean
        @Suppress("UNCHECKED_CAST")
        val autoRefreshTimes = firstGroup[2] as List<ParcelRefreshTime>
        @Suppress("UNCHECKED_CAST")
        val syncLogs = firstGroup[3] as List<ParcelSyncLog>
        @Suppress("UNCHECKED_CAST")
        val aliases = secondGroup[0] as Map<String, String>
        @Suppress("UNCHECKED_CAST")
        val accounts = secondGroup[1] as List<ParcelAccount>
        val identityPrefs = secondGroup[2] as IdentityCodePrefs
        val manualPickupMarkCount = secondGroup[3] as Int

        val pending = parcels.filter { it.status == ParcelStatus.PENDING_PICKUP }
        val inTransit = parcels.filter { it.status == ParcelStatus.IN_TRANSIT }
        val pickedUp = parcels.filter { it.status == ParcelStatus.PICKED_UP }

        val groups = pending
            .groupBy { it.station?.takeIf(String::isNotBlank) ?: "待确认驿站" }
            .map { (stationName, list) ->
                StationParcelGroup(
                    stationName = stationName,
                    parcels = list.sortedByDescending { it.updatedAt },
                )
            }
            .sortedWith(
                compareByDescending<StationParcelGroup> { it.parcels.size }
                    .thenByDescending { group -> group.parcels.maxOfOrNull { it.updatedAt } ?: 0L }
            )

        val pickedUpGroups = pickedUp
            .groupBy { it.station?.takeIf(String::isNotBlank) ?: "校园驿站" }
            .map { (stationName, list) ->
                StationParcelGroup(
                    stationName = stationName,
                    parcels = list.sortedByDescending { it.updatedAt },
                )
            }
            .sortedByDescending { group -> group.parcels.maxOfOrNull { it.updatedAt } ?: 0L }

        val xmAccount = accounts.firstOrNull { it.source == ParcelSource.XIAOMI }
        val xmPhones = xmAccount?.let(store::decryptAccountPhones).orEmpty()
        val ecomMap = EcommerceSessionPlatform.entries.associateWith { platform ->
            accounts.firstOrNull { it.id == platform.accountId }
        }

        DerivedStoreState(
            allParcels = parcels,
            pendingParcels = pending,
            pendingGroups = groups,
            inTransitParcels = inTransit,
            pickedUpParcels = pickedUp,
            pickedUpGroups = pickedUpGroups,
            backgroundSyncEnabled = backgroundSyncEnabled,
            autoRefreshTimes = autoRefreshTimes,
            syncLogs = syncLogs,
            manualPickupMarkCount = manualPickupMarkCount,
            stationAliases = aliases,
            xiaomiAccount = xmAccount,
            xiaomiPhones = xmPhones,
            ecommerceAccounts = ecomMap,
            identityPrefs = identityPrefs,
        )
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<ParcelUiState> = combine(
        derivedStoreFlow,
        repository.isSyncingFlow,
        transient,
    ) { derived, syncing, ui ->
        ParcelUiState(
            allParcels = derived.allParcels,
            pendingParcels = derived.pendingParcels,
            pendingGroups = derived.pendingGroups,
            inTransitParcels = derived.inTransitParcels,
            pickedUpParcels = derived.pickedUpParcels,
            pickedUpGroups = derived.pickedUpGroups,
            selectedTab = ui.selectedTab,
            isSyncing = syncing,
            backgroundSyncEnabled = derived.backgroundSyncEnabled,
            autoRefreshTimes = derived.autoRefreshTimes,
            syncLogs = derived.syncLogs,
            manualPickupMarkCount = derived.manualPickupMarkCount,
            stationAliases = derived.stationAliases,
            xiaomiAccount = derived.xiaomiAccount,
            xiaomiPhones = derived.xiaomiPhones,
            ecommerceAccounts = derived.ecommerceAccounts,
            identityPrefs = derived.identityPrefs,
            activeIdentityPlatform = ui.activeIdentityPlatform,
            snackbarEvent = ui.snackbarEvent,
            webSessionClearedVersion = ui.webSessionClearedVersion,
            xiaomiQrDialog = ui.xiaomiQrDialog,
            showXiaomiPhoneDialog = ui.showXiaomiPhoneDialog,
            xiaomiPhoneBusy = ui.xiaomiPhoneBusy,
            xiaomiPhoneRefreshing = ui.xiaomiPhoneRefreshing,
            activeEcommerceLoginPlatform = ui.activeEcommerceLoginPlatform,
            showPddSubAccountGuide = ui.showPddSubAccountGuide,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ParcelUiState(),
    )

    fun selectTab(tab: ParcelTab) {
        transient.update { it.copy(selectedTab = tab) }
    }

    fun openIdentitySheet(platform: IdentityPlatform? = null) {
        val target = platform ?: state.value.visiblePlatforms.firstOrNull() ?: IdentityPlatform.PDD
        transient.update { it.copy(activeIdentityPlatform = target) }
    }

    fun selectIdentityPlatformInSheet(platform: IdentityPlatform) {
        transient.update { it.copy(activeIdentityPlatform = platform) }
    }

    fun closeIdentitySheet() {
        transient.update { it.copy(activeIdentityPlatform = null) }
    }

    fun reorderIdentityPlatforms(ordered: List<IdentityPlatform>) {
        if (ordered.isEmpty()) return
        viewModelScope.launch {
            store.updateIdentityPrefs { current ->
                current.copy(orderedIds = ordered.map { it.id }.distinct())
            }
        }
    }

    fun moveIdentityPlatform(platform: IdentityPlatform, direction: Int) {
        viewModelScope.launch {
            store.updateIdentityPrefs { current ->
                val list = current.orderedPlatforms().toMutableList()
                val idx = list.indexOf(platform)
                val targetIdx = (idx + direction).coerceIn(0, list.lastIndex)
                if (idx >= 0 && idx != targetIdx) {
                    list.add(targetIdx, list.removeAt(idx))
                }
                current.copy(orderedIds = list.map { it.id })
            }
        }
    }

    fun toggleIdentityPlatformVisibility(platform: IdentityPlatform) {
        viewModelScope.launch {
            store.updateIdentityPrefs { current ->
                val hidden = current.hiddenIds.toMutableSet()
                if (platform.id in hidden) {
                    hidden -= platform.id
                } else {
                    val remainingVisible = current.orderedPlatforms().count { it.id !in hidden && it != platform }
                    if (remainingVisible == 0) {
                        postMessage("至少保留一个可见的身份码平台")
                        return@updateIdentityPrefs current
                    }
                    hidden += platform.id
                }
                current.copy(hiddenIds = hidden)
            }
        }
    }

    fun setAutoBrighten(enabled: Boolean) {
        viewModelScope.launch {
            store.updateIdentityPrefs {
                it.copy(autoBrighten = enabled)
            }
        }
    }

    fun setDirectJumpApp(enabled: Boolean) {
        viewModelScope.launch {
            store.updateIdentityPrefs {
                it.copy(directJumpApp = enabled)
            }
            postMessage(if (enabled) "已开启：点击首页身份码直接跳转官方 App" else "已关闭直接跳转 App")
        }
    }

    fun syncAll() {
        if (state.value.isSyncing) return
        viewModelScope.launch {
            val report = syncAndReconcile()
            if (report.logs.isEmpty()) {
                postMessage("当前未配置同步账号，请前往右上角「设置」绑定平台账号")
            } else {
                postMessage("同步完成，当前共 ${report.totalParcels} 件包裹记录")
            }
        }
    }

    fun resetManualPickupsAndResync() {
        viewModelScope.launch {
            val cleared = repository.clearManualPickups()
            if (cleared > 0) {
                postMessage("已重置 $cleared 条已取件屏蔽记录，正在重新同步…")
            } else {
                postMessage("当前无已取件屏蔽记录，正在重新同步…")
            }
            if (!state.value.isSyncing) {
                val report = syncAndReconcile()
                if (report.logs.isNotEmpty()) {
                    postMessage("已重新拉取完成，当前共 ${report.totalParcels} 件包裹记录")
                }
            }
        }
    }

    private suspend fun syncAndReconcile(): ParcelBatchSyncReport {
        val report = repository.syncAll()
        if (report.syncedSources.isNotEmpty()) {
            store.setXiaomiBaselineDone(true)
        }
        runCatching { ParcelSyncScheduler.reconcile(appContext, repository) }
        return report
    }

    fun setBackgroundSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            store.setBackgroundSyncEnabled(enabled)
            runCatching { ParcelSyncScheduler.reconcile(appContext, repository) }
            val msg = if (enabled) {
                val nextLabel = ParcelSyncScheduler.formatNextTriggerLabel(store.autoRefreshTimes())
                if (nextLabel != null) {
                    "已开启定时自动刷新与到站提醒（下次：$nextLabel）"
                } else {
                    "已开启到站自动提醒，请在定时自动刷新中添加时间点"
                }
            } else {
                "已关闭定时自动刷新与到站提醒"
            }
            postMessage(msg)
        }
    }

    fun addAutoRefreshTime(hour: Int, minute: Int) {
        if (hour !in 0..23 || minute !in 0..59) return
        val target = ParcelRefreshTime(hour = hour, minute = minute)
        viewModelScope.launch {
            val current = store.autoRefreshTimes()
            if (target in current) {
                postMessage("刷新时间 ${target.format()} 已存在")
                return@launch
            }
            val updated = ParcelRefreshTime.normalize(current + target)
            store.setAutoRefreshTimes(updated)
            runCatching { ParcelSyncScheduler.reconcile(appContext, repository) }
            postMessage("已添加每日刷新时间：${target.format()}")
        }
    }

    fun removeAutoRefreshTime(time: ParcelRefreshTime) {
        viewModelScope.launch {
            val updated = store.autoRefreshTimes().filterNot { it == time }
            store.setAutoRefreshTimes(updated)
            runCatching { ParcelSyncScheduler.reconcile(appContext, repository) }
            postMessage("已移除刷新时间：${time.format()}")
        }
    }

    fun resetAutoRefreshTimes() {
        viewModelScope.launch {
            store.resetAutoRefreshTimes()
            runCatching { ParcelSyncScheduler.reconcile(appContext, repository) }
            postMessage("已恢复默认每日刷新时间（共 ${ParcelRefreshTime.DEFAULTS.size} 个）")
        }
    }

    // ---------------------------------------------------------------- 小米智能助理扫码绑定与多手机号管理

    fun openXiaomiLoginDialog() {
        transient.update {
            it.copy(
                xiaomiQrDialog = XiaomiQrDialogState(
                    open = true,
                    loadingQr = true,
                    statusHint = "正在向小米认证中心获取二维码…",
                )
            )
        }
        refreshXiaomiQrCode()
    }

    fun refreshXiaomiQrCode() {
        qrPollJob?.cancel()
        qrPollJob = viewModelScope.launch {
            transient.update {
                it.copy(
                    xiaomiQrDialog = it.xiaomiQrDialog.copy(
                        open = true,
                        loadingQr = true,
                        expired = false,
                        error = null,
                        statusHint = "正在请求安全登录二维码…",
                    )
                )
            }
            val result = xiaomiProvider.startQrLogin()
            result.fold(
                onSuccess = { ticket ->
                    transient.update {
                        it.copy(
                            xiaomiQrDialog = XiaomiQrDialogState(
                                open = true,
                                loadingQr = false,
                                ticket = ticket,
                                statusHint = "请使用小米手机「扫一扫」或小米账号扫码确认（也可切换至本机网页登录）",
                            )
                        )
                    }
                    startPollingXiaomiQr(ticket)
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            xiaomiQrDialog = XiaomiQrDialogState(
                                open = true,
                                loadingQr = false,
                                error = err.message ?: "二维码加载失败，可点击重试或改用网页登录",
                            )
                        )
                    }
                },
            )
        }
    }

    private fun startPollingXiaomiQr(ticket: XiaomiQrLoginTicket) {
        qrPollJob?.cancel()
        qrPollJob = viewModelScope.launch {
            val deadline = System.currentTimeMillis() + ticket.timeoutSeconds * 1000L
            while (isActive && System.currentTimeMillis() < deadline) {
                when (val poll = xiaomiProvider.pollQrLogin(ticket)) {
                    XiaomiQrPollState.Waiting -> delay(1_200L)
                    is XiaomiQrPollState.Authorized -> {
                        closeXiaomiLoginDialog()
                        postMessage("已绑定 ${poll.account.displayName}，正在拉取全网快递…")
                        syncAndReconcile()
                        return@launch
                    }
                    is XiaomiQrPollState.Expired -> {
                        transient.update {
                            it.copy(
                                xiaomiQrDialog = it.xiaomiQrDialog.copy(
                                    expired = true,
                                    statusHint = poll.message,
                                )
                            )
                        }
                        return@launch
                    }
                    XiaomiQrPollState.Failure -> {
                        delay(2_000L)
                    }
                }
            }
            if (isActive) {
                transient.update {
                    it.copy(
                        xiaomiQrDialog = it.xiaomiQrDialog.copy(
                            expired = true,
                            statusHint = "二维码已超时失效，请点击刷新重试",
                        )
                    )
                }
            }
        }
    }

    fun completeXiaomiWebLogin(rawCookies: String) {
        viewModelScope.launch {
            xiaomiProvider.saveSessionFromWebCookies(rawCookies).fold(
                onSuccess = { acc ->
                    closeXiaomiLoginDialog()
                    postMessage("已绑定 ${acc.displayName}，正在拉取全网快递…")
                    syncAndReconcile()
                },
                onFailure = { err ->
                    postMessage(err.message ?: "尚未完成小米登录授权")
                },
            )
        }
    }

    fun closeXiaomiLoginDialog() {
        qrPollJob?.cancel()
        qrPollJob = null
        transient.update { it.copy(xiaomiQrDialog = XiaomiQrDialogState(open = false)) }
    }

    fun openXiaomiPhoneDialog() {
        transient.update { it.copy(showXiaomiPhoneDialog = true) }
    }

    fun closeXiaomiPhoneDialog() {
        transient.update { it.copy(showXiaomiPhoneDialog = false, xiaomiPhoneBusy = false) }
    }

    fun refreshXiaomiPhones() {
        if (state.value.xiaomiPhoneRefreshing) return
        transient.update { it.copy(xiaomiPhoneRefreshing = true) }
        viewModelScope.launch {
            try {
                xiaomiProvider.refreshBoundPhones().fold(
                    onSuccess = { list ->
                        postMessage(if (list.isEmpty()) "当前暂无已绑定手机号，可手动添加" else "已同步 ${list.size} 个收件手机号")
                    },
                    onFailure = { e -> postMessage(e.message ?: "刷新手机号失败") },
                )
            } finally {
                transient.update { it.copy(xiaomiPhoneRefreshing = false) }
            }
        }
    }

    fun sendXiaomiBindSms(phone: String, onSent: () -> Unit) {
        if (state.value.xiaomiPhoneBusy) return
        transient.update { it.copy(xiaomiPhoneBusy = true) }
        viewModelScope.launch {
            try {
                xiaomiProvider.sendBindPhoneCode(phone).fold(
                    onSuccess = {
                        onSent()
                        postMessage("短信验证码已发送，请注意查收")
                    },
                    onFailure = { e -> postMessage(e.message ?: "发送验证码失败") },
                )
            } finally {
                transient.update { it.copy(xiaomiPhoneBusy = false) }
            }
        }
    }

    fun bindXiaomiPhone(phone: String, smsCode: String) {
        if (state.value.xiaomiPhoneBusy) return
        transient.update { it.copy(xiaomiPhoneBusy = true) }
        viewModelScope.launch {
            try {
                xiaomiProvider.bindPhone(phone, smsCode).fold(
                    onSuccess = {
                        closeXiaomiPhoneDialog()
                        postMessage("已绑定收件手机号 ${XiaomiExpressProvider.maskPhoneNumber(phone)}")
                        syncAll()
                    },
                    onFailure = { e -> postMessage(e.message ?: "绑定手机号失败") },
                )
            } finally {
                transient.update { it.copy(xiaomiPhoneBusy = false) }
            }
        }
    }

    fun unbindXiaomiPhone(phone: String) {
        viewModelScope.launch {
            xiaomiProvider.unbindPhone(phone).fold(
                onSuccess = { postMessage("已移除收件手机号 ${XiaomiExpressProvider.maskPhoneNumber(phone)}") },
                onFailure = { e -> postMessage(e.message ?: "解绑失败") },
            )
        }
    }

    fun logoutXiaomi() {
        qrPollJob?.cancel()
        viewModelScope.launch {
            xiaomiProvider.logout()
            runCatching { ParcelSyncScheduler.reconcile(appContext, repository) }
            postMessage("已退出小米智能助理并清除本机加密凭据")
        }
    }

    // ---------------------------------------------------------------- Phase 3：电商独立会话管理

    fun openEcommerceLoginDialog(platform: EcommerceSessionPlatform) {
        transient.update { it.copy(activeEcommerceLoginPlatform = platform) }
    }

    fun closeEcommerceLoginDialog() {
        transient.update { it.copy(activeEcommerceLoginPlatform = null) }
    }

    fun completeEcommerceSessionLogin(
        platform: EcommerceSessionPlatform,
        domainCookies: Map<String, String>,
    ) {
        viewModelScope.launch {
            webVault.savePlatformCookies(platform, domainCookies).fold(
                onSuccess = { acc ->
                    val idPlatform = platform.toIdentityPlatform()
                    runCatching {
                        val jar = webVault.loadStoredCookieJarForWeb(platform)
                        IdentityWebCookieSync.applyBridgeSync(
                            platform = idPlatform,
                            vaultCookiesByDomain = jar?.cookiesByDomain().orEmpty(),
                        )
                    }
                    closeEcommerceLoginDialog()
                    postMessage("已绑定 ${acc.displayName}，正在同步订单与商品名…")
                    syncAndReconcile()
                },
                onFailure = { err ->
                    postMessage(err.message ?: "尚未检测到有效登录 Cookie，请先完成登录")
                },
            )
        }
    }

    fun toggleEcommerceSessionEnabled(platform: EcommerceSessionPlatform, enabled: Boolean) {
        viewModelScope.launch {
            webVault.setPlatformSyncEnabled(platform, enabled)
            runCatching { ParcelSyncScheduler.reconcile(appContext, repository) }
            postMessage(if (enabled) "已启用${platform.displayName}同步" else "已暂停${platform.displayName}同步")
        }
    }

    fun logoutEcommerceSession(platform: EcommerceSessionPlatform) {
        viewModelScope.launch {
            webVault.logoutPlatform(platform)
            val idPlatform = platform.toIdentityPlatform()
            PlatformSessionCleaner.clearPlatformWebSession(idPlatform)
            runCatching { ParcelSyncScheduler.reconcile(appContext, repository) }
            transient.update { cur ->
                val nextVer = (cur.webSessionClearedVersion[idPlatform] ?: 0) + 1
                cur.copy(
                    webSessionClearedVersion = cur.webSessionClearedVersion + (idPlatform to nextVer),
                    snackbarEvent = ParcelSnackbarEvent("已退出「${platform.displayName}」并彻底清除该平台 Cookie"),
                )
            }
        }
    }

    /**
     * 打开身份码面板前，采用「实时优先 + 跨站 SameSite=None 桥接」策略同步对应平台 Cookie：
     * - 绝不用本地旧快照覆写 WebView 当前已有效的登录态；
     * - 自动为淘宝 `.taobao.com` 补齐 `SameSite=None; Secure`，解决 `page.cainiao.com → h5api.m.taobao.com` 跨站掉登录；
     * - 自动清理拼多多 `.yangkeduo.com` 冲突副本并将 `PDDAccessToken` 镜像至 `.pinduoduo.com`，解决 `api.pinduoduo.com` 40001 循环。
     */
    suspend fun hydrateIdentityWebCookies(platform: IdentityPlatform) {
        val jar = webVault.loadStoredCookieJarForWeb(platform.toEcommercePlatform())
        IdentityWebCookieSync.applyBridgeSync(
            platform = platform,
            vaultCookiesByDomain = jar?.cookiesByDomain().orEmpty(),
        )
    }

    /**
     * 身份码内嵌 WebView 每次完成页面跳转或登录回调时调用：
     * 1. 立即执行跨站 Cookie 桥接（如将刚登录获取的新 `PDDAccessToken` 同步至 `.pinduoduo.com`，
     *    或将淘宝新 Cookie 升级为 `SameSite=None; Secure`）；
     * 2. 若检测到有效登录态，静默回写至加密保险箱，与「账号管理」双向打通。
     */
    fun syncLiveIdentitySession(platform: IdentityPlatform) {
        IdentityWebCookieSync.applyBridgeSync(platform)
        val ecomPlatform = platform.toEcommercePlatform()
        val harvested = IdentityWebCookieSync.harvestLiveDomainCookies(ecomPlatform, syncBridgeFirst = false)
        if (harvested.isEmpty()) return
        val merged = parseMergedCookiePairs(harvested)
        if (!ecomPlatform.hasValidAuthCookies(merged)) return
        viewModelScope.launch {
            runCatching {
                webVault.syncPlatformCookiesSilently(ecomPlatform, harvested)
                ParcelSyncScheduler.reconcile(appContext, repository)
            }
        }
    }

    fun openPddSubAccountGuide() {
        transient.update { it.copy(showPddSubAccountGuide = true) }
    }

    fun closePddSubAccountGuide() {
        transient.update { it.copy(showPddSubAccountGuide = false) }
    }

    fun markPickedUp(record: ParcelRecord) {
        viewModelScope.launch {
            if (repository.markPickedUp(record.id)) {
                postUndoableMessage(
                    msg = "已标记为已取件",
                    undoParcelIds = listOf(record.id),
                )
            }
        }
    }

    fun markStationPickedUp(stationName: String) {
        viewModelScope.launch {
            val targets = state.value.pendingGroups
                .firstOrNull { it.stationName == stationName }
                ?.parcels
                .orEmpty()
            if (targets.isEmpty()) return@launch
            val pickedIds = mutableListOf<String>()
            for (record in targets) {
                if (repository.markPickedUp(record.id)) {
                    pickedIds += record.id
                }
            }
            if (pickedIds.isNotEmpty()) {
                postUndoableMessage(
                    msg = "已一键取走 ${pickedIds.size} 件包裹",
                    undoParcelIds = pickedIds,
                )
            }
        }
    }

    fun undoMarkPickedUp(recordIds: List<String>) {
        if (recordIds.isEmpty()) return
        viewModelScope.launch {
            var restored = 0
            for (id in recordIds) {
                if (repository.restoreFromPickedUp(id)) {
                    restored++
                }
            }
            if (restored > 0) {
                postMessage(if (restored > 1) "已撤销批量取件" else "已撤销操作")
            }
        }
    }

    fun restoreToPending(record: ParcelRecord) {
        viewModelScope.launch {
            if (repository.restoreFromPickedUp(record.id)) {
                postMessage("已恢复至${if (record.pickupCode != null) "待取件" else "运输中"}")
            }
        }
    }

    fun deleteParcel(record: ParcelRecord) {
        viewModelScope.launch {
            if (repository.deleteParcel(record.id)) {
                postMessage("已删除包裹记录")
            }
        }
    }

    fun clearPickedUpParcels() {
        viewModelScope.launch {
            val removed = repository.clearPickedUpParcels()
            if (removed > 0) {
                postMessage("已清空 $removed 条已取件历史归档")
            }
        }
    }

    // ---------------------------------------------------------------- 驿站别名与独立退出登录

    fun saveStationAlias(rawStation: String, targetStation: String) {
        val raw = rawStation.trim()
        val target = targetStation.trim()
        if (raw.isEmpty() || target.isEmpty()) {
            postMessage("请填写原驿站名称与合并后的标准名称")
            return
        }
        viewModelScope.launch {
            store.setStationAlias(raw, target)
            postMessage("已添加驿站别名：$raw → $target")
        }
    }

    fun removeStationAlias(rawStation: String) {
        viewModelScope.launch {
            store.removeStationAlias(rawStation)
            postMessage("已移除驿站别名：$rawStation")
        }
    }

    /**
     * 按平台单独退出登录：仅清理目标平台域名下的 Cookie、WebStorage 与本地账号凭据，不影响其他平台。
     */
    fun logoutPlatform(platform: IdentityPlatform) {
        viewModelScope.launch {
            PlatformSessionCleaner.clearPlatformWebSession(platform)
            platform.parcelSourceOrNull?.let { src ->
                store.removeAccountsBySource(src)
            }
            runCatching { ParcelSyncScheduler.reconcile(appContext, repository) }
            transient.update { cur ->
                val nextVer = (cur.webSessionClearedVersion[platform] ?: 0) + 1
                cur.copy(
                    webSessionClearedVersion = cur.webSessionClearedVersion + (platform to nextVer),
                    snackbarEvent = ParcelSnackbarEvent("已单独清除「${platform.shortLabel}」登录态与站点 Cookie"),
                )
            }
        }
    }

    fun clearSyncLogs() {
        viewModelScope.launch {
            store.clearSyncLogs()
            postMessage("已清空同步日志")
        }
    }

    fun consumeSnackbar() {
        transient.update { it.copy(snackbarEvent = null) }
    }

    fun postMessage(msg: String) {
        transient.update { it.copy(snackbarEvent = ParcelSnackbarEvent(message = msg)) }
    }

    private fun postUndoableMessage(msg: String, undoParcelIds: List<String>) {
        transient.update {
            it.copy(
                snackbarEvent = ParcelSnackbarEvent(
                    message = msg,
                    actionLabel = "撤销",
                    undoParcelIds = undoParcelIds,
                )
            )
        }
    }
}

fun stationBadgeIcon(stationName: String): ImageVector = when {
    stationName.contains("丰巢") || stationName.contains("柜") -> Icons.Rounded.AllInbox
    else -> Icons.Rounded.Storefront
}
