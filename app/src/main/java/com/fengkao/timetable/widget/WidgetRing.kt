package com.fengkao.timetable.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils

/**
 * 确定性环形进度位图（非 loading，绝不旋转），供课表与洗衣小组件共用：
 * 轨道 = 主色 16%；弧 = 主色实色，startAngle 165°、sweep = progress×300°、圆头线帽；
 * fullCircle = true 时绘满 360° 闭环。
 */
internal object WidgetRing {
    fun bitmap(
        context: Context,
        color: Int,
        progress: Int,
        sizeDp: Int,
        fullCircle: Boolean = false,
    ): Bitmap {
        val size = (sizeDp * context.resources.displayMetrics.density).toInt().coerceIn(24, 220)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val track = ColorUtils.setAlphaComponent(color, Math.round(255 * 0.16f))
        val stroke = size * 6.5f / 46f
        val pad = stroke / 2f + size * 0.02f
        val rect = RectF(pad, pad, size - pad, size - pad)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
        }
        paint.color = track
        canvas.drawArc(rect, 165f, if (fullCircle) 359.9f else 300f, false, paint)
        paint.color = color
        val sweep = if (fullCircle) 359.9f else progress.coerceIn(0, 100) / 100f * 300f
        if (sweep > 0.5f) {
            canvas.drawArc(rect, 165f, sweep, false, paint)
        }
        return bmp
    }
}
