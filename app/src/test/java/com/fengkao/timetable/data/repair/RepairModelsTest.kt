package com.fengkao.timetable.data.repair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepairModelsTest {

    @Test
    fun portalConfigHasExpectedOfficialConstants() {
        assertEquals("湘诚小智", RepairPortalConfig.OFFICIAL_ACCOUNT_NAME)
        assertEquals("新余学院", RepairPortalConfig.FIXED_OWNER_NAME)
        assertEquals("13888888888", RepairPortalConfig.FIXED_OWNER_PHONE)
        assertEquals("400-007-3100", RepairPortalConfig.SERVICE_HOTLINE)
    }

    @Test
    fun guideStepsCoverCompleteFiveStepFlowWithOwnerCopyOnStepFour() {
        assertEquals(5, RepairGuideSteps.size)
        assertEquals(listOf(1, 2, 3, 4, 5), RepairGuideSteps.map { it.number })
        assertTrue(RepairGuideSteps[3].showFixedOwnerCopy)
        assertEquals(1, RepairGuideSteps.count { it.showFixedOwnerCopy })
    }
}
