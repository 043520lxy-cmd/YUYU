package com.fengkao.timetable.data.laundry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaundryQrParserTest {

    @Test
    fun parse_adUrlExtractsCodeDeviceNoAndTag() {
        val res = LaundryQrParser.parse("https://qr.xiaolianhb.com/ad/XL-01-880012?tag=washer")
        assertNotNull(res)
        assertTrue(res!!.isUrl)
        assertEquals("https://qr.xiaolianhb.com/ad/XL-01-880012?tag=washer", res.url)
        assertEquals("XL-01-880012", res.code)
        assertEquals("880012", res.deviceNo)
        assertEquals("washer", res.tag)
    }

    @Test
    fun parse_prefixedPlainCodeSplitsLastDash() {
        val res = LaundryQrParser.parse("XL-2026-9988")
        assertNotNull(res)
        assertFalse(res!!.isUrl)
        assertEquals("", res.url)
        assertEquals("XL-2026-9988", res.code)
        assertEquals("9988", res.deviceNo)
    }

    @Test
    fun parse_plainDigitsAndBlank() {
        val res = LaundryQrParser.parse("  12345678  ")
        assertNotNull(res)
        assertEquals("12345678", res!!.code)
        assertEquals("12345678", res.deviceNo)

        assertNull(LaundryQrParser.parse("   "))
    }
}
