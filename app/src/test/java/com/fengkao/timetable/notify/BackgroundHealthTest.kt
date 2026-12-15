package com.fengkao.timetable.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundHealthTest {

    @Test
    fun healthStatusComputesOptimalAndMissingSummary() {
        val optimal = BackgroundHealthStatus(
            notificationGranted = true,
            exactAlarmGranted = true,
            batteryOptimizationIgnored = true,
        )
        assertTrue(optimal.allOptimal)
        assertEquals(0, optimal.missingCount)
        assertEquals("已全部就绪", optimal.summaryLabel())

        val partial = BackgroundHealthStatus(
            notificationGranted = true,
            exactAlarmGranted = false,
            batteryOptimizationIgnored = false,
        )
        assertFalse(partial.allOptimal)
        assertEquals(2, partial.missingCount)
        assertEquals("有 2 项待开启", partial.summaryLabel())
    }

    @Test
    fun romKeepAliveGuideMatchesMajorChineseOemsAndFallback() {
        val xiaomi = BackgroundHealth.romKeepAliveGuide("Xiaomi", "Redmi")
        assertTrue(xiaomi.brandTitle.contains("小米"))
        assertTrue(xiaomi.steps.any { it.contains("无限制") })

        val oneplus = BackgroundHealth.romKeepAliveGuide("OnePlus", "OnePlus")
        assertTrue(oneplus.brandTitle.contains("OPPO"))
        assertTrue(oneplus.steps.any { it.contains("完全后台行为") })

        val iqoo = BackgroundHealth.romKeepAliveGuide("vivo", "iQOO")
        assertTrue(iqoo.brandTitle.contains("vivo"))
        assertTrue(iqoo.steps.any { it.contains("后台高耗电") })

        val honor = BackgroundHealth.romKeepAliveGuide("HONOR", "HONOR")
        assertTrue(honor.brandTitle.contains("荣耀"))
        assertTrue(honor.steps.any { it.contains("自启动") })

        val generic = BackgroundHealth.romKeepAliveGuide("Google", "Pixel")
        assertEquals("系统后台设置", generic.brandTitle)
        assertTrue(generic.steps.size >= 2)
    }
}
