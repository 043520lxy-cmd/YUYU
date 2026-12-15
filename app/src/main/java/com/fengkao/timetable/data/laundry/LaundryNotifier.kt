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
    const val LIVE_CHANNEL_ID = "laundry_live_progress"
    const val ACTION_OPEN_LAUNDRY = "com.fengkao.timetable.OPEN_LAUNDRY"
    const val EXTRA_ORDER_ID = "com.fengkao.timetable.EXTRA_LAUNDRY_ORDER_ID"
    const val LIVE_NOTIFICATION_ID = 7490

    private const val NOTIFICATION_BASE_ID = 7400
    private const val REQUEST_CODE_BASE = 7450
    private const val REQUEST_CODE_LIVE_OPEN = 7491
    private const val REQUEST_CODE_LIVE_STOP = 7492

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

    fun ensureLiveChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            LIVE_CHANNEL_ID,
            "洗护实时进度",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "洗护进行中显示剩余倒计时并保持后台及时核对完成状态，洗完自动关闭"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildLiveProgressNotification(
        context: Context,
        activeOrders: List<LaundryOrder>,
        nowMillis: Long = System.currentTimeMillis(),
    ): android.app.Notification {
        ensureLiveChannel(context)
        val primary = activeOrders.firstOrNull()
        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_LAUNDRY
            if (primary != null) putExtra(EXTRA_ORDER_ID, primary.orderId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            REQUEST_CODE_LIVE_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(context, LaundryMonitorService::class.java).apply {
            action = LaundryMonitorService.ACTION_DISMISS_LIVE
        }
        val stopPending = PendingIntent.getService(
            context,
            REQUEST_CODE_LIVE_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title: String
        val content: String
        var maxProgress = 0
        var currentProgress = 0
        var indeterminate = false

        if (primary == null) {
            title = "洗护进度监听中"
            content = "正在同步设备状态，完成后将立即通知取衣"
            indeterminate = true
        } else {
            val remainingSec = primary.remainingSecondsAt(nowMillis) ?: 0
            val deviceLabel = primary.deviceType.label
            val extraCount = activeOrders.size - 1
            val suffix = if (extraCount > 0) "（另有 $extraCount 台进行中）" else ""
            if (remainingSec <= 0) {
                title = "${deviceLabel}即将完成 · 实时核对状态中"
                content = "${primary.deviceInfo}（${primary.modeName}）$suffix"
                indeterminate = true
            } else {
                val remainMin = ((remainingSec + 59) / 60).coerceAtLeast(1)
                title = "${deviceLabel}进行中 · 约剩 $remainMin 分钟"
                content = "${primary.deviceInfo}（${primary.modeName}）$suffix"
                val totalSec = (primary.durationMinutes.coerceAtLeast(1) * 60)
                if (totalSec > 0) {
                    maxProgress = totalSec
                    currentProgress = (totalSec - remainingSec).coerceIn(0, totalSec)
                }
            }
        }

        val builder = NotificationCompat.Builder(context, LIVE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, "隐藏进度", stopPending)

        if (maxProgress > 0 || indeterminate) {
            builder.setProgress(maxProgress, currentProgress, indeterminate)
        }
        return builder.build()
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

    /**
     * 第一段提醒：倒计时归零但设备仍在运行时发送。
     * 洗衣机由于实际洗涤常比机身倒计时多 3~5 分钟，明确提示「预计约 3 分钟后洗好」。
     */
    fun notifyAlmostFinished(context: Context, order: LaundryOrder) {
        val prefix = order.deviceType.notifyTitlePrefix
        val isWasher = order.deviceType == LaundryDeviceType.WASHER
        val title = if (isWasher) {
            "$prefix · 预计约 3 分钟后洗好"
        } else {
            "$prefix · 即将完成"
        }
        val contentText = if (isWasher) {
            "${order.deviceInfo}（${order.modeName}）倒计时已结束，预计约 3 分钟后洗完，可准备取衣"
        } else {
            "${order.deviceInfo}（${order.modeName}）倒计时已结束，即将运行完成，可准备取回"
        }
        postNotification(context, order, title, contentText, slotOffset = 0)
    }

    /**
     * 第二段提醒：服务端确认订单状态已变为「已完成」后发送。
     */
    fun notifyFinished(context: Context, order: LaundryOrder) {
        val prefix = order.deviceType.notifyTitlePrefix
        val title = "$prefix · 已完成，请及时取回"
        val contentText = "${order.deviceInfo}（${order.modeName}）已运行结束，请尽快取出衣物"
        postNotification(context, order, title, contentText, slotOffset = 40)
    }

    /**
     * 异常 / 退单 / 取消等状态变动提醒。
     */
    fun notifyStatusChanged(context: Context, order: LaundryOrder) {
        val prefix = order.deviceType.notifyTitlePrefix
        val title = "$prefix · 订单${order.status.label}"
        val contentText = "${order.deviceInfo}（${order.modeName}）状态已变为${order.status.label}，请及时查看订单"
        postNotification(context, order, title, contentText, slotOffset = 40)
    }

    private fun postNotification(
        context: Context,
        order: LaundryOrder,
        title: String,
        contentText: String,
        slotOffset: Int,
    ) {
        if (!canNotify(context)) return
        ensureChannel(context)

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
            val notifyId = NOTIFICATION_BASE_ID + orderSlot + slotOffset
            NotificationManagerCompat.from(context).notify(notifyId, notification)
        }
    }
}
