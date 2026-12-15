package com.fengkao.timetable.ui.parcel

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.rounded.AllInbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fengkao.timetable.data.parcel.EcommerceSessionPlatform
import com.fengkao.timetable.data.parcel.IdentityCodePrefs
import com.fengkao.timetable.data.parcel.IdentityPlatform
import com.fengkao.timetable.data.parcel.ParcelAccount
import com.fengkao.timetable.data.parcel.ParcelRefreshTime
import com.fengkao.timetable.data.parcel.ParcelSyncLog
import com.fengkao.timetable.data.parcel.SyncOutcome
import com.fengkao.timetable.data.parcel.XiaomiExpressProvider
import java.time.LocalTime
import com.fengkao.timetable.ui.profile.DangerFg
import com.fengkao.timetable.ui.profile.SettingsDivider
import com.fengkao.timetable.ui.profile.SettingsHint
import com.fengkao.timetable.ui.profile.SettingsItem
import com.fengkao.timetable.ui.profile.SettingsSection
import com.fengkao.timetable.ui.profile.SettingsTheme
import com.fengkao.timetable.ui.profile.SettingsValue
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.BrandGreenSoft
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.SageBg
import com.fengkao.timetable.ui.water.ServiceIconBadge
import com.fengkao.timetable.ui.water.ServiceTone
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle

private sealed interface ParcelSettingsSheet {
    data object Xiaomi : ParcelSettingsSheet
    data class Ecommerce(val platform: EcommerceSessionPlatform) : ParcelSettingsSheet
    data object AutoRefreshSchedule : ParcelSettingsSheet
    data object IdentitySettings : ParcelSettingsSheet
    data object StationAliases : ParcelSettingsSheet
    data object SyncLogs : ParcelSettingsSheet
}

/**
 * 快递设置页（三段式轻量化分组架构）：
 * - 第一组：平台账号（首屏核心：小米智能助理、淘宝/天猫、京东、拼多多 + 立即同步包裹）；
 * - 第二组：提醒与偏好（到站自动提醒、定时自动刷新、身份码与亮码设置、自定义驿站名称）；
 * - 第三组：高级与排查（防重复同步名单、同步日志）；
 * - 底部背书：100% 本地优先隐私说明。
 */
