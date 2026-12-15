package com.fengkao.timetable.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.RemoteViews
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

enum class PinOutcome {
    ADDED,
    DIALOG_SHOWN,
    SILENTLY_BLOCKED,
    UNSUPPORTED,
}

object WidgetPinHelper {

    const val ACTION_PIN_SUCCESS = "com.fengkao.timetable.widget.PIN_SUCCESS"
    const val EXTRA_PIN_PROVIDER = "com.fengkao.timetable.widget.EXTRA_PIN_PROVIDER"

    private const val RC_PIN_BASE = 7900
    private val _pinSuccessEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val pinSuccessEvents = _pinSuccessEvents.asSharedFlow()

    fun onPinCallbackReceived(providerClassName: String?) {
        if (!providerClassName.isNullOrBlank()) {
            _pinSuccessEvents.tryEmit(providerClassName)
        }
    }

    fun isXiaomiDevice(): Boolean = isXiaomiFamily(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty())

    internal fun isXiaomiFamily(manufacturer: String, brand: String): Boolean {
        val m = manufacturer.lowercase()
        val b = brand.lowercase()
        return listOf("xiaomi", "redmi", "poco", "blackshark").any { key ->
            m.contains(key) || b.contains(key)
        }
    }

    internal fun classifyPinResult(
        requestAccepted: Boolean,
        callbackReceived: Boolean,
        countIncreased: Boolean,
        windowLostFocus: Boolean,
    ): PinOutcome = when {
        !requestAccepted -> PinOutcome.UNSUPPORTED
        callbackReceived || countIncreased -> PinOutcome.ADDED
        windowLostFocus -> PinOutcome.DIALOG_SHOWN
        else -> PinOutcome.SILENTLY_BLOCKED
    }

    fun widgetCount(context: Context, providerClass: Class<*>): Int =
        runCatching {
            context.getSystemService(AppWidgetManager::class.java)
                ?.getAppWidgetIds(ComponentName(context, providerClass))
                ?.size ?: 0
        }.getOrDefault(0)

    /**
     * 向系统桌面发起小组件添加请求，附带实时预览 RemoteViews 与显式成功回执 PendingIntent。
     */
    fun requestPin(
        context: Context,
        providerClass: Class<*>,
        previewViews: RemoteViews?,
    ): Boolean {
        val manager = context.getSystemService(AppWidgetManager::class.java) ?: return false
        if (!manager.isRequestPinAppWidgetSupported) return false

        val provider = ComponentName(context, providerClass)
        val extras = previewViews?.let { views ->
            Bundle().apply {
                putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, views)
            }
        }
        val callbackIntent = Intent(context, WidgetActionReceiver::class.java)
            .setAction(ACTION_PIN_SUCCESS)
            .putExtra(EXTRA_PIN_PROVIDER, providerClass.name)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val callback = PendingIntent.getBroadcast(
            context,
            RC_PIN_BASE + (providerClass.name.hashCode().and(0xFF)),
            callbackIntent,
            flags,
        )
        return runCatching {
            manager.requestPinAppWidget(provider, extras, callback)
        }.getOrDefault(false)
    }

    /**
     * 打开应用权限设置页：小米/澎湃 OS 优先跳转自带权限管理页（便于直接开启「桌面快捷方式」权限），
     * 若系统无此入口则平稳回落至标准 Android 应用详情页。
     */
    fun openShortcutPermissionSettings(context: Context) {
        val pkg = context.packageName
        if (isXiaomiDevice()) {
            val miuiIntents = listOf(
                Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                    putExtra("extra_pkgname", pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                    setClassName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.permissions.PermissionsEditorActivity",
                    )
                    putExtra("extra_pkgname", pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
            for (intent in miuiIntents) {
                if (runCatching { context.startActivity(intent) }.isSuccess) return
            }
        }
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", pkg, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallback) }
    }
}
