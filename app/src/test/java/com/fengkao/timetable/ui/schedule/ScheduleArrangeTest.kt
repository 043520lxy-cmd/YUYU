package com.fengkao.timetable.ui.schedule

import com.fengkao.timetable.data.model.CourseBlock
import com.fengkao.timetable.data.model.CustomCourse
import com.fengkao.timetable.data.model.formatWeeksLabel
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ScheduleArrangeTest {

    @Test fun singleWeekMakeupBuildsExactWeekEvenAfterOddPreset() {
        val state = ArrangeState(courses = emptyList(), termWeeks = 20)
        state.name = "高数补课"
        state.place = "致知楼 302"
        state.selectOddWeeks()
        assertTrue(state.isOddWeeks)

        // 切到偶数的单个补课周时，不能被旧的单周标志过滤成空周次
        state.selectOnlyWeek(12)
        assertTrue(state.isOnlyWeek(12))
        assertFalse(state.isOddWeeks)
        assertEquals("第12周", state.weeksSummary())

        val built = state.build()
        assertEquals(1, built.size)
        val course = built.first()
        assertEquals(12, course.startWeek)
        assertEquals(12, course.endWeek)
        assertFalse(course.oddOnly)
        assertFalse(course.evenOnly)
        assertTrue(course.customWeeks.isEmpty())

        val block = course.toCourseBlock()
        assertEquals(listOf(12), block.weeks)
        assertEquals("第12周", block.weeksText)
        assertTrue(block.coversWeek(12))
        assertFalse(block.coversWeek(11))
    }

    @Test fun arbitraryDiscreteMakeupWeeksRoundTripThroughCustomWeeks() {
        val state = ArrangeState(courses = emptyList(), termWeeks = 20)
        state.name = "实验补课"
        state.clearWeeks()
        assertFalse(state.canSave)
        assertTrue(state.build().isEmpty())

        state.toggleWeek(12)
        state.toggleWeek(5)
        assertTrue(state.canSave)
        assertEquals(setOf(5, 12), state.selectedWeeks)
        assertEquals("5、12周", state.weeksSummary())

        val course = state.build().single()
        assertEquals(listOf(5, 12), course.customWeeks)
        assertEquals(listOf(5, 12), course.effectiveWeeks())
        assertEquals("5、12周", course.weeksLabel())
        assertEquals(listOf(5, 12), course.toCourseBlock().weeks)
        assertEquals("5、12周", course.toCourseBlock().weeksText)
    }

    @Test fun conflictsOnlyCheckSelectedWeeks() {
        val existing = CourseBlock(
            name = "大学英语",
            place = "A101",
            teacher = "张老师",
            campus = "",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = listOf(1, 2, 3),
            weeksText = "1-3周",
        )
        val state = ArrangeState(
            courses = listOf(existing),
            termWeeks = 20,
            prefillSlots = listOf(ArrangeSlot(day = 1, start = 1, end = 2)),
        )
        state.name = "线性代数补课"

        // 全周与 1-3 周冲突
        assertEquals(listOf("大学英语"), state.conflicts)

        // 仅在第 12 周补课：不与 1-3 周课程冲突
        state.selectOnlyWeek(12)
        assertTrue(state.conflicts.isEmpty())

        // 若再勾选第 3 周：立刻检出冲突
        state.toggleWeek(3)
        assertEquals(listOf("大学英语"), state.conflicts)
    }

    @Test fun formatWeeksLabelCoversAllPatterns() {
        assertEquals("", formatWeeksLabel(emptyList()))
        assertEquals("第8周", formatWeeksLabel(listOf(8)))
        assertEquals("1-20周", formatWeeksLabel(1..20))
        assertEquals("1-19周(单)", formatWeeksLabel((1..20).filter { it % 2 == 1 }))
        assertEquals("2-20周(双)", formatWeeksLabel((1..20).filter { it % 2 == 0 }))
        assertEquals("5、12周", formatWeeksLabel(listOf(12, 5)))
        assertEquals("1-3、8、12-14周", formatWeeksLabel(listOf(1, 2, 3, 8, 12, 13, 14)))
    }

    @Test fun legacyCustomCourseJsonWithoutCustomWeeksStillDecodes() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyRaw = """{"name":"旧课","dayOfWeek":2,"startPeriod":3,"endPeriod":4,"startWeek":1,"endWeek":16,"oddOnly":true}"""
        val decoded = json.decodeFromString(CustomCourse.serializer(), legacyRaw)
        assertEquals(listOf(1, 3, 5, 7, 9, 11, 13, 15), decoded.effectiveWeeks())
        assertEquals("1-15周(单)", decoded.weeksLabel())
    }

    @Test fun customCourseMatchesOnlyCustomBlocks() {
        val custom = CustomCourse(
            name = "金工实习",
            place = "实训楼 102",
            teacher = "李老师",
            dayOfWeek = 3,
            startPeriod = 1,
            endPeriod = 4,
            startWeek = 12,
            endWeek = 12,
        )
        val customBlock = custom.toCourseBlock()
        assertTrue(customBlock.isCustom)
        assertTrue(custom.matchesBlock(customBlock))

        val teachingTwin = customBlock.copy(isCustom = false)
        assertFalse(custom.matchesBlock(teachingTwin))
    }

    @Test fun setActiveSpanAndTapBlankPreserveFourPeriodDuration() {
        val state = ArrangeState(
            courses = emptyList(),
            termWeeks = 20,
            prefillSlots = listOf(ArrangeSlot(day = 1, start = 1, end = 2)),
            maxPeriod = 12,
            maxDay = 7,
        )
        state.setActiveSpan(4)
        assertEquals(ArrangeSlot(1, 1, 4), state.active)
        assertEquals(4, state.active.span)

        // 点击空白格保持当前 4 节连堂时长
        assertTrue(state.onGesture(GridGesture.TapBlank(day = 3, period = 5)))
        assertEquals(ArrangeSlot(3, 5, 8), state.active)

        // 靠底点击第 10 节时自动向上贴齐 9-12 节，保持 4 节完整不缩水
        assertTrue(state.onGesture(GridGesture.TapBlank(day = 3, period = 10)))
        assertEquals(ArrangeSlot(3, 9, 12), state.active)

        // 加/减一节微调
        state.adjustActiveSpan(1)
        assertEquals(ArrangeSlot(3, 8, 12), state.active)
        state.adjustActiveSpan(-2)
        assertEquals(ArrangeSlot(3, 8, 10), state.active)
    }

    @Test fun dragResizeTracksFingerDirectlyWithoutRunaway() {
        val state = ArrangeState(
            courses = emptyList(),
            termWeeks = 20,
            prefillSlots = listOf(ArrangeSlot(day = 2, start = 1, end = 2)),
            maxPeriod = 12,
        )

        // 向下拉底边缘到第 3 节，多次重复上报同一行不能出现飞到 12 节的累计漂移
        state.onGesture(GridGesture.DragStart(index = 0, day = 2, period = 2, mode = ArrangeDragMode.BOTTOM))
        assertTrue(state.isDragging)
        assertTrue(state.onGesture(GridGesture.DragMove(day = 2, period = 3)))
        assertEquals(ArrangeSlot(2, 1, 3), state.active)
        assertFalse(state.onGesture(GridGesture.DragMove(day = 2, period = 3)))
        assertEquals(ArrangeSlot(2, 1, 3), state.active)
        assertTrue(state.onGesture(GridGesture.DragMove(day = 2, period = 4)))
        assertEquals(ArrangeSlot(2, 1, 4), state.active)
        state.onGesture(GridGesture.DragEnd)
        assertFalse(state.isDragging)

        // 向上/向下拉顶边缘精确 1:1 跟随
        state.onGesture(GridGesture.DragStart(index = 0, day = 2, period = 1, mode = ArrangeDragMode.TOP))
        assertTrue(state.onGesture(GridGesture.DragMove(day = 2, period = 3)))
        assertEquals(ArrangeSlot(2, 3, 4), state.active)
        assertTrue(state.onGesture(GridGesture.DragMove(day = 2, period = 6)))
        assertEquals(ArrangeSlot(2, 4, 4), state.active)
        state.onGesture(GridGesture.DragEnd)
    }

    @Test fun dragMovePreservesSpanRespectsMaxDayAndDoesNotTriggerAutoScroll() {
        val state = ArrangeState(
            courses = emptyList(),
            termWeeks = 20,
            prefillSlots = listOf(ArrangeSlot(day = 1, start = 1, end = 4)),
            maxPeriod = 12,
            maxDay = 5,
        )
        val initialScroll = state.scrollSignal

        state.onGesture(GridGesture.DragStart(index = 0, day = 1, period = 2, mode = ArrangeDragMode.MOVE))
        assertTrue(state.onGesture(GridGesture.DragMove(day = 6, period = 6)))
        // 隐藏周末时限制在周五，且保持 4 节长度（start = 1 + (6 - 2) = 5 -> 5..8）
        assertEquals(ArrangeSlot(5, 5, 8), state.active)
        assertEquals(initialScroll, state.scrollSignal)
        state.onGesture(GridGesture.DragEnd)

        // 显式「加时段」保持 4 节长度并触发自动滚动
        state.addSlot()
        assertEquals(2, state.slots.size)
        assertEquals(4, state.active.span)
        assertEquals(initialScroll + 1, state.scrollSignal)
    }
}