@Composable
fun ParcelAccountsScreen(
    state: ParcelUiState,
    onToggleBackgroundSync: (Boolean) -> Unit,
    onAddAutoRefreshTime: (Int, Int) -> Unit,
    onRemoveAutoRefreshTime: (ParcelRefreshTime) -> Unit,
    onResetAutoRefreshTimes: () -> Unit,
    onOpenXiaomiLogin: () -> Unit,
    onOpenXiaomiBindPhone: () -> Unit,
    onRefreshXiaomiPhones: () -> Unit,
    onUnbindXiaomiPhone: (String) -> Unit,
    onLogoutXiaomi: () -> Unit,
    onOpenEcommerceLogin: (EcommerceSessionPlatform) -> Unit,
    onToggleEcommerceEnabled: (EcommerceSessionPlatform, Boolean) -> Unit,
    onLogoutEcommerce: (EcommerceSessionPlatform) -> Unit,
    onOpenPddGuide: () -> Unit,
    onLogoutPlatform: (IdentityPlatform) -> Unit,
    onReorderIdentityPlatforms: (List<IdentityPlatform>) -> Unit,
    onToggleIdentityVisibility: (IdentityPlatform) -> Unit,
    onSetAutoBrighten: (Boolean) -> Unit,
    onSetDirectJumpApp: (Boolean) -> Unit,
    onSaveAlias: (String, String) -> Unit,
    onRemoveAlias: (String) -> Unit,
    onSyncNow: () -> Unit,
    onClearLogs: () -> Unit,
    onResetManualPickups: () -> Unit = {},
) {
    var activeSheet by remember { mutableStateOf<ParcelSettingsSheet?>(null) }
    var showAddRefreshTimeDialog by rememberSaveable { mutableStateOf(false) }
    var showAddAliasDialog by rememberSaveable { mutableStateOf(false) }
    var confirmSyncNow by remember { mutableStateOf(false) }
    var confirmLogoutTarget by remember { mutableStateOf<IdentityPlatform?>(null) }
    var confirmXiaomiLogout by remember { mutableStateOf(false) }
    var confirmEcommerceLogout by remember { mutableStateOf<EcommerceSessionPlatform?>(null) }
    var confirmResetManualPickups by remember { mutableStateOf(false) }

    val xiaomiAccount = state.xiaomiAccount
    val xiaomiConnected = xiaomiAccount != null && !xiaomiAccount.sessionExpired
    val anySyncBound = state.hasAnyConfiguredSyncAccount

    SettingsTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 116.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // 第一组：平台账号（首屏核心）
            Column {
                ExpressSettingsGroupTitle("平台账号")
                ExpressSettingsCard {
                    val (xiaomiStatus, xiaomiTone) = xiaomiStatusOf(xiaomiAccount)
                    val xiaomiSubtitle = when {
                        xiaomiConnected && state.xiaomiPhones.isNotEmpty() ->
                            "${xiaomiAccount.displayName} · 已绑 ${state.xiaomiPhones.size} 个手机号"
                        xiaomiConnected -> xiaomiAccount.displayName
                        xiaomiAccount?.sessionExpired == true -> "登录态已失效，点击重新扫码登录"
                        else -> "按收件手机号聚合全网在途物流"
                    }
                    ParcelAccountListRow(
                        title = "小米智能助理",
                        subtitle = xiaomiSubtitle,
                        badgeIcon = Icons.Rounded.AllInbox,
                        badgeTone = ServiceTone.Blue,
                        statusLabel = xiaomiStatus,
                        statusTone = xiaomiTone,
                        divider = true,
                        onClick = { activeSheet = ParcelSettingsSheet.Xiaomi },
                    )

                    val ecommerceOrder = listOf(
                        EcommerceSessionPlatform.TAOBAO,
                        EcommerceSessionPlatform.JD,
                        EcommerceSessionPlatform.PDD,
                    )
                    ecommerceOrder.forEach { platform ->
                        val account = state.ecommerceAccounts[platform]
                        val (statusLabel, statusTone) = ecommerceStatusOf(account)
                        ParcelAccountListRow(
                            title = platform.accountTitle,
                            subtitle = ecommerceRowSubtitle(platform, account),
                            brand = platform.parcelBrand,
                            statusLabel = statusLabel,
                            statusTone = statusTone,
                            divider = true,
                            onClick = { activeSheet = ParcelSettingsSheet.Ecommerce(platform) },
                        )
                    }

                    // 紧跟账号列表底部的「立即同步包裹」行
                    val (syncSummary, syncSummaryColor) = formatLastSyncValue(state)
                    SyncNowSettingsRow(
                        isSyncing = state.isSyncing,
                        statusText = syncSummary,
                        statusColor = syncSummaryColor,
                        onClick = { confirmSyncNow = true },
                    )
                }
            }

            // 第二组：提醒与偏好
            Column {
                ExpressSettingsGroupTitle("提醒与偏好")
                ExpressSettingsCard {
                    ExpressSettingsSwitchRow(
                        icon = Icons.Outlined.NotificationsNone,
                        title = "到站自动提醒",
                        subtitle = null,
                        checked = anySyncBound && state.backgroundSyncEnabled,
                        enabled = anySyncBound,
                        onCheckedChange = onToggleBackgroundSync,
                        divider = true,
                    )
                    val schedulePreview = if (state.autoRefreshTimes.isEmpty()) {
                        "未设置刷新时段，点击添加"
                    } else {
                        state.autoRefreshTimes.joinToString(" · ") { it.format() }
                    }
                    ExpressSettingsActionRow(
                        icon = Icons.Outlined.Schedule,
                        title = "定时自动刷新",
                        subtitle = schedulePreview,
                        value = if (state.autoRefreshTimes.isEmpty()) "未设置" else "${state.autoRefreshTimes.size} 个时段",
                        divider = true,
                        onClick = { activeSheet = ParcelSettingsSheet.AutoRefreshSchedule },
                    )
                    ExpressSettingsActionRow(
                        icon = Icons.Outlined.QrCode2,
                        title = "身份码与亮码设置",
                        subtitle = "管理自动提亮、默认跳转与平台登录态",
                        value = "${IdentityPlatform.entries.size} 个平台",
                        divider = true,
                        onClick = { activeSheet = ParcelSettingsSheet.IdentitySettings },
                    )
                    ExpressSettingsActionRow(
                        icon = Icons.Outlined.LocationOn,
                        title = "自定义驿站名称",
                        subtitle = null,
                        value = if (state.stationAliases.isEmpty()) "未设置" else "${state.stationAliases.size} 条",
                        divider = false,
                        onClick = { activeSheet = ParcelSettingsSheet.StationAliases },
                    )
                }
            }

            // 第三组：高级与排查
            Column {
                ExpressSettingsGroupTitle("高级与排查")
                ExpressSettingsCard {
                    ExpressSettingsActionRow(
                        icon = Icons.Outlined.Block,
                        title = "防重复同步名单",
                        subtitle = "已手动忽略或标记取走的异常单号",
                        value = if (state.manualPickupMarkCount > 0) "${state.manualPickupMarkCount} 条" else "无",
                        enabled = !state.isSyncing,
                        divider = true,
                        onClick = { confirmResetManualPickups = true },
                    )
                    ExpressSettingsActionRow(
                        icon = Icons.Outlined.Description,
                        title = "同步日志",
                        subtitle = null,
                        value = "最近 ${state.syncLogs.size} 条",
                        divider = false,
                        onClick = { activeSheet = ParcelSettingsSheet.SyncLogs },
                    )
                }
            }

            // 底部本地优先信任背书
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Outlined.VerifiedUser,
                    contentDescription = null,
                    tint = InkMid,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(15.dp),
                )
                Text(
                    text = "100% 本地优先：所有单号、取件码与登录态仅保存在本机，绝不上传第三方服务器。",
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = InkGray,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 各二级管理 BottomSheet
        activeSheet?.let { sheet ->
            key(sheet) {
                when (sheet) {
                    ParcelSettingsSheet.Xiaomi -> XiaomiAccountManageSheet(
                        account = state.xiaomiAccount,
                        phones = state.xiaomiPhones,
                        phoneBusy = state.xiaomiPhoneRefreshing,
                        onOpenLogin = {
                            activeSheet = null
                            onOpenXiaomiLogin()
                        },
                        onOpenBindPhone = {
                            activeSheet = null
                            onOpenXiaomiBindPhone()
                        },
                        onRefreshPhones = onRefreshXiaomiPhones,
                        onUnbindPhone = onUnbindXiaomiPhone,
                        onRequestLogout = { confirmXiaomiLogout = true },
                        onDismiss = { activeSheet = null },
                    )

                    is ParcelSettingsSheet.Ecommerce -> EcommerceAccountManageSheet(
                        platform = sheet.platform,
                        account = state.ecommerceAccounts[sheet.platform],
                        onToggleEnabled = { enabled -> onToggleEcommerceEnabled(sheet.platform, enabled) },
                        onOpenLogin = {
                            activeSheet = null
                            onOpenEcommerceLogin(sheet.platform)
                        },
                        onOpenPddGuide = {
                            activeSheet = null
                            onOpenPddGuide()
                        },
                        onRequestLogout = { confirmEcommerceLogout = sheet.platform },
                        onDismiss = { activeSheet = null },
                    )

                    ParcelSettingsSheet.AutoRefreshSchedule -> AutoRefreshScheduleSheet(
                        times = state.autoRefreshTimes,
                        onRemoveTime = onRemoveAutoRefreshTime,
                        onRequestAddTime = { showAddRefreshTimeDialog = true },
                        onResetDefaults = onResetAutoRefreshTimes,
                        onDismiss = { activeSheet = null },
                    )

                    ParcelSettingsSheet.IdentitySettings -> IdentitySettingsManageSheet(
                        prefs = state.identityPrefs,
                        onSetDirectJumpApp = onSetDirectJumpApp,
                        onSetAutoBrighten = onSetAutoBrighten,
                        onReorderPlatforms = onReorderIdentityPlatforms,
                        onToggleVisibility = onToggleIdentityVisibility,
                        onRequestClearPlatform = { confirmLogoutTarget = it },
                        onDismiss = { activeSheet = null },
                    )

                    ParcelSettingsSheet.StationAliases -> StationAliasesSheet(
                        aliases = state.stationAliases,
                        onRemoveAlias = onRemoveAlias,
                        onRequestAddAlias = { showAddAliasDialog = true },
                        onDismiss = { activeSheet = null },
                    )

                    ParcelSettingsSheet.SyncLogs -> SyncLogsSheet(
                        logs = state.syncLogs,
                        onClearLogs = onClearLogs,
                        onDismiss = { activeSheet = null },
                    )
                }
            }
        }

        // 弹窗：确认是否立即同步包裹
        if (confirmSyncNow) {
            AlertDialog(
                onDismissRequest = { confirmSyncNow = false },
                title = { Text("立即同步包裹", fontWeight = FontWeight.Bold, color = InkDark) },
                text = {
                    Text(
                        text = "是否立即同步所有已连接平台的最新快递与订单状态？",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = InkMid,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmSyncNow = false
                            onSyncNow()
                        },
                    ) {
                        Text("立即同步", color = ParcelPrimaryInk, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmSyncNow = false }) {
                        Text("取消", color = InkMid)
                    }
                },
                containerColor = CardWhite,
            )
        }

        // 弹窗：添加自定义自动刷新时间点
        if (showAddRefreshTimeDialog) {
            AddAutoRefreshTimeDialog(
                existingTimes = state.autoRefreshTimes,
                onConfirm = { hour, minute ->
                    onAddAutoRefreshTime(hour, minute)
                    showAddRefreshTimeDialog = false
                },
                onDismiss = { showAddRefreshTimeDialog = false },
            )
        }

        // 弹窗：新增自定义驿站名称
        if (showAddAliasDialog) {
            AddStationAliasDialog(
                onSave = { raw, target ->
                    onSaveAlias(raw, target)
                    showAddAliasDialog = false
                },
                onDismiss = { showAddAliasDialog = false },
            )
        }

        // 弹窗：确认清除身份码平台独立登录态
        confirmLogoutTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { confirmLogoutTarget = null },
                title = { Text("清除「${target.shortLabel}」登录态", fontWeight = FontWeight.Bold, color = InkDark) },
                text = {
                    Text(
                        text = "将仅清除「${target.shortLabel}」所属站点域名下的 Cookie 与 WebStorage，不影响其他平台登录态。",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = InkMid,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val platform = target
                            confirmLogoutTarget = null
                            onLogoutPlatform(platform)
                        },
                    ) {
                        Text("确认清除", color = DangerFg, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmLogoutTarget = null }) {
                        Text("取消", color = InkMid)
                    }
                },
                containerColor = CardWhite,
            )
        }

        // 弹窗：确认重置防重复同步名单
        if (confirmResetManualPickups) {
            AlertDialog(
                onDismissRequest = { confirmResetManualPickups = false },
                title = { Text("清空防重复同步名单", fontWeight = FontWeight.Bold, color = InkDark) },
                text = {
                    val countDesc = if (state.manualPickupMarkCount > 0) {
                        "当前名单中有 ${state.manualPickupMarkCount} 条已屏蔽单号。"
                    } else {
                        "当前防重复同步名单为空。"
                    }
                    Text(
                        text = "${countDesc}手动标记已取并删除的包裹会加入此名单，防止下次同步重新出现。清空后将立即重新同步，使仍在途或待取的订单重新拉回（不影响登录态）。",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = InkMid,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmResetManualPickups = false
                            onResetManualPickups()
                        },
                    ) {
                        Text("清空并同步", color = ParcelPrimaryInk, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmResetManualPickups = false }) {
                        Text("取消", color = InkMid)
                    }
                },
                containerColor = CardWhite,
            )
        }

        // 弹窗：确认退出小米智能助理
        if (confirmXiaomiLogout) {
            AlertDialog(
                onDismissRequest = { confirmXiaomiLogout = false },
                title = { Text("退出小米智能助理", fontWeight = FontWeight.Bold, color = InkDark) },
                text = {
                    Text(
                        text = "将清除本机加密保存的小米智能助理令牌与关联手机号，并停止后台自动物流轮询（已入库的包裹卡片仍会保留）。",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = InkMid,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmXiaomiLogout = false
                            activeSheet = null
                            onLogoutXiaomi()
                        },
                    ) {
                        Text("确认退出", color = DangerFg, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmXiaomiLogout = false }) {
                        Text("取消", color = InkMid)
                    }
                },
                containerColor = CardWhite,
            )
        }

        // 弹窗：确认退出电商平台独立会话
        confirmEcommerceLogout?.let { platform ->
            AlertDialog(
                onDismissRequest = { confirmEcommerceLogout = null },
                title = { Text("退出${platform.accountTitle}", fontWeight = FontWeight.Bold, color = InkDark) },
                text = {
                    Text(
                        text = "将清除「${platform.accountTitle}」的本地加密同步会话（已入库的包裹与订单记录仍会保留，不影响其他平台）。",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = InkMid,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val target = platform
                            confirmEcommerceLogout = null
                            activeSheet = null
                            onLogoutEcommerce(target)
                        },
                    ) {
                        Text("确认退出", color = DangerFg, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmEcommerceLogout = null }) {
                        Text("取消", color = InkMid)
                    }
                },
                containerColor = CardWhite,
            )
        }
    }
}

