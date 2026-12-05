package com.fengkao.timetable.data.laundry

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fengkao.timetable.MainActivity
import com.fengkao.timetable.R

/**
 * 校园洗衣完成提醒本地通知（独立通知渠道，点击直达余屿「洗衣」模块）。
 */
object LaundryNotifier {

    const val CHANNEL_ID = "laundry_reminders"
    const val ACTION_OPEN_LAUNDRY = "com.fengkao.timetable.OPEN_LAUNDRY"
    const val EXTRA_ORDER_ID = "com.fengkao.timetable.EXTRA_LAUNDRY_ORDER_ID"

    private const val NOTIFICATION_BASE_ID = 7400
    private const val REQUEST_CODE_BASE = 7450

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "校园洗衣提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "洗衣机、烘干机、洗鞋机即将完成与完成取衣提醒"
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun notifyReminder(
        context: Context,
        order: LaundryOrder,
        isPreAlert: Boolean,
        preMinutes: Int = 3,
    ) {
        if (!canNotify(context)) return
        ensureChannel(context)

        val prefix = order.deviceType.notifyTitlePrefix
        val title = if (isPreAlert) {
            "$prefix · 约 $preMinutes 分钟后完成"
        } else {
            "$prefix · 已完成，请及时取回"
        }

        val contentText = if (isPreAlert) {
            "${order.deviceInfo}（${order.modeName}）即将结束，可提前准备取衣"
        } else {
            "${order.deviceInfo}（${order.modeName}）已运行结束，请尽快取出衣物"
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_LAUNDRY
            putExtra(EXTRA_ORDER_ID, order.orderId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        val orderSlot = (order.orderId.hashCode() and 0x1F)
        val pending = PendingIntent.getActivity(
            context,
            REQUEST_CODE_BASE + orderSlot,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle(title)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        runCatching {
            val notifyId = NOTIFICATION_BASE_ID + orderSlot + if (isPreAlert) 0 else 40
            NotificationManagerCompat.from(context).notify(notifyId, notification)
        }
    }
}
