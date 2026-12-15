package com.fengkao.timetable.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fengkao.timetable.data.model.CourseBlock
import com.fengkao.timetable.data.model.CustomCourse
import com.fengkao.timetable.data.model.PeriodTime
import com.fengkao.timetable.data.model.formatWeeksLabel
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.GlassControlColor
import com.fengkao.timetable.ui.theme.GlassEdge
import com.fengkao.timetable.ui.theme.IsDark
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.SheetColor

/**
 * 画布排课模式（对照 demo 的方案 A）。
 *
 * 核心思路不是"再做一个填表弹窗"，而是把主课表本身变成编辑器：
 * 直接点空白格 → 原地长出一块半透明色块；拖动色块换天换节；
 * 拖色块上下边缘拉伸起止节次。底部只留一张"课程信息"精简卡片，
 * 因为"上课日 / 节次"这两个最容易填错的东西已经不再需要输入了。
 */

/** 一个待排时段：周几 + 第几节到第几节 */
data class ArrangeSlot(val day: Int, val start: Int, val end: Int) {
    val span: Int get() = (end - start + 1).coerceAtLeast(1)
}

/** 色块手势模式：整体搬家 / 拉上边缘 / 拉下边缘 */
enum class ArrangeDragMode { MOVE, TOP, BOTTOM }

/** 课表画布回传给排课状态的手势事件 */
sealed interface GridGesture {
    /** 点击空白格：按当前连堂节数把选中色块移至该格起始位置 */
    data class TapBlank(val day: Int, val period: Int) : GridGesture

    /** 按住已有草稿色块（主体或上下拉伸手柄）开始拖拽 */
    data class DragStart(
        val index: Int,
        val day: Int,
        val period: Int,
        val mode: ArrangeDragMode,
    ) : GridGesture

    /** 拖拽过程中手指落入新的「周几 / 节次」 */
    data class DragMove(val day: Int, val period: Int) : GridGesture

    /** 松手或取消拖拽 */
    data object DragEnd : GridGesture
}

/** 画布要显示什么、手势往哪送 */
class GridDraft(
    val slots: List<ArrangeSlot>,
    val activeIndex: Int,
    val conflictIndexes: Set<Int>,
    val label: String,
    val place: String,
    val isDragging: Boolean = false,
    val scrollSignal: Int = 0,
    val onGesture: (GridGesture) -> Boolean,
)

private const val ArrangeMaxPeriod = 12
private val ArrangeDayMarks = listOf("一", "二", "三", "四", "五", "六", "日")
private val QuickSpanPresets = listOf(1, 2, 3, 4)

private fun ArrangeSlot.shortText(): String =
    if (start == end) "周${ArrangeDayMarks[(day - 1).coerceIn(0, 6)]} ${start}节" else
        "周${ArrangeDayMarks[(day - 1).coerceIn(0, 6)]} ${start}-${end}节"

private fun overlap(a1: Int, a2: Int, b1: Int, b2: Int): Boolean = !(a2 < b1 || a1 > b2)

/**
 * 排课草稿。手势和表单都只改这一份状态，课表与底部卡片共享同一份数据，
 * 所以拖动色块时下面的时间胶囊会同步跳。
 */