/**
 * 「我的 → 快递账户」二级账号管理页：
 * 直接展示淘宝/天猫、京东、拼多多、小米智能助理等平台账号，复用快递设置页的完整登录/解绑/同步交互。
 */
@Composable
fun ParcelPlatformAccountsPage(
    state: ParcelUiState,
    model: ParcelViewModel,
) {
    var activeSheet by remember { mutableStateOf<ParcelSettingsSheet?>(null) }
    var confirmSyncNow by remember { mutableStateOf(false) }
    var confirmXiaomiLogout by remember { mutableStateOf(false) }
    var confirmEcommerceLogout by remember { mutableStateOf<EcommerceSessionPlatform?>(null) }

    val xiaomiAccount = state.xiaomiAccount
    val xiaomiConnected = xiaomiAccount != null && !xiaomiAccount.sessionExpired
    val ecommerceOrder = remember {
        listOf(
            EcommerceSessionPlatform.TAOBAO,
            EcommerceSessionPlatform.JD,
            EcommerceSessionPlatform.PDD,
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ExpressSettingsCard {
            ecommerceOrder.forEach { platform ->
                val account = state.ecommerceAccounts[platform]
                val (statusLabel, statusTone) = ecommerceStatusOf(account)
                ParcelAccountListRow(
                    title = platform.accountTitle,
                    subtitle = ecommerceRowSubtitle(platform, account),
                    brand = platform.parcelBrand,
                    statusLabel = statusLabel,
                    statusTone = statusTone,
                    divider = true,
                    onClick = { activeSheet = ParcelSettingsSheet.Ecommerce(platform) },
                )
            }

            val (xiaomiStatus, xiaomiTone) = xiaomiStatusOf(xiaomiAccount)
            val xiaomiSubtitle = when {
                xiaomiConnected && state.xiaomiPhones.isNotEmpty() ->
                    "${xiaomiAccount.displayName} · 已绑 ${state.xiaomiPhones.size} 个手机号"
                xiaomiConnected -> xiaomiAccount.displayName
                xiaomiAccount?.sessionExpired == true -> "登录态已失效，点击重新扫码登录"
                else -> "按收件手机号聚合全网在途物流"
            }
            ParcelAccountListRow(
                title = "小米智能助理",
                subtitle = xiaomiSubtitle,
                badgeIcon = Icons.Rounded.AllInbox,
                badgeTone = ServiceTone.Blue,
                statusLabel = xiaomiStatus,
                statusTone = xiaomiTone,
                divider = true,
                onClick = { activeSheet = ParcelSettingsSheet.Xiaomi },
            )

            val (syncSummary, syncSummaryColor) = formatLastSyncValue(state)
            SyncNowSettingsRow(
                isSyncing = state.isSyncing,
                statusText = syncSummary,
                statusColor = syncSummaryColor,
                onClick = { confirmSyncNow = true },
            )
        }

        state.snackbarMessage?.let { msg ->
            SettingsHint(msg)
        }

        SettingsHint("100% 本地优先：所有快递平台登录态与取件码仅加密保存在本机，点击任意平台可登录、切换或退出。")
    }

    activeSheet?.let { sheet ->
        key(sheet) {
            when (sheet) {
                ParcelSettingsSheet.Xiaomi -> XiaomiAccountManageSheet(
                    account = state.xiaomiAccount,
                    phones = state.xiaomiPhones,
                    phoneBusy = state.xiaomiPhoneRefreshing,
                    onOpenLogin = {
                        activeSheet = null
                        model.openXiaomiLoginDialog()
                    },
                    onOpenBindPhone = {
                        activeSheet = null
                        model.openXiaomiPhoneDialog()
                    },
                    onRefreshPhones = model::refreshXiaomiPhones,
                    onUnbindPhone = model::unbindXiaomiPhone,
                    onRequestLogout = { confirmXiaomiLogout = true },
                    onDismiss = { activeSheet = null },
                )

                is ParcelSettingsSheet.Ecommerce -> EcommerceAccountManageSheet(
                    platform = sheet.platform,
                    account = state.ecommerceAccounts[sheet.platform],
                    onToggleEnabled = { enabled -> model.toggleEcommerceSessionEnabled(sheet.platform, enabled) },
                    onOpenLogin = {
                        activeSheet = null
                        model.openEcommerceLoginDialog(sheet.platform)
                    },
                    onOpenPddGuide = {
                        activeSheet = null
                        model.openPddSubAccountGuide()
                    },
                    onRequestLogout = { confirmEcommerceLogout = sheet.platform },
                    onDismiss = { activeSheet = null },
                )

                else -> Unit
            }
        }
    }

    if (confirmSyncNow) {
        AlertDialog(
            onDismissRequest = { confirmSyncNow = false },
            title = { Text("立即同步包裹", fontWeight = FontWeight.Bold, color = InkDark) },
            text = {
                Text(
                    text = "是否立即同步所有已连接平台的最新快递与订单状态？",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = InkMid,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmSyncNow = false
                        model.syncAll()
                    },
                ) {
                    Text("立即同步", color = ParcelPrimaryInk, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmSyncNow = false }) {
                    Text("取消", color = InkMid)
                }
            },
            containerColor = CardWhite,
        )
    }

    if (confirmXiaomiLogout) {
        AlertDialog(
            onDismissRequest = { confirmXiaomiLogout = false },
            title = { Text("退出小米智能助理", fontWeight = FontWeight.Bold, color = InkDark) },
            text = {
                Text(
                    text = "将清除本机加密保存的小米智能助理令牌与关联手机号，并停止后台自动物流轮询（已入库的包裹卡片仍会保留）。",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = InkMid,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmXiaomiLogout = false
                        activeSheet = null
                        model.logoutXiaomi()
                    },
                ) {
                    Text("确认退出", color = DangerFg, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmXiaomiLogout = false }) {
                    Text("取消", color = InkMid)
                }
            },
            containerColor = CardWhite,
        )
    }

    confirmEcommerceLogout?.let { platform ->
        AlertDialog(
            onDismissRequest = { confirmEcommerceLogout = null },
            title = { Text("退出${platform.accountTitle}", fontWeight = FontWeight.Bold, color = InkDark) },
            text = {
                Text(
                    text = "将清除「${platform.accountTitle}」的本地加密同步会话（已入库的包裹与订单记录仍会保留，不影响其他平台）。",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = InkMid,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = platform
                        confirmEcommerceLogout = null
                        activeSheet = null
                        model.logoutEcommerceSession(target)
                    },
                ) {
                    Text("确认退出", color = DangerFg, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEcommerceLogout = null }) {
                    Text("取消", color = InkMid)
                }
            },
            containerColor = CardWhite,
        )
    }

    if (state.xiaomiQrDialog.open) {
        XiaomiLoginDialog(
            dialogState = state.xiaomiQrDialog,
            onRefreshQr = model::refreshXiaomiQrCode,
            onCompleteWebCookies = model::completeXiaomiWebLogin,
            onDismiss = model::closeXiaomiLoginDialog,
        )
    }

    if (state.showXiaomiPhoneDialog) {
        XiaomiBindPhoneDialog(
            busy = state.xiaomiPhoneBusy,
            onSendSms = model::sendXiaomiBindSms,
            onConfirmBind = model::bindXiaomiPhone,
            onDismiss = model::closeXiaomiPhoneDialog,
        )
    }

    state.activeEcommerceLoginPlatform?.let { ecomPlatform ->
        EcommerceSessionLoginDialog(
            platform = ecomPlatform,
            onCompleteCookies = model::completeEcommerceSessionLogin,
            onDismiss = model::closeEcommerceLoginDialog,
        )
    }

    if (state.showPddSubAccountGuide) {
        PddSubAccountGuideDialog(
            onOpenPddSubLogin = {
                model.openEcommerceLoginDialog(EcommerceSessionPlatform.PDD)
            },
            onDismiss = model::closePddSubAccountGuide,
        )
    }
}

