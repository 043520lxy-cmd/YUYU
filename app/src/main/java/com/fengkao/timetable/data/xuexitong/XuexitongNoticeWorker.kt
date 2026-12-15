package com.fengkao.timetable.data.xuexitong

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fengkao.timetable.TimetableApp
import com.fengkao.timetable.notify.BackgroundHealth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** 学习通后台轮询节流、静默时段与下次唤醒计算的纯逻辑，便于单元测试。 */
object XuexitongPollPolicy {

    const val STANDARD_PERIOD_MINUTES = 15L
    const val STANDARD_PERIOD_MILLIS = STANDARD_PERIOD_MINUTES * 60_000L
    const val FAST_POLL_MINUTES = 3L
    const val FAST_POLL_INTERVAL_MILLIS = FAST_POLL_MINUTES * 60_000L
    const val MIN_NETWORK_GAP_MILLIS = 90_000L
    const val QUIET_SLEEP_STEP_MILLIS = 15 * 60_000L

    val QUIET_START: LocalTime = LocalTime.of(23, 30)
    val QUIET_END: LocalTime = LocalTime.of(7, 0)

    fun isQuietHours(now: LocalTime): Boolean =
        !now.isBefore(QUIET_START) || now.isBefore(QUIET_END)

    fun shouldSkipForDebounce(nowMillis: Long, lastFetchAtMillis: Long): Boolean =
        lastFetchAtMillis > 0L && nowMillis - lastFetchAtMillis in 0L until MIN_NETWORK_GAP_MILLIS

    /** 计算下一次 15 分钟闹钟兜底唤醒时刻。 */
    fun computeNextAlarmTriggerMillis(nowMillis: Long, lastFetchAtMillis: Long): Long {
        val anchor = if (lastFetchAtMillis in 1L..nowMillis) lastFetchAtMillis else nowMillis
        val candidate = anchor + STANDARD_PERIOD_MILLIS
        return maxOf(candidate, nowMillis + MIN_NETWORK_GAP_MILLIS)
    }

    /** 计算极速监听循环的下一次等待时长（毫秒）。 */
    fun computeNextLiveLoopDelayMillis(
        now: LocalTime,
        quietHoursEnabled: Boolean,
    ): Long {
        if (!quietHoursEnabled || !isQuietHours(now)) {
            return FAST_POLL_INTERVAL_MILLIS
        }
        val secondsUntilWake = if (now.isBefore(QUIET_END)) {
            Duration.between(now, QUIET_END).seconds
        } else {
            Duration.between(now, LocalTime.MAX).seconds + 1L + Duration.between(LocalTime.MIN, QUIET_END).seconds
        }.coerceAtLeast(60L)
        return minOf(secondsUntilWake * 1000L, QUIET_SLEEP_STEP_MILLIS)
    }
}

/** 后台抓取学习通通知；首次建立基线，之后只推新增未读。 */
class XuexitongNoticeWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TimetableApp ?: return Result.failure()
        val repository = app.container.xuexitong
        if (!repository.hasSession() || !repository.notifyEnabled()) {
            XuexitongNoticeScheduler.cancel(app)
            return Result.success()
        }
        val now = System.currentTimeMillis()
        if (XuexitongPollPolicy.shouldSkipForDebounce(now, repository.lastFetchAt())) {
            XuexitongNoticeScheduler.scheduleAlarmOnly(app, repository.lastFetchAt())
            return Result.success()
        }
        return when (val result = repository.refresh()) {
            is XuexitongRefresh.Success -> {
                if (!result.firstBaseline && result.newUnread.isNotEmpty()) {
                    XuexitongNotifier.notifyNew(app, result.newUnread)
                }
                XuexitongNoticeScheduler.scheduleAlarmOnly(app, repository.lastFetchAt())
                Result.success()
            }
            is XuexitongRefresh.NeedLogin -> {
                // 自动重登也失败时暂停轮询，避免持续重试触发风控。
                XuexitongNoticeScheduler.cancel(app)
                Result.success()
            }
            is XuexitongRefresh.Failure -> {
                XuexitongNoticeScheduler.scheduleAlarmOnly(app, repository.lastFetchAt())
                if (runAttemptCount < 3) Result.retry() else Result.success()
            }
            XuexitongRefresh.NotConfigured -> {
                XuexitongNoticeScheduler.cancel(app)
                Result.success()
            }
        }
    }
}

object XuexitongNoticeScheduler {

    const val WORK_NAME = "xuexitong_notice_poll"
    const val PERIOD_MINUTES = XuexitongPollPolicy.STANDARD_PERIOD_MINUTES
    private const val RC_ALARM = 7151

