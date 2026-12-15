package com.fengkao.timetable.data.xuexitong

import android.Manifest
import android.app.Notification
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 学习通新通知的系统通知；点击直接打开首页通知中心抽屉。 */
object XuexitongNotifier {

    private const val LEGACY_CHANNEL_ID = "xuexitong_notices"
    const val CHANNEL_ID = "xuexitong_notices_v2"
    const val LIVE_CHANNEL_ID = "xuexitong_live_monitor"
    const val ACTION_OPEN_NOTICES = "com.fengkao.timetable.OPEN_NOTICES"
    const val LIVE_NOTIFICATION_ID = 7190
    private const val NOTIFICATION_ID = 7101
    private const val REQUEST_CODE = 7102
    private const val REQUEST_CODE_LIVE_OPEN = 7191
    private const val REQUEST_CODE_LIVE_STOP = 7192
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // 清理旧的 IMPORTANCE_DEFAULT 渠道，确保学习通新通知支持横幅弹出与震动提示
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
        val channel = NotificationChannel(
            CHANNEL_ID,
            "学习通通知",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "作业、签到与课程公告即时提醒"
            enableVibration(true)
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun ensureLiveChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            LIVE_CHANNEL_ID,
            "学习通实时监听",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "开启学习通极速监听模式后的静音常驻状态提示"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildLiveMonitorNotification(
        context: Context,
        lastFetchAtMillis: Long,
        inQuietHours: Boolean,
    ): Notification {
        ensureLiveChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_NOTICES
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
        val stopIntent = Intent(context, XuexitongLiveService::class.java).apply {
            action = XuexitongLiveService.ACTION_STOP_LIVE
        }
        val stopPending = PendingIntent.getService(
            context,
            REQUEST_CODE_LIVE_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (inQuietHours) "学习通实时监听 · 夜间静默中" else "学习通实时监听中"
        val lastLabel = if (lastFetchAtMillis > 0L) {
            val timeStr = Instant.ofEpochMilli(lastFetchAtMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalTime()
                .format(timeFormatter)
            "最近检查 $timeStr"
        } else {
            "准备首次检查"
        }
        val content = if (inQuietHours) {
            "23:30–07:00 暂停高频轮询，07:00 自动恢复 · $lastLabel"
        } else {
            "每 ${XuexitongPollPolicy.FAST_POLL_MINUTES} 分钟检查新通知 · $lastLabel"
        }
        return NotificationCompat.Builder(context, LIVE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "停止监听", stopPending)
            .build()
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

    fun notifyNew(context: Context, notices: List<XuexitongNotice>) {
        if (notices.isEmpty() || !canNotify(context)) return
        ensureChannel(context)
        val first = notices.first()
        val title = if (notices.size == 1) {
            "学习通 · 新通知"
        } else {
            "学习通 · ${notices.size} 条新通知"
        }
        val text = first.title.ifBlank { "有新的学习通通知" }
        val bigText = notices.take(3).joinToString("\n") { "· ${it.title}" }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_NOTICES
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notice)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .build()
        NotificationManagerCompat.from(context).let { manager ->
            runCatching { manager.notify(NOTIFICATION_ID, notification) }
        }
    }
}
