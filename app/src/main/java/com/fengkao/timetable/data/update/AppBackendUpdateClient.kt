package com.fengkao.timetable.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 自建后端下发的版本发布信息。 */
data class AppReleaseInfo(
    val id: String,
    val versionCode: Int,
    val versionName: String,
    val releaseNotes: String,
    val minSdk: Int,
    val downloadUrl: String,
    val fileSize: Long,
    val sha256: String,
    val publishedAt: String,
)

/** 通用错误/响应信封中的基础元信息。 */
data class ApiEnvelopeMeta(
    val code: String,
    val message: String,
    val traceId: String?,
)

sealed interface UpdateCheckResult {
    /** 自建后端返回可更新版本。 */
    data class Available(
        val release: AppReleaseInfo,
        val forceUpdate: Boolean,
        val minSupportedVersionCode: Int,
        val apiBase: String,
        val traceId: String?,
    ) : UpdateCheckResult

    /** 自建后端返回 200 且 updateAvailable=false。 */
    data class NoUpdate(
        val reason: String,
        val minSupportedVersionCode: Int,
        val traceId: String?,
    ) : UpdateCheckResult

    /** 主通道不可用（网络错误或 5xx/503）后降级到 GitHub Releases 发现新版本（仅提示与外链）。 */
    data class FallbackAvailable(
        val github: UpdateInfo,
    ) : UpdateCheckResult

    /** 主通道不可用后降级到 GitHub Releases，结果显示当前已是最新。 */
    data class FallbackUpToDate(
        val currentVersion: String,
    ) : UpdateCheckResult

    /** 检查失败（4xx/5xx/网络异常），绝不当作「没有更新」。 */
    data class Error(
        val httpStatus: Int?,
        val code: String?,
        val message: String,
        val traceId: String?,
        val allowFallback: Boolean,
    ) : UpdateCheckResult
}

object UpdateNoUpdateReason {
    const val NO_UPDATE = "NO_UPDATE"
    const val SDK_UNSUPPORTED = "SDK_UNSUPPORTED"
    const val NO_AVAILABLE_PACKAGE = "NO_AVAILABLE_PACKAGE"
    const val NO_SUPPORTED_UPGRADE_PATH = "NO_SUPPORTED_UPGRADE_PATH"

    fun userHint(reason: String, currentVersionName: String): String = when (reason) {
        NO_UPDATE -> "已是最新版本 $currentVersionName"
        SDK_UNSUPPORTED -> "当前系统版本暂不支持更新（当前 $currentVersionName）"
        NO_AVAILABLE_PACKAGE -> "新版本安装包暂时不可用，请稍后再试"
        NO_SUPPORTED_UPGRADE_PATH -> "当前版本暂无法直接升级，请稍后再试或联系支持"
        else -> "当前暂无可用更新（$currentVersionName）"
    }
}

/**
 * 自建后端版本检查客户端：
 * `GET /api/app/v1/versions/check?packageName=...&channel=...&versionCode=...&androidSdk=...`
 */
