package com.fengkao.timetable.data.parcel

/**
 * 物流轨迹 / 取件文案解析结果。
 */
data class ParsedParcel(
    val pickupCode: String? = null,
    val station: String? = null,
    val trackingNo: String? = null,
    val trackingTail: String? = null,
    val carrier: String? = null,
    val status: ParcelStatus = if (pickupCode != null) ParcelStatus.PENDING_PICKUP else ParcelStatus.IN_TRANSIT,
    val latestTrace: String? = null,
)

/**
 * 校园快递取件文案规则解析引擎（供小米智能助理及电商平台物流轨迹提取取件码与驿站名称）。
 *
 * 覆盖主流校园驿站与快递柜：
 * - 菜鸟驿站、丰巢快递柜、兔喜生活、妈妈驿站、多多买菜/拼多多驿站、京东快递/自提柜、顺丰速运等。
 * - 严格过滤纯数字验证码、银行账单动账、金额、手机号与营业时间等误报。
 */
object NotificationParser {

    private const val MAX_TEXT_LENGTH = 1000

    private val KNOWN_EXPRESS_PACKAGES = setOf(
        "com.cainiao.wireless",      // 菜鸟
        "com.fcbox.hiveconsumer",    // 丰巢
        "com.sf.activity",           // 顺丰速运
        "com.jingdong.app.mall",     // 京东
        "com.jd.express",            // 京东快递
        "com.xunmeng.pinduoduo",     // 拼多多 / 多多买菜
        "com.taobao.taobao",         // 淘宝
        "com.zto.consumer",          // 中通 / 兔喜
        "com.yto.express",           // 圆通 / 妈妈驿站
    )

    // 明确的验证码 / 账号安全验证短信特征（命中且无取件码时直接拦截）
    private val OTP_NOISE_REGEX = Regex(
        "(?:(?:登录|注册|绑定|解绑|找回|修改|重置|动态|安全|身份|手机|短信|支付|交易)\\s*(?:验证码|校验码|动态码|随机码|口令))|" +
            "(?:(?:验证码|校验码|动态码|随机码)[^，。！？,!；;\\n]{0,24}(?:请勿|切勿|勿向|分钟内|秒内|有效|本人操作))|" +
            "(?:(?:请勿|切勿)[^，。！？,!；;\\n]{0,12}(?:验证码|校验码|动态码))"
    )

    // 银行 / 支付 / 账单 / 营销噪音（无明确驿站与取件码时直接拦截）
    private val FINANCIAL_NOISE_REGEX = Regex(
        "储蓄卡|信用卡|借记卡|银行|账户余额|可用余额|支出|收入|消费人民币|转账|还款|账单|花呗|白条|中奖|退订回"
    )

    private val PICKUP_KEYWORD_REGEX = Regex(
        "(?:取件|提货|自提|取货|开箱|出库)(?:码|密码)|请凭|凭码|前往.*?取|及时取件|尽快取件|待取件|已到站|已存入|已放入|已投递"
    )

    private val EXPRESS_CONTEXT_REGEX = Regex(
        "快递|快件|包裹|运单|单号|驿站|快递柜|丰巢|智能柜|自提柜|自提点|代收点|快递超市|" +
            "菜鸟|兔喜|妈妈驿站|多多买菜|多多驿站|顺丰|京东快递|京东物流|圆通|中通|申通|韵达|极兔|邮政|EMS|德邦|丹鸟|派送|签收"
    )

    private val URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
    private val TIME_RANGE_REGEX = Regex("\\b\\d{1,2}:\\d{2}(?:\\s*[-~至到]\\s*\\d{1,2}:\\d{2})?\\b")
    private val PHONE_NUMBER_REGEX = Regex("(?<!\\d)(?:(?:\\+?86[-\\s]?)?1[3-9]\\d{9}|0\\d{2,3}-\\d{7,8}|400-?\\d{3}-?\\d{4}|95\\d{3,4})(?!\\d)")
    private val AMOUNT_REGEX = Regex("\\d+(?:\\.\\d{1,2})?\\s*(?:元|块|RMB|rmb)")

    // 带标准快递前缀的运单号（高置信度，支持剪贴板裸单号识别）
    private val PREFIXED_TRACKING_REGEX = Regex(
        "(?<![A-Za-z0-9])((?:SF|YT|ZT|ZTO|STO|YD|JT|JDVA|JDV|JDX|JD|DPK|EMS|KY)\\s*\\d{9,15}|E[A-Z]\\d{9}CN)(?![A-Za-z0-9])",
        RegexOption.IGNORE_CASE,
    )

