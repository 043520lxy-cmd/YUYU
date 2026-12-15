package com.fengkao.timetable.data.update

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fengkao.timetable.TimetableApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
data class PendingDownloadReport(
    val apiBase: String,
    val releaseId: String,
    val installationId: String,
    val sha256: String,
    val fileSize: Long,
    val createdAt: Long = System.currentTimeMillis(),
)

sealed interface DownloadCompleteOutcome {
    data class Completed(val releaseId: String, val completedAt: String?) : DownloadCompleteOutcome
    data class PermanentRejected(val httpStatus: Int, val code: String?, val message: String) : DownloadCompleteOutcome
    data class RetryableFailure(val httpStatus: Int?, val message: String) : DownloadCompleteOutcome
}

/**
 * 上报下载完成统计客户端（纯协议实现，便于单测）。
 *
 * `POST /api/app/v1/releases/{releaseId}/download-complete`
 * 请求体固定字节数组（已知 Content-Length 且 ≤ 8 KiB）。
 */
class DownloadStatsApiClient(
    private val http: OkHttpClient = AppBackendUpdateClient.defaultHttpClient(),
) {
    suspend fun postDownloadComplete(report: PendingDownloadReport): DownloadCompleteOutcome =
        withContext(Dispatchers.IO) {
            val payloadBytes = JSONObject().apply {
                put("installationId", report.installationId)
                put("sha256", report.sha256.lowercase())
                put("fileSize", report.fileSize)
            }.toString().toByteArray(Charsets.UTF_8)

            if (payloadBytes.size > MAX_BODY_BYTES) {
                return@withContext DownloadCompleteOutcome.PermanentRejected(
                    httpStatus = 400,
                    code = "PAYLOAD_TOO_LARGE",
                    message = "统计请求体超出 8 KiB 上限",
                )
            }

            val url = AppBackendConfig.resolveApiUrl(
                report.apiBase,
                "/api/app/v1/releases/${report.releaseId}/download-complete",
            )
            val body = payloadBytes.toRequestBody(JSON_MEDIA_TYPE)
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

                    if (response.isSuccessful) {
                        val completedAt = json?.optJSONObject("data")?.optString("completedAt")?.takeIf { it.isNotBlank() }
                        return@withContext DownloadCompleteOutcome.Completed(
                            releaseId = report.releaseId,
                            completedAt = completedAt,
                        )
                    }

                    // 429 / 5xx 属于暂时性错误，保留记录稍后重试；
                    // 400 / 404 / 409（如 DOWNLOAD_NOT_STARTED 或校验和不符）不会因重试变成功，直接停止重试。
                    if (status == 429 || status >= 500) {
                        DownloadCompleteOutcome.RetryableFailure(
                            httpStatus = status,
                            message = meta?.message?.ifBlank { "HTTP $status" } ?: "HTTP $status",
                        )
                    } else {
                        DownloadCompleteOutcome.PermanentRejected(
                            httpStatus = status,
                            code = meta?.code,
                            message = meta?.message?.ifBlank { "HTTP $status" } ?: "HTTP $status",
                        )
                    }
                }
            } catch (e: IOException) {
                DownloadCompleteOutcome.RetryableFailure(
                    httpStatus = null,
                    message = e.message ?: "网络异常",
                )
            }
        }

    companion object {
        private const val MAX_BODY_BYTES = 8 * 1024
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/**
 * 持久化待补报队列 + 异步上报调度：
 * - 上报失败绝不影响已下载合法 APK 的安装流程；
 * - 保留原 installationId、releaseId、sha256、fileSize 落盘，并通过 WorkManager 后台退避重试；
 * - 绝不为了补统计而重新生成 UUID 或重新下载 APK。
 */
class DownloadStatsReporter(
    private val appContext: Context,
    private val api: DownloadStatsApiClient = DownloadStatsApiClient(),
    private val storeFile: File = File(appContext.filesDir, "yuyu_pending_download_reports.json"),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(PendingDownloadReport.serializer())
    private val lock = Any()

    fun enqueue(report: PendingDownloadReport) {
        synchronized(lock) {
            val current = readAllLocked().filterNot {
                it.releaseId == report.releaseId && it.installationId == report.installationId
            }
            writeAllLocked(current + report)
        }
    }

    fun pendingCount(): Int = synchronized(lock) { readAllLocked().size }

    suspend fun reportOrEnqueue(report: PendingDownloadReport) {
        enqueue(report)
        val hasRemaining = flushPending()
        if (hasRemaining) {
            scheduleRetryWorker(appContext)
        }
    }

    /**
     * 尝试发送所有待补报记录。
     * @return 是否仍有需要后续重试的记录。
     */
    suspend fun flushPending(): Boolean = withContext(Dispatchers.IO) {
        val snapshot = synchronized(lock) { readAllLocked() }
        if (snapshot.isEmpty()) return@withContext false

        var anyRetryable = false
        for (item in snapshot) {
            when (api.postDownloadComplete(item)) {
                is DownloadCompleteOutcome.Completed,
                is DownloadCompleteOutcome.PermanentRejected,
                -> remove(item.releaseId, item.installationId)
                is DownloadCompleteOutcome.RetryableFailure -> {
                    anyRetryable = true
                }
            }
        }
        anyRetryable
    }

    private fun remove(releaseId: String, installationId: String) {
        synchronized(lock) {
            val next = readAllLocked().filterNot {
                it.releaseId == releaseId && it.installationId == installationId
            }
            writeAllLocked(next)
        }
    }

    private fun readAllLocked(): List<PendingDownloadReport> {
        if (!storeFile.exists()) return emptyList()
        return runCatching {
            val text = storeFile.readText(Charsets.UTF_8)
            if (text.isBlank()) emptyList() else json.decodeFromString(serializer, text)
        }.getOrDefault(emptyList())
    }

    private fun writeAllLocked(items: List<PendingDownloadReport>) {
        runCatching {
            if (items.isEmpty()) {
                if (storeFile.exists()) storeFile.delete()
            } else {
                storeFile.parentFile?.mkdirs()
                val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
                tmp.writeText(json.encodeToString(serializer, items), Charsets.UTF_8)
                if (!tmp.renameTo(storeFile)) {
                    storeFile.writeText(json.encodeToString(serializer, items), Charsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }

    companion object {
        private const val WORK_NAME = "yuyu_download_stats_retry"

        fun scheduleRetryWorker(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val request = OneTimeWorkRequestBuilder<DownloadStatsRetryWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            }
        }
    }
}

class DownloadStatsRetryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TimetableApp ?: return Result.success()
        val hasRemaining = app.container.downloadStatsReporter.flushPending()
        return if (hasRemaining && runAttemptCount < 8) Result.retry() else Result.success()
    }
}
