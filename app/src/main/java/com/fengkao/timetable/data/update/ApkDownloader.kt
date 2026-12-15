package com.fengkao.timetable.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
)

sealed interface ApkDownloadOutcome {
    data class Success(
        val file: File,
        val sha256: String,
        val fileSize: Long,
        val reusedLocalVerified: Boolean,
    ) : ApkDownloadOutcome

    /** 服务端返回 404：版本可能已被撤回，必须触发重新检查而不是无限重试旧地址。 */
    data object ReleaseRevoked404 : ApkDownloadOutcome

    /** 文件大小或 SHA-256 与检查接口不一致（已自动删除损坏本地包）。 */
    data class ChecksumMismatch(val message: String) : ApkDownloadOutcome

    /** 其它网络/HTTP/磁盘错误（保留合法的 .part 文件用于断点续传）。 */
    data class Failed(val httpStatus: Int?, val message: String) : ApkDownloadOutcome
}

/**
 * APK 断点续传下载器：
 * - 携带 `X-YUYU-Installation-Id` 头（断点续传也使用同一安装标识）。
 * - 支持 HTTP Range（正确处理 206 追加、200 全量覆盖、416 清空后从头重试一次）。
 * - 404 立即删除残包并返回 [ApkDownloadOutcome.ReleaseRevoked404]。
 * - 下载完成后核对 fileSize 与 SHA-256，不一致立即删除本地包。
 */
