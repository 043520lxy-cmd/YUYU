package com.fengkao.timetable.data.parcel

import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID

/**
 * 包裹三态流转状态机：IN_TRANSIT(0) -> PENDING_PICKUP(1) -> PICKED_UP(2)。
 */
@Serializable
enum class ParcelStatus(val stage: Int) {
    IN_TRANSIT(0),
    PENDING_PICKUP(1),
    PICKED_UP(2),
}

/**
 * 细分物流阶段（用于全网物流展示及后台「变为派送中 / 已到站待取」通知触发）。
 */
@Serializable
enum class DeliveryStage(val rank: Int, val label: String) {
    UNSHIPPED(0, "未发货"),
    SHIPPED(1, "已发货"),
    IN_TRANSIT(2, "运输中"),
    DELIVERING(3, "派送中"),
    ARRIVED_STATION(4, "待取件"),
    SIGNED(5, "已签收"),
}

/**
 * 包裹数据来源枚举。
 */
@Serializable
enum class ParcelSource {
    NOTIFICATION,
    CLIPBOARD,
    XIAOMI,
    TAOBAO,
    JD,
    PDD,
    MANUAL,
}

/**
 * 统一包裹记录模型。
 *
 * 所有字段均仅在设备本地持久化，严禁上传任何外部或自建服务器。
 */
@Serializable
data class ParcelRecord(
    val id: String = UUID.randomUUID().toString(),
    val trackingNo: String? = null,
    val trackingTail: String? = null,
    val pickupCode: String? = null,
    val station: String? = null,
    val title: String? = null,
    val carrier: String? = null,
    val status: ParcelStatus = ParcelStatus.IN_TRANSIT,
    val sources: Set<ParcelSource> = emptySet(),
    val latestTrace: String? = null,
    val etaText: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val manualPickedUp: Boolean = false,
    /** 记录当前 title 所属来源，用于多次同步时维持「用户备注 > 电商商品名 > 快递默认文案」优先级 */
    val titleSource: ParcelSource? = null,
    /** 记录当前 pickupCode / station 所属来源，用于维持「通知/驿站源 > 电商源」优先级 */
    val pickupSource: ParcelSource? = null,
    /** 细分物流阶段（如区分在途中的「未发货 / 运输中 / 派送中」） */
    val deliveryStage: DeliveryStage? = null,
    /** 电商平台商品封面缩略图 URL（仅本地缓存展示，不上传） */
    val imageUrl: String? = null,
    /** 确定性电商平台订单标识（如 `tb_order_<id>` / `jd_order_<id>` / `pdd_order_<sn>`），用于未发货→已发货平滑合一与跨源去重 */
    val platformOrderId: String? = null,
)

/**
 * 绑定的外部快递/电商账号元数据（敏感凭据与完整手机号经 Crypto.kt 加密后独立保存）。
 */
@Serializable
data class ParcelAccount(
    val id: String,
    val source: ParcelSource,
    val displayName: String,
    /** 经加密存储的关联手机号密文列表 */
    val encryptedPhones: List<String> = emptyList(),
    val enabled: Boolean = true,
    val sessionExpired: Boolean = false,
    val lastSyncAt: Long = 0L,
)

/**
 * 手动已取件锁定标记：防止清理或重复同步旧数据时将已取包裹错误回滚为待取件。
 */
@Serializable
data class ManualPickupMark(
    val recordId: String,
    val trackingNo: String? = null,
    val normalizedStation: String? = null,
    val pickupCode: String? = null,
    val markedAt: Long = System.currentTimeMillis(),
    val platformOrderId: String? = null,
)

@Serializable
enum class SyncOutcome {
    SUCCESS,
    PARTIAL,
    NEED_LOGIN,
    FAILURE,
}

/**
 * 集中身份码支持的平台枚举（支持自定义排序与显隐）。
 */
