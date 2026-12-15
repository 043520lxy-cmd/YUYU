package com.fengkao.timetable.widget

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.fengkao.timetable.R

/**
 * 课表 2×2 / 4×2 统一三段骨架渲染器：
 * - 顶栏：语义状态胶囊 + 新余学院多态天气（晴/多云/雨/雪）
 * - 中部：大号倒计时 + 防硬截断课名阶梯 + 教室 / 空态插画
 * - 底栏：全状态补齐锚点胶囊（上课中=进度环；倒计时=预计上课；已下课/结束/无课=下节预告）
 * - 4×2 右栏：今日/明日课程时间轴，启用当前/即将课程浅底胶囊高亮
 */
object WidgetRenderer {

    fun render(
        context: Context,
        medium: Boolean,
        snap: WidgetSnapshot,
        weather: WidgetWeather.Info?,
        widthDp: Int = 0,
        heightDp: Int = 0,
    ): RemoteViews {
        val views = RemoteViews(
            context.packageName,
            if (medium) R.layout.widget_next_class_medium else R.layout.widget_next_class_small,
        )
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            WidgetSizing.cardHeight(widthDp, heightDp, medium)?.let { height ->
                views.setViewLayoutHeight(R.id.widget_card, height.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
            }
        }

        val st = snap.status
        val emptyState = st.tone == WidgetTone.IDLE && st.kind != WidgetStatus.Kind.NO_DATA
        val stl = styleFor(st.tone)
        val strong = context.color(stl.strong)
        val leftWidth = if (medium) (widthDp - 49) * 0.78f / 1.78f else (widthDp - 28).toFloat()
        val contentW = leftWidth.coerceAtLeast(60f) * context.resources.displayMetrics.density

        // ---- Zone 1：状态胶囊 + 多态天气 ----
        views.setTextViewText(R.id.status_label, st.label)
        views.setTextColor(R.id.status_label, strong)
        views.setInt(R.id.label_chip, "setBackgroundResource", stl.badge)
        views.setViewVisibility(R.id.weather_icon, if (weather != null) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.weather_text, if (weather != null) View.VISIBLE else View.GONE)
        if (weather != null) {
            views.setImageViewResource(R.id.weather_icon, WidgetWeather.iconRes(weather.code))
            views.setTextViewText(R.id.weather_text, "${weather.temp}°")
        }

        // ---- Zone 2：倒计时 + 课名 + 教室 / 空状态 ----
        val big = st.bigNumber.orEmpty()
        views.setViewVisibility(R.id.big_row, if (big.isBlank() || emptyState) View.GONE else View.VISIBLE)
        if (big.isNotBlank() && !emptyState) {
            views.setTextViewText(R.id.prefix_text, st.prefix)
            views.setViewVisibility(R.id.prefix_text, if (st.prefix.isNullOrBlank()) View.GONE else View.VISIBLE)
            views.setTextColor(R.id.prefix_text, context.color(R.color.w_text3))
            views.setTextViewText(R.id.big_text, big)
            views.setTextColor(R.id.big_text, context.color(stl.num))
            val bigSp = when {
                big.length <= 2 -> if (medium) 30f else 34f
                big.length == 3 -> if (medium) 25f else 28f
                else -> if (medium) 22f else 25f
            }
            views.setTextViewTextSize(R.id.big_text, TypedValue.COMPLEX_UNIT_SP, bigSp)
            views.setTextViewText(R.id.unit_text, st.unit)
        }

        views.setViewVisibility(R.id.content_course, if (emptyState) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.content_empty, if (emptyState) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.room_line, View.GONE)
        views.setViewVisibility(R.id.sub_row, View.GONE)
        views.setViewVisibility(R.id.celebrate, View.GONE)

        if (emptyState) {
            views.setTextViewText(R.id.empty_title, st.title)
            views.setTextViewText(R.id.rest_text, st.restText ?: "好好休息一下吧")
        } else {
            val baseSp = when {
                st.kind == WidgetStatus.Kind.IN_CLASS || st.kind == WidgetStatus.Kind.COURSE_GAP ->
                    if (medium) 15.5f else 17f
                else -> if (medium) 14.5f else 15.5f
            }
            val (fitTitle, fitSp) = fitCourseTitle(context, st.title, st.titleShort ?: st.title, baseSp, contentW)
            views.setTextViewText(R.id.course_name, fitTitle)
            views.setTextViewTextSize(R.id.course_name, TypedValue.COMPLEX_UNIT_SP, fitSp)
            views.setTextColor(R.id.course_name, context.color(R.color.w_text))

            val room = st.place.orEmpty()
            if (room.isNotBlank()) {
                val roomDisplay = if (st.kind == WidgetStatus.Kind.COURSE_GAP) "刚结束 · $room" else room
                views.setTextViewText(R.id.room_line, roomDisplay)
                views.setViewVisibility(R.id.room_line, View.VISIBLE)
            }

            val sub = st.subTitle.orEmpty()
            if (sub.isNotBlank()) {
                views.setTextViewText(R.id.sub_title, sub)
                views.setViewVisibility(R.id.sub_row, View.VISIBLE)
            }
            if (st.kind == WidgetStatus.Kind.DAY_OVER) {
                views.setViewVisibility(R.id.celebrate, View.VISIBLE)
            }
        }

        // ---- Zone 3：全状态底部锚点胶囊（status_card 与 next_box 互斥，始终锚定在底部） ----
        val showStatusCard = st.kind == WidgetStatus.Kind.IN_CLASS || st.kind == WidgetStatus.Kind.COUNTDOWN
        val nextText = st.nextText.orEmpty()
        val showNextBox = !showStatusCard && (nextText.isNotBlank() || st.kind == WidgetStatus.Kind.NO_DATA)

        views.setViewVisibility(R.id.status_card, if (showStatusCard) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.next_box, if (showNextBox) View.VISIBLE else View.GONE)

        if (showStatusCard) {
            views.setInt(R.id.status_card, "setBackgroundResource", stl.soft)
            views.setTextViewText(R.id.card_label, st.cardLabel.orEmpty())
            views.setTextColor(R.id.card_label, context.color(R.color.w_text3))
            views.setTextViewText(R.id.card_main, st.cardMain.orEmpty())
            views.setTextColor(R.id.card_main, strong)
            val post = st.cardPost.orEmpty()
            views.setTextViewText(R.id.card_post, post)
            views.setViewVisibility(R.id.card_post, if (post.isBlank()) View.GONE else View.VISIBLE)

            if (st.kind == WidgetStatus.Kind.IN_CLASS) {
                views.setViewVisibility(R.id.w_ring, View.VISIBLE)
                views.setViewVisibility(R.id.ring_badge, View.GONE)
                views.setImageViewBitmap(
                    R.id.w_ring,
                    WidgetRing.bitmap(context, strong, st.ringProgress, if (medium) 30 else 32),
                )
                views.setImageViewResource(R.id.ring_icon, R.drawable.i_book_w)
                views.setInt(R.id.ring_icon, "setColorFilter", strong)
            } else {
                views.setViewVisibility(R.id.w_ring, View.GONE)
                views.setViewVisibility(R.id.ring_badge, View.VISIBLE)
                views.setInt(R.id.ring_badge, "setBackgroundResource", stl.badge)
                views.setImageViewResource(R.id.ring_icon, R.drawable.ic_w_clock)
                views.setInt(R.id.ring_icon, "setColorFilter", strong)
            }
        } else if (showNextBox) {
            val boxBg = when (st.kind) {
                WidgetStatus.Kind.COURSE_GAP -> R.drawable.w_soft_purple
                WidgetStatus.Kind.DAY_OVER -> R.drawable.w_soft_orange
                WidgetStatus.Kind.NO_DATA -> R.drawable.w_soft_blue
                else -> R.drawable.w_soft_gray
            }
            val boxLabel = when (st.kind) {
                WidgetStatus.Kind.COURSE_GAP -> "下一节课"
                WidgetStatus.Kind.DAY_OVER -> "明日首课"
                WidgetStatus.Kind.NO_DATA -> "快速开始"
                else -> "下节预告"
            }
            val boxMain = if (st.kind == WidgetStatus.Kind.NO_DATA) {
                st.restText ?: "从教务门户导入课表"
            } else {
                nextText
            }
            views.setInt(R.id.next_box, "setBackgroundResource", boxBg)
            views.setTextViewText(R.id.next_label, boxLabel)
            views.setTextViewText(R.id.next_text, boxMain)
            views.setTextColor(
                R.id.next_text,
                context.color(if (st.kind == WidgetStatus.Kind.NO_DATA) R.color.w_blue else R.color.w_text2),
            )
            views.setInt(
                R.id.next_calendar,
                "setColorFilter",
                if (st.kind == WidgetStatus.Kind.NO_DATA) context.color(R.color.w_blue) else strong,
            )
        }

        // ---- 4×2 右栏：今日 / 明日课程时间轴 ----
        if (medium) {
            val useTomorrow = snap.today.isEmpty() && snap.tomorrow.isNotEmpty()
            val items = if (useTomorrow) snap.tomorrow else snap.today
            views.setTextViewText(
                R.id.right_header,
                when {
                    snap.today.isNotEmpty() -> "今日课程"
                    useTomorrow -> snap.tomorrowLabel
                    st.kind == WidgetStatus.Kind.VACATION -> "假期中"
                    else -> "今日课程"
                },
            )
            views.setTextColor(
                R.id.right_header,
                context.color(if (st.kind == WidgetStatus.Kind.DAY_OVER) R.color.w_orange else R.color.w_text2),
            )
            views.setTextViewText(R.id.count_text, "${items.size} 节")
            if (items.isEmpty()) {
                views.setViewVisibility(R.id.today_rows, View.GONE)
                views.setViewVisibility(R.id.today_empty, View.VISIBLE)
                views.setTextViewText(
                    R.id.today_empty,
                    if (st.kind == WidgetStatus.Kind.VACATION) "暂无课程安排" else "今天没有课程",
                )
            } else {
                views.setViewVisibility(R.id.today_rows, View.VISIBLE)
                views.setViewVisibility(R.id.today_empty, View.GONE)
                bindCourseList(context, views, items, st, useTomorrow, widthDp)
            }
        }

        // ---- 点击路由：整体开 App；课名开课程详情 ----
        views.setOnClickPendingIntent(android.R.id.background, WidgetClicks.openApp(context))
        st.courseKey?.let {
            views.setOnClickPendingIntent(R.id.course_name, WidgetClicks.openCourse(context, it))
        }
        return views
    }

