package com.fengkao.timetable.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.fengkao.timetable.R
import com.fengkao.timetable.data.shower.ShowerStore
import com.fengkao.timetable.data.shower.showerAccountDisplayName
import com.fengkao.timetable.widget.service.*

abstract class ServiceWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        ids.forEach { ServiceWidgetUpdater.update(context, it) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        ServiceWidgetUpdater.update(context, id)

    override fun onDeleted(context: Context, ids: IntArray) =
        ids.forEach { ServiceWidgetStore(context).delete(it) }

    override fun onRestored(context: Context, oldIds: IntArray, newIds: IntArray) {
        // Restored credentials/devices must be chosen explicitly on this installation.
        oldIds.forEach { ServiceWidgetStore(context).delete(it) }
        newIds.forEach {
            ServiceWidgetStore(context).delete(it)
            ServiceWidgetUpdater.update(context, it)
        }
    }
}

class ShowerControlWidgetProvider : ServiceWidgetProvider()

enum class ShowerWidgetPhase { READY, RUNNING, CHECK, UNBOUND }

data class ServiceWidgetVisual(
    val phase: ShowerWidgetPhase,
    val badgeLabel: String,
    val deviceName: String,
    val accountLabel: String = "",
    val statusHint: String = "",
    val actionLabel: String = "绑定设备",
)

