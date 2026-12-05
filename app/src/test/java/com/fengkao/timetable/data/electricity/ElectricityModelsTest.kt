package com.fengkao.timetable.data.electricity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ElectricityModelsTest {

    @Test
    fun portalConfigHasExpectedOfficialConstants() {
        assertEquals("校园e码通", ElectricityPortalConfig.MINI_PROGRAM_NAME)
        assertEquals("新余学院", ElectricityPortalConfig.SCHOOL_NAME)
        assertEquals("com.tencent.mm", ElectricityPortalConfig.WECHAT_PACKAGE)
        assertEquals("学生事务中心", ElectricityPortalConfig.OFFLINE_LOCATION_NAME)
    }

    @Test
    fun guideStepsCoverCompleteSixStepFlowWithRuleHints() {
        assertEquals(6, ElectricityGuideSteps.size)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ElectricityGuideSteps.map { it.number })
        assertTrue(ElectricityGuideSteps[2].ruleHints.isNotEmpty())
        assertTrue(ElectricityGuideSteps[3].ruleHints.isNotEmpty())
        assertEquals("仅首次需要", ElectricityGuideSteps[2].badge)
        assertEquals("仅首次需要", ElectricityGuideSteps[3].badge)
    }

    @Test
    fun offlineWindowStatusReflectsAllServiceHoursAccurately() {
        // 08:30 -> 未开始，下一时段 09:00
        val beforeMorning = resolveOfflineWindowStatus(8 * 60 + 30)
        assertFalse(beforeMorning.isOpen)
        assertEquals("休息中", beforeMorning.statusBadge)
        assertTrue(beforeMorning.detailText.contains("09:00"))

        // 09:00 -> 上午营业中
        val morningStart = resolveOfflineWindowStatus(9 * 60)
        assertTrue(morningStart.isOpen)
        assertEquals("营业中", morningStart.statusBadge)

        // 13:00 -> 午休，下一时段 15:00
        val noonBreak = resolveOfflineWindowStatus(13 * 60)
        assertFalse(noonBreak.isOpen)
        assertEquals("休息中", noonBreak.statusBadge)
        assertTrue(noonBreak.detailText.contains("15:00"))

        // 16:15 -> 下午营业中
        val afternoon = resolveOfflineWindowStatus(16 * 60 + 15)
        assertTrue(afternoon.isOpen)

        // 18:10 -> 傍晚休息，下一时段 18:30
        val eveningBreak = resolveOfflineWindowStatus(18 * 60 + 10)
        assertFalse(eveningBreak.isOpen)
        assertTrue(eveningBreak.detailText.contains("18:30"))

        // 20:45 -> 晚间营业中
        val eveningOpen = resolveOfflineWindowStatus(20 * 60 + 45)
        assertTrue(eveningOpen.isOpen)

        // 21:00 -> 已打烊
        val afterClose = resolveOfflineWindowStatus(21 * 60)
        assertFalse(afterClose.isOpen)
        assertEquals("已打烊", afterClose.statusBadge)
    }
}