// -----------------------------------------------------------------------------
// 快递设置页统一卡片与列表行组件
// -----------------------------------------------------------------------------

@Composable
private fun ExpressSettingsGroupTitle(title: String) {
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = InkGray,
        modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
    )
}

@Composable
private fun ExpressSettingsCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedRectangle(18.dp, RoundedCornerStyle.Continuous)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardWhite)
            .border(0.5.dp, ParcelSubtleBorder, shape),
        content = content,
    )
}

@Composable
private fun SyncNowSettingsRow(
    isSyncing: Boolean,
    statusText: String,
    statusColor: Color,
    onClick: () -> Unit,
) {
    val rotation = if (isSyncing) {
        val transition = rememberInfiniteTransition(label = "sync_spin")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 750, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "sync_rotation",
        ).value
    } else {
        0f
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isSyncing, onClick = onClick)
            .heightIn(min = 58.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedRectangle(10.dp, RoundedCornerStyle.Continuous))
                .background(BrandGreenSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Sync,
                contentDescription = null,
                tint = ParcelPrimaryInk,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = rotation },
            )
        }
        Text(
            text = "立即同步包裹",
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = statusText,
            style = TextStyle(
                fontSize = 12.sp,
                color = statusColor,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = InkGray.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ExpressSettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    value: String?,
    enabled: Boolean = true,
    divider: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = if (subtitle.isNullOrBlank()) 56.dp else 66.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedRectangle(10.dp, RoundedCornerStyle.Continuous))
                .background(ParcelNeutralChipBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = InkMid.copy(alpha = if (enabled) 1f else 0.4f),
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkDark.copy(alpha = if (enabled) 1f else 0.5f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = InkGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                style = TextStyle(
                    fontSize = 12.sp,
                    color = InkGray,
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = InkGray.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp),
        )
    }
    if (divider) {
        BadgeRowDivider()
    }
}