class AppBackendUpdateClient(
    private val http: OkHttpClient = defaultHttpClient(),
) {

    suspend fun check(
        apiBase: String,
        packageName: String,
        channel: String,
        versionCode: Int,
        androidSdk: Int,
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val normalizedBase = AppBackendConfig.normalizeApiBase(apiBase)
        val baseUrl = "$normalizedBase/api/app/v1/versions/check".toHttpUrlOrNull()
            ?: return@withContext UpdateCheckResult.Error(
                httpStatus = null,
                code = "INVALID_BASE_URL",
                message = "更新接口地址格式无效",
                traceId = null,
                allowFallback = false,
            )

        val url = baseUrl.newBuilder()
            .addQueryParameter("packageName", packageName)
            .addQueryParameter("channel", channel)
            .addQueryParameter("versionCode", versionCode.toString())
            .addQueryParameter("androidSdk", androidSdk.toString())
            .build()

        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()

        try {
            http.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val json = parseJsonOrNull(rawBody)
                val meta = parseMeta(json)
                val status = response.code

                if (!response.isSuccessful) {
                    val allowFallback = status == 503 || status >= 500
                    val msg = when (status) {
                        400 -> meta?.message?.takeIf { it.isNotBlank() } ?: "应用包名或渠道配置不匹配"
                        429 -> "检查过于频繁，请稍后再试"
                        503 -> "更新服务暂未就绪，请稍后再试"
                        in 500..599 -> "更新服务暂时不可用（$status）"
                        else -> meta?.message?.takeIf { it.isNotBlank() } ?: "检查更新失败（$status）"
                    }
                    return@withContext UpdateCheckResult.Error(
                        httpStatus = status,
                        code = meta?.code,
                        message = msg,
                        traceId = meta?.traceId,
                        allowFallback = allowFallback,
                    )
                }

                if (json == null) {
                    return@withContext UpdateCheckResult.Error(
                        httpStatus = status,
                        code = "INVALID_RESPONSE",
                        message = "更新服务返回了无法解析的响应",
                        traceId = null,
                        allowFallback = true,
                    )
                }

                val envelopeCode = json.optString("code")
                val traceId = json.optString("traceId").takeIf { it.isNotBlank() }
                if (envelopeCode != "OK") {
                    val errMsg = json.optString("message").ifBlank { "检查更新失败" }
                    return@withContext UpdateCheckResult.Error(
                        httpStatus = status,
                        code = envelopeCode.ifBlank { null },
                        message = errMsg,
                        traceId = traceId,
                        allowFallback = false,
                    )
                }

                val data = json.optJSONObject("data")
                    ?: return@withContext UpdateCheckResult.Error(
                        httpStatus = status,
                        code = "MISSING_DATA",
                        message = "更新响应缺少数据",
                        traceId = traceId,
                        allowFallback = false,
                    )

                val updateAvailable = data.optBoolean("updateAvailable", false)
                val forceUpdate = data.optBoolean("forceUpdate", false)
                val minSupported = data.optInt("minSupportedVersionCode", 0)
                val reason = data.optString("reason").ifBlank { UpdateNoUpdateReason.NO_UPDATE }
                val releaseJson = data.optJSONObject("release")

                if (updateAvailable && releaseJson != null) {
                    val release = parseRelease(releaseJson)
                        ?: return@withContext UpdateCheckResult.Error(
                            httpStatus = status,
                            code = "INVALID_RELEASE",
                            message = "版本发布信息不完整",
                            traceId = traceId,
                            allowFallback = false,
                        )
                    UpdateCheckResult.Available(
                        release = release,
                        forceUpdate = forceUpdate,
                        minSupportedVersionCode = minSupported,
                        apiBase = normalizedBase,
                        traceId = traceId,
                    )
                } else {
                    UpdateCheckResult.NoUpdate(
                        reason = reason,
                        minSupportedVersionCode = minSupported,
                        traceId = traceId,
                    )
                }
            }
        } catch (e: IOException) {
            UpdateCheckResult.Error(
                httpStatus = null,
                code = "NETWORK_ERROR",
                message = "检查更新失败，请检查网络后重试",
                traceId = null,
                allowFallback = true,
            )
        }
    }

    /**
     * 主备双通道检查：
     * 优先走自建后端；仅当主接口网络不可达或返回 5xx/503（`allowFallback = true`）时降级到 GitHub Releases。
     * 主接口返回 200（无论有/无更新）或 400/429 时不降级。
     */
    suspend fun checkWithFallback(
        apiBase: String,
        packageName: String,
        channel: String,
        versionCode: Int,
        versionName: String,
        androidSdk: Int,
        githubFallback: suspend () -> Result<UpdateInfo> = {
            UpdateChecker(currentVersion = versionName).check()
        },
    ): UpdateCheckResult {
        val primary = check(
            apiBase = apiBase,
            packageName = packageName,
            channel = channel,
            versionCode = versionCode,
            androidSdk = androidSdk,
        )
        if (primary !is UpdateCheckResult.Error || !primary.allowFallback) {
            return primary
        }
        val fallback = runCatching { githubFallback() }.getOrNull()?.getOrNull()
        return when {
            fallback == null -> primary
            fallback.newer -> UpdateCheckResult.FallbackAvailable(fallback)
            else -> UpdateCheckResult.FallbackUpToDate(versionName)
        }
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        internal fun parseJsonOrNull(raw: String): JSONObject? =
            raw.trim().takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() }

        internal fun parseMeta(json: JSONObject?): ApiEnvelopeMeta? {
            if (json == null) return null
            return ApiEnvelopeMeta(
                code = json.optString("code"),
                message = json.optString("message"),
                traceId = json.optString("traceId").takeIf { it.isNotBlank() },
            )
        }

        private fun parseRelease(json: JSONObject): AppReleaseInfo? {
            val id = json.optString("id").trim()
            val versionCode = json.optInt("versionCode", -1)
            val versionName = json.optString("versionName").trim()
            val downloadUrl = json.optString("downloadUrl").trim()
            val fileSize = json.optLong("fileSize", -1L)
            val sha256 = json.optString("sha256").trim().lowercase()
            if (id.isBlank() || versionCode <= 0 || versionName.isBlank() || downloadUrl.isBlank() || fileSize <= 0L || sha256.length != 64) {
                return null
            }
            return AppReleaseInfo(
                id = id,
                versionCode = versionCode,
                versionName = versionName,
                releaseNotes = json.optString("releaseNotes").trim(),
                minSdk = json.optInt("minSdk", 26),
                downloadUrl = downloadUrl,
                fileSize = fileSize,
                sha256 = sha256,
                publishedAt = json.optString("publishedAt").trim(),
            )
        }
    }
}
