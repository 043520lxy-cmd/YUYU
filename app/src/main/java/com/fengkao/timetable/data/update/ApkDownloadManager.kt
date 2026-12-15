package com.fengkao.timetable.data.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.fengkao.timetable.MainActivity
import com.fengkao.timetable.R
import com.fengkao.timetable.TimetableApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface ApkDownloadState {
    data object Idle : ApkDownloadState

    data class Downloading(
        val release: AppReleaseInfo,
        val apiBase: String,
        val forceUpdate: Boolean,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val bytesPerSecond: Long,
        val backgrounded: Boolean = false,
    ) : ApkDownloadState

    data class Verifying(
        val release: AppReleaseInfo,
        val apiBase: String,
        val forceUpdate: Boolean,
        val backgrounded: Boolean = false,
    ) : ApkDownloadState

    data class ReadyToInstall(
        val release: AppReleaseInfo,
        val apiBase: String,
        val forceUpdate: Boolean,
        val apkFile: File,
        val needsInstallPermission: Boolean = false,
        val installError: String? = null,
    ) : ApkDownloadState

    data class Paused(
        val release: AppReleaseInfo,
        val apiBase: String,
        val forceUpdate: Boolean,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : ApkDownloadState

    data class Error(
        val release: AppReleaseInfo,
        val apiBase: String,
        val forceUpdate: Boolean,
        val message: String,
        val is404Revoked: Boolean = false,
        val isChecksumMismatch: Boolean = false,
    ) : ApkDownloadState
}

/**
 * 应用级 APK 下载管理器：
 * - 支持弹窗内实时进度与可选更新的「后台下载」模式（联动前台服务与系统通知）；
 * - 校验通过后立即异步上报 download-complete，统计失败不阻塞系统安装器；
 * - 404 时通知上层重新检查版本，避免无限重试旧地址。
 */
class ApkDownloadManager(
    private val appContext: Context,
    private val installationIdStore: InstallationIdStore,
    private val statsReporter: DownloadStatsReporter,
    private val downloader: ApkDownloader = ApkDownloader(File(appContext.filesDir, "apk_updates")),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<ApkDownloadState>(ApkDownloadState.Idle)
    val state: StateFlow<ApkDownloadState> = _state.asStateFlow()

    private var downloadJob: Job? = null

    fun cleanupOldApks(currentVersionCode: Int) {
        scope.launch { downloader.cleanupOldApks(currentVersionCode) }
    }

    fun startOrResume(
        release: AppReleaseInfo,
        apiBase: String,
        forceUpdate: Boolean,
        onReleaseRevoked404: () -> Unit = {},
    ) {
        val current = _state.value
        if (current is ApkDownloadState.Downloading && current.release.id == release.id) {
            if (current.backgrounded) {
                _state.value = current.copy(backgrounded = false)
            }
            return
        }
        if (current is ApkDownloadState.Verifying && current.release.id == release.id) {
            if (current.backgrounded) {
                _state.value = current.copy(backgrounded = false)
            }
            return
        }

        downloadJob?.cancel()
        val initialBytes = downloader.partApkFile(release).takeIf { it.exists() }?.length() ?: 0L
        _state.value = ApkDownloadState.Downloading(
            release = release,
            apiBase = apiBase,
            forceUpdate = forceUpdate,
            downloadedBytes = initialBytes.coerceAtMost(release.fileSize),
            totalBytes = release.fileSize,
            bytesPerSecond = 0L,
            backgrounded = false,
        )

        downloadJob = scope.launch {
            val installationId = installationIdStore.getOrCreate()
            try {
                val outcome = downloader.download(
                    apiBase = apiBase,
                    release = release,
                    installationId = installationId,
                    onProgress = { progress ->
                        val prevBg = (_state.value as? ApkDownloadState.Downloading)?.backgrounded ?: false
                        val next = ApkDownloadState.Downloading(
                            release = release,
                            apiBase = apiBase,
                            forceUpdate = forceUpdate,
                            downloadedBytes = progress.downloadedBytes,
                            totalBytes = progress.totalBytes,
                            bytesPerSecond = progress.bytesPerSecond,
                            backgrounded = prevBg,
                        )
                        _state.value = next
                        if (prevBg) {
                            ApkDownloadNotifier.notifyProgress(appContext, next)
                        }
                    },
                    onVerifying = {
                        val prevBg = when (val s = _state.value) {
                            is ApkDownloadState.Downloading -> s.backgrounded
                            is ApkDownloadState.Verifying -> s.backgrounded
                            else -> false
                        }
                        _state.value = ApkDownloadState.Verifying(
                            release = release,
                            apiBase = apiBase,
                            forceUpdate = forceUpdate,
                            backgrounded = prevBg,
                        )
                        if (prevBg) {
                            ApkDownloadNotifier.notifyVerifying(appContext, release)
                        }
                    },
                )

                when (outcome) {
                    is ApkDownloadOutcome.Success -> {
                        val wasBg = when (val s = _state.value) {
                            is ApkDownloadState.Downloading -> s.backgrounded
                            is ApkDownloadState.Verifying -> s.backgrounded
                            else -> false
                        }
                        ApkDownloadService.stop(appContext)
                        val needsPerm = !ApkInstaller.canInstallPackages(appContext)
                        _state.value = ApkDownloadState.ReadyToInstall(
                            release = release,
                            apiBase = apiBase,
                            forceUpdate = forceUpdate,
                            apkFile = outcome.file,
                            needsInstallPermission = needsPerm,
                        )
                        if (wasBg) {
                            ApkDownloadNotifier.notifyReadyToInstall(appContext, release)
                        } else {
                            ApkDownloadNotifier.cancel(appContext)
                        }
                        // 异步上报下载完成统计；失败绝不阻塞安装
                        scope.launch {
                            statsReporter.reportOrEnqueue(
                                PendingDownloadReport(
                                    apiBase = apiBase,
                                    releaseId = release.id,
                                    installationId = installationId,
                                    sha256 = outcome.sha256,
                                    fileSize = outcome.fileSize,
                                ),
                            )
                        }
                    }
                    ApkDownloadOutcome.ReleaseRevoked404 -> {
                        ApkDownloadService.stop(appContext)
                        ApkDownloadNotifier.cancel(appContext)
                        _state.value = ApkDownloadState.Error(
                            release = release,
                            apiBase = apiBase,
                            forceUpdate = forceUpdate,
                            message = "该版本安装包已下架或更新，正在重新检查最新版本…",
                            is404Revoked = true,
                        )
                        onReleaseRevoked404()
                    }
                    is ApkDownloadOutcome.ChecksumMismatch -> {
                        ApkDownloadService.stop(appContext)
                        ApkDownloadNotifier.cancel(appContext)
                        _state.value = ApkDownloadState.Error(
                            release = release,
                            apiBase = apiBase,
                            forceUpdate = forceUpdate,
                            message = outcome.message,
                            isChecksumMismatch = true,
                        )
                    }
                    is ApkDownloadOutcome.Failed -> {
                        val wasBg = (_state.value as? ApkDownloadState.Downloading)?.backgrounded ?: false
                        ApkDownloadService.stop(appContext)
                        if (wasBg) {
                            ApkDownloadNotifier.notifyFailed(appContext, release, outcome.message)
                        } else {
                            ApkDownloadNotifier.cancel(appContext)
                        }
                        _state.value = ApkDownloadState.Error(
                            release = release,
                            apiBase = apiBase,
                            forceUpdate = forceUpdate,
                            message = outcome.message,
                        )
                    }
                }
            } catch (e: CancellationException) {
                ApkDownloadService.stop(appContext)
                ApkDownloadNotifier.cancel(appContext)
                throw e
            }
        }
    }

    /** 可选更新切入后台下载：收起弹窗，拉起前台服务与通知栏进度。 */
    fun moveToBackground() {
        val current = _state.value
        when (current) {
            is ApkDownloadState.Downloading -> {
                if (current.forceUpdate) return
                val updated = current.copy(backgrounded = true)
                _state.value = updated
                ApkDownloadService.start(appContext)
                ApkDownloadNotifier.notifyProgress(appContext, updated)
            }
            is ApkDownloadState.Verifying -> {
                if (current.forceUpdate) return
                _state.value = current.copy(backgrounded = true)
                ApkDownloadService.start(appContext)
                ApkDownloadNotifier.notifyVerifying(appContext, current.release)
            }
            else -> Unit
        }
    }

    /** 点击通知或手动回到更新弹窗时恢复前台展示。 */
    fun bringToForeground() {
        when (val current = _state.value) {
            is ApkDownloadState.Downloading -> _state.value = current.copy(backgrounded = false)
            is ApkDownloadState.Verifying -> _state.value = current.copy(backgrounded = false)
            is ApkDownloadState.ReadyToInstall -> {
                _state.value = current.copy(
                    needsInstallPermission = !ApkInstaller.canInstallPackages(appContext),
                    installError = null,
                )
            }
            else -> Unit
        }
    }

    /** 暂停当前下载（保留 .part 文件供后续 Range 续传）。 */
    fun pause() {
        val current = _state.value
        if (current is ApkDownloadState.Downloading) {
            downloadJob?.cancel()
            downloadJob = null
            ApkDownloadService.stop(appContext)
            ApkDownloadNotifier.cancel(appContext)
            _state.value = ApkDownloadState.Paused(
                release = current.release,
                apiBase = current.apiBase,
                forceUpdate = current.forceUpdate,
                downloadedBytes = current.downloadedBytes,
                totalBytes = current.totalBytes,
            )
        }
    }

    /** 更新本地安装权限状态（用户从系统授权页返回后调用）。 */
    fun refreshInstallPermissionState() {
        val current = _state.value as? ApkDownloadState.ReadyToInstall ?: return
        _state.value = current.copy(
            needsInstallPermission = !ApkInstaller.canInstallPackages(appContext),
            installError = null,
        )
    }

    fun markInstallResult(result: InstallLaunchResult) {
        val current = _state.value as? ApkDownloadState.ReadyToInstall ?: return
        _state.value = when (result) {
            InstallLaunchResult.Launched -> current.copy(needsInstallPermission = false, installError = null)
            InstallLaunchResult.NeedsPermission -> current.copy(needsInstallPermission = true, installError = null)
            is InstallLaunchResult.Failed -> current.copy(installError = result.message)
        }
    }

    fun reset() {
        downloadJob?.cancel()
        downloadJob = null
        ApkDownloadService.stop(appContext)
        ApkDownloadNotifier.cancel(appContext)
        _state.value = ApkDownloadState.Idle
    }
}

object ApkDownloadNotifier {
    const val CHANNEL_ID = "yuyu_app_update"
    const val NOTIFICATION_ID = 41001
    const val ACTION_OPEN_UPDATE = "com.fengkao.timetable.ACTION_OPEN_UPDATE"

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "应用更新下载",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "显示余屿新版本下载进度与安装提醒"
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_UPDATE
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun buildProgressNotification(context: Context, state: ApkDownloadState.Downloading?): Notification {
        ensureChannel(context)
        val version = state?.release?.versionName.orEmpty()
        val total = state?.totalBytes ?: 0L
        val done = state?.downloadedBytes ?: 0L
        val percent = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
        val title = if (version.isNotBlank()) "正在下载余屿 $version" else "正在下载新版本"
        val text = if (total > 0L) "$percent% · ${formatBytes(done)} / ${formatBytes(total)}" else "连接中…"
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, percent, total <= 0L)
            .setContentIntent(openAppIntent(context))
            .build()
    }

    fun notifyProgress(context: Context, state: ApkDownloadState.Downloading) {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { mgr.notify(NOTIFICATION_ID, buildProgressNotification(context, state)) }
    }

    fun notifyVerifying(context: Context, release: AppReleaseInfo) {
        ensureChannel(context)
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("余屿 ${release.versionName} 下载完成")
            .setContentText("正在校验安装包完整性…")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setContentIntent(openAppIntent(context))
            .build()
        runCatching { mgr.notify(NOTIFICATION_ID, n) }
    }

    fun notifyReadyToInstall(context: Context, release: AppReleaseInfo) {
        ensureChannel(context)
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("余屿 ${release.versionName} 已就绪")
            .setContentText("校验通过，点击前往安装")
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(openAppIntent(context))
            .build()
        runCatching { mgr.notify(NOTIFICATION_ID, n) }
    }

    fun notifyFailed(context: Context, release: AppReleaseInfo, message: String) {
        ensureChannel(context)
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("余屿 ${release.versionName} 下载中断")
            .setContentText(message)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(openAppIntent(context))
            .build()
        runCatching { mgr.notify(NOTIFICATION_ID, n) }
    }

    fun cancel(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { mgr.cancel(NOTIFICATION_ID) }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "${bytes} B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(java.util.Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}

/**
 * 可选更新切入后台下载时的轻量前台服务，防止应用退到后台后被系统中断下载连接。
 */
class ApkDownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext as? TimetableApp
        val current = app?.container?.apkDownloadManager?.state?.value as? ApkDownloadState.Downloading
        val notification = ApkDownloadNotifier.buildProgressNotification(this, current)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    ApkDownloadNotifier.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(ApkDownloadNotifier.NOTIFICATION_ID, notification)
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, ApkDownloadService::class.java),
                )
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, ApkDownloadService::class.java),
                )
            }
        }
    }
}
