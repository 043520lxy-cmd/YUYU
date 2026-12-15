package com.fengkao.timetable.data.feedback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.sqrt

sealed interface StageImageOutcome {
    data class Staged(val image: StagedFeedbackImage) : StageImageOutcome
    data class Rejected(val reason: String) : StageImageOutcome
}

/**
 * 反馈图片选图一次性预处理器：
 * - 合规的 JPEG/PNG/WebP（≤ 5 MiB 且 ≤ 2000 万像素）：按魔数真实格式保留正确扩展名原样落盘；
 * - 不合规图片（HEIC/非目标格式、超 2000 万像素或超 5 MiB）：在选图阶段一次性缩放/转码为合规 JPEG 落盘；
 * - 落盘文件在后续提交与网络幂等重试期间完全冻结，绝不重新压缩。
 */
class FeedbackImageStager(
    private val appContext: Context,
    private val stagingDir: File = File(appContext.filesDir, "feedback_staging"),
) {

    suspend fun stageFromUri(
        uri: Uri,
        currentTotalBytes: Long,
    ): StageImageOutcome = withContext(Dispatchers.IO) {
        stagingDir.mkdirs()

        val rawBytes = readUriBytesBounded(uri)
            ?: return@withContext StageImageOutcome.Rejected("无法读取所选图片（可能文件过大或已失效）")

        val detectedFormat = FeedbackValidator.detectImageFormat(rawBytes)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight

        val remainingBudget = (FeedbackValidator.MAX_TOTAL_ATTACHMENTS_BYTES - currentTotalBytes)
        if (remainingBudget <= 64 * 1024L) {
            return@withContext StageImageOutcome.Rejected("附件总大小已接近 25 MiB 上限")
        }
        val singleLimit = minOf(FeedbackValidator.MAX_SINGLE_IMAGE_BYTES, remainingBudget)

        // 1) 若原本就是合规 JPEG / PNG / WebP，且大小与像素都在限制内，原样落盘不重编码
        if (detectedFormat != null &&
            rawW > 0 &&
            rawH > 0 &&
            rawW.toLong() * rawH.toLong() <= FeedbackValidator.MAX_SINGLE_IMAGE_PIXELS &&
            rawBytes.size.toLong() <= singleLimit
        ) {
            val id = UUID.randomUUID().toString().lowercase()
            val outFile = File(stagingDir, "att_${id}.${detectedFormat.extension}")
            return@withContext runCatching {
                outFile.writeBytes(rawBytes)
                StageImageOutcome.Staged(
                    StagedFeedbackImage(
                        id = id,
                        file = outFile,
                        format = detectedFormat,
                        sizeBytes = outFile.length(),
                        width = rawW,
                        height = rawH,
                        wasCompressedOrConverted = false,
                    ),
                )
            }.getOrElse {
                runCatching { outFile.delete() }
                StageImageOutcome.Rejected("保存图片临时文件失败")
            }
        }

        // 2) 需要一次性转码/缩放为合规 JPEG（例如 HEIC、超 2000 万像素或超 5 MiB）
        val decoded = decodeBitmapSafely(uri, rawBytes, rawW, rawH)
            ?: return@withContext StageImageOutcome.Rejected("不支持该图片格式，请选择 JPEG、PNG 或 WebP 图片")

        val normalizedBitmap = scaleDownIfNeeded(decoded, TARGET_SAFE_MAX_PIXELS)
        if (normalizedBitmap !== decoded) {
            decoded.recycle()
        }

        val targetLimit = minOf(TARGET_SAFE_JPEG_BYTES, singleLimit)
        val jpegBytes = compressToJpegWithinLimit(normalizedBitmap, targetLimit)
        val finalW = normalizedBitmap.width
        val finalH = normalizedBitmap.height
        normalizedBitmap.recycle()

        if (jpegBytes == null || jpegBytes.size.toLong() > singleLimit) {
            return@withContext StageImageOutcome.Rejected("图片压缩后仍超出 5 MiB 或总容量上限，请换一张图片")
        }

        val id = UUID.randomUUID().toString().lowercase()
        val outFile = File(stagingDir, "att_${id}.jpg")
        runCatching {
            outFile.writeBytes(jpegBytes)
            StageImageOutcome.Staged(
                StagedFeedbackImage(
                    id = id,
                    file = outFile,
                    format = FeedbackImageFormat.JPEG,
                    sizeBytes = outFile.length(),
                    width = finalW,
                    height = finalH,
                    wasCompressedOrConverted = true,
                ),
            )
        }.getOrElse {
            runCatching { outFile.delete() }
            StageImageOutcome.Rejected("保存处理后的图片失败")
        }
    }

    fun deleteImage(image: StagedFeedbackImage) {
        runCatching { image.file.delete() }
    }

    fun clearAll() {
        runCatching {
            stagingDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    private fun readUriBytesBounded(uri: Uri): ByteArray? = runCatching {
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(32 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                total += read
                if (total > MAX_RAW_READ_BYTES) return null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }.getOrNull()

    private fun decodeBitmapSafely(
        uri: Uri,
        rawBytes: ByteArray,
        rawW: Int,
        rawH: Int,
    ): Bitmap? {
        // Android 9+ 使用 ImageDecoder 可原生解码 HEIC 并自动应用 EXIF 旋转
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val fromDecoder = runCatching {
                val source = ImageDecoder.createSource(appContext.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val pixels = w.toLong() * h.toLong()
                    if (pixels > TARGET_SAFE_MAX_PIXELS && w > 0 && h > 0) {
                        val scale = sqrt(TARGET_SAFE_MAX_PIXELS.toDouble() / pixels.toDouble())
                        decoder.setTargetSize(
                            (w * scale).toInt().coerceAtLeast(1),
                            (h * scale).toInt().coerceAtLeast(1),
                        )
                    }
                }
            }.getOrNull()
            if (fromDecoder != null) return fromDecoder
        }

        val sample = computeInSampleSize(rawW, rawH, TARGET_SAFE_MAX_PIXELS)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching {
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
        }.getOrNull()
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxPixels: Long): Bitmap {
        val pixels = bitmap.width.toLong() * bitmap.height.toLong()
        if (pixels <= maxPixels || bitmap.width <= 0 || bitmap.height <= 0) return bitmap
        val scale = sqrt(maxPixels.toDouble() / pixels.toDouble())
        val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun compressToJpegWithinLimit(bitmap: Bitmap, maxBytes: Long): ByteArray? {
        var current = bitmap
        var shouldRecycleCurrent = false
        try {
            val qualities = intArrayOf(88, 80, 72, 62, 52)
            for (scaleRound in 0..2) {
                for (q in qualities) {
                    val out = ByteArrayOutputStream()
                    val ok = current.compress(Bitmap.CompressFormat.JPEG, q, out)
                    if (ok && out.size().toLong() <= maxBytes) {
                        return out.toByteArray()
                    }
                }
                if (scaleRound < 2) {
                    val nextW = (current.width * 0.75).toInt().coerceAtLeast(320)
                    val nextH = (current.height * 0.75).toInt().coerceAtLeast(320)
                    val scaled = Bitmap.createScaledBitmap(current, nextW, nextH, true)
                    if (shouldRecycleCurrent) current.recycle()
                    current = scaled
                    shouldRecycleCurrent = true
                }
            }
            return null
        } finally {
            if (shouldRecycleCurrent) current.recycle()
        }
    }

    companion object {
        private const val MAX_RAW_READ_BYTES = 45L * 1024 * 1024
        private const val TARGET_SAFE_MAX_PIXELS = 18_000_000L
        private const val TARGET_SAFE_JPEG_BYTES = 4_800_000L

        internal fun computeInSampleSize(width: Int, height: Int, maxPixels: Long): Int {
            if (width <= 0 || height <= 0) return 1
            var sample = 1
            while ((width / sample).toLong() * (height / sample).toLong() > maxPixels * 2L) {
                sample *= 2
            }
            return sample
        }
    }
}
