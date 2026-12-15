package com.fengkao.timetable.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.fengkao.timetable.R

object LaundryWidgetRenderer {

    fun render(
        context: Context,
        snap: LaundryWidgetSnapshot,
        interactive: Boolean = true,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_laundry_2x2)

        val (badgeBg, badgeColorRes, badgeIcon) = when (snap.phase) {
            LaundryWidgetPhase.RUNNING, LaundryWidgetPhase.IDLE ->
                Triple(R.drawable.w_badge_blue, R.color.w_blue, R.drawable.ic_w_laundry)
            LaundryWidgetPhase.ALMOST_DONE ->
                Triple(R.drawable.w_badge_orange, R.color.w_orange, R.drawable.ic_w_laundry)
            LaundryWidgetPhase.DONE ->
                Triple(R.drawable.w_badge_green, R.color.w_green, R.drawable.ic_w_check)
            LaundryWidgetPhase.UNLOGGED ->
                Triple(R.drawable.w_badge_gray, R.color.w_gray, R.drawable.ic_w_laundry)
        }
        val badgeColor = ContextCompat.getColor(context, badgeColorRes)

        // Zone 1 · 顶栏
        views.setInt(R.id.laundry_badge, "setBackgroundResource", badgeBg)
        views.setImageViewResource(R.id.laundry_badge_icon, badgeIcon)
        views.setInt(R.id.laundry_badge_icon, "setColorFilter", badgeColor)
        views.setTextViewText(R.id.laundry_badge_text, snap.badgeLabel)
        views.setTextColor(R.id.laundry_badge_text, badgeColor)

        val showExtra = snap.extraRunningCount > 0
        views.setViewVisibility(R.id.laundry_extra_chip, if (showExtra) View.VISIBLE else View.GONE)
        if (showExtra) {
            views.setTextViewText(R.id.laundry_extra_chip, "+${snap.extraRunningCount} 台")
        }
        val showMeta = !showExtra && snap.rightMeta.isNotBlank()
        views.setViewVisibility(R.id.laundry_right_meta, if (showMeta) View.VISIBLE else View.GONE)
        if (showMeta) {
            views.setTextViewText(R.id.laundry_right_meta, snap.rightMeta)
        }

        // Zone 2 · 中部焦点
        val bigNum = snap.bigNumber
        val hasBig = !bigNum.isNullOrBlank()
        views.setViewVisibility(R.id.laundry_big_row, if (hasBig) View.VISIBLE else View.GONE)
        if (hasBig) {
            views.setTextViewText(R.id.laundry_big_number, bigNum)
            val bigSp = if (bigNum.length >= 3) 28f else 34f
            views.setTextViewTextSize(R.id.laundry_big_number, TypedValue.COMPLEX_UNIT_SP, bigSp)
            views.setTextViewText(R.id.laundry_big_unit, snap.bigUnit.orEmpty())
        }

        views.setTextViewText(R.id.laundry_primary, snap.primaryText)
        views.setTextViewTextSize(
            R.id.laundry_primary,
            TypedValue.COMPLEX_UNIT_SP,
            when (snap.phase) {
                LaundryWidgetPhase.RUNNING -> 13.5f
                LaundryWidgetPhase.ALMOST_DONE -> 16.5f
                else -> 15.5f
            },
        )
        views.setTextColor(
            R.id.laundry_primary,
            ContextCompat.getColor(
                context,
                if (snap.phase == LaundryWidgetPhase.ALMOST_DONE) R.color.w_orange else R.color.w_text,
            ),
        )

        views.setTextViewText(R.id.laundry_secondary, snap.secondaryText)
        views.setViewVisibility(
            R.id.laundry_secondary,
            if (snap.secondaryText.isBlank()) View.GONE else View.VISIBLE,
        )

        views.setTextViewText(R.id.laundry_tertiary, snap.tertiaryText)
        views.setViewVisibility(
            R.id.laundry_tertiary,
            if (snap.tertiaryText.isBlank()) View.GONE else View.VISIBLE,
        )
        views.setTextColor(
            R.id.laundry_tertiary,
            ContextCompat.getColor(
                context,
                if (snap.phase == LaundryWidgetPhase.DONE) R.color.w_green else R.color.w_text3,
            ),
        )