    // 显式标注「运单号/快递单号/单号」的单号（含 12~15 位纯数字运单）
    private val LABELED_TRACKING_REGEX = Regex(
        "(?:运单号|快递单号|快件单号|包裹单号|单号)\\s*(?:为|是)?[：:\\s#【\\[（(]*([A-Za-z]{0,4}\\d{10,16})(?![A-Za-z0-9])"
    )

    // 在明确有快递公司上下文时出现的括号或空格分隔 12~15 位纯数字单号（排除 11 位手机号）
    private val CONTEXT_NUMERIC_TRACKING_REGEX = Regex(
        "(?:包裹|快件|快递|圆通|中通|申通|韵达|极兔|邮政|德邦)[\\s:：()（）【】\\[\\]]*(\\d{12,15})(?!\\d)"
    )

    // 运单后 4 位尾号提取（避免命中银行卡尾号，要求前文为快递上下文）
    private val TAIL_AFTER_LABEL_REGEX = Regex(
        "(?:运单|快递|快件|包裹|单号)?\\s*(?:尾号|后四位|后4位)\\s*(?:为|是)?[：:\\s（(【\\[]*([A-Za-z0-9]{4})(?![A-Za-z0-9])"
    )

    // 显式标注「取件码/提货码/自提码/取货码/开箱码」
    private val EXPLICIT_PICKUP_CODE_REGEX = Regex(
        "(?:取件|提货|自提|取货|开箱)(?:码|密码)\\s*(?:为|是)?[：:\\s【\\[「（(]*" +
            "([A-Za-z0-9]{1,5}(?:-[A-Za-z0-9]{1,6}){1,3}|[A-Za-z]\\d{2,8}|\\d{4,8}[A-Za-z]?)" +
            "(?![A-Za-z0-9])"
    )

    // 「请凭 12-3-4567 前往...取件」或「凭A1-3092到...取」
    private val CREDENTIAL_PICKUP_CODE_REGEX = Regex(
        "凭\\s*(?:取件码|提货码|自提码|取货码|开箱码)?[：:\\s【\\[「]*" +
            "([A-Za-z0-9]{1,5}(?:-[A-Za-z0-9]{1,6}){1,3}|[A-Za-z]\\d{2,8}|\\d{4,8})" +
            "(?=[\\s】\\]」)*(]*(?:前往|到|至|移步|取|领|开柜|开箱|自提))"
    )

    // 典型三段式驿站货架码（如 12-3-4567、A2-3-1048），仅在已命中驿站名时兜底提取
    private val SHELF_THREE_SEG_REGEX = Regex(
        "(?<![A-Za-z0-9:-])([A-Za-z0-9]{1,3}-\\d{1,3}-\\d{3,5})(?![A-Za-z0-9:-])"
    )

    // 方位动词 + 具体门店/楼栋驿站名
    private val LOCATION_STATION_REGEX = Regex(
        "(?:已到达|已到|已存入|存入|已放入|放入|已投递至|投递至|送达至|送至|到达|前往|移步至|移步|位于|地址[：:]|到|至)\\s*[【\\[]?" +
            "([^，。！？,!\\s；;（）()【】\\[\\]]{0,16}?" +
            "(?:菜鸟驿站|丰巢(?:智能)?(?:快递)?柜|丰巢自提柜|丰巢|兔喜(?:生活|快递超市|驿站)|" +
            "圆通妈妈驿站|妈妈驿站|多多买菜(?:代收点|驿站)?|拼多多驿站|多多驿站|" +
            "京东(?:快递)?(?:自提柜|快递柜|自提点|营业部|派)|顺丰(?:服务点|驿站|快递柜|自提柜)|" +
            "近邻宝(?:快递柜)?|快宝驿站|小兵驿站|智能(?:快递)?柜|快递柜|自提柜|快递超市|代收点|驿站))[】\\]]?"
    )

    // 方括号【...】内的具体驿站名
    private val BRACKET_STATION_REGEX = Regex(
        "[【\\[]([^【】\\[\\]\\s]{2,18}?(?:菜鸟驿站|丰巢(?:智能)?(?:快递)?柜|丰巢|兔喜(?:生活|快递超市|驿站)?|" +
            "妈妈驿站|多多买菜|多多驿站|拼多多驿站|京东(?:快递)?(?:自提柜|快递柜|自提点|派)?|" +
            "顺丰(?:服务点|驿站)|近邻宝|快宝驿站|小兵驿站|驿站|快递柜|自提柜))[】\\]]"
    )