object ServiceWidgetUpdater {
    fun service(context: Context, id: Int): WidgetService? {
        val cls = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider?.className
        return when (cls) {
            ShowerControlWidgetProvider::class.java.name -> WidgetService.SHOWER
            else -> null
        }
    }

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        manager.getAppWidgetIds(ComponentName(context, ShowerControlWidgetProvider::class.java))
            .forEach { update(context, it) }
    }

    fun update(context: Context, id: Int) {
        val service = service(context, id) ?: return
        val store = ServiceWidgetStore(context)
        val binding = store.binding(id)?.takeIf { it.service == service }
        val shower = ShowerStore(context)
        val device = shower.devices().firstOrNull { it.sn == binding?.deviceId }?.name
        val validBinding = binding?.takeIf { device != null && shower.accounts().any { acc -> acc.phone == it.accountPhone } }
        val valid = validBinding != null
        val session = shower.bleSession()
        val operation = when {
            validBinding == null -> WidgetOperation.CHECK
            shower.pending() -> WidgetOperation.CHECK
            session?.sn == validBinding.deviceId && shower.controllingPhone() == validBinding.accountPhone -> WidgetOperation.STOP
            else -> WidgetOperation.START
        }
        val phase = when {
            validBinding == null -> ShowerWidgetPhase.UNBOUND
            operation == WidgetOperation.STOP -> ShowerWidgetPhase.RUNNING
            operation == WidgetOperation.CHECK -> ShowerWidgetPhase.CHECK
            else -> ShowerWidgetPhase.READY
        }
        val accountLabel = if (validBinding != null) {
            val base = showerAccountDisplayName(validBinding.accountPhone, shower.accountNotes()[validBinding.accountPhone])
            if (phase == ShowerWidgetPhase.RUNNING) "$base · 已开阀" else base
        } else {
            if (binding != null) "绑定已失效" else "显式绑定防误开"
        }
        val storedStatus = store.status(id).takeIf { it.isNotBlank() }
        val statusHint = when (phase) {
            ShowerWidgetPhase.READY -> storedStatus ?: "靠近蓝牙一键开关水"
            ShowerWidgetPhase.RUNNING -> storedStatus ?: "使用完毕请及时关水"
            ShowerWidgetPhase.CHECK -> storedStatus ?: "上次连接中断，请核对"
            ShowerWidgetPhase.UNBOUND -> if (binding != null) "请重新选择设备与账户" else "选择设备与开水账户"
        }
        val visual = ServiceWidgetVisual(
            phase = phase,
            badgeLabel = when (phase) {
                ShowerWidgetPhase.READY -> "蓝牙就绪"
                ShowerWidgetPhase.RUNNING -> "正在用水"
                ShowerWidgetPhase.CHECK -> "状态待确认"
                ShowerWidgetPhase.UNBOUND -> "待绑定"
            },
            deviceName = if (valid && device != null) device else "尚未绑定热水器",
            accountLabel = accountLabel,
            statusHint = statusHint,
            actionLabel = when (phase) {
                ShowerWidgetPhase.READY -> "开启热水"
                ShowerWidgetPhase.RUNNING -> "关闭热水"
                ShowerWidgetPhase.CHECK -> "确认状态"
                ShowerWidgetPhase.UNBOUND -> "绑定设备"
            },
        )
        val views = render(context, visual)
        val actionIntent = pending(context, id, !valid, operation)
        val bindIntent = pending(context, id, true, operation)
        val bodyIntent = if (valid) WidgetClicks.openShower(context) else bindIntent

        views.setOnClickPendingIntent(R.id.service_widget_action_box, actionIntent)
        views.setOnClickPendingIntent(R.id.service_widget_settings, bindIntent)
        views.setOnClickPendingIntent(R.id.service_widget_body, bodyIntent)
        views.setOnClickPendingIntent(R.id.service_widget_badge, bodyIntent)
        AppWidgetManager.getInstance(context).updateAppWidget(id, views)
    }

    fun render(context: Context, visual: ServiceWidgetVisual): RemoteViews {
        val (badgeBg, badgeColorRes) = when (visual.phase) {
            ShowerWidgetPhase.READY -> R.drawable.w_badge_coral to R.color.w_coral
            ShowerWidgetPhase.RUNNING -> R.drawable.w_badge_green to R.color.w_green
            ShowerWidgetPhase.CHECK -> R.drawable.w_badge_orange to R.color.w_orange
            ShowerWidgetPhase.UNBOUND -> R.drawable.w_badge_gray to R.color.w_gray
        }
        val badgeColor = ContextCompat.getColor(context, badgeColorRes)

        val (ctaBg, ctaTextColor, ctaIcon) = when (visual.phase) {
            ShowerWidgetPhase.READY -> Triple(R.drawable.w_cta_coral, Color.WHITE, R.drawable.ic_w_power)
            ShowerWidgetPhase.RUNNING -> Triple(R.drawable.w_cta_red, Color.WHITE, R.drawable.ic_w_stop)
            ShowerWidgetPhase.CHECK -> Triple(R.drawable.w_cta_orange, Color.WHITE, R.drawable.ic_w_refresh)
            ShowerWidgetPhase.UNBOUND -> Triple(
                R.drawable.w_cta_coral_soft,
                ContextCompat.getColor(context, R.color.w_coral),
                R.drawable.ic_w_link,
            )
        }

        return RemoteViews(context.packageName, R.layout.widget_service_shower_control).apply {
            setInt(R.id.service_widget_badge, "setBackgroundResource", badgeBg)
            setImageViewResource(R.id.service_widget_badge_icon, R.drawable.ic_w_shower)
            setInt(R.id.service_widget_badge_icon, "setColorFilter", badgeColor)
            setTextViewText(R.id.service_widget_title, visual.badgeLabel)
            setTextColor(R.id.service_widget_title, badgeColor)

            setTextViewText(R.id.service_widget_target, visual.deviceName)
            setContentDescription(R.id.service_widget_target, visual.deviceName)

            setTextViewText(R.id.service_widget_account, visual.accountLabel)
            setViewVisibility(
                R.id.service_widget_account,
                if (visual.accountLabel.isBlank()) View.GONE else View.VISIBLE,
            )

            setTextViewText(R.id.service_widget_status, visual.statusHint)
            setViewVisibility(
                R.id.service_widget_status,
                if (visual.statusHint.isBlank()) View.GONE else View.VISIBLE,
            )

            setInt(R.id.service_widget_action_box, "setBackgroundResource", ctaBg)
            setImageViewResource(R.id.service_widget_action_icon, ctaIcon)
            setInt(R.id.service_widget_action_icon, "setColorFilter", ctaTextColor)
            setTextViewText(R.id.service_widget_action, visual.actionLabel)
            setTextColor(R.id.service_widget_action, ctaTextColor)
            setContentDescription(
                R.id.service_widget_action_box,
                listOf(visual.actionLabel, visual.statusHint).filter(String::isNotBlank).joinToString("，"),
            )
            setContentDescription(R.id.service_widget_settings, "重新绑定洗澡设备和账户")
        }
    }

    fun demoVisual(phase: ShowerWidgetPhase = ShowerWidgetPhase.READY): ServiceWidgetVisual = when (phase) {
        ShowerWidgetPhase.READY -> ServiceWidgetVisual(
            phase = ShowerWidgetPhase.READY,
            badgeLabel = "蓝牙就绪",
            deviceName = "浴室 · 3号热水器",
            accountLabel = "宿舍账户",
            statusHint = "靠近蓝牙一键开关水",
            actionLabel = "开启热水",
        )
        ShowerWidgetPhase.RUNNING -> ServiceWidgetVisual(
            phase = ShowerWidgetPhase.RUNNING,
            badgeLabel = "正在用水",
            deviceName = "浴室 · 3号热水器",
            accountLabel = "宿舍账户 · 已开阀",
            statusHint = "使用完毕请及时关水",
            actionLabel = "关闭热水",
        )
        ShowerWidgetPhase.CHECK -> ServiceWidgetVisual(
            phase = ShowerWidgetPhase.CHECK,
            badgeLabel = "状态待确认",
            deviceName = "浴室 · 3号热水器",
            accountLabel = "宿舍账户",
            statusHint = "上次连接中断，请核对",
            actionLabel = "确认状态",
        )
        ShowerWidgetPhase.UNBOUND -> ServiceWidgetVisual(
            phase = ShowerWidgetPhase.UNBOUND,
            badgeLabel = "待绑定",
            deviceName = "尚未绑定热水器",
            accountLabel = "显式绑定防误开",
            statusHint = "选择设备与开水账户",
            actionLabel = "绑定设备",
        )
    }

    private fun pending(context: Context, id: Int, bind: Boolean, operation: WidgetOperation): PendingIntent =
        PendingIntent.getActivity(
            context,
            id,
            Intent(context, ServiceWidgetActivity::class.java)
                .setData(Uri.parse("yuyu-widget://$id/${if (bind) "bind" else "control"}/${operation.name}"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra("bind", bind)
                .putExtra("operation", operation.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
