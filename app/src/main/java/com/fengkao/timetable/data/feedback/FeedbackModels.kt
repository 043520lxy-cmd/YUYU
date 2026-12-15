package com.fengkao.timetable.data.feedback

import com.fengkao.timetable.data.update.AppBackendConfig
import com.fengkao.timetable.data.update.AppBackendUpdateClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class FeedbackType(val apiValue: String, val label: String) {
    BUG("BUG", "问题反馈"),
    SUGGESTION("SUGGESTION", "功能建议"),
    OTHER("OTHER", "其他"),
}

enum class FeedbackImageFormat(val extension: String, val mimeType: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp"),
}

/** 选图时一次性落盘并冻结的本地附件文件，重试时原样发送不再重新压缩。 */
data class StagedFeedbackImage(
    val id: String,
    val file: File,
    val format: FeedbackImageFormat,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val wasCompressedOrConverted: Boolean,
)

data class FeedbackPayload(
    val requestId: String,
    val content: String,
    val type: FeedbackType = FeedbackType.OTHER,
    val contact: String? = null,
    val appVersionCode: Int,
    val appVersionName: String,
    val channel: String,
    val androidVersion: String? = null,
    val deviceModel: String? = null,
    val installationId: String? = null,
) {
    fun toJsonString(): String = JSONObject().apply {
        put("requestId", requestId)
        put("content", content)
        put("type", type.apiValue)
        put("contact", contact ?: JSONObject.NULL)
        put("appVersionCode", appVersionCode)
        put("appVersionName", appVersionName)
        put("channel", channel)
        put("androidVersion", androidVersion ?: JSONObject.NULL)
        put("deviceModel", deviceModel ?: JSONObject.NULL)
        put("installationId", installationId ?: JSONObject.NULL)
    }.toString()
}

/** 一次冻结的待提交快照：网络失败直接重试时复用完全相同的 requestId、payloadJson 与附件顺序。 */
data class FrozenFeedbackSubmission(
    val requestId: String,
    val payloadJson: String,
    val attachments: List<StagedFeedbackImage>,
)

data class FeedbackReceipt(
    val receiptNo: String,
    val status: String,
    val submittedAt: String,
    val traceId: String?,
    val idempotentReplay: Boolean,
)

sealed interface FeedbackSubmitResult {
    data class Success(val receipt: FeedbackReceipt) : FeedbackSubmitResult
    data class Conflict409(val message: String, val traceId: String?) : FeedbackSubmitResult
    data class ValidationError(val message: String) : FeedbackSubmitResult
    data class Failed(
        val httpStatus: Int?,
        val code: String?,
        val message: String,
        val traceId: String?,
        val retryable: Boolean,
    ) : FeedbackSubmitResult
}

object FeedbackValidator {
    const val MAX_CONTENT_CODE_POINTS = 2000
    const val MAX_CONTACT_LENGTH = 100
    const val MAX_ATTACHMENTS = 5
    const val MAX_PAYLOAD_BYTES = 16 * 1024
    const val MAX_SINGLE_IMAGE_BYTES = 5 * 1024 * 1024L
    const val MAX_SINGLE_IMAGE_PIXELS = 20_000_000L
    const val MAX_TOTAL_ATTACHMENTS_BYTES = 25 * 1024 * 1024L
    const val MAX_MULTIPART_BYTES = 26 * 1024 * 1024L

    fun trimmedCodePointCount(text: String): Int {
        val trimmed = text.trim()
        return trimmed.codePointCount(0, trimmed.length)
    }

