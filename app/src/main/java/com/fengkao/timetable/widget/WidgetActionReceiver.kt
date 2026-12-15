package com.fengkao.timetable.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.appwidget.AppWidgetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 内部非导出广播接收器（android:exported="false"），专职接收本 App 自己发出的
 * 定时刷新、洗衣完工消退、快递翻页与钉选成功回执，避免随 exported=true 的 AppWidgetProvider 暴露给外部应用。
 */
class WidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == WidgetPinHelper.ACTION_PIN_SUCCESS) {
            val provider = intent.getStringExtra(WidgetPinHelper.EXTRA_PIN_PROVIDER)
            WidgetPinHelper.onPinCallbackReceived(provider)
            return
        }

        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    WidgetAlarm.ACTION_TICK -> WidgetUpdater.updateAll(app)
                    LaundryWidgetProvider.ACTION_TICK -> LaundryWidgetUpdater.updateAll(app)
                    LaundryWidgetProvider.ACTION_DISMISS_DONE -> {
                        val orderId = intent.getStringExtra(LaundryWidgetProvider.EXTRA_ORDER_ID)
                        if (!orderId.isNullOrBlank()) {
                            LaundryWidgetPrefs(app).dismissOrder(orderId)
                        }
                        LaundryWidgetUpdater.updateAll(app)
                    }
                    ParcelWidgetProvider.ACTION_NEXT_PARCEL -> {
                        val id = intent.getIntExtra(
                            AppWidgetManager.EXTRA_APPWIDGET_ID,
                            AppWidgetManager.INVALID_APPWIDGET_ID,
                        )
                        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                            ParcelWidgetPrefs(app).advance(id)
                        }
                        ParcelWidgetUpdater.updateAll(app)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
