package com.fengkao.timetable.widget

import android.content.Context
import com.fengkao.timetable.data.parcel.ParcelRecord
import com.fengkao.timetable.data.parcel.ParcelStatus
import com.fengkao.timetable.data.parcel.ParcelTransitionDetector

enum class ParcelWidgetPhase {
    PENDING_PICKUP,
    DELIVERING,
    IN_TRANSIT,
    EMPTY,
}

data class ParcelWidgetSnapshot(
    val phase: ParcelWidgetPhase,
    val badgeLabel: String,
    val pendingCount: Int = 0,
    val pageIndex: Int = 0,
    val rightMeta: String = "",
    val primaryText: String,
    val primarySp: Float = 15f,
    val secondaryText: String = "",
    val secondaryMaxLines: Int = 1,
    val tertiaryText: String = "",
    val solidCta: Boolean = false,
)

/**
 * 快递 2×2 纯函数快照引擎：
 * - 待取件优先：大号等宽焦点取件码 + 驿站名；多件时提供安全循环翻页索引（1/N ›）并预告下一条驿站。
 * - 仅在途/派送：优先展示「派送中」包裹与最新轨迹，底部提供柔紫「亮身份码」。
 * - 全空态：展示干净空态引导，底部保留柔紫「亮身份码」便于临时出库。
 */
object ParcelWidgetData {