class ArrangeState(
    courses: List<CourseBlock>,
    termWeeks: Int,
    prefillName: String = "",
    prefillPlace: String = "",
    prefillSlots: List<ArrangeSlot> = listOf(ArrangeSlot(1, 1, 2)),
    prefillWeek: Int? = null,
    val maxPeriod: Int = ArrangeMaxPeriod,
    val maxDay: Int = 7,
) {
    val allCourses: List<CourseBlock> = courses
    val totalWeeks: Int = termWeeks.coerceAtLeast(1)

    var name by mutableStateOf(prefillName)
    var place by mutableStateOf(prefillPlace)
    var teacher by mutableStateOf("")
    var slots by mutableStateOf(
        prefillSlots.ifEmpty { listOf(ArrangeSlot(1, 1, 2)) }.map { s ->
            val clampedStart = s.start.coerceIn(1, maxPeriod)
            val clampedEnd = s.end.coerceIn(clampedStart, maxPeriod)
            ArrangeSlot(s.day.coerceIn(1, maxDay.coerceIn(1, 7)), clampedStart, clampedEnd)
        }
    )
    var activeIndex by mutableStateOf(0)
    var selectedWeeks by mutableStateOf(
        if (prefillWeek != null) setOf(prefillWeek.coerceIn(1, totalWeeks))
        else (1..totalWeeks).toSet()
    )
    var showWeekPick by mutableStateOf(false)
    var isDragging by mutableStateOf(false)
    /** 仅在显式跳转（加时段、找空位、切换时段胶囊）时递增，避免拖拽过程中触发自动滚动抢手势 */
    var scrollSignal by mutableStateOf(0)

    // 手势锚点：DragStart 时锁定色块原始位置与落指点，DragMove 始终基于锚点绝对计算，零累计漂移
    private var anchorDay = 1
    private var anchorPeriod = 1
    private var baseDay = 1
    private var baseStart = 1
    private var baseEnd = 2
    private var hitMode: ArrangeDragMode = ArrangeDragMode.MOVE

    val weekSet: Set<Int> get() = selectedWeeks

    val canSave: Boolean get() = name.isNotBlank() && selectedWeeks.isNotEmpty()

    val isAllWeeks: Boolean
        get() = selectedWeeks.size == totalWeeks && (1..totalWeeks).all { it in selectedWeeks }

    val isOddWeeks: Boolean
        get() = selectedWeeks.isNotEmpty() && selectedWeeks == (1..totalWeeks).filter { it % 2 == 1 }.toSet()

    val isEvenWeeks: Boolean
        get() = selectedWeeks.isNotEmpty() && selectedWeeks == (1..totalWeeks).filter { it % 2 == 0 }.toSet()

    fun isOnlyWeek(week: Int): Boolean =
        selectedWeeks.size == 1 && week.coerceIn(1, totalWeeks) in selectedWeeks

    fun selectOnlyWeek(week: Int) {
        selectedWeeks = setOf(week.coerceIn(1, totalWeeks))
    }

    fun selectAllWeeks() {
        selectedWeeks = (1..totalWeeks).toSet()
    }

    fun selectOddWeeks() {
        selectedWeeks = (1..totalWeeks).filter { it % 2 == 1 }.toSet()
    }

    fun selectEvenWeeks() {
        selectedWeeks = (1..totalWeeks).filter { it % 2 == 0 }.toSet()
    }

    fun clearWeeks() {
        selectedWeeks = emptySet()
    }

    fun toggleWeek(week: Int) {
        val w = week.coerceIn(1, totalWeeks)
        selectedWeeks = if (w in selectedWeeks) selectedWeeks - w else selectedWeeks + w
    }

    fun weeksSummary(): String = formatWeeksLabel(selectedWeeks).ifBlank { "未选周次" }

    val active: ArrangeSlot get() = slots.getOrElse(activeIndex) { ArrangeSlot(1, 1, 2) }

    /** 每个时段撞到哪些课（同名课程不算：从调课通知进来时那正是要挪走的自己） */
    fun conflictsOf(index: Int): List<String> {
        val s = slots.getOrNull(index) ?: return emptyList()
        val hit = LinkedHashSet<String>()
        allCourses.forEach { c ->
            if (c.name != name.trim() && c.dayOfWeek == s.day &&
                (c.weeks.isEmpty() || c.weeks.any { it in weekSet }) &&
                overlap(s.start, s.end, c.startPeriod, c.endPeriod)
            ) {
                hit += c.name
            }
        }
        return hit.toList()
    }

    val conflictIndexes: Set<Int>
        get() = slots.indices.filter { conflictsOf(it).isNotEmpty() }.toSet()

    val conflicts: List<String>
        get() = slots.indices.flatMap { conflictsOf(it) }.distinct()

    fun selectSlot(index: Int) {
        val target = index.coerceIn(0, slots.lastIndex)
        activeIndex = target
        scrollSignal++
    }

    /** 快捷调整当前选中时段的连堂节数（如一键 1 节 / 2 节 / 3 节 / 4 节连堂）。 */
    fun setActiveSpan(span: Int) {
        val idx = activeIndex.coerceIn(0, slots.lastIndex)
        val cur = slots[idx]
        val clampedSpan = span.coerceIn(1, maxPeriod)
        val newStart = if (cur.start + clampedSpan - 1 <= maxPeriod) {
            cur.start
        } else {
            (maxPeriod - clampedSpan + 1).coerceAtLeast(1)
        }
        val newEnd = (newStart + clampedSpan - 1).coerceAtMost(maxPeriod)
        val updated = cur.copy(start = newStart, end = newEnd)
        if (updated != cur) {
            slots = slots.toMutableList().also { it[idx] = updated }
        }
    }

    fun adjustActiveSpan(delta: Int) {
        setActiveSpan(active.span + delta)
    }

    fun addSlot() {
        if (slots.size >= 4) return
        val free = nearestFree(active.day, active.span, skip = -1)
        slots = slots + free
        activeIndex = slots.lastIndex
        scrollSignal++
    }

    fun removeSlot(index: Int) {
        if (slots.size <= 1) return
        slots = slots.filterIndexed { i, _ -> i != index }
        activeIndex = activeIndex.coerceIn(0, slots.lastIndex)
        scrollSignal++
    }

    /** 从当前时段开始往外找一段没被占用的时间 */
    fun nearestFree(preferredDay: Int, length: Int, skip: Int = -1): ArrangeSlot {
        val safeLen = length.coerceIn(1, maxPeriod)
        val safeMaxDay = maxDay.coerceIn(1, 7)
        val days = listOf(preferredDay, 1, 3, 5, 2, 4, 6, 7)
            .map { ((it - 1) % 7) + 1 }
            .filter { it <= safeMaxDay }
            .distinct()
        for (d in days) {
            for (s in 1..(maxPeriod - safeLen + 1)) {
                val e = s + safeLen - 1
                val clashCourse = allCourses.any { c ->
                    c.name != name.trim() && c.dayOfWeek == d &&
                        (c.weeks.isEmpty() || c.weeks.any { it in weekSet }) &&
                        overlap(s, e, c.startPeriod, c.endPeriod)
                }
                val clashDraft = slots.filterIndexed { i, _ -> i != skip }.any {
                    it.day == d && overlap(s, e, it.start, it.end)
                }
                if (!clashCourse && !clashDraft) return ArrangeSlot(d, s, e)
            }
        }
        return ArrangeSlot(preferredDay.coerceIn(1, safeMaxDay), 1, safeLen)
    }

    fun findFreeForActive() {
        val free = nearestFree(active.day, active.span, skip = activeIndex)
        slots = slots.toMutableList().also { it[activeIndex.coerceIn(0, it.lastIndex)] = free }
        scrollSignal++
    }

    /**
     * 处理画布手势，返回本次手势是否引起了时段格子的实质变更（供画布触发轻微震动反馈）。
     */
    fun onGesture(g: GridGesture): Boolean {
        val safeMaxDay = maxDay.coerceIn(1, 7)
        return when (g) {
            is GridGesture.TapBlank -> {
                val idx = activeIndex.coerceIn(0, slots.lastIndex)
                val cur = slots[idx]
                val span = cur.span.coerceIn(1, maxPeriod)
                val day = g.day.coerceIn(1, safeMaxDay)
                val start = g.period.coerceIn(1, (maxPeriod - span + 1).coerceAtLeast(1))
                val updated = ArrangeSlot(day, start, (start + span - 1).coerceAtMost(maxPeriod))
                if (updated != cur) {
                    slots = slots.toMutableList().also { it[idx] = updated }
                    true
                } else {
                    false
                }
            }

            is GridGesture.DragStart -> {
                val idx = g.index.coerceIn(0, slots.lastIndex)
                activeIndex = idx
                val cur = slots[idx]
                baseDay = cur.day
                baseStart = cur.start
                baseEnd = cur.end
                anchorDay = g.day
                anchorPeriod = g.period
                hitMode = g.mode
                isDragging = true
                false
            }

            is GridGesture.DragMove -> {
                val idx = activeIndex.coerceIn(0, slots.lastIndex)
                val cur = slots[idx]
                val updated = when (hitMode) {
                    ArrangeDragMode.MOVE -> {
                        val duration = baseEnd - baseStart
                        val newDay = (baseDay + (g.day - anchorDay)).coerceIn(1, safeMaxDay)
                        val newStart = (baseStart + (g.period - anchorPeriod))
                            .coerceIn(1, (maxPeriod - duration).coerceAtLeast(1))
                        ArrangeSlot(newDay, newStart, (newStart + duration).coerceAtMost(maxPeriod))
                    }

                    ArrangeDragMode.TOP -> {
                        // 直接按手指当前所在节次对齐上边界，零累计误差
                        val newStart = g.period.coerceIn(1, baseEnd)
                        ArrangeSlot(baseDay, newStart, baseEnd)
                    }

                    ArrangeDragMode.BOTTOM -> {
                        // 直接按手指当前所在节次对齐下边界，零累计误差
                        val newEnd = g.period.coerceIn(baseStart, maxPeriod)
                        ArrangeSlot(baseDay, baseStart, newEnd)
                    }
                }
                if (updated != cur) {
                    slots = slots.toMutableList().also { it[idx] = updated }
                    true
                } else {
                    false
                }
            }

            GridGesture.DragEnd -> {
                isDragging = false
                false
            }
        }
    }

    fun build(): List<CustomCourse> {
        val sorted = selectedWeeks.filter { it in 1..totalWeeks }.sorted()
        if (sorted.isEmpty()) return emptyList()
        val minW = sorted.first()
        val maxW = sorted.last()
        val isFullContiguous = sorted.size == (maxW - minW + 1)
        val isOddContiguous = sorted.size >= 2 && sorted.all { it % 2 == 1 } &&
            sorted == (minW..maxW).filter { it % 2 == 1 }
        val isEvenContiguous = sorted.size >= 2 && sorted.all { it % 2 == 0 } &&
            sorted == (minW..maxW).filter { it % 2 == 0 }
        val customWeeks = if (isFullContiguous || isOddContiguous || isEvenContiguous) emptyList() else sorted
        return slots.map { s ->
            CustomCourse(
                name = name.trim(),
                place = place.trim(),
                teacher = teacher.trim(),
                dayOfWeek = s.day,
                startPeriod = s.start,
                endPeriod = s.end,
                startWeek = minW,
                endWeek = maxW,
                oddOnly = isOddContiguous,
                evenOnly = isEvenContiguous,
                customWeeks = customWeeks,
            )
        }
    }
}