@Serializable
enum class IdentityPlatform(
    val id: String,
    val label: String,
    val shortLabel: String,
) {
    PDD("pdd", "拼多多取件码", "拼多多"),
    TAOBAO("taobao", "淘宝身份码", "淘宝"),
    JD("jd", "京东快递", "京东"),
    CAINIAO("cainiao", "菜鸟裹裹", "菜鸟");

    companion object {
        fun fromId(id: String): IdentityPlatform? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 身份码面板偏好设置。
 */
@Serializable
data class IdentityCodePrefs(
    val orderedIds: List<String> = IdentityPlatform.entries.map { it.id },
    val hiddenIds: Set<String> = emptySet(),
    val pddWebRiskAcknowledged: Boolean = false,
    val pddUseEmbeddedWeb: Boolean = false,
    val autoBrighten: Boolean = true,
    val directJumpApp: Boolean = false,
) {
    fun orderedPlatforms(): List<IdentityPlatform> {
        val saved = orderedIds.mapNotNull(IdentityPlatform::fromId).distinct()
        val missing = IdentityPlatform.entries.filterNot { it in saved }
        return saved + missing
    }

    fun visiblePlatforms(): List<IdentityPlatform> {
        val visible = orderedPlatforms().filterNot { it.id in hiddenIds }
        return visible.ifEmpty { listOf(IdentityPlatform.PDD) }
    }
}

/**
 * 每日定时自动刷新时间点（24 小时制，按时刻排序去重）。
 */
@Serializable
data class ParcelRefreshTime(
    val hour: Int,
    val minute: Int,
) : Comparable<ParcelRefreshTime> {
    val minuteOfDay: Int get() = hour * 60 + minute

    fun format(): String = "%02d:%02d".format(Locale.US, hour, minute)

    override fun compareTo(other: ParcelRefreshTime): Int =
        minuteOfDay.compareTo(other.minuteOfDay)

    companion object {
        val DEFAULTS: List<ParcelRefreshTime> = listOf(
            ParcelRefreshTime(0, 0),
            ParcelRefreshTime(9, 30),
            ParcelRefreshTime(11, 30),
            ParcelRefreshTime(15, 30),
            ParcelRefreshTime(17, 0),
            ParcelRefreshTime(19, 0),
        )

        fun normalize(times: Iterable<ParcelRefreshTime>): List<ParcelRefreshTime> =
            times
                .filter { it.hour in 0..23 && it.minute in 0..59 }
                .distinctBy { it.minuteOfDay }
                .sorted()
    }
}

/**
 * 同步状态摘要日志（ParcelStore 保留最近 100 条）。
 */
@Serializable
data class ParcelSyncLog(
    val timestamp: Long = System.currentTimeMillis(),
    val source: ParcelSource,
    val outcome: SyncOutcome,
    val summary: String,
    val itemCount: Int = 0,
)

object ParcelNormalizer {

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val JD_SUB_PARCEL_SUFFIX_REGEX = Regex("^(JD[A-Z0-9]{8,20})-(?:\\d+-?){1,3}$")
    private val FULLWIDTH_PARENS = mapOf('（' to '(', '）' to ')', '【' to '[', '】' to ']')

    /**
     * 标准化运单号：去除所有空白字符并转为大写，同时剥离京东子母件末尾分包后缀（如 `-1-1` / `-1-1-`）；空串返回 null。
     */
    fun normalizeTrackingNo(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(WHITESPACE_REGEX, "")
            .trim('-', ':', '：', '#', ',', '，', '.', '。')
            .uppercase()
        val canonical = JD_SUB_PARCEL_SUFFIX_REGEX.matchEntire(cleaned)?.groupValues?.getOrNull(1) ?: cleaned
        return canonical.takeIf { it.length >= 6 && it.any(Char::isDigit) }
    }

    /**
     * 提取运单后 4 位尾号（优先从完整运单号截取，否则使用显式提供的尾号）。
     */
    fun extractTrackingTail(trackingNo: String?, explicitTail: String? = null): String? {
        val normNo = normalizeTrackingNo(trackingNo)
        if (normNo != null && normNo.length >= 4) {
            return normNo.takeLast(4)
        }
        if (explicitTail.isNullOrBlank()) return null
        val cleanedTail = explicitTail.replace(WHITESPACE_REGEX, "").uppercase()
        return cleanedTail.takeLast(4).takeIf { it.length == 4 && it.all(Char::isLetterOrDigit) }
    }

    /**
     * 标准化取件码：去首尾与内部多余空格、统一大写、统一连字符。
     */
    fun normalizePickupCode(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .trim()
            .replace(WHITESPACE_REGEX, "")
            .replace('—', '-')
            .replace('－', '-')
            .replace('~', '-')
            .uppercase()
        return cleaned.takeIf { it.isNotEmpty() }
    }

    /**
     * 标准化驿站/快递柜名称：
     * 1. 去空白、统一括号符号；
     * 2. 应用用户自定义驿站别名映射；
     * 3. 统一品牌后缀写法（例如「丰巢」与「丰巢快递柜」归一为「丰巢快递柜」），
     *    但保留具体校区/楼栋/门店前缀（例如「南区菜鸟驿站」与「北区菜鸟驿站」绝不混同）。
     */
    fun normalizeStation(raw: String?, aliases: Map<String, String> = emptyMap()): String? {
        if (raw.isNullOrBlank()) return null
        val compact = buildString(raw.length) {
            for (ch in raw) {
                if (ch.isWhitespace()) continue
                append(FULLWIDTH_PARENS[ch] ?: ch)
            }
        }.trim('[', ']')
        if (compact.isEmpty()) return null

        aliases[compact]?.takeIf { it.isNotBlank() }?.let { mapped ->
            return canonicalizeStationBrand(mapped.replace(WHITESPACE_REGEX, ""))
        }
        return canonicalizeStationBrand(compact)
    }

    private fun canonicalizeStationBrand(name: String): String {
        val rules: List<Pair<Regex, String>> = listOf(
            Regex("(?:丰巢智能快递柜|丰巢智能柜|丰巢快递柜|丰巢自提柜|丰巢柜|丰巢)$") to "丰巢快递柜",
            Regex("(?:菜鸟驿站|菜鸟)$") to "菜鸟驿站",
            Regex("(?:兔喜快递超市|兔喜生活|兔喜驿站|兔喜)$") to "兔喜生活",
            Regex("(?:圆通妈妈驿站|妈妈驿站)$") to "妈妈驿站",
            Regex("(?:多多买菜代收点|多多买菜驿站|多多买菜|拼多多驿站|多多驿站)$") to "多多驿站",
            Regex("(?:京东快递自提柜|京东快递柜|京东自提柜)$") to "京东自提柜",
            Regex("(?:京东快递自提点|京东快递营业部|京东自提点|京东派)$") to "京东快递自提点",
            Regex("(?:顺丰自助柜|顺丰快递柜|顺丰服务点|顺丰驿站)$") to "顺丰服务点",
        )
        for ((pattern, replacement) in rules) {
            if (pattern.containsMatchIn(name)) {
                return pattern.replace(name, replacement)
            }
        }
        return name
    }

    /**
     * 标准化商品封面图 URL：自动补全协议相对链接 `//...` 与京东 `jfs/...` 相对路径，仅保留安全 HTTP(S) 链接。
     */
    fun normalizeImageUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val resolved = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("jfs/") -> "https://img10.360buyimg.com/n2/$trimmed"
            trimmed.startsWith("/jfs/") -> "https://img10.360buyimg.com/n2$trimmed"
            else -> return null
        }
        return resolved.takeIf { it.length in 12..1024 && !it.any(Char::isWhitespace) }
    }

    /**
     * 标准化快递公司名称，便于跨源比对同家快递与过滤泛化默认标题。
     */
    fun normalizeCarrier(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val text = raw.replace(WHITESPACE_REGEX, "")
        return ParcelCarrierRegistry.normalizeName(text) ?: text
    }
}