    fun validateDraft(
        content: String,
        contact: String?,
        attachments: List<StagedFeedbackImage>,
    ): String? {
        val trimmedContent = content.trim()
        val cp = trimmedContent.codePointCount(0, trimmedContent.length)
        if (cp < 1) return "请填写反馈内容"
        if (cp > MAX_CONTENT_CODE_POINTS) return "反馈内容不能超过 $MAX_CONTENT_CODE_POINTS 个字符（当前 $cp）"

        val trimmedContact = contact?.trim().orEmpty()
        if (trimmedContact.codePointCount(0, trimmedContact.length) > MAX_CONTACT_LENGTH) {
            return "联系方式不能超过 $MAX_CONTACT_LENGTH 个字符"
        }

        if (attachments.size > MAX_ATTACHMENTS) {
            return "最多只能上传 $MAX_ATTACHMENTS 张图片"
        }
        var total = 0L
        for (img in attachments) {
            if (!img.file.exists()) return "有附件文件已失效，请重新选择图片"
            val actualSize = img.file.length()
            if (actualSize <= 0L || actualSize > MAX_SINGLE_IMAGE_BYTES) {
                return "单张图片大小不能超过 5 MiB"
            }
            if (img.width.toLong() * img.height.toLong() > MAX_SINGLE_IMAGE_PIXELS) {
                return "单张图片分辨率不能超过 2000 万像素"
            }
            if (!hasMatchingExtension(img.file.name, img.format)) {
                return "附件扩展名与真实图片格式不匹配"
            }
            total += actualSize
        }
        if (total > MAX_TOTAL_ATTACHMENTS_BYTES) {
            return "图片总大小不能超过 25 MiB"
        }
        return null
    }

    fun hasMatchingExtension(fileName: String, format: FeedbackImageFormat): Boolean {
        val lower = fileName.lowercase()
        return when (format) {
            FeedbackImageFormat.JPEG -> lower.endsWith(".jpg") || lower.endsWith(".jpeg")
            FeedbackImageFormat.PNG -> lower.endsWith(".png")
            FeedbackImageFormat.WEBP -> lower.endsWith(".webp")
        }
    }

    /** 通过文件头魔数识别真实图片格式，绝不轻信文件名或 URI 后缀。 */
    fun detectImageFormat(bytes: ByteArray): FeedbackImageFormat? {
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) {
            return FeedbackImageFormat.JPEG
        }
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
        ) {
            return FeedbackImageFormat.PNG
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return FeedbackImageFormat.WEBP
        }
        return null
    }

    fun newRequestId(): String = UUID.randomUUID().toString().lowercase()
}

/**
 * 提交文字与图片反馈客户端：
 * `POST /api/app/v1/feedbacks`
 * - 使用已知长度的 JSON 字节与本地 File 构建 `MultipartBody`，确保始终发送精确 `Content-Length`（避免 411）。
 * - 首次成功返回 201，幂等重试返回 200，同 requestId 内容冲突返回 409。
 */