@Composable
private fun ExpressSettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    divider: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (subtitle.isNullOrBlank()) 56.dp else 66.dp)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedRectangle(10.dp, RoundedCornerStyle.Continuous))
                .background(ParcelNeutralChipBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = InkMid.copy(alpha = if (enabled) 1f else 0.4f),
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                maxLines = 1,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = InkGray,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = BrandGreen),
        )
    }
    if (divider) {
        BadgeRowDivider()
    }
}

@Composable
private fun ParcelSheetSwitchItem(
    title: String,
    icon: ImageVector,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    divider: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = BrandGreen.copy(alpha = if (enabled) 1f else 0.4f),
            modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = InkDark,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = InkGray,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = BrandGreen),
        )
    }
    if (divider) {
        SettingsDivider()
    }
}

@Composable
private fun ParcelAccountListRow(
    title: String,
    subtitle: String?,
    statusLabel: String,
    statusTone: ServiceTone?,
    brand: ParcelAppBrand? = null,
    badgeIcon: ImageVector? = null,
    badgeTone: ServiceTone? = null,
    divider: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = if (subtitle.isNullOrBlank()) 56.dp else 66.dp)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ParcelBrandOrBadge(
            brand = brand,
            fallbackIcon = badgeIcon,
            fallbackTone = badgeTone,
            size = 34.dp,
            corner = 10.dp,
            iconSize = 19.dp,
            contentDescription = title,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = InkGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        StatusCapsule(label = statusLabel, tone = statusTone)
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = InkGray.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp),
        )
    }
    if (divider) {
        BadgeRowDivider()
    }
}

@Composable
private fun BadgeRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 62.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = ParcelSubtleBorder,
    )
}