    /** 兼容既有调用入口：统一对账 WorkManager + AlarmManager 兜底 + 可选极速前台监听。 */
    fun ensure(context: Context) {
        reconcile(context, allowStartForeground = true)
    }

    /**
     * 按当前登录态与提醒开关统一协调三种本地机制：
     * 1. WorkManager 15 分钟周期任务（断网恢复后自动补跑）；
     * 2. AlarmManager 15 分钟唤醒兜底（缓解国产系统对 WorkManager/JobScheduler 的长时间延迟）；
     * 3. 可选极速监听前台服务（用户主动开启后每 3 分钟检查，默认关闭）。
     */
    fun reconcile(context: Context, allowStartForeground: Boolean = true) {
        val app = context.applicationContext
        val repository = (app as? TimetableApp)?.container?.xuexitong
        val hasSession = repository?.hasSession() ?: run {
            val s = XuexitongStore(app)
            s.phone().isNotBlank() && s.cookies().isNotBlank()
        }
        val notifyEnabled = repository?.notifyEnabled() ?: XuexitongStore(app).notifyEnabled()
        val sessionExpired = repository?.sessionExpired() ?: XuexitongStore(app).sessionExpired()
        val fastPoll = repository?.fastPollEnabled() ?: XuexitongStore(app).fastPollEnabled()
        val lastFetchAt = repository?.lastFetchAt() ?: XuexitongStore(app).lastFetchAt()

        if (!hasSession || !notifyEnabled || sessionExpired) {
            cancel(app)
            return
        }

        val request = PeriodicWorkRequestBuilder<XuexitongNoticeWorker>(
            Duration.ofMinutes(PERIOD_MINUTES),
        )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        runCatching {
            WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        scheduleAlarmOnly(app, lastFetchAt)

        if (fastPoll) {
            if (allowStartForeground) {
                XuexitongLiveService.syncState(app, shouldRun = true)
            }
        } else {
            XuexitongLiveService.syncState(app, shouldRun = false)
        }
    }

    fun scheduleAlarmOnly(context: Context, lastFetchAtMillis: Long = 0L) {
        val app = context.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmIntent(app)
        am.cancel(pi)
        val nextAt = XuexitongPollPolicy.computeNextAlarmTriggerMillis(
            nowMillis = System.currentTimeMillis(),
            lastFetchAtMillis = lastFetchAtMillis,
        )
        // 学习通周期检查不使用 setAlarmClock，避免状态栏常驻闹钟图标
        BackgroundHealth.scheduleWakeAlarm(
            context = app,
            triggerAtMillis = nextAt,
            operation = pi,
            preferAlarmClock = false,
        )
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        runCatching { WorkManager.getInstance(app).cancelUniqueWork(WORK_NAME) }
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        am?.cancel(alarmIntent(app))
        XuexitongLiveService.syncState(app, shouldRun = false)
    }

    private fun alarmIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            RC_ALARM,
            Intent(context, XuexitongPollReceiver::class.java)
                .setAction(XuexitongPollReceiver.ACTION_TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

class XuexitongPollReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TICK = "com.fengkao.timetable.XUEXITONG_POLL_TICK"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.action != ACTION_TICK) {
                    // 开机 / 改时区 / 应用覆盖安装 / 授予精确闹钟权限：统一恢复学习通后台调度
                    XuexitongNoticeScheduler.reconcile(app, allowStartForeground = false)
                    return@launch
                }
                val timetableApp = app as? TimetableApp ?: return@launch
                val repository = timetableApp.container.xuexitong
                if (!repository.hasSession() || !repository.notifyEnabled() || repository.sessionExpired()) {
                    XuexitongNoticeScheduler.cancel(app)
                    return@launch
                }
                val now = System.currentTimeMillis()
                if (!XuexitongPollPolicy.shouldSkipForDebounce(now, repository.lastFetchAt())) {
                    when (val result = repository.refresh()) {
                        is XuexitongRefresh.Success -> {
                            if (!result.firstBaseline && result.newUnread.isNotEmpty()) {
                                XuexitongNotifier.notifyNew(app, result.newUnread)
                            }
                        }
                        is XuexitongRefresh.NeedLogin -> {
                            XuexitongNoticeScheduler.cancel(app)
                            return@launch
                        }
                        is XuexitongRefresh.Failure,
                        XuexitongRefresh.NotConfigured -> Unit
                    }
                }
                XuexitongNoticeScheduler.scheduleAlarmOnly(app, repository.lastFetchAt())
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * 学习通可选极速实时监听前台服务（无服务端推送时的本地保活方案）。
 *
 * 默认关闭；仅当用户主动开启「极速监听（每 3 分钟）」时启动，显示静音状态通知，
 * 夜间 23:30–07:00 默认静默休眠，账号退出或登录失效时自动停止。
 */
class XuexitongLiveService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext
        val repository = (app as? TimetableApp)?.container?.xuexitong
        if (intent?.action == ACTION_STOP_LIVE) {
            if (repository != null) {
                repository.setFastPollEnabled(false)
            } else {
                XuexitongStore(app).setFastPollEnabled(false)
            }
            XuexitongNoticeScheduler.reconcile(app, allowStartForeground = false)
            running.set(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val lastFetch = repository?.lastFetchAt() ?: XuexitongStore(app).lastFetchAt()
        val quietEnabled = repository?.quietHoursEnabled() ?: XuexitongStore(app).quietHoursEnabled()
        val inQuiet = quietEnabled && XuexitongPollPolicy.isQuietHours(LocalTime.now())
        val notification = XuexitongNotifier.buildLiveMonitorNotification(this, lastFetch, inQuiet)

        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    XuexitongNotifier.LIVE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(XuexitongNotifier.LIVE_NOTIFICATION_ID, notification)
            }
            true
        }.getOrDefault(false)

        if (!started) {
            running.set(false)
            stopSelf()
            return START_NOT_STICKY
        }

        running.set(true)
        ensurePollLoop()
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        pollJob?.cancel()
        running.set(false)
        XuexitongNoticeScheduler.reconcile(applicationContext, allowStartForeground = false)
        stopSelf()
    }

