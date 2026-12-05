package com.fengkao.timetable.data.laundry

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * 智慧笑联设备二维码 / 纯编号解析器：
 * - 二维码含 `/ad/编号` 时提取编号作为 `code`；
 * - 原版前缀格式（含 `-`）中，`code` 为完整编号，`deviceNo` 为最后一个 `-` 后的部分；
 * - 若 URL 含 `tag` 查询参数，一并提取透传给 `mp/mpass/getAppIdByDeviceNo`。
 */
data class LaundryQrParseResult(
    val rawContent: String,
    val url: String = "",
    val code: String,
    val deviceNo: String,
    val tag: String = "",
    val isUrl: Boolean = false,
) {
    val deviceCode: String get() = code
}

object LaundryQrParser {

    private val adPathPattern = Regex("""/ad/([^/?#&\s]+)""", RegexOption.IGNORE_CASE)
    private val paramCodePattern = Regex(
        """(?:[?&#]|^)(?:code|deviceNo|device_no|deviceCode|device_code|did|sn|id)=([^&#\s]+)""",
        RegexOption.IGNORE_CASE,
    )
    private val paramTagPattern = Regex(
        """(?:[?&#]|^)tag=([^&#\s]+)""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(raw: String): LaundryQrParseResult? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null

        val uri = runCatching { URI(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase().orEmpty()
        val isUrl = scheme in setOf("http", "https", "xiaolian", "xlxg")

        val tag = paramTagPattern.find(trimmed)?.groupValues?.getOrNull(1)?.let(::decode).orEmpty()

        val extractedCode = when {
            isUrl -> {
                val fromAd = adPathPattern.find(trimmed)?.groupValues?.getOrNull(1)?.let(::decode)
                val fromQuery = if (fromAd.isNullOrBlank()) {
                    paramCodePattern.find(trimmed)?.groupValues?.getOrNull(1)?.let(::decode)
                } else null
                val fromLastSegment = if (fromAd.isNullOrBlank() && fromQuery.isNullOrBlank()) {
                    uri?.path?.split('/')?.map(::decode)?.lastOrNull { it.isNotBlank() }
                } else null
                (fromAd ?: fromQuery ?: fromLastSegment).orEmpty().trim()
            }
            else -> trimmed
        }

        if (extractedCode.isBlank()) return null

        val deviceNo = if ('-' in extractedCode) {
            extractedCode.substringAfterLast('-').ifBlank { extractedCode }
        } else {
            extractedCode
        }

        return LaundryQrParseResult(
            rawContent = trimmed,
            url = if (isUrl) trimmed else "",
            code = extractedCode,
            deviceNo = deviceNo,
            tag = tag,
            isUrl = isUrl,
        )
    }

    private fun decode(value: String): String = runCatching {
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    }.getOrDefault(value)
}