    private fun fitCourseTitle(
        context: Context,
        full: String,
        short: String,
        baseSp: Float,
        contentW: Float,
    ): Pair<String, Float> {
        val fits = { text: String, sp: Float -> WidgetText.width(context, text, sp, true) <= contentW }
        if (fits(full, baseSp)) return full to baseSp
        for (sp in listOf(baseSp - 1f, baseSp - 2f)) {
            if (fits(full, sp)) return full to sp
        }
        if (short != full) {
            for (sp in listOf(baseSp, baseSp - 1f, baseSp - 2f)) {
                if (fits(short, sp)) return short to sp
            }
        }
        val minSp = (baseSp - 2.5f).coerceAtLeast(12.5f)
        return WidgetText.ellipsize(context, full, minSp, contentW, minChars = 4, bold = true) to minSp
    }

    private fun bindCourseList(
        context: Context,
        views: RemoteViews,
        items: List<WidgetCourse>,
        st: WidgetStatus,
        useTomorrow: Boolean,
        widthDp: Int,
    ) {
        val shown = windowAround(items, maxRows = 4)
        val allDone = st.kind == WidgetStatus.Kind.DAY_OVER
        val highlightKey = when {
            useTomorrow || allDone -> null
            st.kind == WidgetStatus.Kind.COURSE_GAP -> items.firstOrNull { it.state == WidgetCourse.UPCOMING }?.key
            else -> st.courseKey
        }
        val hlStyle = styleFor(st.tone)
        val hlColor = context.color(hlStyle.strong)
        val rightCol = ((widthDp - 48).coerceAtLeast(60) / 1.78f) * context.resources.displayMetrics.density
        val nameAvail = (rightCol - dp(context, 72)).coerceAtLeast(dp(context, 44))

        for (i in 0 until 4) {
            val rowId = ROW_IDS[i]
            val c = shown.getOrNull(i)
            if (c == null) {
                views.setViewVisibility(rowId, View.GONE)
                continue
            }
            views.setViewVisibility(rowId, View.VISIBLE)
            val highlighted = c.key == highlightKey
            val finished = allDone || (!highlighted && c.state == WidgetCourse.PAST)

            views.setInt(
                rowId,
                "setBackgroundResource",
                if (highlighted) hlStyle.rowHl else R.drawable.w_row_normal,
            )

            views.setViewVisibility(PLAY_IDS[i], if (highlighted) View.VISIBLE else View.GONE)
            views.setViewVisibility(TRI_IDS[i], if (highlighted) View.VISIBLE else View.GONE)
            views.setViewVisibility(CHECK_IDS[i], if (finished) View.VISIBLE else View.GONE)
            views.setViewVisibility(DOT_IDS[i], if (!highlighted && !finished) View.VISIBLE else View.GONE)
            if (!highlighted && !finished) {
                views.setInt(DOT_IDS[i], "setColorFilter", context.color(DOT_COLORS[i % 4]))
            }
            if (highlighted) {
                views.setInt(PLAY_IDS[i], "setColorFilter", hlColor)
            }

            views.setTextViewText(TIME_IDS[i], c.start.toString())

            var nameText = c.name
            var nameSp = 12f
            if (WidgetText.width(context, nameText, nameSp) > nameAvail) nameSp = 11.5f
            if (WidgetText.width(context, nameText, nameSp) > nameAvail) {
                val short = c.nameShort
                nameText = if (WidgetText.width(context, short, nameSp) <= nameAvail) short
                else WidgetText.ellipsize(context, nameText, nameSp, nameAvail, minChars = 4)
            }
            views.setTextViewText(NAME_IDS[i], nameText)
            views.setTextViewTextSize(NAME_IDS[i], TypedValue.COMPLEX_UNIT_SP, nameSp)

            when {
                highlighted -> {
                    views.setTextColor(TIME_IDS[i], hlColor)
                    views.setTextColor(NAME_IDS[i], hlColor)
                }
                finished -> {
                    views.setTextColor(TIME_IDS[i], context.color(R.color.w_text3))
                    views.setTextColor(NAME_IDS[i], context.color(R.color.w_text3))
                }
                else -> {
                    views.setTextColor(TIME_IDS[i], context.color(R.color.w_text3))
                    views.setTextColor(NAME_IDS[i], context.color(R.color.w_text))
                }
            }
            views.setOnClickPendingIntent(rowId, WidgetClicks.openCourse(context, c.key))
        }
    }

