package com.fengkao.timetable.ui.scan

import com.google.zxing.client.android.Intents
import org.junit.Assert.assertEquals
import org.junit.Test

class QrScanOptionsTest {

    @Test
    fun createQrScanOptionsTargetsPortraitQrScanActivityWithExpectedDefaults() {
        val options = createQrScanOptions("扫描饮水设备二维码")

        assertEquals(QrScanActivity::class.java, options.captureActivity)
        assertEquals("扫描饮水设备二维码", options.moreExtras[Intents.Scan.PROMPT_MESSAGE])
        assertEquals(false, options.moreExtras[Intents.Scan.BEEP_ENABLED])
        assertEquals(false, options.moreExtras[Intents.Scan.ORIENTATION_LOCKED])
    }

    @Test
    fun resolveQrScanPromptFallsBackToDefaultWhenBlank() {
        assertEquals(DEFAULT_QR_SCAN_PROMPT, resolveQrScanPrompt(null))
        assertEquals(DEFAULT_QR_SCAN_PROMPT, resolveQrScanPrompt(""))
        assertEquals(DEFAULT_QR_SCAN_PROMPT, resolveQrScanPrompt("   "))
        assertEquals("扫描趣智校园热水器二维码", resolveQrScanPrompt("  扫描趣智校园热水器二维码  "))
    }
}