    override fun onDestroy() {
        running.set(false)
        pollJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun ensurePollLoop() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            try {
                while (isActive) {
                    val app = applicationContext as? TimetableApp ?: break
                    val repository = app.container.xuexitong
                    if (!repository.hasSession() ||
                        !repository.notifyEnabled() ||
                        !repository.fastPollEnabled() ||
                        repository.sessionExpired()
                    ) {
                        break
                    }

                    val quietEnabled = repository.quietHoursEnabled()
                    val nowTime = LocalTime.now()
                    val inQuiet = quietEnabled && XuexitongPollPolicy.isQuietHours(nowTime)
                    if (!inQuiet) {
                        val nowMillis = System.currentTimeMillis()
                        if (!XuexitongPollPolicy.shouldSkipForDebounce(nowMillis, repository.lastFetchAt())) {
                            when (val result = repository.refresh()) {
                                is XuexitongRefresh.Success -> {
                                    if (!result.firstBaseline && result.newUnread.isNotEmpty()) {
                                        XuexitongNotifier.notifyNew(app, result.newUnread)
                                    }
                                }
                                is XuexitongRefresh.NeedLogin -> {
                                    XuexitongNoticeScheduler.cancel(app)
                                    break
                                }
                                is XuexitongRefresh.Failure,
                                XuexitongRefresh.NotConfigured -> Unit
                            }
                        }
                    }

                    updateNotification(repository.lastFetchAt(), inQuiet)
                    val waitMillis = XuexitongPollPolicy.computeNextLiveLoopDelayMillis(
                        now = LocalTime.now(),
                        quietHoursEnabled = quietEnabled,
                    )
                    delay(waitMillis)
                }
            } catch (_: CancellationException) {
                // 正常取消
            } finally {
                running.set(false)
                stopSelf()
            }
        }
    }

    private fun updateNotification(lastFetchAtMillis: Long, inQuietHours: Boolean) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            manager.notify(
                XuexitongNotifier.LIVE_NOTIFICATION_ID,
                XuexitongNotifier.buildLiveMonitorNotification(this, lastFetchAtMillis, inQuietHours),
            )
        }
    }

    companion object {
        const val ACTION_STOP_LIVE = "com.fengkao.timetable.XUEXITONG_STOP_LIVE"

        private val running = AtomicBoolean(false)

        fun isRunning(): Boolean = running.get()

        fun syncState(context: Context, shouldRun: Boolean) {
            val app = context.applicationContext
            if (shouldRun) {
                if (!running.get()) {
                    runCatching {
                        ContextCompat.startForegroundService(
                            app,
                            Intent(app, XuexitongLiveService::class.java),
                        )
                    }
                }
            } else if (running.get()) {
                runCatching {
                    app.stopService(Intent(app, XuexitongLiveService::class.java))
                }
                running.set(false)
            }
        }
    }
}