class FeedbackApiClient(
    private val http: OkHttpClient = defaultFeedbackHttpClient(),
) {

    suspend fun submit(
        apiBase: String,
        submission: FrozenFeedbackSubmission,
    ): FeedbackSubmitResult = withContext(Dispatchers.IO) {
        val payloadBytes = submission.payloadJson.toByteArray(Charsets.UTF_8)
        if (payloadBytes.size > FeedbackValidator.MAX_PAYLOAD_BYTES) {
            return@withContext FeedbackSubmitResult.ValidationError("反馈数据超出 16 KiB 上限，请精简后重试")
        }
        if (submission.attachments.size > FeedbackValidator.MAX_ATTACHMENTS) {
            return@withContext FeedbackSubmitResult.ValidationError("最多只能附带 ${FeedbackValidator.MAX_ATTACHMENTS} 张图片")
        }

        var rawAttachmentsTotal = 0L
        for (att in submission.attachments) {
            if (!att.file.exists()) {
                return@withContext FeedbackSubmitResult.ValidationError("部分待上传图片已丢失，请重新选择")
            }
            val size = att.file.length()
            if (size <= 0L || size > FeedbackValidator.MAX_SINGLE_IMAGE_BYTES) {
                return@withContext FeedbackSubmitResult.ValidationError("单张图片大小不能超过 5 MiB")
            }
            if (!FeedbackValidator.hasMatchingExtension(att.file.name, att.format)) {
                return@withContext FeedbackSubmitResult.ValidationError("图片扩展名与格式不匹配")
            }
            rawAttachmentsTotal += size
        }
        if (rawAttachmentsTotal > FeedbackValidator.MAX_TOTAL_ATTACHMENTS_BYTES) {
            return@withContext FeedbackSubmitResult.ValidationError("附件总大小不能超过 25 MiB")
        }

        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "payload",
                null,
                payloadBytes.toRequestBody(JSON_MEDIA_TYPE),
            )

        submission.attachments.forEach { att ->
            multipartBuilder.addFormDataPart(
                "attachments",
                att.file.name,
                att.file.asRequestBody(att.format.mimeType.toMediaType()),
            )
        }

        val body = multipartBuilder.build()
        val totalContentLength = body.contentLength()
        if (totalContentLength <= 0L) {
            return@withContext FeedbackSubmitResult.ValidationError("无法计算反馈请求长度，请重试")
        }
        if (totalContentLength > FeedbackValidator.MAX_MULTIPART_BYTES) {
            return@withContext FeedbackSubmitResult.ValidationError("反馈请求总大小超过 26 MiB 上限，请删减图片后重试")
        }

        val url = AppBackendConfig.resolveApiUrl(apiBase, "/api/app/v1/feedbacks")
        val request = Request.Builder()
            .url(url)
            .post(body)
            .header("Accept", "application/json")
            .build()

        try {
            http.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val json = AppBackendUpdateClient.parseJsonOrNull(raw)
                val meta = AppBackendUpdateClient.parseMeta(json)
                val status = response.code

                if (status == 201 || status == 200) {
                    val data = json?.optJSONObject("data")
                    val receiptNo = data?.optString("receiptNo").orEmpty()
                    val receiptStatus = data?.optString("status").orEmpty().ifBlank { "PENDING" }
                    val submittedAt = data?.optString("submittedAt").orEmpty()
                    if (receiptNo.isBlank()) {
                        return@withContext FeedbackSubmitResult.Failed(
                            httpStatus = status,
                            code = meta?.code,
                            message = "反馈已发送，但未返回回执编号",
                            traceId = meta?.traceId,
                            retryable = false,
                        )
                    }
                    return@withContext FeedbackSubmitResult.Success(
                        FeedbackReceipt(
                            receiptNo = receiptNo,
                            status = receiptStatus,
                            submittedAt = submittedAt,
                            traceId = meta?.traceId,
                            idempotentReplay = status == 200,
                        ),
                    )
                }

                if (status == 409) {
                    return@withContext FeedbackSubmitResult.Conflict409(
                        message = meta?.message?.takeIf { it.isNotBlank() }
                            ?: "反馈内容已变更，请重新点击提交",
                        traceId = meta?.traceId,
                    )
                }

                val retryable = status == 429 || status >= 500
                val userMsg = when (status) {
                    400 -> meta?.message?.takeIf { it.isNotBlank() } ?: "反馈参数或图片格式不符合要求"
                    411 -> "请求长度缺失，请重试"
                    413 -> "提交内容或图片过大，请删减后重试"
                    429 -> "提交过于频繁，请稍后再试"
                    503 -> "反馈服务暂未就绪，请稍后再试"
                    in 500..599 -> "服务器暂时开小差了（$status），可直接点击重试"
                    else -> meta?.message?.takeIf { it.isNotBlank() } ?: "提交失败（HTTP $status）"
                }
                FeedbackSubmitResult.Failed(
                    httpStatus = status,
                    code = meta?.code,
                    message = userMsg,
                    traceId = meta?.traceId,
                    retryable = retryable,
                )
            }
        } catch (e: IOException) {
            FeedbackSubmitResult.Failed(
                httpStatus = null,
                code = "NETWORK_ERROR",
                message = "网络连接中断，可直接点击重试（不会重复提交）",
                traceId = null,
                retryable = true,
            )
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultFeedbackHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false) // 由业务层显式控制带 requestId 的幂等重试
            .build()
    }
}