    private fun windowAround(items: List<WidgetCourse>, maxRows: Int): List<WidgetCourse> {
        if (items.size <= maxRows) return items
        val focus = items.indexOfFirst { it.state != WidgetCourse.PAST }
            .let { if (it < 0) items.size - 1 else it }
        val start = (focus - 1).coerceIn(0, items.size - maxRows)
        return items.subList(start, start + maxRows)
    }

    private data class Style(val strong: Int, val soft: Int, val badge: Int, val rowHl: Int, val num: Int)

    private fun styleFor(tone: WidgetTone): Style = when (tone) {
        WidgetTone.NEXT -> Style(R.color.w_orange, R.drawable.w_soft_orange, R.drawable.w_badge_orange, R.drawable.w_row_hl_orange, R.color.w_orange)
        WidgetTone.SOON -> Style(R.color.w_blue, R.drawable.w_soft_blue, R.drawable.w_badge_blue, R.drawable.w_row_hl_blue, R.color.w_blue_num)
        WidgetTone.ACTIVE -> Style(R.color.w_green, R.drawable.w_soft_green, R.drawable.w_badge_green, R.drawable.w_row_hl_green, R.color.w_green)
        WidgetTone.DONE -> Style(R.color.w_purple, R.drawable.w_soft_purple, R.drawable.w_badge_purple, R.drawable.w_row_hl_purple, R.color.w_purple)
        WidgetTone.IDLE -> Style(R.color.w_gray, R.drawable.w_soft_gray, R.drawable.w_badge_gray, R.drawable.w_row_hl_green, R.color.w_gray)
    }

