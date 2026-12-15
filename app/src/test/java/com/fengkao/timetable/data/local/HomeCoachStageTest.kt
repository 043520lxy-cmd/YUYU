package com.fengkao.timetable.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCoachStageTest {

    @Test
    fun skippingServiceTabPromptDefersUntilFirstServiceVisit() {
        val afterSkip = HomeCoachStage.stageOnSecondaryAction(
            currentStage = HomeCoachStage.SERVICE_TAB_PROMPT,
            xuexitongLoggedIn = false,
        )
        assertEquals(HomeCoachStage.WAITING_SERVICE_VISIT, afterSkip)
        assertTrue(HomeCoachStage.isPendingFirstServiceVisit(afterSkip))
        assertEquals(HomeCoachStage.SERVICE_SHOWER, HomeCoachStage.stageOnEnterServiceHub(afterSkip))
    }

    @Test
    fun backDismissOnHomeStagesPreservesFirstServiceVisitGuide() {
        listOf(
            HomeCoachStage.TEACHING_PROMPT,
            HomeCoachStage.XUEXITONG_PROMPT,
            HomeCoachStage.SERVICE_TAB_PROMPT,
        ).forEach { stage ->
            val dismissed = HomeCoachStage.stageOnBackDismiss(stage)
            assertEquals(HomeCoachStage.WAITING_SERVICE_VISIT, dismissed)
            assertEquals(HomeCoachStage.SERVICE_SHOWER, HomeCoachStage.stageOnEnterServiceHub(dismissed))
        }
    }

    @Test
    fun backDismissInsideServiceTourMarksDoneAndDoesNotRetrigger() {
        val dismissed = HomeCoachStage.stageOnBackDismiss(HomeCoachStage.SERVICE_PARCEL)
        assertEquals(HomeCoachStage.DONE, dismissed)
        assertFalse(HomeCoachStage.isPendingFirstServiceVisit(dismissed))
        assertEquals(HomeCoachStage.DONE, HomeCoachStage.stageOnEnterServiceHub(dismissed))
    }

    @Test
    fun serviceTourWalksAllSixServicesInExpectedOrderThenCompletes() {
        val expectedOrder = listOf(
            HomeCoachStage.SERVICE_SHOWER,
            HomeCoachStage.SERVICE_LAUNDRY,
            HomeCoachStage.SERVICE_PARCEL,
            HomeCoachStage.SERVICE_MAP,
            HomeCoachStage.SERVICE_REPAIR,
            HomeCoachStage.SERVICE_ELECTRICITY,
            HomeCoachStage.DONE,
        )
        var current = expectedOrder.first()
        for (i in 1 until expectedOrder.size) {
            current = HomeCoachStage.nextServiceStage(current)
            assertEquals(expectedOrder[i], current)
        }
        assertEquals(HomeCoachStage.DONE, HomeCoachStage.stageOnEnterServiceHub(current))
    }

    @Test
    fun teachingDismissSkipsXuexitongWhenAlreadyLoggedIn() {
        assertEquals(
            HomeCoachStage.XUEXITONG_PROMPT,
            HomeCoachStage.stageOnSecondaryAction(HomeCoachStage.TEACHING_PROMPT, xuexitongLoggedIn = false),
        )
        assertEquals(
            HomeCoachStage.SERVICE_TAB_PROMPT,
            HomeCoachStage.stageOnSecondaryAction(HomeCoachStage.TEACHING_PROMPT, xuexitongLoggedIn = true),
        )
    }
}