@Composable
private fun StatusCapsule(
    label: String,
    tone: ServiceTone?,
) {
    Box(
        modifier = Modifier
            .clip(Capsule())
            .background(tone?.container ?: InkGray.copy(alpha = 0.10f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = tone?.glyph ?: InkGray,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParcelGroupedBottomSheet(
    title: String,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    statusBadge: (@Composable () -> Unit)? = null,
    scrollable: Boolean = true,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SageBg,
        dragHandle = { BottomSheetDefaults.DragHandle(color = InkGray.copy(alpha = 0.45f)) },
    ) {
        val bodyModifier = if (scrollable) {
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        }

        Column(
            modifier = bodyModifier,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                leading?.invoke()
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        statusBadge?.invoke()
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            color = InkGray,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            content()
        }
    }
}

// -----------------------------------------------------------------------------
// 二级管理 BottomSheet：小米 / 电商 / 身份码与亮码设置 / 自定义驿站 / 同步日志
// -----------------------------------------------------------------------------

@Composable
private fun XiaomiAccountManageSheet(
    account: ParcelAccount?,
    phones: List<String>,
    phoneBusy: Boolean,
    onOpenLogin: () -> Unit,
    onOpenBindPhone: () -> Unit,
    onRefreshPhones: () -> Unit,
    onUnbindPhone: (String) -> Unit,
    onRequestLogout: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isConnected = account != null && !account.sessionExpired
    val (statusLabel, statusTone) = xiaomiStatusOf(account)

    ParcelGroupedBottomSheet(
        title = "小米智能助理",
        leading = {
            ServiceIconBadge(
                icon = Icons.Rounded.AllInbox,
                tone = ServiceTone.Blue,
                size = 34.dp,
                corner = 10.dp,
                iconSize = 19.dp,
            )
        },
        statusBadge = { StatusCapsule(label = statusLabel, tone = statusTone) },
        onDismiss = onDismiss,
    ) {
        SettingsSection(title = "账号与登录") {
            if (isConnected) {
                SettingsValue(label = "当前账号", value = account.displayName)
                SettingsDivider()
                SettingsItem(
                    title = "重新扫码 / 切换账号",
                    icon = Icons.Outlined.QrCode2,
                    subtitle = "更新登录会话或切换其他小米账号",
                    onClick = onOpenLogin,
                )
            } else {
                SettingsItem(
                    title = if (account?.sessionExpired == true) "重新扫码 / 登录小米账号" else "扫码绑定小米账号",
                    icon = Icons.Outlined.QrCode2,
                    subtitle = "按收件手机号拉取全网在途快递与预计送达时间",
                    value = "去登录",
                    valueColor = ParcelPrimaryInk,
                    onClick = onOpenLogin,
                )
            }
        }

        if (isConnected) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsSection(title = "已绑定收件手机号（${phones.size}）") {
                    phones.forEach { phone ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhoneAndroid,
                                contentDescription = null,
                                tint = ParcelPrimaryInk,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(
                                text = XiaomiExpressProvider.maskPhoneNumber(phone),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = InkDark,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { onUnbindPhone(phone) }) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = "移除手机号",
                                    tint = InkGray,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                        SettingsDivider()
                    }

                    SettingsItem(
                        title = "绑定收件手机号",
                        icon = Icons.Outlined.Add,
                        subtitle = if (phones.isEmpty()) "默认拉取主绑手机号，也可添加副卡或亲友号" else null,
                        divider = true,
                        onClick = onOpenBindPhone,
                    )
                    SettingsItem(
                        title = "刷新已绑定手机号",
                        icon = Icons.Outlined.Refresh,
                        value = if (phoneBusy) "刷新中…" else null,
                        valueColor = ParcelPrimaryInk,
                        enabled = !phoneBusy,
                        onClick = onRefreshPhones,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SettingsSection(title = XiaomiExpressProvider.TAOBAO_PRIVACY_NUMBER_HINT_TITLE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = ParcelPrimaryInk,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(20.dp),
                    )
                    Text(
                        text = XiaomiExpressProvider.TAOBAO_PRIVACY_NUMBER_HINT_BODY,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = InkMid,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (account != null) {
            SettingsSection(danger = true) {
                SettingsItem(
                    title = "退出小米账号",
                    icon = Icons.AutoMirrored.Outlined.Logout,
                    danger = true,
                    onClick = onRequestLogout,
                )
            }
        }
    }
}

@Composable
private fun EcommerceAccountManageSheet(
    platform: EcommerceSessionPlatform,
    account: ParcelAccount?,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenPddGuide: () -> Unit,
    onRequestLogout: () -> Unit,
    onDismiss: () -> Unit,
) {
    val (statusLabel, statusTone) = ecommerceStatusOf(account)
    val connected = account != null && !account.sessionExpired

    ParcelGroupedBottomSheet(
        title = platform.accountTitle,
        leading = {
            ParcelBrandIcon(
                brand = platform.parcelBrand,
                size = 34.dp,
                corner = 10.dp,
                contentDescription = platform.accountTitle,
            )
        },
        statusBadge = { StatusCapsule(label = statusLabel, tone = statusTone) },
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SettingsSection(title = "同步设置") {
                if (connected) {
                    ParcelSheetSwitchItem(
                        title = "启用该平台同步",
                        icon = Icons.Outlined.Sync,
                        subtitle = if (account.enabled) "下拉刷新或手动同步时拉取待收货订单" else "已暂停同步，保留本地登录态",
                        checked = account.enabled,
                        onChange = onToggleEnabled,
                        divider = true,
                    )
                }

                SettingsItem(
                    title = when {
                        account == null -> "登录绑定账号"
                        account.sessionExpired -> "重新登录会话"
                        else -> "更新登录会话"
                    },
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    subtitle = account?.displayName?.takeIf { it.isNotBlank() }?.let { "当前会话：$it" },
                    value = when {
                        account == null -> "去登录"
                        account.sessionExpired -> "重登"
                        else -> "更新"
                    },
                    valueColor = ParcelPrimaryInk,
                    divider = platform == EcommerceSessionPlatform.PDD,
                    onClick = onOpenLogin,
                )

                if (platform == EcommerceSessionPlatform.PDD) {
                    SettingsItem(
                        title = "防互踢图文指南",
                        icon = Icons.Outlined.Shield,
                        subtitle = "查看副号关联同步方案，避免主力拼多多 App 被顶下线",
                        iconTint = ServiceTone.Coral.glyph,
                        value = "查看",
                        valueColor = ServiceTone.Coral.glyph,
                        onClick = onOpenPddGuide,
                    )
                }
            }
            SettingsHint(platform.accountDetailHint)
        }

        if (account != null) {
            SettingsSection(danger = true) {
                SettingsItem(
                    title = "退出${platform.accountTitle}",
                    icon = Icons.AutoMirrored.Outlined.Logout,
                    danger = true,
                    onClick = onRequestLogout,
                )
            }
        }
    }
}

@Composable
private fun AutoRefreshScheduleSheet(
    times: List<ParcelRefreshTime>,
    onRemoveTime: (ParcelRefreshTime) -> Unit,
    onRequestAddTime: () -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isCustomized = times != ParcelRefreshTime.DEFAULTS

    ParcelGroupedBottomSheet(
        title = "定时自动刷新",
        subtitle = null,
        onDismiss = onDismiss,
    ) {
        SettingsSection(title = "每日刷新时间") {
            if (times.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = InkGray,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "暂未设置自动刷新时间，当前仅支持手动刷新",
                        fontSize = 14.sp,
                        color = InkGray,
                    )
                }
            } else {
                times.forEachIndexed { idx, slot ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = ParcelPrimaryInk,
                            modifier = Modifier.size(20.dp),
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = slot.format(),
                                style = TextStyle(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = InkDark,
                                    fontFeatureSettings = "tnum",
                                ),
                            )
                            Text(
                                text = refreshTimePeriodLabel(slot.hour),
                                fontSize = 12.sp,
                                color = InkGray,
                            )
                        }
                        IconButton(onClick = { onRemoveTime(slot) }) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = "移除刷新时间 ${slot.format()}",
                                tint = InkGray,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    if (idx < times.lastIndex) {
                        SettingsDivider()
                    }
                }
            }
        }

        SettingsSection {
            SettingsItem(
                title = "添加自定义时间",
                icon = Icons.Outlined.Add,
                value = "选择时间",
                valueColor = ParcelPrimaryInk,
                divider = isCustomized,
                onClick = onRequestAddTime,
            )
            if (isCustomized) {
                SettingsItem(
                    title = "恢复默认时间",
                    icon = Icons.Outlined.Refresh,
                    subtitle = ParcelRefreshTime.DEFAULTS.joinToString(" · ") { it.format() },
                    divider = false,
                    onClick = onResetDefaults,
                )
            }
        }

        SettingsHint("应用会在设定的每日时间点附近（网络正常且电量充足时）自动刷新已绑定平台的包裹，并在派送或到达驿站时发送提醒；你随时也可以下拉或点击立即同步。")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddAutoRefreshTimeDialog(
    existingTimes: List<ParcelRefreshTime>,
    onConfirm: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val initial = remember { LocalTime.now() }
    val pickerState = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true,
    )
    var useKeyboardInput by rememberSaveable { mutableStateOf(false) }

    val selected = ParcelRefreshTime(pickerState.hour, pickerState.minute)
    val alreadyExists = selected in existingTimes
    val pickerColors = TimePickerDefaults.colors(
        clockDialColor = SageBg,
        selectorColor = BrandGreen,
        containerColor = CardWhite,
        periodSelectorBorderColor = ParcelSubtleBorder,
        clockDialSelectedContentColor = Color.White,
        clockDialUnselectedContentColor = InkDark,
        timeSelectorSelectedContainerColor = BrandGreenSoft,
        timeSelectorUnselectedContainerColor = SageBg,
        timeSelectorSelectedContentColor = ParcelPrimaryInk,
        timeSelectorUnselectedContentColor = InkDark,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "添加自动刷新时间",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                )
                IconButton(
                    onClick = { useKeyboardInput = !useKeyboardInput },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = if (useKeyboardInput) Icons.Outlined.Schedule else Icons.Outlined.Keyboard,
                        contentDescription = if (useKeyboardInput) "切换表盘选择" else "切换键盘输入",
                        tint = InkMid,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (useKeyboardInput) {
                    TimeInput(
                        state = pickerState,
                        colors = pickerColors,
                    )
                } else {
                    TimePicker(
                        state = pickerState,
                        colors = pickerColors,
                    )
                }
                if (alreadyExists) {
                    Text(
                        text = "时间点 ${selected.format()} 已在每日刷新列表中",
                        fontSize = 12.sp,
                        color = ServiceTone.Amber.glyph,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(pickerState.hour, pickerState.minute) },
                enabled = !alreadyExists,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrandGreen,
                    contentColor = Color.White,
                ),
            ) {
                Text("添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = InkMid)
            }
        },
        containerColor = CardWhite,
    )
}

private fun refreshTimePeriodLabel(hour: Int): String = when (hour) {
    in 0..5 -> "凌晨"
    in 6..11 -> "上午"
    in 12..13 -> "中午"
    in 14..17 -> "下午"
    in 18..19 -> "傍晚"
    else -> "晚上"
}

@Composable
private fun IdentitySettingsManageSheet(
    prefs: IdentityCodePrefs,
    onSetDirectJumpApp: (Boolean) -> Unit,
    onSetAutoBrighten: (Boolean) -> Unit,
    onReorderPlatforms: (List<IdentityPlatform>) -> Unit,
    onToggleVisibility: (IdentityPlatform) -> Unit,
    onRequestClearPlatform: (IdentityPlatform) -> Unit,
    onDismiss: () -> Unit,
) {
    ParcelGroupedBottomSheet(
        title = "身份码与亮码设置",
        subtitle = "偏好设置、平台排序与独立会话管理",
        onDismiss = onDismiss,
    ) {
        SettingsSection(title = "偏好设置") {
            ParcelSheetSwitchItem(
                title = "点击平台直接跳转官方 App",
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                subtitle = "开启后点击首页身份码图标直接唤起对应 App（未安装时自动回退内嵌码）",
                checked = prefs.directJumpApp,
                onChange = onSetDirectJumpApp,
                divider = true,
            )
            ParcelSheetSwitchItem(
                title = "亮码自动提亮屏幕",
                icon = Icons.Outlined.WbSunny,
                subtitle = "打开身份码弹窗时自动提高亮度，提高驿站扫码枪识别成功率",
                checked = prefs.autoBrighten,
                onChange = onSetAutoBrighten,
                divider = false,
            )
        }

        SettingsSection(title = "平台排序与显隐（按住左侧图标拖拽）") {
            ParcelPlatformReorderList(
                prefs = prefs,
                onReorder = onReorderPlatforms,
                onToggleVisibility = onToggleVisibility,
                rowContainerColor = Color.Transparent,
                showDividers = true,
                horizontalPadding = 6.dp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }

        SettingsSection(title = "独立站点登录态清理") {
            IdentityPlatform.entries.forEachIndexed { idx, platform ->
                val desc = when (platform) {
                    IdentityPlatform.CAINIAO -> "优先直达菜鸟 App，未安装时回退官方网页码"
                    IdentityPlatform.TAOBAO -> "淘宝独立身份码网页（与菜鸟身份码独立）"
                    IdentityPlatform.PDD -> "多多驿站官方内嵌网页身份码"
                    IdentityPlatform.JD -> "京东快递服务站官方网页身份码"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ParcelBrandIcon(
                        brand = platform.parcelBrand,
                        size = 32.dp,
                        corner = 9.dp,
                        contentDescription = platform.label,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = platform.label,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = InkDark,
                        )
                        Text(
                            text = desc,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = InkGray,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Text(
                        text = "清除",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DangerFg,
                        modifier = Modifier
                            .clip(RoundedRectangle(8.dp, RoundedCornerStyle.Continuous))
                            .clickable { onRequestClearPlatform(platform) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
                if (idx < IdentityPlatform.entries.lastIndex) {
                    BadgeRowDivider()
                }
            }
        }
        SettingsHint("清理指定平台登录态仅作用于该平台独立域名，不会影响其他电商平台或校园门户会话。")
    }
}

@Composable
private fun StationAliasesSheet(
    aliases: Map<String, String>,
    onRemoveAlias: (String) -> Unit,
    onRequestAddAlias: () -> Unit,
    onDismiss: () -> Unit,
) {
    ParcelGroupedBottomSheet(
        title = "自定义驿站名称",
        subtitle = if (aliases.isEmpty()) "暂未设置别名规则" else "共 ${aliases.size} 条规则",
        onDismiss = onDismiss,
    ) {
        SettingsSection(title = "已配置的驿站简称") {
            if (aliases.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocationOn,
                        contentDescription = null,
                        tint = InkGray,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "暂未设置自定义驿站名称",
                        fontSize = 14.sp,
                        color = InkGray,
                    )
                }
            } else {
                val entries = aliases.entries.toList()
                entries.forEachIndexed { idx, (raw, target) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.LocationOn,
                            contentDescription = null,
                            tint = ParcelPrimaryInk,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "$raw  →  $target",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = InkDark,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onRemoveAlias(raw) }) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = "删除别名",
                                tint = InkGray,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    if (idx < entries.lastIndex) {
                        SettingsDivider()
                    }
                }
            }
        }

        SettingsSection {
            SettingsItem(
                title = "新增驿站名称映射",
                icon = Icons.Outlined.Add,
                value = "添加",
                valueColor = ParcelPrimaryInk,
                onClick = onRequestAddAlias,
            )
        }

        SettingsHint("可为校内驿站设置简称或合并不同写法（如「一食堂菜鸟」→「南区菜鸟」），便于按驿站聚合展示。")
    }
}

@Composable
private fun SyncLogsSheet(
    logs: List<ParcelSyncLog>,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit,
) {
    ParcelGroupedBottomSheet(
        title = "同步日志",
        subtitle = "仅保留最近本地同步记录（当前 ${logs.size} 条）",
        scrollable = false,
        onDismiss = onDismiss,
    ) {
        SettingsSection {
            if (logs.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        tint = InkGray,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "暂无同步与识别日志",
                        fontSize = 14.sp,
                        color = InkGray,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp),
                ) {
                    itemsIndexed(logs) { index, log ->
                        SyncLogTimelineRow(log = log, isLatest = index == 0)
                        if (index < logs.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                thickness = 0.5.dp,
                                color = ParcelSubtleBorder,
                            )
                        }
                    }
                }
            }
        }

        if (logs.isNotEmpty()) {
            SettingsSection(danger = true) {
                SettingsItem(
                    title = "清空全部日志",
                    icon = Icons.Outlined.Delete,
                    danger = true,
                    onClick = onClearLogs,
                )
            }
        }

        SettingsHint("仅在本地保留最近 100 条外部数据源同步摘要。")
    }
}

