package com.fengkao.timetable.data.parcel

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

enum class ParcelAlertType {
    DELIVERING,
    ARRIVED_PENDING_PICKUP,
}

data class ParcelStatusAlert(
    val record: ParcelRecord,
    val type: ParcelAlertType,
)

/**
 * 校园快递本地物流状态变更通知：
 * 当后台同步检测到包裹变为「派送中」或「已到站/待取件」时推送本机提醒，点击直达校园快递页。
 */
object ParcelNotifier {

    const val CHANNEL_ID = "parcel_logistics_updates"
    const val ACTION_OPEN_PARCELS = "com.fengkao.timetable.OPEN_PARCELS"
    private const val NOTIFICATION_ID = 7301
    private const val REQUEST_CODE = 7302

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "校园快递动态",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "快递派送中与到站待取件本地提醒"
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

    fun notifyAlerts(context: Context, alerts: List<ParcelStatusAlert>) {
        if (alerts.isEmpty() || !canNotify(context)) return
        ensureChannel(context)

        val arrivedCount = alerts.count { it.type == ParcelAlertType.ARRIVED_PENDING_PICKUP }
        val deliveringCount = alerts.count { it.type == ParcelAlertType.DELIVERING }

        val title = when {
            alerts.size == 1 && alerts.first().type == ParcelAlertType.ARRIVED_PENDING_PICKUP ->
                "校园快递 · 包裹已到站待取"
            alerts.size == 1 ->
                "校园快递 · 包裹正在派送中"
            arrivedCount > 0 && deliveringCount > 0 ->
                "校园快递 · ${arrivedCount}件待取 / ${deliveringCount}件派送中"
            arrivedCount > 0 ->
                "校园快递 · ${arrivedCount} 件包裹已到站待取"
            else ->
                "校园快递 · ${deliveringCount} 件包裹正在派送中"
        }

        val lines = alerts.map(::formatAlertLine)
        val contentText = lines.first()
        val bigText = lines.take(4).joinToString("\n") { "· $it" }

        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_PARCELS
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
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    internal fun formatAlertLine(alert: ParcelStatusAlert): String {
        val r = alert.record
        val goodsOrCarrier = r.title ?: r.carrier ?: r.trackingNo ?: "快递包裹"
        return when (alert.type) {
            ParcelAlertType.ARRIVED_PENDING_PICKUP -> {
                val stationPart = r.station ?: "驿站"
                val codePart = r.pickupCode?.let { "取件码 $it" } ?: "已到站待取"
                "$stationPart · $codePart（$goodsOrCarrier）"
            }
            ParcelAlertType.DELIVERING -> {
                val carrierPrefix = r.carrier?.let { "$it · " }.orEmpty()
                "${carrierPrefix}${goodsOrCarrier} 正在派送中"
            }
        }
    }
}