internal object ParcelCarrierRegistry {
    private data class Spec(
        val canonicalName: String,
        val normalizeKeywords: List<String> = emptyList(),
        val shortCodes: List<String> = emptyList(),
        val textKeywords: List<String> = normalizeKeywords,
        val textIgnoreCaseKeywords: List<String> = emptyList(),
        val trackingPrefixes: List<String> = emptyList(),
    )

    private val SPECS = listOf(
        Spec("顺丰速运", listOf("顺丰"), listOf("SF"), trackingPrefixes = listOf("SF")),
        Spec(
            canonicalName = "京东快递",
            normalizeKeywords = listOf("京东"),
            shortCodes = listOf("JD"),
            textKeywords = listOf("京东快递", "京东快件", "京东物流"),
            trackingPrefixes = listOf("JD"),
        ),
        Spec("圆通速递", listOf("圆通"), listOf("YT"), trackingPrefixes = listOf("YT")),
        Spec("中通快递", listOf("中通"), listOf("ZT", "ZTO"), trackingPrefixes = listOf("ZT")),
        Spec("申通快递", listOf("申通"), listOf("STO"), trackingPrefixes = listOf("STO")),
        Spec("韵达快递", listOf("韵达"), listOf("YD"), trackingPrefixes = listOf("YD")),
        Spec("极兔速递", listOf("极兔"), listOf("JT"), trackingPrefixes = listOf("JT")),
        Spec(
            canonicalName = "邮政快递",
            normalizeKeywords = listOf("邮政"),
            shortCodes = listOf("EMS"),
            textKeywords = listOf("邮政"),
            textIgnoreCaseKeywords = listOf("EMS"),
            trackingPrefixes = listOf("EMS"),
        ),
        Spec("德邦快递", listOf("德邦"), listOf("DPK"), trackingPrefixes = listOf("DPK")),
        Spec("丹鸟物流", listOf("丹鸟")),
        Spec("跨越速运", trackingPrefixes = listOf("KY")),
    )