class ApkDownloader(
    private val apkDir: File,
    private val http: OkHttpClient = defaultDownloadHttpClient(),
) {

    fun finalApkFile(release: AppReleaseInfo): File {
        val safeId = release.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(apkDir, "release_${safeId}_v${release.versionCode}.apk")
    }

    fun partApkFile(release: AppReleaseInfo): File {
        val safeId = release.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(apkDir, "release_${safeId}_v${release.versionCode}.apk.part")
    }

    /** 清理已安装或过期的旧版本安装包缓存，避免长期占用存储。 */
    fun cleanupOldApks(currentVersionCode: Int) {
        val files = apkDir.listFiles() ?: return
        val versionRegex = Regex("""_v(\d+)\.apk(\.part)?$""")
        val now = System.currentTimeMillis()
        for (f in files) {
            val vc = versionRegex.find(f.name)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val expired = (now - f.lastModified()) > 14L * 24 * 60 * 60 * 1000L
            if ((vc != null && vc <= currentVersionCode) || expired) {
                runCatching { f.delete() }
            }
        }
    }

    fun deletePartialAndFinal(release: AppReleaseInfo) {
        runCatching { partApkFile(release).delete() }
        runCatching { finalApkFile(release).delete() }
    }

    suspend fun download(
        apiBase: String,
        release: AppReleaseInfo,
        installationId: String,
        onProgress: (DownloadProgress) -> Unit = {},
        onVerifying: () -> Unit = {},
    ): ApkDownloadOutcome = withContext(Dispatchers.IO) {
        apkDir.mkdirs()
        val finalFile = finalApkFile(release)
        val partFile = partApkFile(release)

        // 若本地已有完整且 SHA-256 一致的已验证 APK，直接复用避免重复消耗流量
        if (finalFile.exists() && finalFile.length() == release.fileSize) {
            onVerifying()
            val existingHash = runCatching { computeSha256(finalFile) }.getOrNull()
            if (existingHash != null && existingHash.equals(release.sha256, ignoreCase = true)) {
                return@withContext ApkDownloadOutcome.Success(
                    file = finalFile,
                    sha256 = existingHash,
                    fileSize = release.fileSize,
                    reusedLocalVerified = true,
                )
            } else {
                runCatching { finalFile.delete() }
            }
        }

        val url = AppBackendConfig.resolveApiUrl(apiBase, release.downloadUrl)

        for (attempt in 0..1) {
            currentCoroutineContext().ensureActive()
            var existingBytes = if (partFile.exists()) partFile.length() else 0L
            if (existingBytes > release.fileSize) {
                runCatching { partFile.delete() }
                existingBytes = 0L
            }

            // 如果 .part 长度已正好等于预期 fileSize，先直接校验，避免发送越界 Range 触发 416
            if (existingBytes == release.fileSize && release.fileSize > 0L) {
                val verified = verifyAndPromote(partFile, finalFile, release, onVerifying)
                if (verified != null) return@withContext verified
                // 校验失败已删除 partFile，从 0 重新拉取
                existingBytes = 0L
            }

            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .header(HEADER_INSTALLATION_ID, installationId)

            if (existingBytes > 0L) {
                reqBuilder.header("Range", "bytes=$existingBytes-")
            }

            val response = try {
                http.newCall(reqBuilder.build()).execute()
            } catch (e: IOException) {
                return@withContext ApkDownloadOutcome.Failed(
                    httpStatus = null,
                    message = "下载中断，请检查网络后重试",
                )
            }

            var retryAfter416 = false
            response.use { res ->
                when (res.code) {
                    404 -> {
                        deletePartialAndFinal(release)
                        return@withContext ApkDownloadOutcome.ReleaseRevoked404
                    }
                    416 -> {
                        runCatching { partFile.delete() }
                        if (attempt == 0) {
                            retryAfter416 = true
                        } else {
                            return@withContext ApkDownloadOutcome.Failed(
                                httpStatus = 416,
                                message = "断点位置异常，请重试下载",
                            )
                        }
                    }
                    400 -> {
                        return@withContext ApkDownloadOutcome.Failed(
                            httpStatus = 400,
                            message = "下载参数无效，请稍后重试",
                        )
                    }
                    429 -> {
                        return@withContext ApkDownloadOutcome.Failed(
                            httpStatus = 429,
                            message = "下载请求过于频繁，请稍后再试",
                        )
                    }
                    200, 206 -> {
                        val isResume = res.code == 206 && existingBytes > 0L &&
                            isValidContentRange(res.header("Content-Range"), existingBytes)
                        val body = res.body ?: return@withContext ApkDownloadOutcome.Failed(
                            httpStatus = res.code,
                            message = "服务器返回了空的安装包数据",
                        )

                        var written = if (isResume) existingBytes else 0L
                        val totalBytes = release.fileSize.takeIf { it > 0L }
                            ?: if (body.contentLength() > 0L) written + body.contentLength() else -1L

                        if (!isResume && partFile.exists()) {
                            runCatching { partFile.delete() }
                        }

                        var lastReportTime = System.nanoTime()
                        var lastReportBytes = written
                        onProgress(DownloadProgress(written, totalBytes, 0L))

                        try {
                            body.byteStream().use { input ->
                                FileOutputStream(partFile, isResume).use { output ->
                                    val buffer = ByteArray(32 * 1024)
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val read = input.read(buffer)
                                        if (read == -1) break
                                        output.write(buffer, 0, read)
                                        written += read

                                        val now = System.nanoTime()
                                        val elapsedNs = now - lastReportTime
                                        if (elapsedNs >= 180_000_000L || (written - lastReportBytes) >= 256 * 1024) {
                                            val speed = if (elapsedNs > 0L) {
                                                ((written - lastReportBytes) * 1_000_000_000L) / elapsedNs
                                            } else 0L
                                            onProgress(DownloadProgress(written, totalBytes, speed))
                                            lastReportTime = now
                                            lastReportBytes = written
                                        }
                                    }
                                    output.flush()
                                }
                            }
                        } catch (e: IOException) {
                            return@withContext ApkDownloadOutcome.Failed(
                                httpStatus = null,
                                message = "网络断开，已保留已下载进度，点击重试可继续下载",
                            )
                        }

                        onProgress(DownloadProgress(written, totalBytes, 0L))
                    }
                    else -> {
                        return@withContext ApkDownloadOutcome.Failed(
                            httpStatus = res.code,
                            message = "下载失败（服务器返回 ${res.code}）",
                        )
                    }
                }
            }
            if (retryAfter416) continue

            // 完整流结束后核对大小和 SHA-256
            val actualSize = partFile.length()
            if (actualSize != release.fileSize) {
                deletePartialAndFinal(release)
                return@withContext ApkDownloadOutcome.ChecksumMismatch(
                    "安装包大小校验失败（预期 ${release.fileSize} 字节，实际 $actualSize 字节），已清理损坏文件，请重新下载",
                )
            }

            val promoted = verifyAndPromote(partFile, finalFile, release, onVerifying)
            return@withContext promoted ?: ApkDownloadOutcome.ChecksumMismatch(
                "安装包完整性校验（SHA-256）未通过，已清理损坏文件，请重新下载",
            )
        }
        ApkDownloadOutcome.Failed(httpStatus = 416, message = "断点位置异常，请重试下载")
    }

    private fun verifyAndPromote(
        partFile: File,
        finalFile: File,
        release: AppReleaseInfo,
        onVerifying: () -> Unit,
    ): ApkDownloadOutcome.Success? {
        onVerifying()
        val actualHash = runCatching { computeSha256(partFile) }.getOrNull()
        if (actualHash == null || !actualHash.equals(release.sha256, ignoreCase = true)) {
            deletePartialAndFinal(release)
            return null
        }
        if (finalFile.exists()) runCatching { finalFile.delete() }
        val renamed = partFile.renameTo(finalFile)
        if (!renamed) {
            runCatching {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }.onFailure {
                deletePartialAndFinal(release)
                return null
            }
        }
        return ApkDownloadOutcome.Success(
            file = finalFile,
            sha256 = actualHash,
            fileSize = release.fileSize,
            reusedLocalVerified = false,
        )
    }

    companion object {
        const val HEADER_INSTALLATION_ID = "X-YUYU-Installation-Id"

        fun defaultDownloadHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        internal fun isValidContentRange(header: String?, expectedOffset: Long): Boolean {
            if (header.isNullOrBlank()) return false
            val match = Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE)
                .matchEntire(header.trim()) ?: return false
            val start = match.groupValues[1].toLongOrNull() ?: return false
            return start == expectedOffset
        }

        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    digest.update(buf, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
