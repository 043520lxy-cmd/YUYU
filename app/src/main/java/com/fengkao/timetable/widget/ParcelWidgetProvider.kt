package com.fengkao.timetable.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.fengkao.timetable.TimetableApp
import com.fengkao.timetable.data.parcel.ParcelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ParcelWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_NEXT_PARCEL = "com.fengkao.timetable.widget.PARCEL_NEXT_PAGE"
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        refreshAsync(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = ParcelWidgetPrefs(context)
        appWidgetIds.forEach(prefs::delete)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_NEXT_PARCEL) {
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                ParcelWidgetPrefs(context).advance(id)
            }
            refreshAsync(context)
        } else {
            super.onReceive(context, intent)
        }
    }

    private fun refreshAsync(context: Context) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ParcelWidgetUpdater.updateAll(app)
            } finally {
                pending.finish()
            }
        }
    }
}

object ParcelWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun requestUpdateAll(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { updateAll(app) } }
    }

    suspend fun loadSnapshot(context: Context, pageIndex: Int = 0): ParcelWidgetSnapshot {
        val app = context.applicationContext
        val store = (app as? TimetableApp)?.container?.parcel?.store ?: ParcelStore(app)
        val records = runCatching { store.parcels() }.getOrDefault(emptyList())
        return ParcelWidgetData.build(records, pageIndex)
    }

    suspend fun updateAll(context: Context) {
        val app = context.applicationContext
        val mgr = AppWidgetManager.getInstance(app) ?: return
        val ids = mgr.getAppWidgetIds(ComponentName(app, ParcelWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val store = (app as? TimetableApp)?.container?.parcel?.store ?: ParcelStore(app)
        val records = runCatching { store.parcels() }.getOrDefault(emptyList())
        val prefs = ParcelWidgetPrefs(app)
        for (id in ids) {
            val snap = ParcelWidgetData.build(records, prefs.pageIndex(id))
            val views = ParcelWidgetRenderer.render(app, snap, appWidgetId = id, interactive = true)
            mgr.updateAppWidget(id, views)
        }
    }
}
