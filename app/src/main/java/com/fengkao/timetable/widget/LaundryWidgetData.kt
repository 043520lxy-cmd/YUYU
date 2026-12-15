package com.fengkao.timetable.widget

import android.content.Context
import com.fengkao.timetable.data.laundry.LaundryAuthState
import com.fengkao.timetable.data.laundry.LaundryDeviceType
import com.fengkao.timetable.data.laundry.LaundryOrder
import com.fengkao.timetable.data.laundry.LaundryOrderStatus
import com.fengkao.timetable.data.laundry.formatCents
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

enum class LaundryWidgetPhase {
    RUNNING,
    ALMOST_DONE,
    DONE,
    IDLE,
    UNLOGGED,
}

data class LaundryWidgetSnapshot(
    val phase: LaundryWidgetPhase,
    val badgeLabel: String,
    val extraRunningCount: Int = 0,
    val rightMeta: String = "",
    val bigNumber: String? = null,
    val bigUnit: String? = null,
    val primaryText: String,
    val secondaryText: String = "",
    val tertiaryText: String = "",
    val progressLabel: String = "",
    val progressMain: String = "",
    val ringProgress: Int = 0,
    val ctaLabel: String = "",
    val targetOrderId: String? = null,
    val nextAlarmAtMillis: Long? = null,
)

/**
 * 洗衣 2×2 纯函数快照引擎：
 * - 运行中：取最快完成的一笔展示大号剩余分钟 + 预计完成时刻 + 进度环；多台运行时在右上角标 +N 台。
 * - 倒计时归零核对：切琥珀色「即将完成」，洗衣机提示「约 3 分钟洗好」。
 * - 洗好请取衣：最近 30 分钟内变更为 COMPLETED 且未被用户消退的订单保持绿色高亮，支持一键「已取回」立即消退。
 * - 空闲态：展示余额/最近洗护记录 + 底部实色「扫码洗衣」一键直拉扫码页，零后台定时唤醒。
 */
object LaundryWidgetData {

    const val DONE_RETENTION_MILLIS = 30L * 60_000L
    private val CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm")

