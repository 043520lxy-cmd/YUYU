package com.fengkao.timetable.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.fengkao.timetable.TimetableApp
import com.fengkao.timetable.data.laundry.LaundryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LaundryWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_TICK = "com.fengkao.timetable.widget.LAUNDRY_TICK"
        const val ACTION_DISMISS_DONE = "com.fengkao.timetable.widget.LAUNDRY_DISMISS_DONE"
        const val EXTRA_ORDER_ID = "com.fengkao.timetable.widget.EXTRA_LAUNDRY_DISMISS_ID"

        fun anyBound(context: Context): Boolean =
            AppWidgetManager.getInstance(context)
                ?.getAppWidgetIds(ComponentName(context, LaundryWidgetProvider::class.java))
                ?.isNotEmpty() == true
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        refreshAsync(context)
    }

    override fun onEnabled(context: Context) {
        refreshAsync(context)
    }

    override fun onDisabled(context: Context) {
        LaundryWidgetAlarm.cancel(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TICK -> refreshAsync(context)
            ACTION_DISMISS_DONE -> {
                val orderId = intent.getStringExtra(EXTRA_ORDER_ID)
                if (!orderId.isNullOrBlank()) {
                    LaundryWidgetPrefs(context).dismissOrder(orderId)
                }
                refreshAsync(context)
            }
            else -> super.onReceive(context, intent)
        }
    }

    private fun refreshAsync(context: Context) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                LaundryWidgetUpdater.updateAll(app)
            } finally {
                pending.finish()
            }
        }
    }
}

object LaundryWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun requestUpdateAll(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { updateAll(app) } }
    }

    suspend fun loadSnapshot(context: Context): LaundryWidgetSnapshot {
        val app = context.applicationContext
        val store = (app as? TimetableApp)?.container?.laundryStore ?: LaundryStore(app)
        val auth = runCatching { store.authState() }.getOrDefault(com.fengkao.timetable.data.laundry.LaundryAuthState())
        val orders = runCatching { store.orders() }.getOrDefault(emptyList())
        val dismissed = LaundryWidgetPrefs(app).dismissedOrderIds()
        return LaundryWidgetData.build(auth = auth, orders = orders, dismissedOrderIds = dismissed)
    }

    suspend fun updateAll(context: Context) {
        val app = context.applicationContext
        val mgr = AppWidgetManager.getInstance(app) ?: return
        val ids = mgr.getAppWidgetIds(ComponentName(app, LaundryWidgetProvider::class.java))
        if (ids.isEmpty()) {
            LaundryWidgetAlarm.cancel(app)
            return
        }
        val snap = loadSnapshot(app)
        val views = LaundryWidgetRenderer.render(app, snap, interactive = true)
        ids.forEach { mgr.updateAppWidget(it, views) }
        LaundryWidgetAlarm.schedule(app, snap.nextAlarmAtMillis)
    }
}

internal object LaundryWidgetAlarm {
    private const val RC_TICK = 7419

    fun schedule(context: Context, triggerAtMillis: Long?) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = pendingIntent(context)
        am.cancel(pi)
        if (triggerAtMillis == null) return

        val target = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 5_000L)
        try {
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(pendingIntent(context))
    }

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            RC_TICK,
            Intent(context, WidgetActionReceiver::class.java).setAction(LaundryWidgetProvider.ACTION_TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