    private val ROW_IDS = intArrayOf(R.id.today_row1, R.id.today_row2, R.id.today_row3, R.id.today_row4)
    private val PLAY_IDS = intArrayOf(R.id.row_play1, R.id.row_play2, R.id.row_play3, R.id.row_play4)
    private val TRI_IDS = intArrayOf(R.id.row_play_tri1, R.id.row_play_tri2, R.id.row_play_tri3, R.id.row_play_tri4)
    private val CHECK_IDS = intArrayOf(R.id.row_check1, R.id.row_check2, R.id.row_check3, R.id.row_check4)
    private val DOT_IDS = intArrayOf(R.id.row_dot1, R.id.row_dot2, R.id.row_dot3, R.id.row_dot4)
    private val TIME_IDS = intArrayOf(R.id.row_time1, R.id.row_time2, R.id.row_time3, R.id.row_time4)
    private val NAME_IDS = intArrayOf(R.id.row_name1, R.id.row_name2, R.id.row_name3, R.id.row_name4)
    private val DOT_COLORS = intArrayOf(R.color.w_dot0, R.color.w_dot1, R.color.w_dot2, R.color.w_dot3)

    private fun Context.color(id: Int): Int = ContextCompat.getColor(this, id)
    private fun dp(context: Context, v: Int): Float = v * context.resources.displayMetrics.density
}