    /**
     * 解析系统通知栏或短信文本（严格要求快递/驿站上下文，杜绝聊天、验证码或账单误触发）。
     */
    fun parseNotification(
        text: String,
        title: String? = null,
        packageName: String? = null,
    ): ParsedParcel? {
        val rawBody = text.trim()
        val rawTitle = title?.trim().orEmpty()
        if (rawBody.isEmpty() && rawTitle.isEmpty()) return null

        val combined = if (rawTitle.isNotEmpty() && !rawBody.startsWith(rawTitle)) {
            "$rawTitle $rawBody"
        } else {
            rawBody
        }
        if (combined.length > MAX_TEXT_LENGTH) return null

        // 1. 纯数字 / 纯金额 / 纯手机号快速拦截（避免将 6 位验证码、11 位手机号、14 位流水号误识别为运单或取件码）
        val compactNoSpace = combined.filterNot(Char::isWhitespace)
        if (compactNoSpace.all { it.isDigit() || it == '.' || it == '-' || it == '+' }) {
            // 纯数字（如 "482910"、"13800138000"、"75812345678901"）或纯金额（"128.50"）一律过滤
            // 注：形如 "12-3-4567" 的纯货架码亦需要至少搭配驿站/取件上下文才可判定为包裹
            return null
        }

        // 2. 拦截登录/安全/支付验证码短信
        val hasExplicitPickupLabel = Regex("(?:取件|提货|自提|取货|开箱)(?:码|密码)").containsMatchIn(combined)
        if (OTP_NOISE_REGEX.containsMatchIn(combined) && !hasExplicitPickupLabel) {
            return null
        }

        // 3. 拦截银行动账、消费账单与营销短信
        val hasExpressContext = EXPRESS_CONTEXT_REGEX.containsMatchIn(combined) ||
            (packageName != null && packageName in KNOWN_EXPRESS_PACKAGES && PICKUP_KEYWORD_REGEX.containsMatchIn(combined))
        if (FINANCIAL_NOISE_REGEX.containsMatchIn(combined) && !hasExplicitPickupLabel) {
            return null
        }

        // 4. 构造剥离 URL、电话号码、时间段与金额后的安全提取副本，防止干扰单号/取件码正则
        val sanitized = combined
            .replace(URL_REGEX, " ")
            .replace(TIME_RANGE_REGEX, " ")
            .replace(AMOUNT_REGEX, " ")

        // 先提取带前缀或带标签的完整运单号（在剥离手机号之前先排除 11 位手机号干扰）
        val trackingNo = extractTrackingNo(
            sanitized = sanitized,
            hasExpressContext = hasExpressContext,
        )

        // 再剥离手机号与已识别出的完整运单号，避免运单号或手机号尾段被误抽成取件码
        val sanitizedForPickup = sanitized
            .let { s -> if (trackingNo != null) s.replace(trackingNo, " ", ignoreCase = true) else s }
            .replace(PHONE_NUMBER_REGEX, " ")

        val station = extractStation(sanitized, packageName, hasExplicitPickupLabel)
        val pickupCode = extractPickupCode(
            sanitized = sanitizedForPickup,
            hasStation = station != null,
            trackingNo = trackingNo,
        )

        // 若无快递上下文、取件标签或驿站特征，直接判为非快递通知
        if (!hasExpressContext && !hasExplicitPickupLabel && station == null) {
            return null
        }

        val carrier = extractCarrier(sanitized, trackingNo, packageName, station)

        // 最终有效性校验：必须至少提取到「取件码」或「完整运单号」之一
        if (pickupCode == null && trackingNo == null) {
            return null
        }
        val trackingTail = if (trackingNo != null) {
            ParcelNormalizer.extractTrackingTail(trackingNo)
        } else {
            extractTrackingTail(sanitizedForPickup, pickupCode)
        }
        // 仅有取件码时，需同时具备驿站、快递公司或明确取件语境之一，防止普通连字符编号误报
        if (pickupCode != null && trackingNo == null && station == null && carrier == null && !hasExplicitPickupLabel) {
            return null
        }

        val status = resolveStatus(combined, pickupCode)
        val finalStation = station ?: inferFallbackStation(combined, packageName, carrier, pickupCode)

        return ParsedParcel(
            pickupCode = pickupCode,
            station = finalStation,
            trackingNo = trackingNo,
            trackingTail = trackingTail,
            carrier = carrier,
            status = status,
            latestTrace = rawBody.takeIf { it.isNotEmpty() },
        )
    }

