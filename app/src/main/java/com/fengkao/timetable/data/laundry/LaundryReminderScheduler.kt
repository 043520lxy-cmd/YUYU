package com.fengkao.timetable.data.laundry

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fengkao.timetable.MainActivity
import com.fengkao.timetable.TimetableApp
import com.fengkao.timetable.notify.BackgroundHealth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

enum class LaundryReminderKind {
    /** 倒计时归零但设备仍在运行：提示预计约 3 分钟后洗好（或即将完成）。 */
    ALMOST_FINISHED,

    /** 服务端确认订单已变为「已完成」：提示立即取衣。 */
    FINISHED,

    /** 服务端确认订单变为异常 / 退单 / 取消等终止状态。 */
    STATUS_CHANGED,
}

enum class LaundryLiveSyncKind {
    NONE,
    CALIBRATE,
    DUE_CHECK,
}

data class LaundryLiveLoopDecision(
    val delayMillis: Long,
    val syncKind: LaundryLiveSyncKind,
)

object LaundryReminderPlanner {

    const val GRACE_MILLIS = 15_000L
    const val POLL_INTERVAL_MILLIS = 45_000L
    const val LIVE_POLL_INTERVAL_MILLIS = 30_000L
    const val LIVE_CALIBRATION_INTERVAL_MILLIS = 3 * 60_000L
    const val LIVE_UI_TICK_MILLIS = 30_000L
    const val MAX_POLL_WINDOW_MILLIS = 20 * 60_000L
    private const val MIN_RESCHEDULE_DELAY_MILLIS = 5_000L

    fun isTerminalNotifiableStatus(status: LaundryOrderStatus): Boolean =
        status == LaundryOrderStatus.COMPLETED ||
            status == LaundryOrderStatus.ABNORMAL ||
            status == LaundryOrderStatus.SYSTEM_REFUND ||
            status == LaundryOrderStatus.MANUAL_REFUND ||
            status == LaundryOrderStatus.SYSTEM_CANCELLED ||
            status == LaundryOrderStatus.MANUAL_CANCELLED

    /**
     * 找出所有仍在有效监听窗口内的进行中订单（供实时进度条与倒计时服务使用）。
     */
    fun activeMonitoredOrders(
        orders: List<LaundryOrder>,
        prefs: LaundryReminderPrefs,
        nowMillis: Long,
    ): List<LaundryOrder> {
        if (!prefs.enabled || (!prefs.notifyBeforeFinish && !prefs.notifyOnFinish)) return emptyList()
        return orders.filter { order ->
            if (order.status != LaundryOrderStatus.RUNNING || !order.reminderEnabled || order.finishReminderSent) {
                return@filter false
            }
            val pollStart = order.finishPollStartedAtMillis
            if (pollStart != null) {
                val stillNeedNotify = prefs.notifyOnFinish || (prefs.notifyBeforeFinish && !order.preReminderSent)
                stillNeedNotify && nowMillis - pollStart <= MAX_POLL_WINDOW_MILLIS
            } else {
                val finishAt = order.expectedFinishAtMillis ?: return@filter false
                finishAt > nowMillis || nowMillis - finishAt <= MAX_POLL_WINDOW_MILLIS
            }
        }.sortedBy { it.expectedFinishAtMillis ?: Long.MAX_VALUE }
    }

    fun shouldRunLiveMonitor(
        orders: List<LaundryOrder>,
        prefs: LaundryReminderPrefs,
        nowMillis: Long,
        dismissedOrderIds: Set<String> = emptySet(),
    ): Boolean {
        if (!prefs.enabled || !prefs.liveMonitorEnabled) return false
        return activeMonitoredOrders(orders, prefs, nowMillis).any { it.orderId !in dismissedOrderIds }
    }

