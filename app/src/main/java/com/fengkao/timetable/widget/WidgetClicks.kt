package com.fengkao.timetable.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.fengkao.timetable.MainActivity

/**
 * 桌面 Widget 统一深链点击路由：
 * - 课表：开主 App / 开指定课程详情
 * - 洗澡：直达 App 洗澡页
 * - 洗衣：直达洗衣页（含指定订单） / 一键直拉扫码洗衣
 * - 快递：直达快递页 / 一键直弹亮身份码面板
 */
object WidgetClicks {

    const val ACTION_OPEN_COURSE = "com.fengkao.timetable.widget.OPEN_COURSE"
    const val EXTRA_COURSE_KEY = "com.fengkao.timetable.widget.EXTRA_COURSE_KEY"

    const val ACTION_OPEN_SHOWER = "com.fengkao.timetable.widget.OPEN_SHOWER"
    const val ACTION_OPEN_LAUNDRY = "com.fengkao.timetable.widget.OPEN_LAUNDRY"
    const val ACTION_OPEN_LAUNDRY_SCAN = "com.fengkao.timetable.widget.OPEN_LAUNDRY_SCAN"
    const val EXTRA_LAUNDRY_ORDER_ID = "com.fengkao.timetable.widget.EXTRA_LAUNDRY_ORDER_ID"

    const val ACTION_OPEN_PARCEL = "com.fengkao.timetable.widget.OPEN_PARCEL"
    const val ACTION_OPEN_PARCEL_IDENTITY = "com.fengkao.timetable.widget.OPEN_PARCEL_IDENTITY"

    private const val RC_OPEN_APP = 1001
    private const val RC_OPEN_SHOWER = 1002
    private const val RC_OPEN_LAUNDRY = 1003
    private const val RC_OPEN_LAUNDRY_SCAN = 1004
    private const val RC_OPEN_PARCEL = 1005
    private const val RC_OPEN_PARCEL_IDENTITY = 1006
    private const val RC_OPEN_COURSE_BASE = 2000
    private const val RC_OPEN_LAUNDRY_ORDER_BASE = 3000

    private val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            RC_OPEN_APP,
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            FLAGS,
        )

    fun openCourse(context: Context, courseKey: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            RC_OPEN_COURSE_BASE + (courseKey.hashCode().and(0x7FFFFFFF) % 100000),
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_COURSE)
                .putExtra(EXTRA_COURSE_KEY, courseKey)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            FLAGS,
        )

    fun openShower(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            RC_OPEN_SHOWER,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_SHOWER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            FLAGS,
        )

    fun openLaundry(context: Context, orderId: String? = null): PendingIntent {
        val rc = if (orderId.isNullOrBlank()) RC_OPEN_LAUNDRY
        else RC_OPEN_LAUNDRY_ORDER_BASE + (orderId.hashCode().and(0x7FFFFFFF) % 10000)
        return PendingIntent.getActivity(
            context,
            rc,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_LAUNDRY)
                .apply { if (!orderId.isNullOrBlank()) putExtra(EXTRA_LAUNDRY_ORDER_ID, orderId) }
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            FLAGS,
        )
    }

    fun openLaundryScan(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            RC_OPEN_LAUNDRY_SCAN,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_LAUNDRY_SCAN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            FLAGS,
        )

    fun openParcel(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            RC_OPEN_PARCEL,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_PARCEL)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            FLAGS,
        )

    fun openParcelIdentity(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            RC_OPEN_PARCEL_IDENTITY,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_PARCEL_IDENTITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            FLAGS,
        )
}