    fun normalizeName(compactText: String): String? =
        SPECS.firstOrNull { spec ->
            spec.normalizeKeywords.any { compactText.contains(it) } ||
                spec.shortCodes.any { compactText.equals(it, ignoreCase = true) }
        }?.canonicalName

    fun matchFromText(sanitized: String): String? =
        SPECS.firstOrNull { spec ->
            spec.textKeywords.any { sanitized.contains(it) } ||
                spec.textIgnoreCaseKeywords.any { sanitized.contains(it, ignoreCase = true) }
        }?.canonicalName

    fun matchFromTrackingPrefix(trackingNo: String): String? {
        SPECS.firstOrNull { spec -> spec.trackingPrefixes.any { trackingNo.startsWith(it) } }
            ?.let { return it.canonicalName }
        if (trackingNo.startsWith("E") && trackingNo.endsWith("CN")) return "邮政快递"
        return null
    }
}

internal const val PARCEL_ACTIVE_WINDOW_MS = 45L * 24L * 3600L * 1000L

internal const val DEFAULT_MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

internal val DELIVERING_TRACE_HINT_REGEX =
    Regex("派送中|正在派送|正在为您派件|派件员|快递员.*?派件|配送员.*?配送")

internal fun isAddressHintLine(text: String?): Boolean {
    val clean = text?.trim().orEmpty()
    return clean.startsWith("收货地址") || clean.startsWith("送货地址") || clean.startsWith("配送地址")
}

internal fun parseCookieHeaderEntries(raw: String?): List<Pair<String, String>> {
    if (raw.isNullOrBlank()) return emptyList()
    return buildList {
        for (part in raw.split(';')) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val k = part.substring(0, idx).trim()
            val v = part.substring(idx + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) add(k to v)
        }
    }
}

internal fun parseCookieHeaderMap(raw: String?): LinkedHashMap<String, String> {
    val map = LinkedHashMap<String, String>()
    for ((k, v) in parseCookieHeaderEntries(raw)) {
        map[k] = v
    }
    return map
}

internal fun <T> pickNewerTraceEndpoint(
    first: T,
    firstTime: String,
    last: T,
    lastTime: String,
): T {
    val firstTrim = firstTime.trim()
    val lastTrim = lastTime.trim()
    return if (lastTrim.isNotEmpty() && (firstTrim.isEmpty() || lastTrim >= firstTrim)) last else first
}
