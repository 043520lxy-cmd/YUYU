package com.fengkao.timetable.notify

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fengkao.timetable.MainActivity
import java.util.Locale

data class BackgroundHealthStatus(
    val notificationGranted: Boolean,
    val exactAlarmGranted: Boolean,
    val batteryOptimizationIgnored: Boolean,
) {
    val allOptimal: Boolean
        get() = notificationGranted && exactAlarmGranted && batteryOptimizationIgnored

    val missingCount: Int
        get() = listOf(notificationGranted, exactAlarmGranted, batteryOptimizationIgnored).count { !it }

    fun summaryLabel(): String = when (missingCount) {
        0 -> "已全部就绪"
        else -> "有 $missingCount 项待开启"
    }
}

data class RomKeepAliveGuide(
    val brandTitle: String,
    val steps: List<String>,
)

/**
 * 统一的本地即时通知健康度检查、系统设置跳转与防休眠闹钟调度辅助。
 *
 * 由于余屿无服务端推送，后台提醒依赖系统闹钟、电池策略放行以及必要时的轻量前台监听；
 * Android 14+（targetSdk 36）默认不授予精确闹钟权限，未放行电池优化时国产 ROM 也会延迟或冻结后台任务。
 */
object BackgroundHealth {

    private const val RC_ALARM_SHOW_APP = 7901

    fun inspect(context: Context): BackgroundHealthStatus = BackgroundHealthStatus(
        notificationGranted = isNotificationGranted(context),
        exactAlarmGranted = isExactAlarmGranted(context),
        batteryOptimizationIgnored = isIgnoringBatteryOptimizations(context),
    )

    fun isNotificationGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun isExactAlarmGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    /**
     * 统一安排可穿透 Doze 的后台唤醒闹钟：
     * - [preferAlarmClock] = true 时（洗衣倒计时、课程备忘录到点提醒），若具备精确闹钟权限优先使用
     *   [AlarmManager.setAlarmClock]，可完全绕过 Doze 9 分钟节流；
     * - [preferAlarmClock] = false 时（学习通周期检查），若具备精确闹钟权限使用
     *   [AlarmManager.setExactAndAllowWhileIdle]，避免在状态栏常驻闹钟图标；
     * - 无精确闹钟权限时自动降级为 [AlarmManager.setAndAllowWhileIdle]，绝不抛出 SecurityException。
     */
    fun scheduleWakeAlarm(
        context: Context,
        triggerAtMillis: Long,
        operation: PendingIntent,
        showIntent: PendingIntent? = null,
        preferAlarmClock: Boolean = false,
    ): Boolean {
        val app = context.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1_000L)
        return runCatching {
            val exact = isExactAlarmGranted(app)
            when {
                exact && preferAlarmClock -> {
                    val info = AlarmManager.AlarmClockInfo(safeTrigger, showIntent ?: defaultShowAppIntent(app))
                    am.setAlarmClock(info, operation)
                }
                exact -> {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, operation)
                }
                else -> {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, operation)
                }
            }
            true
        }.getOrElse {
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, operation)
                true
            }.getOrDefault(false)
        }
    }

    fun openNotificationSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            buildAppDetailsIntent(context)
        }
        startSafely(context, intent, fallback = buildAppDetailsIntent(context))
    }

    fun openExactAlarmSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            buildAppDetailsIntent(context)
        }
        startSafely(context, intent, fallback = buildAppDetailsIntent(context))
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        val listSettings = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        if (!tryStart(context, direct)) {
            startSafely(context, listSettings, fallback = buildAppDetailsIntent(context))
        }
    }

    fun openAppDetailsSettings(context: Context) {
        startSafely(context, buildAppDetailsIntent(context))
    }

    fun buildAppDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    fun currentRomKeepAliveGuide(): RomKeepAliveGuide =
        romKeepAliveGuide(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty())

    /** 纯函数：根据厂商/品牌返回简洁可执行的后台保活指引，便于单元测试。 */
    fun romKeepAliveGuide(manufacturer: String, brand: String = ""): RomKeepAliveGuide {
        val key = "$manufacturer $brand".lowercase(Locale.ROOT)
        return when {
            key.contains("xiaomi") || key.contains("redmi") || key.contains("poco") -> RomKeepAliveGuide(
                brandTitle = "小米 / HyperOS",
                steps = listOf(
                    "进入「应用信息 → 省电策略」，选择「无限制」",
                    "在「应用信息」中开启「自启动」权限",
                    "如需持续接收学习通或洗衣提醒，可在最近任务页下拉锁定余屿",
                ),
            )
            key.contains("oppo") || key.contains("oneplus") || key.contains("realme") -> RomKeepAliveGuide(
                brandTitle = "OPPO / 一加 / ColorOS",
                steps = listOf(
                    "进入「应用信息 → 耗电管理」，开启「允许完全后台行为」与「允许自启动」",
                    "在系统「电池 → 应用耗电管理」中关闭余屿的后台冻结",
                    "如需实时监听，可在最近任务中锁定余屿卡片",
                ),
            )
            key.contains("vivo") || key.contains("iqoo") -> RomKeepAliveGuide(
                brandTitle = "vivo / iQOO / OriginOS",
                steps = listOf(
                    "进入「应用信息 → 电池 → 后台耗电管理」，选择「允许后台高耗电」",
                    "进入「应用信息 → 权限」，开启「自启动」",
                    "确认通知管理中已允许悬浮通知与锁屏通知",
                ),
            )
            key.contains("huawei") || key.contains("honor") -> RomKeepAliveGuide(
                brandTitle = "华为 / 荣耀",
                steps = listOf(
                    "进入「应用信息 → 应用启动管理」，关闭「自动管理」",
                    "在手动管理中开启「允许自启动」与「允许后台活动」",
                    "在「电池优化」中将余屿设为「不允许优化」",
                ),
            )
            key.contains("samsung") -> RomKeepAliveGuide(
                brandTitle = "三星 / One UI",
                steps = listOf(
                    "进入「应用信息 → 电池」，选择「不受限制」",
                    "在「设备维护 → 电池 → 后台使用限制」中将余屿加入「从不自动休眠的应用」",
                ),
            )
            key.contains("meizu") -> RomKeepAliveGuide(
                brandTitle = "魅族 / Flyme",
                steps = listOf(
                    "进入「应用信息 → 权限管理」，允许后台运行与自启动",
                    "在「省电模式」中将余屿设为不受限制",
                ),
            )
            else -> RomKeepAliveGuide(
                brandTitle = "系统后台设置",
                steps = listOf(
                    "在「应用信息 → 电池」中选择「不受限制」",
                    "在「闹钟和提醒」中允许余屿设置精确闹钟",
                    "保持通知权限与悬浮通知开启，避免系统将提醒折叠静默",
                ),
            )
        }
    }

    private fun defaultShowAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            RC_ALARM_SHOW_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = runCatching {
        val target = Intent(intent).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(target)
        true
    }.getOrDefault(false)

    private fun startSafely(context: Context, primary: Intent, fallback: Intent? = null) {
        if (tryStart(context, primary)) return
        if (fallback != null) {
            tryStart(context, fallback)
        }
    }
}