    private fun extractTrackingNo(
        sanitized: String,
        hasExpressContext: Boolean,
    ): String? {
        // 1. 标准字母前缀运单号（SF / YT / ZT / JD / JT / STO / YD / EMS / DPK）
        if (hasExpressContext) {
            PREFIXED_TRACKING_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.let { matched ->
                val norm = ParcelNormalizer.normalizeTrackingNo(matched)
                if (norm != null) return norm
            }
        }

        // 2. 显式标注「运单号 / 单号」
        LABELED_TRACKING_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.let { matched ->
            if (!isLikelyMobilePhone(matched)) {
                val norm = ParcelNormalizer.normalizeTrackingNo(matched)
                if (norm != null) return norm
            }
        }

        // 3. 快递公司名称紧邻的 12~15 位纯数字单号
        if (hasExpressContext) {
            CONTEXT_NUMERIC_TRACKING_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.let { matched ->
                if (!isLikelyMobilePhone(matched)) {
                    return ParcelNormalizer.normalizeTrackingNo(matched)
                }
            }
        }

        return null
    }

    private fun extractPickupCode(
        sanitized: String,
        hasStation: Boolean,
        trackingNo: String?,
    ): String? {
        EXPLICIT_PICKUP_CODE_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.let { raw ->
            val code = ParcelNormalizer.normalizePickupCode(raw)
            if (isValidPickupCodeCandidate(code, trackingNo)) return code
        }

        CREDENTIAL_PICKUP_CODE_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.let { raw ->
            val code = ParcelNormalizer.normalizePickupCode(raw)
            if (isValidPickupCodeCandidate(code, trackingNo)) return code
        }

        if (hasStation) {
            SHELF_THREE_SEG_REGEX.find(sanitized)?.groupValues?.getOrNull(1)?.let { raw ->
                val code = ParcelNormalizer.normalizePickupCode(raw)
                if (isValidPickupCodeCandidate(code, trackingNo)) return code
            }
        }

        return null
    }

    private fun isValidPickupCodeCandidate(code: String?, trackingNo: String?): Boolean {
        if (code.isNullOrBlank()) return false
        if (!code.any(Char::isDigit)) return false
        if (trackingNo != null && code.equals(trackingNo, ignoreCase = true)) return false
        // 拦截 11 位手机号或超长纯数字串被误识别为取件码（丰巢等快递柜纯数字取件码最长 8 位）
        if (code.all(Char::isDigit) && (code.length < 4 || code.length > 8)) return false
        return true
    }

    private fun extractStation(
        sanitized: String,
        packageName: String?,
        hasExplicitPickupLabel: Boolean,
    ): String? {
        val candidates = mutableListOf<String>()

        // 1. 正文方位词后的具体门店/楼栋驿站名（如「已到南区商业街菜鸟驿站」「存入3号楼丰巢智能柜」）
        LOCATION_STATION_REGEX.findAll(sanitized).forEach { match ->
            cleanStationCandidate(match.groupValues[1])?.let(candidates::add)
        }

        // 2. 【...】括号中的驿站名（如「【一食堂菜鸟驿站】」「【丰巢】」）
        BRACKET_STATION_REGEX.findAll(sanitized).forEach { match ->
            cleanStationCandidate(match.groupValues[1])?.let(candidates::add)
        }

        if (candidates.isNotEmpty()) {
            // 优先选择信息量更丰富（带校区/楼栋前缀）的具体驿站名
            return candidates.maxByOrNull { scoreStationSpecificity(it) }
        }

        // 3. 关键字兜底
        return when {
            sanitized.contains("菜鸟驿站") -> "菜鸟驿站"
            sanitized.contains("丰巢") -> "丰巢快递柜"
            sanitized.contains("兔喜快递超市") -> "兔喜快递超市"
            sanitized.contains("兔喜") -> "兔喜生活"
            sanitized.contains("妈妈驿站") -> "妈妈驿站"
            sanitized.contains("多多买菜") || sanitized.contains("多多驿站") || sanitized.contains("拼多多驿站") -> "多多驿站"
            sanitized.contains("京东自提柜") || sanitized.contains("京东快递柜") -> "京东自提柜"
            sanitized.contains("京东派") || sanitized.contains("京东自提") -> "京东快递自提点"
            sanitized.contains("顺丰服务点") || sanitized.contains("顺丰驿站") -> "顺丰服务点"
            sanitized.contains("近邻宝") -> "近邻宝快递柜"
            sanitized.contains("快宝驿站") -> "快宝驿站"
            hasExplicitPickupLabel && packageName == "com.cainiao.wireless" -> "菜鸟驿站"
            hasExplicitPickupLabel && packageName == "com.fcbox.hiveconsumer" -> "丰巢快递柜"
            else -> null
        }
    }

