package com.fengkao.timetable.widget

import com.fengkao.timetable.data.laundry.LaundryAuthState
import com.fengkao.timetable.data.laundry.LaundryDeviceType
import com.fengkao.timetable.data.laundry.LaundryOrder
import com.fengkao.timetable.data.laundry.LaundryOrderStatus
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class LaundryWidgetDataTest {

    private val loggedAuth = LaundryAuthState(loggedIn = true, balanceCents = 1850L)
    private val now = 1_700_000_000_000L

    private fun order(
        id: String,
        status: LaundryOrderStatus,
        type: LaundryDeviceType = LaundryDeviceType.WASHER,
        deviceInfo: String = "5栋2楼 · 3号洗衣机",
        modeName: String = "标准洗",
        durationMinutes: Int = 45,
        expectedFinishAt: Long? = null,
        finishedAt: Long? = null,
    ) = LaundryOrder(
        orderId = id,
        orderNo = "NO-$id",
        status = status,
        deviceId = "dev-$id",
        deviceCode = "code-$id",
        deviceInfo = deviceInfo,
        deviceType = type,
        modeName = modeName,
        durationMinutes = durationMinutes,
        createdAtMillis = now - 3_600_000L,
        expectedFinishAtMillis = expectedFinishAt,
        finishedAtMillis = finishedAt,
    )

    @Test fun unloggedShowsLoginPromptWithoutAlarm() {
        val snap = LaundryWidgetData.build(LaundryAuthState(loggedIn = false), emptyList(), nowMillis = now)
        assertEquals(LaundryWidgetPhase.UNLOGGED, snap.phase)
        assertEquals("去登录", snap.ctaLabel)
        assertNull(snap.nextAlarmAtMillis)
    }

    @Test fun runningPicksSoonestOrderAndMarksExtraCount() {
        val washer = order("w1", LaundryOrderStatus.RUNNING, LaundryDeviceType.WASHER, expectedFinishAt = now + 28 * 60_000L)
        val dryer = order("d1", LaundryOrderStatus.RUNNING, LaundryDeviceType.DRYER, deviceInfo = "5栋2楼 · 1号烘干机", modeName = "中温烘", expectedFinishAt = now + 50 * 60_000L)

        val snap = LaundryWidgetData.build(loggedAuth, listOf(dryer, washer), nowMillis = now, zoneId = ZoneId.of("UTC"))
        assertEquals(LaundryWidgetPhase.RUNNING, snap.phase)
        assertEquals("洗衣中", snap.badgeLabel)
        assertEquals("28", snap.bigNumber)
        assertEquals(1, snap.extraRunningCount)
        assertEquals("w1", snap.targetOrderId)
        assertTrue(snap.ringProgress in 30..45)
        assertNotNull(snap.nextAlarmAtMillis)
    }

    @Test fun countdownZeroWhileStillRunningEntersAlmostDone() {
        val washer = order("w1", LaundryOrderStatus.RUNNING, LaundryDeviceType.WASHER, expectedFinishAt = now - 10_000L)
        val snap = LaundryWidgetData.build(loggedAuth, listOf(washer), nowMillis = now)
        assertEquals(LaundryWidgetPhase.ALMOST_DONE, snap.phase)
        assertEquals("即将完成", snap.badgeLabel)
        assertEquals("约 3 分钟洗好", snap.primaryText)
        assertEquals(96, snap.ringProgress)
    }

    @Test fun completedWithinRetentionShowsDoneAndRespectsDismissal() {
        val done = order(
            "c1",
            LaundryOrderStatus.COMPLETED,
            finishedAt = now - 5 * 60_000L,
        )
        val active = LaundryWidgetData.build(loggedAuth, listOf(done), dismissedOrderIds = emptySet(), nowMillis = now)
        assertEquals(LaundryWidgetPhase.DONE, active.phase)
        assertEquals("洗好请取衣", active.badgeLabel)
        assertEquals("已取回", active.ctaLabel)
        assertEquals("5分钟前", active.rightMeta)
        assertNotNull(active.nextAlarmAtMillis)

        val dismissed = LaundryWidgetData.build(loggedAuth, listOf(done), dismissedOrderIds = setOf("c1"), nowMillis = now)
        assertEquals(LaundryWidgetPhase.IDLE, dismissed.phase)
        assertEquals("扫码洗衣", dismissed.ctaLabel)
        assertNull(dismissed.nextAlarmAtMillis)
    }

    @Test fun completedBeyond30MinutesExpiresToIdle() {
        val oldDone = order(
            "c2",
            LaundryOrderStatus.COMPLETED,
            finishedAt = now - LaundryWidgetData.DONE_RETENTION_MILLIS - 1_000L,
        )
        val snap = LaundryWidgetData.build(loggedAuth, listOf(oldDone), nowMillis = now)
        assertEquals(LaundryWidgetPhase.IDLE, snap.phase)
        assertEquals("¥18.50", snap.rightMeta)
        assertEquals("扫码洗衣", snap.ctaLabel)
        assertNull(snap.nextAlarmAtMillis)
    }
}
