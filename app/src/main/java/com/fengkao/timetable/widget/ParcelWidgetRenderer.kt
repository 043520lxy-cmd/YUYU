package com.fengkao.timetable.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.fengkao.timetable.R

object ParcelWidgetRenderer {

    fun render(
        context: Context,
        snap: ParcelWidgetSnapshot,
        appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
        interactive: Boolean = true,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_parcel_2x2)

        val (badgeBg, badgeColorRes) = when (snap.phase) {
            ParcelWidgetPhase.PENDING_PICKUP -> R.drawable.w_badge_purple to R.color.w_purple
            ParcelWidgetPhase.DELIVERING -> R.drawable.w_badge_orange to R.color.w_orange
            ParcelWidgetPhase.IN_TRANSIT -> R.drawable.w_badge_blue to R.color.w_blue
            ParcelWidgetPhase.EMPTY -> R.drawable.w_badge_gray to R.color.w_gray
        }
        val badgeColor = ContextCompat.getColor(context, badgeColorRes)

        // Zone 1 · 顶栏
        views.setInt(R.id.parcel_badge, "setBackgroundResource", badgeBg)
        views.setImageViewResource(R.id.parcel_badge_icon, R.drawable.ic_w_parcel)
        views.setInt(R.id.parcel_badge_icon, "setColorFilter", badgeColor)
        views.setTextViewText(R.id.parcel_badge_text, snap.badgeLabel)
        views.setTextColor(R.id.parcel_badge_text, badgeColor)

        val showPager = snap.phase == ParcelWidgetPhase.PENDING_PICKUP && snap.pendingCount > 1
        views.setViewVisibility(R.id.parcel_pager, if (showPager) View.VISIBLE else View.GONE)
        if (showPager) {
            views.setTextViewText(R.id.parcel_pager, "${snap.pageIndex + 1}/${snap.pendingCount} ›")
        }
        val showMeta = !showPager && snap.rightMeta.isNotBlank()
        views.setViewVisibility(R.id.parcel_right_meta, if (showMeta) View.VISIBLE else View.GONE)
        if (showMeta) {
            views.setTextViewText(R.id.parcel_right_meta, snap.rightMeta)
        }

        // Zone 2 · 中部焦点
        views.setTextViewText(R.id.parcel_primary, snap.primaryText)
        views.setTextViewTextSize(R.id.parcel_primary, TypedValue.COMPLEX_UNIT_SP, snap.primarySp)

        views.setTextViewText(R.id.parcel_secondary, snap.secondaryText)
        views.setInt(R.id.parcel_secondary, "setMaxLines", snap.secondaryMaxLines)
        views.setViewVisibility(
            R.id.parcel_secondary,
            if (snap.secondaryText.isBlank()) View.GONE else View.VISIBLE,
        )
        views.setTextColor(
            R.id.parcel_secondary,
            ContextCompat.getColor(
                context,
                if (snap.phase == ParcelWidgetPhase.EMPTY) R.color.w_text3 else R.color.w_text2,
            ),
        )

        views.setTextViewText(R.id.parcel_tertiary, snap.tertiaryText)
        views.setViewVisibility(
            R.id.parcel_tertiary,
            if (snap.tertiaryText.isBlank()) View.GONE else View.VISIBLE,
        )

        // Zone 3 · 底部亮身份码胶囊（待取件实色高对比，其余态柔紫底）
        val purple = ContextCompat.getColor(context, R.color.w_purple)
        val ctaBg = if (snap.solidCta) R.drawable.w_cta_purple else R.drawable.w_cta_purple_soft
        val ctaFg = if (snap.solidCta) Color.WHITE else purple
        views.setInt(R.id.parcel_cta_box, "setBackgroundResource", ctaBg)
        views.setImageViewResource(R.id.parcel_cta_icon, R.drawable.ic_w_qr)
        views.setInt(R.id.parcel_cta_icon, "setColorFilter", ctaFg)
        views.setTextColor(R.id.parcel_cta_text, ctaFg)

        if (interactive) {
            val openParcel = WidgetClicks.openParcel(context)
            views.setOnClickPendingIntent(android.R.id.background, openParcel)
            views.setOnClickPendingIntent(R.id.parcel_body, openParcel)
            views.setOnClickPendingIntent(R.id.parcel_cta_box, WidgetClicks.openParcelIdentity(context))
            if (showPager && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                views.setOnClickPendingIntent(R.id.parcel_pager, nextPagePendingIntent(context, appWidgetId))
            }
        }

        return views
    }

    private fun nextPagePendingIntent(context: Context, appWidgetId: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            7310 + (appWidgetId and 0x3FF),
            Intent(context, WidgetActionReceiver::class.java)
                .setAction(ParcelWidgetProvider.ACTION_NEXT_PARCEL)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
