package com.fengkao.timetable.widget

import com.fengkao.timetable.data.parcel.DeliveryStage
import com.fengkao.timetable.data.parcel.ParcelRecord
import com.fengkao.timetable.data.parcel.ParcelStatus
import org.junit.Assert.*
import org.junit.Test

class ParcelWidgetDataTest {

    @Test fun multiPendingCyclesSafelyAndHighlightsSolidCta() {
        val records = listOf(
            ParcelRecord(id = "1", status = ParcelStatus.PENDING_PICKUP, pickupCode = "12-3-4567", station = "南区菜鸟驿站", updatedAt = 300L),
            ParcelRecord(id = "2", status = ParcelStatus.PENDING_PICKUP, pickupCode = "682419", station = "东门丰巢快递柜", updatedAt = 200L),
            ParcelRecord(id = "3", status = ParcelStatus.PENDING_PICKUP, pickupCode = "05-2-1088", station = "兔喜生活", updatedAt = 100L),
            ParcelRecord(id = "4", status = ParcelStatus.PENDING_PICKUP, pickupCode = "999999", station = "已手取", manualPickedUp = true, updatedAt = 999L),
        )

        val p0 = ParcelWidgetData.build(records, pageIndex = 0)
        assertEquals(ParcelWidgetPhase.PENDING_PICKUP, p0.phase)
        assertEquals("3 件待取", p0.badgeLabel)
        assertEquals(3, p0.pendingCount)
        assertEquals(0, p0.pageIndex)
        assertEquals("12-3-4567", p0.primaryText)
        assertEquals(21f, p0.primarySp, 0.01f)
        assertEquals("南区菜鸟驿站", p0.secondaryText)
        assertEquals("下一条：东门丰巢快递柜", p0.tertiaryText)
        assertTrue(p0.solidCta)

        val p1 = ParcelWidgetData.build(records, pageIndex = 1)
        assertEquals("682419", p1.primaryText)
        assertEquals(24f, p1.primarySp, 0.01f)

        val wrapped = ParcelWidgetData.build(records, pageIndex = 3)
        assertEquals(0, wrapped.pageIndex)
        assertEquals("12-3-4567", wrapped.primaryText)
    }

    @Test fun singlePendingShowsCarrierAndTitleInTertiary() {
        val records = listOf(
            ParcelRecord(
                id = "1",
                status = ParcelStatus.PENDING_PICKUP,
                pickupCode = "A-02-8899",
                station = "菜鸟驿站",
                carrier = "中通快递",
                title = "蓝牙耳机",
                updatedAt = 100L,
            ),
        )
        val snap = ParcelWidgetData.build(records)
        assertEquals("1 件待取", snap.badgeLabel)
        assertEquals("待取", snap.rightMeta)
        assertEquals("中通快递 · 蓝牙耳机", snap.tertiaryText)
        assertTrue(snap.solidCta)
    }

    @Test fun deliveringTakesPriorityOverRegularTransitWithSoftCta() {
        val records = listOf(
            ParcelRecord(
                id = "t1",
                status = ParcelStatus.IN_TRANSIT,
                deliveryStage = DeliveryStage.IN_TRANSIT,
                title = "机械键盘",
                latestTrace = "已到达南昌转运中心",
                updatedAt = 500L,
            ),
            ParcelRecord(
                id = "t2",
                status = ParcelStatus.IN_TRANSIT,
                deliveryStage = DeliveryStage.DELIVERING,
                title = "无线鼠标",
                latestTrace = "快递员正在为您派件",
                updatedAt = 200L,
            ),
        )
        val snap = ParcelWidgetData.build(records)
        assertEquals(ParcelWidgetPhase.DELIVERING, snap.phase)
        assertEquals("派送中", snap.badgeLabel)
        assertEquals("共 2 件", snap.rightMeta)
        assertEquals("无线鼠标", snap.primaryText)
        assertFalse(snap.solidCta)
    }

    @Test fun emptyShowsCleanFallbackAndSoftCta() {
        val snap = ParcelWidgetData.build(emptyList())
        assertEquals(ParcelWidgetPhase.EMPTY, snap.phase)
        assertEquals("校园快递", snap.badgeLabel)
        assertEquals("暂无待取包裹", snap.primaryText)
        assertFalse(snap.solidCta)
    }
}