    fun build(
        auth: LaundryAuthState,
        orders: List<LaundryOrder>,
        dismissedOrderIds: Set<String> = emptySet(),
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LaundryWidgetSnapshot {
        if (!auth.loggedIn) {
            return LaundryWidgetSnapshot(
                phase = LaundryWidgetPhase.UNLOGGED,
                badgeLabel = "校园洗衣",
                primaryText = "未登录洗衣账户",
                secondaryText = "登录后支持一键扫码与完工提醒",
                ctaLabel = "去登录",
            )
        }

        val runningOrders = orders
            .filter { it.status == LaundryOrderStatus.RUNNING }
            .sortedBy { it.expectedFinishAtMillis ?: Long.MAX_VALUE }

        if (runningOrders.isNotEmpty()) {
            val primary = runningOrders.first()
            val extraCount = (runningOrders.size - 1).coerceAtLeast(0)
            val remainingSec = primary.remainingSecondsAt(nowMillis)
            val deviceBrief = compactDeviceLabel(primary.deviceInfo, primary.deviceType.label)
            val locationBrief = compactLocationLabel(primary.deviceInfo, deviceBrief)

            if (remainingSec == null || remainingSec <= 0) {
                val almostTitle = if (primary.deviceType == LaundryDeviceType.WASHER) {
                    "约 3 分钟洗好"
                } else {
                    "即将运行完成"
                }
                return LaundryWidgetSnapshot(
                    phase = LaundryWidgetPhase.ALMOST_DONE,
                    badgeLabel = "即将完成",
                    extraRunningCount = extraCount,
                    primaryText = almostTitle,
                    secondaryText = listOf(deviceBrief, primary.modeName).filter(String::isNotBlank).joinToString(" · "),
                    tertiaryText = if (locationBrief.isNotBlank()) "$locationBrief · 可准备取衣" else "可准备取回衣物",
                    progressLabel = "状态核对",
                    progressMain = "等待设备回传",
                    ringProgress = 96,
                    targetOrderId = primary.orderId,
                    nextAlarmAtMillis = nowMillis + 60_000L,
                )
            }

            val mins = ceil(remainingSec / 60.0).toInt().coerceAtLeast(1)
            val totalSec = (primary.durationMinutes * 60).coerceAtLeast(remainingSec).coerceAtLeast(60)
            val progress = ((totalSec - remainingSec) * 100L / totalSec).toInt().coerceIn(4, 98)
            val finishClock = primary.expectedFinishAtMillis?.let {
                Instant.ofEpochMilli(it).atZone(zoneId).toLocalTime().format(CLOCK_FMT)
            }.orEmpty()
            val badge = when (primary.deviceType) {
                LaundryDeviceType.WASHER -> "洗衣中"
                LaundryDeviceType.DRYER -> "烘干中"
                LaundryDeviceType.SHOE_WASHER -> "洗鞋中"
            }
            val unit = when (primary.deviceType) {
                LaundryDeviceType.DRYER -> "分钟后烘好"
                else -> "分钟后洗好"
            }
            // 对齐下一分钟边界刷新（如剩 28分12秒，12秒后跳至 28→27），最少 15s、最多 60s
            val modSec = remainingSec % 60
            val delaySec = (if (modSec == 0) 60 else modSec).coerceIn(15, 60)
            return LaundryWidgetSnapshot(
                phase = LaundryWidgetPhase.RUNNING,
                badgeLabel = badge,
                extraRunningCount = extraCount,
                bigNumber = if (mins > 99) "99+" else "$mins",
                bigUnit = unit,
                primaryText = listOf(deviceBrief, primary.modeName).filter(String::isNotBlank).joinToString(" · "),
                secondaryText = locationBrief.ifBlank { primary.deviceInfo },
                progressLabel = "预计完成",
                progressMain = finishClock.ifBlank { "${mins}分钟" },
                ringProgress = progress,
                targetOrderId = primary.orderId,
                nextAlarmAtMillis = nowMillis + delaySec * 1_000L,
            )
        }

        // 最近 30 分钟内完工且未被用户手动/进页消退的订单
        val recentDone = orders
            .asSequence()
            .filter { it.status == LaundryOrderStatus.COMPLETED && it.orderId !in dismissedOrderIds }
            .mapNotNull { order ->
                val doneAt = order.finishedAtMillis ?: order.expectedFinishAtMillis ?: return@mapNotNull null
                val elapsed = nowMillis - doneAt
                if (elapsed in 0L until DONE_RETENTION_MILLIS) order to doneAt else null
            }
            .maxByOrNull { it.second }

        if (recentDone != null) {
            val (order, doneAt) = recentDone
            val elapsedMin = ((nowMillis - doneAt) / 60_000L).toInt().coerceAtLeast(0)
            val agoText = if (elapsedMin < 2) "刚刚" else "${elapsedMin}分钟前"
            val deviceBrief = compactDeviceLabel(order.deviceInfo, order.deviceType.label)
            val locationBrief = compactLocationLabel(order.deviceInfo, deviceBrief)
            return LaundryWidgetSnapshot(
                phase = LaundryWidgetPhase.DONE,
                badgeLabel = "洗好请取衣",
                rightMeta = agoText,
                primaryText = deviceBrief,
                secondaryText = listOf(order.modeName, locationBrief).filter(String::isNotBlank).joinToString(" · "),
                tertiaryText = "30 分钟后自动恢复扫码态",
                ctaLabel = "已取回",
                targetOrderId = order.orderId,
                nextAlarmAtMillis = doneAt + DONE_RETENTION_MILLIS + 1_000L,
            )
        }

        // 空闲扫码态
        val latest = orders.firstOrNull()
        val lastLine = if (latest != null) {
            val dev = compactDeviceLabel(latest.deviceInfo, latest.deviceType.label)
            "上次：$dev ${latest.modeName}".trim()
        } else {
            "扫码启动校园洗护设备"
        }
        val balanceMeta = if (auth.balanceCents > 0L) formatCents(auth.balanceCents) else ""
        return LaundryWidgetSnapshot(
            phase = LaundryWidgetPhase.IDLE,
            badgeLabel = "校园洗衣",
            rightMeta = balanceMeta,
            primaryText = "洗衣 · 烘干 · 洗鞋",
            secondaryText = lastLine,
            tertiaryText = "完成后桌面自动倒计时提醒",
            ctaLabel = "扫码洗衣",
        )
    }

    internal fun compactDeviceLabel(deviceInfo: String, fallback: String): String {
        val clean = deviceInfo.trim()
        if (clean.isBlank()) return fallback
        val parts = clean.split(Regex("[·\\-/\\s]+")).filter { it.isNotBlank() }
        return parts.lastOrNull { it.contains("号") || it.contains("机") } ?: parts.lastOrNull() ?: clean
    }

    internal fun compactLocationLabel(deviceInfo: String, devicePart: String): String {
        val clean = deviceInfo.trim()
        if (clean.isBlank() || clean == devicePart) return ""
        return clean.removeSuffix(devicePart).trim('·', '-', '/', ' ', '(', ')', '（', '）')
    }

    fun demoSnapshot(phase: LaundryWidgetPhase = LaundryWidgetPhase.RUNNING): LaundryWidgetSnapshot = when (phase) {
        LaundryWidgetPhase.RUNNING -> LaundryWidgetSnapshot(
            phase = LaundryWidgetPhase.RUNNING,
            badgeLabel = "洗衣中",
            extraRunningCount = 1,
            bigNumber = "28",
            bigUnit = "分钟后洗好",
            primaryText = "3号洗衣机 · 标准洗",
            secondaryText = "5栋2楼洗衣房",
            progressLabel = "预计完成",
            progressMain = "10:10",
            ringProgress = 38,
        )
        LaundryWidgetPhase.ALMOST_DONE -> LaundryWidgetSnapshot(
            phase = LaundryWidgetPhase.ALMOST_DONE,
            badgeLabel = "即将完成",
            primaryText = "约 3 分钟洗好",
            secondaryText = "3号洗衣机 · 标准洗",
            tertiaryText = "5栋2楼 · 可准备取衣",
            progressLabel = "状态核对",
            progressMain = "等待设备回传",
            ringProgress = 96,
        )
        LaundryWidgetPhase.DONE -> LaundryWidgetSnapshot(
            phase = LaundryWidgetPhase.DONE,
            badgeLabel = "洗好请取衣",
            rightMeta = "刚刚",
            primaryText = "3号洗衣机",
            secondaryText = "标准洗 · 5栋2楼",
            tertiaryText = "30 分钟后自动恢复扫码态",
            ctaLabel = "已取回",
        )
        LaundryWidgetPhase.IDLE -> LaundryWidgetSnapshot(
            phase = LaundryWidgetPhase.IDLE,
            badgeLabel = "校园洗衣",
            rightMeta = "¥18.50",
            primaryText = "洗衣 · 烘干 · 洗鞋",
            secondaryText = "上次：3号洗衣机 标准洗",
            tertiaryText = "完成后桌面自动倒计时提醒",
            ctaLabel = "扫码洗衣",
        )
        LaundryWidgetPhase.UNLOGGED -> LaundryWidgetSnapshot(
            phase = LaundryWidgetPhase.UNLOGGED,
            badgeLabel = "校园洗衣",
            primaryText = "未登录洗衣账户",
            secondaryText = "登录后支持一键扫码与完工提醒",
            ctaLabel = "去登录",
        )
    }
}

/** 记录用户已消退的完工洗护订单，避免再次弹出「洗好请取衣」高亮态。 */
class LaundryWidgetPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("laundry_widgets", Context.MODE_PRIVATE)

    fun dismissedOrderIds(): Set<String> =
        prefs.getStringSet(KEY_DISMISSED, emptySet()).orEmpty()

    fun dismissOrder(orderId: String) {
        if (orderId.isBlank()) return
        val next = (dismissedOrderIds() + orderId).toList().takeLast(30).toSet()
        prefs.edit().putStringSet(KEY_DISMISSED, next).apply()
    }

    fun dismissCompletedOrders(orders: List<LaundryOrder>) {
        val completedIds = orders.filter { it.status == LaundryOrderStatus.COMPLETED }.map { it.orderId }
        if (completedIds.isEmpty()) return
        val current = dismissedOrderIds()
        if (completedIds.all { it in current }) return
        val next = (current + completedIds).toList().takeLast(30).toSet()
        prefs.edit().putStringSet(KEY_DISMISSED, next).apply()
    }

    companion object {
        private const val KEY_DISMISSED = "dismissed_order_ids"
    }
}
