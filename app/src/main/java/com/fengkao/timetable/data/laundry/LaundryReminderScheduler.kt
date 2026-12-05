package com.fengkao.timetable.data.laundry

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fengkao.timetable.TimetableApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

enum class LaundryReminderKind {
    PRE_ALERT,
    FINISHED,
}

data class LaundryReminderEvent(
    val order: LaundryOrder,
    val kind: LaundryReminderKind,
    val triggerAtMillis: Long,
)

object LaundryReminderPlanner {

    private const val GRACE_MILLIS = 60_000L

    fun collectDueEvents(
        orders: List<LaundryOrder>,
        prefs: LaundryReminderPrefs,
        nowMillis: Long,
    ): List<LaundryReminderEvent> {
        if (!prefs.enabled) return emptyList()
        val preOffsetMillis = prefs.preNotifyMinutes.coerceIn(0, 15) * 60_000L
        val events = mutableListOf<LaundryReminderEvent>()

        for (order in orders) {
            if (order.status != LaundryOrderStatus.RUNNING || !order.reminderEnabled) continue
            val finishAt = order.expectedFinishAtMillis ?: continue

            if (prefs.notifyOnFinish && !order.finishReminderSent && finishAt <= nowMillis + GRACE_MILLIS) {
                events += LaundryReminderEvent(order, LaundryReminderKind.FINISHED, finishAt)
                continue
            }

            if (preOffsetMillis > 0L && !order.preReminderSent) {
                val preAt = finishAt - preOffsetMillis
                if (preAt <= nowMillis + GRACE_MILLIS && finishAt > nowMillis) {
                    events += LaundryReminderEvent(order, LaundryReminderKind.PRE_ALERT, preAt)
                }
            }
        }
        return events.sortedBy { it.triggerAtMillis }
    }

    fun computeNextTriggerMillis(
        orders: List<LaundryOrder>,
        prefs: LaundryReminderPrefs,
        nowMillis: Long,
    ): Long? {
        if (!prefs.enabled) return null
        val preOffsetMillis = prefs.preNotifyMinutes.coerceIn(0, 15) * 60_000L
        val candidates = mutableListOf<Long>()

        for (order in orders) {
            if (order.status != LaundryOrderStatus.RUNNING || !order.reminderEnabled) continue
            val finishAt = order.expectedFinishAtMillis ?: continue

            if (preOffsetMillis > 0L && !order.preReminderSent) {
                val preAt = finishAt - preOffsetMillis
                if (preAt > nowMillis) candidates += preAt
            }
            if (prefs.notifyOnFinish && !order.finishReminderSent && finishAt > nowMillis) {
                candidates += finishAt
            }
        }
        return candidates.minOrNull()
    }
}

object LaundryReminderScheduler {

    private const val RC_ALARM = 7401

    suspend fun reschedule(context: Context, store: LaundryStore? = null) {
        val app = context.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmIntent(app)
        am.cancel(pi)

        val resolvedStore = store ?: (app as? TimetableApp)?.container?.laundryStore ?: LaundryStore(app)
        val nextTrigger = LaundryReminderPlanner.computeNextTriggerMillis(
            orders = resolvedStore.orders(),
            prefs = resolvedStore.reminderPrefs(),
            nowMillis = System.currentTimeMillis(),
        ) ?: return

        runCatching {
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTrigger, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTrigger, pi)
            }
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
                val store = (app as? TimetableApp)?.container?.laundryStore ?: LaundryStore(app)
                if (intent.action != ACTION_TICK) {
                    LaundryReminderScheduler.reschedule(app, store)
                    return@launch
                }

                val now = System.currentTimeMillis()
                val prefs = store.reminderPrefs()
                val orders = store.orders()
                val dueEvents = LaundryReminderPlanner.collectDueEvents(orders, prefs, now)

                if (dueEvents.isNotEmpty()) {
                    val sentPreIds = mutableSetOf<String>()
                    val sentFinishIds = mutableSetOf<String>()
                    dueEvents.forEach { event ->
                        val isPre = event.kind == LaundryReminderKind.PRE_ALERT
                        LaundryNotifier.notifyReminder(
                            context = app,
                            order = event.order,
                            isPreAlert = isPre,
                            preMinutes = prefs.preNotifyMinutes,
                        )
                        if (isPre) sentPreIds += event.order.orderId
                        else sentFinishIds += event.order.orderId
                    }

                    val updatedOrders = orders.map { order ->
                        order.copy(
                            preReminderSent = order.preReminderSent || order.orderId in sentPreIds,
                            finishReminderSent = order.finishReminderSent || order.orderId in sentFinishIds,
                        )
                    }
                    store.saveOrders(updatedOrders)
                }

                LaundryReminderScheduler.reschedule(app, store)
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
        val synced = runCatching { repo.refreshOrders(page = 1) }
        LaundryReminderScheduler.reschedule(app, repo.store)
        return if (synced.isFailure && runAttemptCount < 2) Result.retry() else Result.success()
    }
}