@Composable
private fun SyncLogTimelineRow(
    log: ParcelSyncLog,
    isLatest: Boolean,
) {
    val dotColor = when (log.outcome) {
        SyncOutcome.SUCCESS -> if (isLatest) BrandGreen else ServiceTone.Green.glyph
        SyncOutcome.PARTIAL -> ServiceTone.Amber.glyph
        SyncOutcome.NEED_LOGIN, SyncOutcome.FAILURE -> ServiceTone.Coral.glyph
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(if (isLatest) 9.dp else 7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = log.summary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = if (isLatest) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isLatest) InkDark else InkMid,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatParcelTime(log.timestamp),
                style = TextStyle(
                    fontSize = 11.sp,
                    color = InkGray,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}

@Composable
private fun AddStationAliasDialog(
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var rawName by rememberSaveable { mutableStateOf("") }
    var targetName by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义驿站名称", fontWeight = FontWeight.Bold, color = InkDark) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = rawName,
                    onValueChange = { rawName = it },
                    label = { Text("原驿站名称（如：一食堂菜鸟）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = targetName,
                    onValueChange = { targetName = it },
                    label = { Text("显示名称（如：南区菜鸟）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(rawName, targetName) },
                enabled = rawName.isNotBlank() && targetName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = InkMid)
            }
        },
        containerColor = CardWhite,
    )
}

// -----------------------------------------------------------------------------
// 状态与文案辅助函数
// -----------------------------------------------------------------------------

private fun xiaomiStatusOf(account: ParcelAccount?): Pair<String, ServiceTone?> = when {
    account != null && !account.sessionExpired -> "已连接" to ServiceTone.Green
    account?.sessionExpired == true -> "需重新登录" to ServiceTone.Amber
    else -> "未绑定" to null
}

private val EcommerceSessionPlatform.accountTitle: String
    get() = when (this) {
        EcommerceSessionPlatform.TAOBAO -> "淘宝 / 天猫"
        EcommerceSessionPlatform.JD -> "京东"
        EcommerceSessionPlatform.PDD -> "拼多多"
    }

private val EcommerceSessionPlatform.accountDetailHint: String
    get() = when (this) {
        EcommerceSessionPlatform.TAOBAO ->
            "补全淘宝/天猫商品名称与封面，并同步开启了「号码保护」的隐私单与菜鸟取件码。"
        EcommerceSessionPlatform.JD ->
            "逐笔抓取待收货物流，遇单笔风控或超时会自动跳过并保存其余成功包裹。"
        EcommerceSessionPlatform.PDD ->
            "支持副号关联大号收件手机号同步待收货订单，避免主力拼多多 App 被顶下线。"
    }

private fun ecommerceStatusOf(account: ParcelAccount?): Pair<String, ServiceTone?> = when {
    account == null -> "未绑定" to null
    account.sessionExpired -> "需重新登录" to ServiceTone.Amber
    account.enabled -> "已连接" to ServiceTone.Green
    else -> "已暂停" to ServiceTone.Amber
}

private fun ecommerceRowSubtitle(
    platform: EcommerceSessionPlatform,
    account: ParcelAccount?,
): String {
    if (account != null && account.sessionExpired) return "登录态已失效，点击重新登录"
    if (account != null && account.displayName.isNotBlank() && account.displayName != platform.displayName) {
        return account.displayName
            .removePrefix("淘宝 · ")
            .removePrefix("京东 · ")
            .replace("拼多多账号(尾号", "尾号 ")
            .removeSuffix(")")
            .trim()
            .ifBlank { account.displayName }
    }
    return when (platform) {
        EcommerceSessionPlatform.TAOBAO -> "商品标题补全与号码保护订单"
        EcommerceSessionPlatform.JD -> "待收货物流与商品标题同步"
        EcommerceSessionPlatform.PDD -> "支持副号同步，防主号互踢"
    }
}

private fun formatLastSyncValue(state: ParcelUiState): Pair<String, Color> {
    if (state.isSyncing) return "同步中…" to ParcelPrimaryInk
    val latest = state.syncLogs.firstOrNull() ?: return "尚未同步" to InkGray
    val hm = formatParcelHourMinute(latest.timestamp).ifBlank { formatParcelTime(latest.timestamp) }
    return when (latest.outcome) {
        SyncOutcome.SUCCESS -> "$hm 成功" to InkGray
        SyncOutcome.PARTIAL -> "$hm 部分成功" to ServiceTone.Amber.glyph
        SyncOutcome.NEED_LOGIN -> "$hm 需重登" to ServiceTone.Coral.glyph
        SyncOutcome.FAILURE -> "$hm 失败" to ServiceTone.Coral.glyph
    }
}