    /**
     * 计算实时监听服务下一拍的动作与休眠时长（纯函数，便于单元测试）：
     * - 倒计时归零后：每 30 秒查单一次，及时捕捉服务端 COMPLETED；
     * - 倒计时运行中：每 3 分钟轻度校准一次（防设备提前结束或时间偏移），每 30 秒刷新一次通知倒计时，
     *   临近归零时精准踩点到 [expectedFinishAtMillis]。
     */
    fun computeNextLiveLoopDecision(
        orders: List<LaundryOrder>,
        prefs: LaundryReminderPrefs,
        nowMillis: Long,
        lastServerSyncMillis: Long,
        serviceStartedAtMillis: Long = nowMillis,
    ): LaundryLiveLoopDecision {
        val active = activeMonitoredOrders(orders, prefs, nowMillis)
        if (active.isEmpty()) {
            return LaundryLiveLoopDecision(delayMillis = LIVE_UI_TICK_MILLIS, syncKind = LaundryLiveSyncKind.NONE)
        }
        val due = collectOrdersNeedingCheck(active, prefs, nowMillis)
        if (due.isNotEmpty()) {
            val shouldSyncNow = lastServerSyncMillis <= 0L ||
                nowMillis - lastServerSyncMillis >= LIVE_POLL_INTERVAL_MILLIS - 2_000L
            return LaundryLiveLoopDecision(
                delayMillis = LIVE_POLL_INTERVAL_MILLIS,
                syncKind = if (shouldSyncNow) LaundryLiveSyncKind.DUE_CHECK else LaundryLiveSyncKind.NONE,
            )
        }
        val earliestFinishAt = active.mapNotNull { it.expectedFinishAtMillis }.minOrNull()
        val timeToFinish = if (earliestFinishAt != null) (earliestFinishAt - nowMillis).coerceAtLeast(MIN_RESCHEDULE_DELAY_MILLIS) else LIVE_UI_TICK_MILLIS
        val nextDelay = minOf(LIVE_UI_TICK_MILLIS, timeToFinish).coerceAtLeast(MIN_RESCHEDULE_DELAY_MILLIS)
        val syncAnchor = if (lastServerSyncMillis > 0L) lastServerSyncMillis else serviceStartedAtMillis
        val shouldCalibrate = nowMillis - syncAnchor >= LIVE_CALIBRATION_INTERVAL_MILLIS
        return LaundryLiveLoopDecision(
            delayMillis = nextDelay,
            syncKind = if (shouldCalibrate) LaundryLiveSyncKind.CALIBRATE else LaundryLiveSyncKind.NONE,
        )
    }

    /**
     * 找出在当前时刻需要向服务端核对真实状态的进行中订单：
     * - 倒计时首次到达归零时刻（允许 15 秒闹钟抖动宽限）；
     * - 或已进入归零后轻量轮询窗口（最多持续 20 分钟）。
     */
    fun collectOrdersNeedingCheck(
        orders: List<LaundryOrder>,
        prefs: LaundryReminderPrefs,
        nowMillis: Long,
    ): List<LaundryOrder> {
        if (!prefs.enabled || (!prefs.notifyBeforeFinish && !prefs.notifyOnFinish)) return emptyList()
        return orders.filter { order ->
            if (order.status != LaundryOrderStatus.RUNNING || !order.reminderEnabled || order.finishReminderSent) {
                return@filter false
            }
            val pollStart = order.finishPollStartedAtMillis
            if (pollStart != null) {
                val stillNeedNotify = prefs.notifyOnFinish || (prefs.notifyBeforeFinish && !order.preReminderSent)
                stillNeedNotify && nowMillis - pollStart <= MAX_POLL_WINDOW_MILLIS
            } else {
                val finishAt = order.expectedFinishAtMillis ?: return@filter false
                finishAt <= nowMillis + GRACE_MILLIS
            }
        }.sortedBy { it.expectedFinishAtMillis ?: Long.MAX_VALUE }
    }

    /**
     * 计算下一次 AlarmManager 唤醒时刻：
     * - 倒计时未归零：定在预计结束时刻（期间零轮询）；
     * - 倒计时已归零且处于轮询窗口：按 45 秒间隔安排下一次查单，直到完成或满 20 分钟停止。
     */
    fun computeNextTriggerMillis(
        orders: List<LaundryOrder>,
        prefs: LaundryReminderPrefs,
        nowMillis: Long,
    ): Long? {
        if (!prefs.enabled || (!prefs.notifyBeforeFinish && !prefs.notifyOnFinish)) return null
        val candidates = mutableListOf<Long>()

        for (order in orders) {
            if (order.status != LaundryOrderStatus.RUNNING || !order.reminderEnabled || order.finishReminderSent) {
                continue
            }
            val pollStart = order.finishPollStartedAtMillis
            if (pollStart != null) {
                val stillNeedNotify = prefs.notifyOnFinish || (prefs.notifyBeforeFinish && !order.preReminderSent)
                if (!stillNeedNotify) continue
                val deadline = pollStart + MAX_POLL_WINDOW_MILLIS
                if (nowMillis < deadline) {
                    val nextPoll = minOf(nowMillis + POLL_INTERVAL_MILLIS, deadline)
                        .coerceAtLeast(nowMillis + MIN_RESCHEDULE_DELAY_MILLIS)
                    candidates += nextPoll
                }
            } else {
                val finishAt = order.expectedFinishAtMillis ?: continue
                if (finishAt > nowMillis) {
                    candidates += finishAt
                } else if (nowMillis - finishAt <= MAX_POLL_WINDOW_MILLIS) {
                    candidates += nowMillis + MIN_RESCHEDULE_DELAY_MILLIS
                }
            }
        }
        return candidates.minOrNull()
    }
}

