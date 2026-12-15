package com.fengkao.timetable.widget

import org.junit.Assert.*
import org.junit.Test

class WidgetPinHelperTest {

    @Test fun xiaomiFamilyDetectsXiaomiRedmiPocoAndBlackShark() {
        assertTrue(WidgetPinHelper.isXiaomiFamily("Xiaomi", "Xiaomi"))
        assertTrue(WidgetPinHelper.isXiaomiFamily("Xiaomi", "Redmi"))
        assertTrue(WidgetPinHelper.isXiaomiFamily("Xiaomi", "POCO"))
        assertTrue(WidgetPinHelper.isXiaomiFamily("blackshark", "blackshark"))
        assertFalse(WidgetPinHelper.isXiaomiFamily("Google", "google"))
        assertFalse(WidgetPinHelper.isXiaomiFamily("OPPO", "OnePlus"))
    }

    @Test fun classifyPinResultDistinguishesAllFourTimelines() {
        assertEquals(
            PinOutcome.UNSUPPORTED,
            WidgetPinHelper.classifyPinResult(
                requestAccepted = false,
                callbackReceived = false,
                countIncreased = false,
                windowLostFocus = false,
            ),
        )
        assertEquals(
            PinOutcome.ADDED,
            WidgetPinHelper.classifyPinResult(
                requestAccepted = true,
                callbackReceived = true,
                countIncreased = false,
                windowLostFocus = false,
            ),
        )
        assertEquals(
            PinOutcome.ADDED,
            WidgetPinHelper.classifyPinResult(
                requestAccepted = true,
                callbackReceived = false,
                countIncreased = true,
                windowLostFocus = false,
            ),
        )
        assertEquals(
            PinOutcome.DIALOG_SHOWN,
            WidgetPinHelper.classifyPinResult(
                requestAccepted = true,
                callbackReceived = false,
                countIncreased = false,
                windowLostFocus = true,
            ),
        )
        assertEquals(
            PinOutcome.SILENTLY_BLOCKED,
            WidgetPinHelper.classifyPinResult(
                requestAccepted = true,
                callbackReceived = false,
                countIncreased = false,
                windowLostFocus = false,
            ),
        )
    }
}
