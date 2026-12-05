package com.fengkao.timetable.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PortalScheduleTest {
    private fun parse(rows: String, activities: String = "[]") = PortalSchedule.parse(JSONObject(
        """{"xnm":2026,"xqm":3,"monday":"2026-09-07","student":{"id":"demo"},
           "rows":[$rows],"activities":$activities}"""))

    private fun row(weeks: String, sections: String = "1-2") =
        """{"name":"示例课","day":4,"sections":"$sections","weeks":"$weeks","place":"A201"}"""

    @Test fun mergesSameSlotAndPreservesSeparatePeriodsAndWeekParity() {
        val result = parse(row("2-8周(单)", "1-2,5-6") + "," + row("第12周，14-16周（双）"))
        assertEquals(listOf(3, 5, 7, 12, 14, 16), result.schedule.courses[0].weeks)
        assertEquals(listOf(3, 5, 7), result.schedule.courses[1].weeks)
        assertEquals(5, result.schedule.courses[1].startPeriod)
        assertEquals("2026-09-07", result.monday.toString())
        assertEquals(1, result.schedule.term)
    }

    @Test fun activitiesWithoutPeriodsStayOutsideGrid() {
        val s = parse("", """["示例实践课 · 4-11周"]""").schedule
        assertTrue(s.courses.isEmpty())
        assertEquals(listOf("示例实践课 · 4-11周"), s.activities)
    }

    @Test fun rejectsEmptyOrMalformedSchedulesBeforeSaving() {
        assertTrue(runCatching { parse("") }.isFailure)
        assertTrue(runCatching { parse(row("第0周")) }.isFailure)
        assertTrue(runCatching { parse(row("第12周", "待定")) }.isFailure)
    }
}