// ---------------------------------------------------------------- 顶部状态条

/** 排课模式下顶替"问候 + 智能卡"的窄条：明示当前处于画布编辑态 */
@Composable
fun ArrangeTopBar(onExit: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(BrandGreen)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(Color(0xFF9AE6B4))
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "画布排课 · 拖色块移动 / 拉上下手柄改连堂",
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "完成 / 退出",
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(Color.White.copy(alpha = 0.20f))
                .clickable(onClick = onExit)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

// ---------------------------------------------------------------- 底部精简表单

@Composable
fun ArrangePanel(
    state: ArrangeState,
    currentWeek: Int,
    periodTimes: List<PeriodTime>,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    val active = state.active
    val safeWeek = currentWeek.coerceIn(1, state.totalWeeks)
    val valid = state.canSave
    val startTime = periodTimes.getOrNull(active.start - 1)?.startText().orEmpty()
    val endTime = periodTimes.getOrNull(active.end - 1)?.endText().orEmpty()
    val range = if (startTime.isNotBlank() && endTime.isNotBlank()) " ($startTime-$endTime)" else ""
    val conflicts = state.conflicts
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val nameFocus = remember { FocusRequester() }
    val placeFocus = remember { FocusRequester() }
    val teacherFocus = remember { FocusRequester() }
    val dismissKeyboard: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            .background(SheetColor)
            .border(1.dp, GlassEdge, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            // 统一合并导航条与软键盘 Inset：键盘收起时让开手势条，键盘弹出时整个表单平滑顶起在键盘上方且不重复留白
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(horizontal = 14.dp)
            .padding(top = 8.dp, bottom = 10.dp)
    ) {
        // 手势条
        Box(
            Modifier
                .width(38.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(InkGray.copy(alpha = 0.28f))
                .align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(8.dp))

        // 表单主体自适应可滚动：正常高度紧贴内容，小屏弹出软键盘时仍能完整查看所有字段，且底部按钮常驻可见
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
        ) {
        // 实时状态：当前时段 + 加时段
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BrandGreen.copy(alpha = 0.08f))
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                Text(
                    "周${ArrangeDayMarks[(active.day - 1).coerceIn(0, 6)]} · 第 ${active.start}-${active.end} 节$range",
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = BrandGreen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(BrandGreen.copy(alpha = 0.10f))
                    .clickable { state.addSlot() }
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Filled.Add, null, tint = BrandGreen, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(3.dp))
                Text(
                    "加时段",
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BrandGreen,
                )
            }
        }

        // 连堂节数快捷切换：一键切 1/2/3/4 节连堂，并用 −/+ 微调任意长度
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                "节数",
                fontSize = 11.sp,
                color = InkGray,
                modifier = Modifier.padding(end = 2.dp),
            )
            QuickSpanPresets.forEach { preset ->
                ArrangeChip(
                    text = "${preset}节",
                    on = active.span == preset,
                ) {
                    state.setActiveSpan(preset)
                }
            }
            Spacer(Modifier.weight(1f))
            // 减一节 / 加一节微调（支持 5 节、6 节等长实验课）
            val canDec = active.span > 1
            val canInc = active.span < state.maxPeriod
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(25.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(GlassControlColor)
                        .clickable(enabled = canDec) { state.adjustActiveSpan(-1) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Remove,
                        contentDescription = "减少一节",
                        tint = if (canDec) InkDark else InkGray.copy(alpha = 0.35f),
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    "${active.span}节",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = BrandGreen,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(26.dp),
                )
                Box(
                    modifier = Modifier
                        .size(25.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(GlassControlColor)
                        .clickable(enabled = canInc) { state.adjustActiveSpan(1) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "增加一节",
                        tint = if (canInc) InkDark else InkGray.copy(alpha = 0.35f),
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }

        // 多时段时给一排可切换/删除的胶囊
        if (state.slots.size > 1) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.slots.forEachIndexed { index, slot ->
                    val on = index == state.activeIndex
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (on) BrandGreen else GlassControlColor)
                            .clickable { state.selectSlot(index) }
                            .padding(start = 8.dp, end = 3.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Text(
                            slot.shortText(),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (on) Color.White else InkMid,
                            maxLines = 1,
                        )
                        Box(
                            Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .clickable { state.removeSlot(index) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                null,
                                tint = if (on) Color.White.copy(alpha = 0.85f) else InkGray,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                    }
                }
            }
        }

        if (conflicts.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFFFF5F5))
                    .border(1.dp, Color(0xFFFED7D7), RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                Text(
                    "⚠ 与《${conflicts.first()}》时间重叠",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = Color(0xFFC53030),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "一键找空位",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFC53030),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { state.findFreeForActive() }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // 课程信息：只有这三项还需要打字
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArrangeField(
                value = state.name,
                onChange = { state.name = it.take(24) },
                placeholder = "课程名称 *",
                focusRequester = nameFocus,
                imeAction = ImeAction.Next,
                onImeAction = { placeFocus.requestFocus() },
                onFocused = { state.showWeekPick = false },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ArrangeField(
                value = state.place,
                onChange = { state.place = it.take(20) },
                placeholder = "教室",
                focusRequester = placeFocus,
                imeAction = ImeAction.Next,
                onImeAction = { teacherFocus.requestFocus() },
                onFocused = { state.showWeekPick = false },
                modifier = Modifier.weight(1f),
            )
            ArrangeField(
                value = state.teacher,
                onChange = { state.teacher = it.take(12) },
                placeholder = "教师",
                focusRequester = teacherFocus,
                imeAction = ImeAction.Done,
                onImeAction = dismissKeyboard,
                onFocused = { state.showWeekPick = false },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(7.dp))

        // 周次：一键仅本周（补课）+ 全周 / 单周 / 双周 + 自选周次展开
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            ArrangeChip(
                text = "仅第${safeWeek}周",
                on = state.isOnlyWeek(safeWeek),
            ) {
                state.selectOnlyWeek(safeWeek)
            }
            ArrangeChip(text = "全周", on = state.isAllWeeks) {
                state.selectAllWeeks()
            }
            ArrangeChip(text = "单周", on = state.isOddWeeks) {
                state.selectOddWeeks()
            }
            ArrangeChip(text = "双周", on = state.isEvenWeeks) {
                state.selectEvenWeeks()
            }
            val customActive = state.showWeekPick ||
                (!state.isAllWeeks && !state.isOddWeeks && !state.isEvenWeeks && !state.isOnlyWeek(safeWeek))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (customActive) BrandGreen.copy(alpha = 0.12f) else GlassControlColor)
                        .clickable {
                            val opening = !state.showWeekPick
                            if (opening) dismissKeyboard()
                            state.showWeekPick = opening
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = state.weeksSummary(),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            state.selectedWeeks.isEmpty() -> Color(0xFFC53030)
                            customActive -> BrandGreen
                            else -> InkMid
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        imageVector = if (state.showWeekPick) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (state.showWeekPick) "收起周次选择" else "展开自选周次",
                        tint = if (customActive) BrandGreen else InkGray,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        if (state.showWeekPick) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (state.selectedWeeks.isEmpty()) "请至少点选 1 个上课周次"
                    else "点选任意周次增删 · 已选 ${state.selectedWeeks.size} 周",
                    fontSize = 10.5.sp,
                    color = if (state.selectedWeeks.isEmpty()) Color(0xFFC53030) else InkGray,
                    modifier = Modifier.weight(1f),
                )
                if (state.selectedWeeks.isNotEmpty()) {
                    Text(
                        text = "清空",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = InkMid,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { state.clearWeeks() }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 108.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                val perRow = 7
                val weeks = (1..state.totalWeeks).toList()
                weeks.chunked(perRow).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        row.forEach { w ->
                            val on = w in state.selectedWeeks
                            val isCurrent = w == safeWeek
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(27.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (on) BrandGreen else GlassControlColor)
                                    .then(
                                        if (!on && isCurrent) Modifier.border(
                                            1.dp,
                                            BrandGreen.copy(alpha = 0.55f),
                                            RoundedCornerShape(7.dp),
                                        ) else Modifier
                                    )
                                    .clickable { state.toggleWeek(w) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$w",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        on -> Color.White
                                        isCurrent -> BrandGreen
                                        else -> InkGray
                                    },
                                )
                            }
                        }
                        repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(5.dp))
                }
            }
        }
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "取消",
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkMid,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassControlColor)
                    .clickable {
                        dismissKeyboard()
                        onCancel()
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (valid) BrandGreen else GlassControlColor)
                    .clickable(enabled = valid) {
                        dismissKeyboard()
                        onSave()
                    }
                    .padding(vertical = 10.dp)
            ) {
                Icon(
                    Icons.Filled.Check,
                    null,
                    tint = if (valid) Color.White else InkGray,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    when {
                        state.name.isBlank() -> "请先填写课程名称"
                        state.selectedWeeks.isEmpty() -> "请先选择上课周次"
                        else -> "排入课表 (${state.slots.joinToString("、") { it.shortText() }})"
                    },
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (valid) Color.White else InkGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ArrangeField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    focusRequester: FocusRequester,
    imeAction: ImeAction,
    onImeAction: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tapInteraction = remember { MutableInteractionSource() }
    Box(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(11.dp))
            // 表单在白色抽屉上：GlassControlColor 是半透明白，压在白底上等于没有边界，
            // 所以输入框改用实心浅灰底 + 略深的描边，让人一眼看出这里可以打字
            .background(if (IsDark) Color.White.copy(alpha = 0.10f) else Color(0xFFF1F5F9))
            .border(1.dp, if (IsDark) GlassEdge else Color(0xFFE2E8F0), RoundedCornerShape(11.dp))
            .clickable(interactionSource = tapInteraction, indication = null) {
                focusRequester.requestFocus()
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(placeholder, fontSize = 12.sp, color = InkGray, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(
                fontSize = 12.sp,
                color = InkDark,
                fontWeight = FontWeight.Medium,
            ),
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            keyboardActions = KeyboardActions(
                onNext = { onImeAction() },
                onDone = { onImeAction() },
            ),
            cursorBrush = SolidColor(BrandGreen),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) onFocused() },
        )
    }
}

@Composable
private fun ArrangeChip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (on) Color.White else InkMid,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (on) BrandGreen else GlassControlColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
    )
}