    fun build(
        records: List<ParcelRecord>,
        pageIndex: Int = 0,
    ): ParcelWidgetSnapshot {
        val pending = records
            .filter { it.status == ParcelStatus.PENDING_PICKUP && !it.manualPickedUp }
            .sortedByDescending { it.updatedAt }

        if (pending.isNotEmpty()) {
            val safeIdx = ((pageIndex % pending.size) + pending.size) % pending.size
            val cur = pending[safeIdx]
            val code = cur.pickupCode?.trim()?.takeIf { it.isNotBlank() }
                ?: cur.trackingTail?.let { "尾号 $it" }
                ?: "已到站待取"
            val station = cur.station?.trim()?.takeIf { it.isNotBlank() } ?: "校园驿站"
            val tertiary = if (pending.size > 1) {
                val next = pending[(safeIdx + 1) % pending.size]
                val nextStation = next.station?.trim()?.takeIf { it.isNotBlank() } ?: "驿站"
                "下一条：$nextStation"
            } else {
                listOfNotNull(
                    cur.carrier?.trim()?.takeIf { it.isNotBlank() },
                    cur.title?.trim()?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
            }
            return ParcelWidgetSnapshot(
                phase = ParcelWidgetPhase.PENDING_PICKUP,
                badgeLabel = "${pending.size} 件待取",
                pendingCount = pending.size,
                pageIndex = safeIdx,
                rightMeta = if (pending.size == 1) "待取" else "",
                primaryText = code,
                primarySp = codeTextSizeSp(code),
                secondaryText = station,
                secondaryMaxLines = 1,
                tertiaryText = tertiary,
                solidCta = true,
            )
        }

        val transit = records
            .filter { it.status == ParcelStatus.IN_TRANSIT && !it.manualPickedUp }
            .sortedWith(
                compareByDescending<ParcelRecord> { ParcelTransitionDetector.isDelivering(it) }
                    .thenByDescending { it.updatedAt },
            )

        if (transit.isNotEmpty()) {
            val top = transit.first()
            val delivering = ParcelTransitionDetector.isDelivering(top)
            val title = top.title?.trim()?.takeIf { it.isNotBlank() }
                ?: top.carrier?.trim()?.takeIf { it.isNotBlank() }
                ?: top.trackingNo?.trim()?.takeIf { it.isNotBlank() }
                ?: "在途包裹"
            val detail = top.latestTrace?.trim()?.takeIf { it.isNotBlank() }
                ?: top.etaText?.trim()?.takeIf { it.isNotBlank() }
                ?: if (delivering) "快递员正在为您派件" else "包裹运输途中"
            return ParcelWidgetSnapshot(
                phase = if (delivering) ParcelWidgetPhase.DELIVERING else ParcelWidgetPhase.IN_TRANSIT,
                badgeLabel = if (delivering) "派送中" else "在途中",
                rightMeta = "共 ${transit.size} 件",
                primaryText = title,
                primarySp = 15f,
                secondaryText = detail,
                secondaryMaxLines = 2,
                tertiaryText = "",
                solidCta = false,
            )
        }

        return ParcelWidgetSnapshot(
            phase = ParcelWidgetPhase.EMPTY,
            badgeLabel = "校园快递",
            primaryText = "暂无待取包裹",
            primarySp = 15f,
            secondaryText = "到站后自动聚合取件码与驿站信息",
            secondaryMaxLines = 2,
            tertiaryText = "",
            solidCta = false,
        )
    }

    internal fun codeTextSizeSp(code: String): Float = when {
        code.length <= 6 -> 24f
        code.length <= 9 -> 21f
        code.length <= 12 -> 18.5f
        else -> 16f
    }

    fun demoSnapshot(phase: ParcelWidgetPhase = ParcelWidgetPhase.PENDING_PICKUP, multi: Boolean = true): ParcelWidgetSnapshot =
        when (phase) {
            ParcelWidgetPhase.PENDING_PICKUP -> ParcelWidgetSnapshot(
                phase = ParcelWidgetPhase.PENDING_PICKUP,
                badgeLabel = if (multi) "3 件待取" else "1 件待取",
                pendingCount = if (multi) 3 else 1,
                pageIndex = 0,
                rightMeta = if (multi) "" else "待取",
                primaryText = "12-3-4567",
                primarySp = 21f,
                secondaryText = "南区菜鸟驿站",
                secondaryMaxLines = 1,
                tertiaryText = if (multi) "下一条：东门丰巢快递柜" else "中通 · 蓝牙降噪耳机",
                solidCta = true,
            )
            ParcelWidgetPhase.DELIVERING -> ParcelWidgetSnapshot(
                phase = ParcelWidgetPhase.DELIVERING,
                badgeLabel = "派送中",
                rightMeta = "共 2 件",
                primaryText = "人体工学无线鼠标",
                primarySp = 15f,
                secondaryText = "新余高新分部快递员正在为您派件",
                secondaryMaxLines = 2,
                solidCta = false,
            )
            ParcelWidgetPhase.IN_TRANSIT -> ParcelWidgetSnapshot(
                phase = ParcelWidgetPhase.IN_TRANSIT,
                badgeLabel = "在途中",
                rightMeta = "共 1 件",
                primaryText = "机械键盘轴体套装",
                primarySp = 15f,
                secondaryText = "已到达南昌转运中心，发往新余市",
                secondaryMaxLines = 2,
                solidCta = false,
            )
            ParcelWidgetPhase.EMPTY -> ParcelWidgetSnapshot(
                phase = ParcelWidgetPhase.EMPTY,
                badgeLabel = "校园快递",
                primaryText = "暂无待取包裹",
                primarySp = 15f,
                secondaryText = "到站后自动聚合取件码与驿站信息",
                secondaryMaxLines = 2,
                solidCta = false,
            )
        }
}

/** 按桌面组件实例保存取件码翻页索引。 */
class ParcelWidgetPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("parcel_widgets", Context.MODE_PRIVATE)

    fun pageIndex(appWidgetId: Int): Int = prefs.getInt(key(appWidgetId), 0).coerceAtLeast(0)

    fun advance(appWidgetId: Int): Int {
        val next = (pageIndex(appWidgetId) + 1) and 0x7FFF
        prefs.edit().putInt(key(appWidgetId), next).apply()
        return next
    }

    fun delete(appWidgetId: Int) {
        prefs.edit().remove(key(appWidgetId)).apply()
    }

    private fun key(id: Int) = "page_index_$id"
}