object LaundryReminderScheduler {

    private const val RC_ALARM = 7401
    private const val RC_SHOW_LAUNDRY = 7402
    private const val BACKUP_SYNC_WORK = "laundry_due_backup_sync"

    suspend fun reschedule(
        context: Context,
        store: LaundryStore? = null,
        startLiveIfNeeded: Boolean = true,
    ) {
        val app = context.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmIntent(app)
        am.cancel(pi)

        val resolvedStore = store ?: (app as? TimetableApp)?.container?.laundryStore ?: LaundryStore(app)
        val orders = resolvedStore.orders()
        val prefs = resolvedStore.reminderPrefs()
        val now = System.currentTimeMillis()

        val activeOrders = LaundryReminderPlanner.activeMonitoredOrders(orders, prefs, now)
        LaundryMonitorService.pruneDismissedOrders(activeOrders.mapTo(mutableSetOf()) { it.orderId })

        val shouldRunLive = startLiveIfNeeded &&
            prefs.enabled &&
            prefs.liveMonitorEnabled &&
            activeOrders.any { !LaundryMonitorService.isOrderDismissed(it.orderId) }
        LaundryMonitorService.syncState(app, shouldRunLive)

        val nextTrigger = LaundryReminderPlanner.computeNextTriggerMillis(
            orders = orders,
            prefs = prefs,
            nowMillis = now,
        ) ?: return

        // 优先使用 AlarmManager.setAlarmClock 穿透 Doze 9 分钟节流；无精确闹钟权限时自动安全降级。
        BackgroundHealth.scheduleWakeAlarm(
            context = app,
            triggerAtMillis = nextTrigger,
            operation = pi,
            showIntent = showLaundryIntent(app),
            preferAlarmClock = true,
        )
    }

    /** 闹钟唤醒但后台受限/断网时，补排一条带网络约束的一次性 WorkManager 兜底同步。 */
    fun enqueueBackupSync(context: Context) {
        val request = OneTimeWorkRequestBuilder<LaundrySyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                BACKUP_SYNC_WORK,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }

    private fun alarmIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            RC_ALARM,
            Intent(context, LaundryReminderReceiver::class.java)
                .setAction(LaundryReminderReceiver.ACTION_TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun showLaundryIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = LaundryNotifier.ACTION_OPEN_LAUNDRY
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            RC_SHOW_LAUNDRY,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class LaundryReminderReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TICK = "com.fengkao.timetable.LAUNDRY_REMINDER_TICK"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val timetableApp = app as? TimetableApp
                val repo = timetableApp?.container?.laundry
                val store = repo?.store ?: LaundryStore(app)
                if (intent.action != ACTION_TICK) {
                    LaundryReminderScheduler.reschedule(app, store, startLiveIfNeeded = false)
                    return@launch
                }

                val now = System.currentTimeMillis()
                val checkResult = if (repo != null) {
                    runCatching { repo.checkDueOrdersForReminders(now) }
                } else {
                    Result.failure(IllegalStateException("LaundryRepository unavailable"))
                }
                val stillDue = LaundryReminderPlanner.collectOrdersNeedingCheck(
                    orders = store.orders(),
                    prefs = store.reminderPrefs(),
                    nowMillis = System.currentTimeMillis(),
                )
                if (checkResult.isFailure && stillDue.isNotEmpty()) {
                    LaundryReminderScheduler.enqueueBackupSync(app)
                }
                LaundryReminderScheduler.reschedule(app, store, startLiveIfNeeded = false)
                runCatching { com.fengkao.timetable.widget.LaundryWidgetUpdater.updateAll(app) }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class LaundrySyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TimetableApp ?: return Result.failure()
        val repo = app.container.laundry
        if (!repo.store.authState().loggedIn) return Result.success()
        val synced = runCatching {
            repo.checkDueOrdersForReminders(System.currentTimeMillis())
            repo.refreshOrders(page = 1)
        }
        LaundryReminderScheduler.reschedule(app, repo.store, startLiveIfNeeded = false)
        runCatching { com.fengkao.timetable.widget.LaundryWidgetUpdater.updateAll(app) }
        return if (synced.isFailure && runAttemptCount < 2) Result.retry() else Result.success()
    }
}
