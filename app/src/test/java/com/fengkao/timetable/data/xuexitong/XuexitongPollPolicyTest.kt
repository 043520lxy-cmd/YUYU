package com.fengkao.timetable.data.xuexitong

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class XuexitongPollPolicyTest {

    @Test
    fun standardPeriodReducedToFifteenMinutes() {
        assertEquals(15L, XuexitongNoticeScheduler.PERIOD_MINUTES)
        assertEquals(3L, XuexitongPollPolicy.FAST_POLL_MINUTES)
    }

    @Test
    fun quietHoursCovers2330To0700() {
        assertFalse(XuexitongPollPolicy.isQuietHours(LocalTime.of(23, 29)))
        assertTrue(XuexitongPollPolicy.isQuietHours(LocalTime.of(23, 30)))
        assertTrue(XuexitongPollPolicy.isQuietHours(LocalTime.of(2, 15)))
        assertTrue(XuexitongPollPolicy.isQuietHours(LocalTime.of(6, 59)))
        assertFalse(XuexitongPollPolicy.isQuietHours(LocalTime.of(7, 0)))
        assertFalse(XuexitongPollPolicy.isQuietHours(LocalTime.of(14, 0)))
    }

    @Test
    fun debouncePreventsBackToBackNetworkPollsWithin90Seconds() {
        val now = 1_760_000_000_000L
        assertFalse(XuexitongPollPolicy.shouldSkipForDebounce(now, 0L))
        assertTrue(XuexitongPollPolicy.shouldSkipForDebounce(now, now - 30_000L))
        assertTrue(XuexitongPollPolicy.shouldSkipForDebounce(now, now - 89_999L))
        assertFalse(XuexitongPollPolicy.shouldSkipForDebounce(now, now - 90_000L))
        assertFalse(XuexitongPollPolicy.shouldSkipForDebounce(now, now - 5 * 60_000L))
    }

    @Test
    fun nextAlarmTriggerRespects15MinCadenceAndMinGap() {
        val now = 1_760_000_000_000L
        assertEquals(
            now + XuexitongPollPolicy.STANDARD_PERIOD_MILLIS,
            XuexitongPollPolicy.computeNextAlarmTriggerMillis(now, now),
        )
        assertEquals(
            now + 10 * 60_000L,
            XuexitongPollPolicy.computeNextAlarmTriggerMillis(now, now - 5 * 60_000L),
        )
        // 若上次抓取已超过 15 分钟，避免立即重入，至少隔 90 秒
        assertEquals(
            now + XuexitongPollPolicy.MIN_NETWORK_GAP_MILLIS,
            XuexitongPollPolicy.computeNextAlarmTriggerMillis(now, now - 20 * 60_000L),
        )
    }

    @Test
    fun liveLoopDelayRespectsQuietHoursAndWakesAtSeven() {
        assertEquals(
            XuexitongPollPolicy.FAST_POLL_INTERVAL_MILLIS,
            XuexitongPollPolicy.computeNextLiveLoopDelayMillis(LocalTime.of(10, 0), quietHoursEnabled = true),
        )
        assertEquals(
            XuexitongPollPolicy.FAST_POLL_INTERVAL_MILLIS,
            XuexitongPollPolicy.computeNextLiveLoopDelayMillis(LocalTime.of(1, 0), quietHoursEnabled = false),
        )
        // 06:55 距 07:00 仅 5 分钟，应精准在 5 分钟后唤醒而非睡满 15 分钟
        assertEquals(
            5 * 60_000L,
            XuexitongPollPolicy.computeNextLiveLoopDelayMillis(LocalTime.of(6, 55), quietHoursEnabled = true),
        )
        // 01:00 静默期每次最长睡 15 分钟
        assertEquals(
            XuexitongPollPolicy.QUIET_SLEEP_STEP_MILLIS,
            XuexitongPollPolicy.computeNextLiveLoopDelayMillis(LocalTime.of(1, 0), quietHoursEnabled = true),
        )
    }
}
