package com.fengkao.timetable.ui.profile

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fengkao.timetable.data.xuexitong.XuexitongNoticeScheduler
import com.fengkao.timetable.data.xuexitong.XuexitongPollPolicy
import com.fengkao.timetable.notify.BackgroundHealth
import com.fengkao.timetable.ui.laundry.LaundryUiState
import com.fengkao.timetable.ui.laundry.LaundryViewModel
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.xuexitong.XuexitongUiState
import com.fengkao.timetable.ui.xuexitong.XuexitongViewModel

@Composable
internal fun NotificationHealthPage(
    laundry: LaundryUiState,
    laundryModel: LaundryViewModel,
    xuexitong: XuexitongUiState,
    xuexitongModel: XuexitongViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var health by remember { mutableStateOf(BackgroundHealth.inspect(context)) }
    val guide = remember { BackgroundHealth.currentRomKeepAliveGuide() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        health = BackgroundHealth.inspect(context)
        if (!granted) {
            BackgroundHealth.openNotificationSettings(context)
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                health = BackgroundHealth.inspect(context)
                xuexitongModel.reloadLocalPrefs()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SettingsHint(
        if (health.allOptimal) {
            "系统通知、精确闹钟与电池后台放行均已就绪，洗衣、学习通与课程备忘录提醒可正常在后台触发。"
        } else {
            "余屿采用纯本地提醒（无服务端推送），锁屏后能否及时弹出依赖下方系统权限；请逐项开启以避免切回 App 才收到通知。"
        },
    )

    SettingsSection("系统权限检查") {
        SettingsItem(
            title = "通知权限",
            icon = Icons.Outlined.NotificationsActive,
            subtitle = "允许学习通、洗衣完成与课程备忘录弹出系统横幅通知",
            value = if (health.notificationGranted) "已开启" else "去开启",
            valueColor = if (health.notificationGranted) BrandGreen else DangerFg,
            divider = true,
        ) {
            if (!health.notificationGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                BackgroundHealth.openNotificationSettings(context)
            }
        }
        SettingsItem(
            title = "精确闹钟权限",
            icon = Icons.Outlined.Alarm,
            subtitle = "保障洗衣倒计时与课程备忘录到点准时唤醒，不被 Doze 延迟",
            value = if (health.exactAlarmGranted) "已开启" else "去开启",
            valueColor = if (health.exactAlarmGranted) BrandGreen else DangerFg,
            divider = true,
        ) {
            BackgroundHealth.openExactAlarmSettings(context)
        }
        SettingsItem(
            title = "忽略电池优化",
            icon = Icons.Outlined.BatteryChargingFull,
            subtitle = "防止系统在息屏后冻结后台网络与学习通、洗衣查单任务",
            value = if (health.batteryOptimizationIgnored) "已放行" else "去开启",
            valueColor = if (health.batteryOptimizationIgnored) BrandGreen else DangerFg,
        ) {
            BackgroundHealth.openBatteryOptimizationSettings(context)
        }
    }

    val laundryPrefs = laundry.reminderPrefs
    val xuexitongReady = xuexitong.loggedIn && !xuexitong.sessionExpired
    SettingsSection("即时通知策略") {
        SettingsSwitchItem(
            title = "洗衣实时进度监听",
            icon = Icons.Outlined.LocalLaundryService,
            subtitle = "洗护进行中显示静音倒计时通知，防止息屏休眠并在完成后及时提醒；洗完自动关闭",
            checked = laundryPrefs.liveMonitorEnabled,
            onChange = { laundryModel.updateReminderPrefs(laundryPrefs.copy(liveMonitorEnabled = it)) },
            divider = true,
        )
        SettingsSwitchItem(
            title = "学习通极速监听（每 ${XuexitongPollPolicy.FAST_POLL_MINUTES} 分钟）",
            icon = Icons.Outlined.Bolt,
            subtitle = if (xuexitongReady) {
                "显示静音常驻状态提示，每 ${XuexitongPollPolicy.FAST_POLL_MINUTES} 分钟检查新通知；关闭时按每 ${XuexitongNoticeScheduler.PERIOD_MINUTES} 分钟后台双通道检查"
            } else {
                "请先在「学习通账户」中登录后开启"
            },
            checked = xuexitong.fastPollEnabled,
            enabled = xuexitongReady,
            onChange = xuexitongModel::setFastPollEnabled,
            divider = xuexitong.fastPollEnabled,
        )
        if (xuexitong.fastPollEnabled) {
            SettingsSwitchItem(
                title = "学习通夜间静默",
                icon = Icons.Outlined.Bedtime,
                subtitle = "23:30–07:00 暂停高频轮询，次日 07:00 自动恢复",
                checked = xuexitong.quietHoursEnabled,
                onChange = xuexitongModel::setQuietHoursEnabled,
            )
        }
    }

    SettingsSection("${guide.brandTitle} 后台设置建议") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            guide.steps.forEachIndexed { index, step ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "${index + 1}.",
                        color = BrandGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        step,
                        color = InkDark,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                }
            }
        }
        SettingsDivider()
        SettingsItem(
            title = "打开系统应用信息",
            icon = Icons.Outlined.Tune,
            subtitle = "可在此开启自启动、调整省电策略与通知横幅样式",
        ) {
            BackgroundHealth.openAppDetailsSettings(context)
        }
    }

    SettingsHint(
        "提示：学习通通知渠道已升级为高优先级横幅提醒；若此前手动关闭过悬浮通知，可在「通知权限 → 学习通通知」中确认开启。",
    )
}
