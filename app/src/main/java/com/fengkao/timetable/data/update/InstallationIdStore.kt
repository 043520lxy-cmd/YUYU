package com.fengkao.timetable.data.update

import android.content.Context
import com.fengkao.timetable.BuildConfig
import java.util.UUID

/**
 * 匿名安装标识存储：
 * - 首次读取时生成一次随机 UUID v4 并持久化在独立 SharedPreferences 文件（yuyu_install_id.xml）。
 * - 该文件已在 backup_rules.xml 与 data_extraction_rules.xml 中排除云备份与换机传输，避免多台设备共享同一标识。
 * - 应用升级后保持不变，绝不在启动、下载或重试时重新生成。
 */
class InstallationIdStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    @Volatile
    private var cached: String? = null

    fun getOrCreate(): String {
        cached?.let { return it }
        synchronized(lock) {
            cached?.let { return it }
            val existing = prefs.getString(KEY_INSTALLATION_ID, null)?.trim()?.lowercase()
            if (existing != null && isValidUuid(existing)) {
                cached = existing
                return existing
            }
            val generated = UUID.randomUUID().toString().lowercase()
            prefs.edit().putString(KEY_INSTALLATION_ID, generated).commit()
            cached = generated
            return generated
        }
    }

    companion object {
        const val PREFS_NAME = "yuyu_install_id"
        private const val KEY_INSTALLATION_ID = "installation_id"

        fun isValidUuid(raw: String): Boolean = runCatching {
            UUID.fromString(raw)
        }.isSuccess
    }
}

/**
 * 解析当前生效的后端接口基址与渠道。
 * 仅在 debug 构建下允许通过「高级设置」临时覆盖接口地址，正式包始终使用 BuildConfig 配置。
 */
object AppBackendConfig {
    fun resolveApiBase(debugOverride: String): String {
        val candidate = if (BuildConfig.DEBUG && debugOverride.isNotBlank()) {
            debugOverride.trim()
        } else {
            BuildConfig.APP_API_BASE.trim()
        }
        return normalizeApiBase(candidate)
    }

    fun channel(): String = BuildConfig.APP_CHANNEL.trim().ifBlank { "official" }

    fun normalizeApiBase(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.isBlank()) "https://yuyu.smooc.top" else trimmed
    }

    /** 将后端返回的相对 downloadUrl 拼接到 apiBase（绝不相对内嵌网页地址拼接）。 */
    fun resolveApiUrl(apiBase: String, relativeOrAbsolutePath: String): String {
        val base = normalizeApiBase(apiBase)
        val path = relativeOrAbsolutePath.trim()
        if (path.startsWith("https://", ignoreCase = true) || path.startsWith("http://", ignoreCase = true)) {
            return path
        }
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        return "$base$normalizedPath"
    }
}