        // Zone 3 · 底部锚点胶囊
        val showProgress = snap.phase == LaundryWidgetPhase.RUNNING || snap.phase == LaundryWidgetPhase.ALMOST_DONE
        views.setViewVisibility(R.id.laundry_progress_bar, if (showProgress) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.laundry_cta_box, if (showProgress) View.GONE else View.VISIBLE)

        if (showProgress) {
            val isAlmost = snap.phase == LaundryWidgetPhase.ALMOST_DONE
            val ringColor = ContextCompat.getColor(context, if (isAlmost) R.color.w_orange else R.color.w_blue)
            views.setInt(
                R.id.laundry_progress_bar,
                "setBackgroundResource",
                if (isAlmost) R.drawable.w_soft_orange else R.drawable.w_soft_blue,
            )
            views.setTextViewText(R.id.laundry_progress_label, snap.progressLabel)
            views.setTextViewText(R.id.laundry_progress_main, snap.progressMain)
            views.setTextColor(R.id.laundry_progress_main, ringColor)
            views.setImageViewBitmap(
                R.id.laundry_ring,
                WidgetRing.bitmap(context, ringColor, snap.ringProgress, 32),
            )
            views.setImageViewResource(R.id.laundry_ring_icon, R.drawable.ic_w_laundry)
            views.setInt(R.id.laundry_ring_icon, "setColorFilter", ringColor)
        } else {
            when (snap.phase) {
                LaundryWidgetPhase.DONE -> {
                    views.setInt(R.id.laundry_cta_box, "setBackgroundResource", R.drawable.w_cta_green)
                    views.setViewVisibility(R.id.laundry_cta_icon, View.VISIBLE)
                    views.setImageViewResource(R.id.laundry_cta_icon, R.drawable.ic_w_check)
                    views.setInt(R.id.laundry_cta_icon, "setColorFilter", Color.WHITE)
                    views.setTextColor(R.id.laundry_cta_text, Color.WHITE)
                }
                LaundryWidgetPhase.IDLE -> {
                    views.setInt(R.id.laundry_cta_box, "setBackgroundResource", R.drawable.w_cta_blue)
                    views.setViewVisibility(R.id.laundry_cta_icon, View.VISIBLE)
                    views.setImageViewResource(R.id.laundry_cta_icon, R.drawable.ic_w_scan)
                    views.setInt(R.id.laundry_cta_icon, "setColorFilter", Color.WHITE)
                    views.setTextColor(R.id.laundry_cta_text, Color.WHITE)
                }
                else -> {
                    val blue = ContextCompat.getColor(context, R.color.w_blue)
                    views.setInt(R.id.laundry_cta_box, "setBackgroundResource", R.drawable.w_cta_blue_soft)
                    views.setViewVisibility(R.id.laundry_cta_icon, View.GONE)
                    views.setTextColor(R.id.laundry_cta_text, blue)
                }
            }
            views.setTextViewText(R.id.laundry_cta_text, snap.ctaLabel)
        }

        if (interactive) {
            val openOrderIntent = WidgetClicks.openLaundry(context, snap.targetOrderId)
            views.setOnClickPendingIntent(android.R.id.background, openOrderIntent)
            views.setOnClickPendingIntent(R.id.laundry_body, openOrderIntent)
            when (snap.phase) {
                LaundryWidgetPhase.IDLE ->
                    views.setOnClickPendingIntent(R.id.laundry_cta_box, WidgetClicks.openLaundryScan(context))
                LaundryWidgetPhase.DONE -> {
                    val orderId = snap.targetOrderId
                    val dismissPi = if (!orderId.isNullOrBlank()) {
                        dismissPendingIntent(context, orderId)
                    } else {
                        openOrderIntent
                    }
                    views.setOnClickPendingIntent(R.id.laundry_cta_box, dismissPi)
                }
                else ->
                    views.setOnClickPendingIntent(R.id.laundry_cta_box, openOrderIntent)
            }
        }

        return views
    }

    private fun dismissPendingIntent(context: Context, orderId: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            7410 + (orderId.hashCode().and(0x3FF)),
            Intent(context, WidgetActionReceiver::class.java)
                .setAction(LaundryWidgetProvider.ACTION_DISMISS_DONE)
                .putExtra(LaundryWidgetProvider.EXTRA_ORDER_ID, orderId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
