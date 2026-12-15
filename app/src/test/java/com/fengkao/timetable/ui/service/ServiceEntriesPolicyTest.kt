package com.fengkao.timetable.ui.service

import com.fengkao.timetable.data.local.reconcileServiceOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceEntriesPolicyTest {

    @Test
    fun defaultQuickGridOrder_matchesExpectedLayoutWithoutCardOrNetwork() {
        val ids = ServiceEntries.map { it.id }
        assertFalse("校园卡应已移除", "card" in ids)
        assertFalse("校园网应已移除", "network" in ids)

        val top7Labels = ServiceEntries.take(7).map { it.label }
        assertEquals(
            listOf("洗澡", "校园快递", "报修", "充电费", "洗衣", "校园地图", "图书馆"),
            top7Labels,
        )

        val newsEntry = ServiceEntries.firstOrNull { it.id == "campus_news" }
        requireNotNull(newsEntry)
        assertEquals("校园资讯", newsEntry.label)
        assertTrue(newsEntry.destination is ServiceDestination.ComingSoon)
    }

    @Test
    fun allServicesGrid_hasNoHorizontalOrVerticalToneClash() {
        val rows = ServiceEntries.chunked(4)
        for (r in rows.indices) {
            for (c in 0 until rows[r].lastIndex) {
                assertNotEquals(
                    "Horizontal tone clash at row=$r col=$c",
                    rows[r][c].tone,
                    rows[r][c + 1].tone,
                )
            }
            if (r + 1 < rows.size) {
                for (c in rows[r + 1].indices) {
                    assertNotEquals(
                        "Vertical tone clash at row=$r col=$c",
                        rows[r][c].tone,
                        rows[r + 1][c].tone,
                    )
                }
            }
        }
    }

    @Test
    fun reconcileServiceOrder_dropsRemovedLegacyIdsAndAppendsCampusNews() {
        val legacySaved = listOf("water", "card", "shower", "network", "parcel")
        val reconciled = reconcileServiceOrder(legacySaved, ServiceEntries.map { it.id })
        assertFalse("card" in reconciled)
        assertFalse("network" in reconciled)
        assertTrue("campus_news" in reconciled)
        assertEquals(ServiceEntries.size, reconciled.size)
        assertEquals(listOf("water", "shower", "parcel"), reconciled.take(3))
    }
}