    private fun inferFallbackStation(
        combined: String,
        packageName: String?,
        carrier: String?,
        pickupCode: String?,
    ): String? {
        if (pickupCode == null) return null
        return when {
            combined.contains("菜鸟") || packageName == "com.cainiao.wireless" -> "菜鸟驿站"
            combined.contains("拼多多") || packageName == "com.xunmeng.pinduoduo" -> "多多驿站"
            carrier == "京东快递" -> "京东快递自提点"
            carrier == "顺丰速运" -> "顺丰服务点"
            else -> null
        }
    }

    private fun cleanStationCandidate(raw: String): String? {
        var cleaned = raw.trim()
            .trim('【', '】', '[', ']', '(', ')', '（', '）', ':', '：', ',', '，', '。')
        val stripPrefixes = listOf(
            "您的包裹", "您的快件", "您的快递", "你的包裹", "你的快件",
            "包裹", "快件", "快递",
        )
        for (prefix in stripPrefixes) {
            if (cleaned.startsWith(prefix) && cleaned.length > prefix.length + 1) {
                cleaned = cleaned.removePrefix(prefix)
            }
        }
        // 排除误将「顺丰快件已存入东门顺丰丰巢柜」整段吃进来的情况：若内部仍含动作词，截取动作词之后的部分
        val innerVerb = Regex("(?:已到达|已到|已存入|存入|已放入|放入|到达|前往)").findAll(cleaned).lastOrNull()
        if (innerVerb != null && innerVerb.range.last + 1 < cleaned.length) {
            cleaned = cleaned.substring(innerVerb.range.last + 1)
        }
        return cleaned.takeIf { it.length in 2..24 }
    }

    private fun scoreStationSpecificity(station: String): Int {
        val genericBrands = setOf(
            "菜鸟驿站", "菜鸟", "丰巢", "丰巢快递柜", "丰巢智能柜",
            "兔喜", "兔喜生活", "兔喜驿站", "兔喜快递超市",
            "妈妈驿站", "圆通妈妈驿站", "多多买菜", "多多驿站", "拼多多驿站",
            "京东快递", "京东自提柜", "顺丰服务点", "驿站", "快递柜", "自提柜", "代收点",
        )
        return if (station in genericBrands) station.length else station.length + 20
    }

    private fun extractTrackingTail(sanitized: String, pickupCode: String?): String? {
        TAIL_AFTER_LABEL_REGEX.findAll(sanitized).forEach { match ->
            val candidate = match.groupValues[1].uppercase()
            if (pickupCode == null || !pickupCode.equals(candidate, ignoreCase = true)) {
                return candidate
            }
        }
        return null
    }

    private fun extractCarrier(
        sanitized: String,
        trackingNo: String?,
        packageName: String?,
        station: String?,
    ): String? {
        // 1. 优先从正文显式快递品牌识别（例如顺丰快件存入丰巢柜，快递公司仍应为顺丰速运）
        ParcelCarrierRegistry.matchFromText(sanitized)?.let { return it }

        // 2. 从运单号标准前缀推断
        if (trackingNo != null) {
            ParcelCarrierRegistry.matchFromTrackingPrefix(trackingNo)?.let { return it }
        }

        // 3. 从专属京东标识或通知来源包名推断
        return when {
            sanitized.contains("【京东】") && station?.contains("京东") == true -> "京东快递"
            packageName == "com.sf.activity" -> "顺丰速运"
            packageName == "com.jd.express" -> "京东快递"
            else -> null
        }
    }

    private fun resolveStatus(text: String, pickupCode: String?): ParcelStatus = when {
        Regex("已取件|已取出|已签收|签收成功").containsMatchIn(text) && pickupCode == null -> ParcelStatus.PICKED_UP
        pickupCode != null || Regex("待取件|请及时取件|尽快取件|凭.*?取").containsMatchIn(text) -> ParcelStatus.PENDING_PICKUP
        else -> ParcelStatus.IN_TRANSIT
    }

    private fun isLikelyMobilePhone(digits: String): Boolean =
        digits.length == 11 && digits.startsWith("1") && digits[1] in '3'..'9'
}
