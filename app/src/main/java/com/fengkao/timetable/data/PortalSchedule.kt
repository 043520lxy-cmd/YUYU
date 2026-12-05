package com.fengkao.timetable.data

import com.fengkao.timetable.data.model.CachedSchedule
import com.fengkao.timetable.data.model.CourseBlock
import com.fengkao.timetable.data.model.StudentInfo
import org.json.JSONObject
import java.time.LocalDate

internal data class PortalSchedule(val schedule: CachedSchedule, val monday: LocalDate?) {
    companion object {
        private val weekPattern = Regex("""第?(\d+)(?:-(\d+))?周?(?:\(([单双])\))?""")
        private val sectionPattern = Regex("""(\d+)(?:-(\d+))?""")

        fun parse(raw: JSONObject): PortalSchedule {
            val year = raw.getInt("xnm")
            require(year in 2000..2100)
            val term = mapOf(3 to 1, 12 to 2, 16 to 3).getValue(raw.getInt("xqm"))
            val who = raw.getJSONObject("student")
            val id = who.getString("id").trim()
            require(id.isNotEmpty())
            val student = StudentInfo(
                name = who.optString("name"),
                studentId = id,
                className = who.optString("group"),
                department = who.optString("department"),
                major = who.optString("major"),
                grade = who.optString("grade"),
            )
            val rows = raw.getJSONArray("rows")
            val grouped = linkedMapOf<CourseBlock, MutableSet<Int>>()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val name = row.getString("name")
                val day = row.getInt("day")
                require(name.isNotBlank() && day in 1..7)
                val weeks = buildSet {
                    for (part in parts(row.getString("weeks"))) {
                        val m = requireNotNull(weekPattern.matchEntire(part))
                        val start = m.groupValues[1].toInt()
                        val end = m.groupValues[2].toIntOrNull() ?: start
                        require(start in 1..30 && end in start..30)
                        for (w in start..end) {
                            if (m.groupValues[3] == "单" && w % 2 == 0 || m.groupValues[3] == "双" && w % 2 == 1) continue
                            add(w)
                        }
                    }
                }
                require(weeks.isNotEmpty())
                for (part in parts(row.getString("sections"))) {
                    val m = requireNotNull(sectionPattern.matchEntire(part))
                    val start = m.groupValues[1].toInt()
                    val end = m.groupValues[2].toIntOrNull() ?: start
                    require(start in 1..12 && end in start..12)
                    val block = CourseBlock(name, row.optString("place"), row.optString("teacher"), row.optString("campus"),
                        day, start, end, emptyList(), "")
                    grouped.getOrPut(block) { sortedSetOf() }.addAll(weeks)
                }
            }
            val courses = grouped.map { (block, weeks) ->
                block.copy(weeks = weeks.toList(), weeksText = weeks.joinToString(",") + "周")
            }.sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }))
            val other = raw.getJSONArray("activities")
            val activities = (0 until other.length()).map { other.getString(it) }.filter { it.isNotBlank() }
            require(courses.isNotEmpty() || activities.isNotEmpty()) { "该学期暂无课程，保留已有课表" }
            val monday = runCatching { LocalDate.parse(raw.optString("monday")) }.getOrNull()
                ?.takeIf { it.dayOfWeek.value == 1 && it.year in year..year + 1 }
            return PortalSchedule(CachedSchedule(year, term, System.currentTimeMillis(), student, courses, activities), monday)
        }

        private fun parts(text: String) = text.replace("（", "(").replace("）", ")")
            .replace(" ", "").split(',', '，', '、')
    }
}
