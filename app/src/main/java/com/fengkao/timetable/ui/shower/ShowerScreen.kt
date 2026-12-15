package com.fengkao.timetable.ui.shower

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.BluetoothSearching
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fengkao.timetable.data.shower.NearbyShower
import com.fengkao.timetable.data.shower.ShowerApi
import com.fengkao.timetable.data.shower.maskedShowerPhone
import com.fengkao.timetable.data.shower.normalizeShowerMacKey
import com.fengkao.timetable.data.shower.showerAccountDisplayName
import com.fengkao.timetable.ui.navigation.LocalPageActive
import com.fengkao.timetable.ui.navigation.PageStack
import com.fengkao.timetable.ui.profile.DangerFg
import com.fengkao.timetable.ui.profile.SettingsDivider
import com.fengkao.timetable.ui.profile.SettingsHint
import com.fengkao.timetable.ui.profile.SettingsItem
import com.fengkao.timetable.ui.profile.SettingsSection
import com.fengkao.timetable.ui.scan.createQrScanOptions
import com.fengkao.timetable.ui.theme.*
import com.fengkao.timetable.ui.water.*
import com.journeyapps.barcodescanner.ScanContract
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle

private val ShowerCardShape = RoundedRectangle(20.dp, RoundedCornerStyle.Continuous)
private val ShowerPillShape = RoundedRectangle(10.dp, RoundedCornerStyle.Continuous)

@Composable
fun ShowerScreen(
    model: ShowerViewModel = viewModel(),
    onBack: (() -> Unit)? = null,
) {
    LifeTheme(ServiceKind.Shower) { ShowerContent(model, onBack) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShowerContent(
    model: ShowerViewModel,
    onBack: (() -> Unit)?,
) {
    val s by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val holder = rememberSaveableStateHolder()
    var managing by rememberSaveable { mutableStateOf(false) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var secondLoginOpen by rememberSaveable { mutableStateOf(false) }
    var notePhone by rememberSaveable { mutableStateOf<String?>(null) }
    var showAccountSheet by rememberSaveable { mutableStateOf(false) }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(s.loggedIn) {
        if (!s.loggedIn) {
            managing = false
            showAccountSheet = false
            secondLoginOpen = false
            manual = false
            confirmLogout = false
        }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { it.contents?.let(model::bind) }
    fun scan() { scanner.launch(createQrScanOptions("扫描趣智校园热水器二维码")) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) scan() else model.message("未开启相机权限，可手动输入设备码")
    }
    fun requestScan() {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scan()
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }
    val bluetoothPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.all { it }) model.scanNearby() else model.message("未允许蓝牙扫描，可扫码或手动绑定")
    }
    fun scanNearby() {
        val permissions = if (android.os.Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) model.scanNearby()
        else bluetoothPermissions.launch(permissions)
    }
    val bluetoothEnable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK) scanNearby()
    }
    fun requestNearby() {
        // 先申请权限，蓝牙关闭时使用系统确认框开启，避免擅自修改系统设置。
        val permitted = android.os.Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val adapter = if (permitted) context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter else null
        if (adapter != null && !adapter.isEnabled) {
            bluetoothEnable.launch(android.content.Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else {
            scanNearby()
        }
    }
    fun runWaterControl() { if (s.active && s.owner) model.stop() else model.start() }
    val enableForControl = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK) runWaterControl()
        else model.message("请开启蓝牙并靠近设备后再试")
    }
    fun connectForControl() {
        val adapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        if (adapter == null) model.message("本机不支持蓝牙")
        else if (!adapter.isEnabled) enableForControl.launch(android.content.Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE))
        else runWaterControl()
    }
    val permissionForControl = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) connectForControl() else model.message("需要蓝牙连接权限才能开关水")
    }
    fun requestWaterControl() {
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            permissionForControl.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            connectForControl()
        }
    }

    val active = LocalPageActive.current
    LifecycleResumeEffect(active) {
        if (active) model.enter()
        onPauseOrDispose { model.stopScan() }
    }

    PageStack(
        stack = if (managing && s.loggedIn) listOf("shower", "devices") else listOf("shower"),
        onBack = { managing = false },
    ) { page ->
        holder.SaveableStateProvider(page) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(appBackground())
                    .statusBarsPadding(),
            ) {
                if (page == "devices") {
                    ShowerTopBar(
                        title = "账户与设备管理",
                        onBack = { managing = false },
                    )
                } else {
                    ShowerTopBar(
                        title = "洗澡",
                        onBack = onBack,
                        actions = {
                            if (s.loggedIn) {
                                IconButton(onClick = model::refresh, enabled = !s.busy) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = "刷新设备状态",
                                        tint = if (s.busy) InkGray else InkDark,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                IconButton(onClick = { managing = true }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Settings,
                                        contentDescription = "账户与设备管理",
                                        tint = InkDark,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        },
                    )
                }

                Box(Modifier.weight(1f)) {
                    LifePage(embedded = true) {
                        if (page == "devices") {
                            if (s.devices.isNotEmpty()) ShowerBoundDeviceList(s, model)
                            ShowerDeviceManager(
                                s = s,
                                model = model,
                                nearby = ::requestNearby,
                                scan = ::requestScan,
                                manual = { manual = true },
                            )
                            ShowerAccountsManager(
                                s = s,
                                model = model,
                                editNote = { notePhone = it },
                                onAddSecondAccount = {
                                    model.beginSecondLogin()
                                    secondLoginOpen = true
                                },
                                onRequestLogout = { confirmLogout = true },
                            )
                        } else {
                            if (!s.loggedIn) {
                                ShowerLogin(s, model)
                            } else {
                                ShowerPrimaryControlCard(
                                    s = s,
                                    onPickDevice = { managing = true },
                                    onBindNearby = {
                                        managing = true
                                        requestNearby()
                                    },
                                    onWaterControl = ::requestWaterControl,
                                )
                                ShowerSummaryRow(
                                    s = s,
                                    onOpenAccountSheet = { showAccountSheet = true },
                                    onRefreshBalance = model::refreshAccountBalances,
                                )
                                if (s.devices.size > 1) {
                                    ShowerQuickDeviceSelector(s, model)
                                }
                                DeviceManagementEntry(
                                    kind = ServiceKind.Shower,
                                    title = "账户与设备管理",
                                    subtitle = "蓝牙扫描绑定、账户余额与备注",
                                ) { managing = true }
                            }
                        }
                        ServiceMessage(
                            message = s.message,
                            error = s.error,
                            retry = s.loggedIn && (s.refreshFailed || s.unknown || s.error),
                            busy = s.busy,
                            onRetry = model::refresh,
                        )
                        if (s.unknown && !s.confirming && s.message == null) {
                            ServiceMessage("用水状态待确认，请查看设备后重试", true, true, s.busy, model::refresh)
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(managing, showAccountSheet, s.accounts) {
        if (managing || showAccountSheet) model.refreshAccountBalances()
    }
    LaunchedEffect(managing) {
        if (!managing) model.stopScan()
    }
    LaunchedEffect(s.secondLogin.complete) {
        if (s.secondLogin.complete) secondLoginOpen = false
    }

    if (showAccountSheet && s.loggedIn) {
        ShowerAccountSheet(
            s = s,
            onDismiss = { showAccountSheet = false },
            onSelectAccount = { phone ->
                model.selectAccount(phone)
                showAccountSheet = false
            },
            onRefreshBalances = model::refreshAccountBalances,
            onEditNote = { phone ->
                showAccountSheet = false
                notePhone = phone
            },
            onAddSecondAccount = {
                showAccountSheet = false
                model.beginSecondLogin()
                secondLoginOpen = true
            },
            onRequestLogout = {
                showAccountSheet = false
                confirmLogout = true
            },
        )
    }

    notePhone?.let { phone ->
        var note by rememberSaveable(phone) { mutableStateOf(s.accountNotes[phone].orEmpty()) }
        AlertDialog(
            onDismissRequest = { notePhone = null },
            title = { Text("账户备注") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(24) },
                    singleLine = true,
                    label = { Text(maskedShowerPhone(phone)) },
                    supportingText = { Text("最多 24 字；留空恢复手机号显示") },
                )
            },
            confirmButton = {
                TextButton(onClick = { model.saveAccountNote(phone, note); notePhone = null }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { notePhone = null }) { Text("取消") }
            },
            containerColor = CardWhite,
        )
    }

    if (secondLoginOpen && s.loggedIn) {
        AlertDialog(
            onDismissRequest = { if (!s.busy) secondLoginOpen = false },
            title = { Text("登录第二个账户") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val form = s.secondLogin
                    ShowerLoginFields(
                        phone = form.phone,
                        secret = form.secret,
                        smsMode = form.smsMode,
                        smsSeconds = form.smsSeconds,
                        busy = s.busy,
                        onPhone = model::secondPhone,
                        onSecret = model::secondSecret,
                        onMode = model::secondMode,
                        onSms = model::secondSms,
                        onLogin = model::loginSecond,
                        submitLabel = "验证并绑定账户",
                    )
                    ServiceMessage(form.message, form.error)
                }
            },
            confirmButton = {
                TextButton(onClick = { secondLoginOpen = false }, enabled = !s.busy) { Text("取消") }
            },
            containerColor = CardWhite,
        )
    }

    if (manual && s.loggedIn) {
        var raw by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { manual = false },
            title = { Text("绑定洗澡设备") },
            text = {
                OutlinedTextField(
                    value = raw,
                    onValueChange = { raw = it },
                    label = { Text("12 位设备码或二维码内容") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { manual = false; model.bind(raw) },
                    enabled = raw.isNotBlank() && !s.busy,
                ) { Text("绑定") }
            },
            dismissButton = {
                TextButton(onClick = { manual = false }) { Text("取消") }
            },
            containerColor = CardWhite,
        )
    }

    if (confirmLogout && s.loggedIn) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出洗澡账户？") },
            text = { Text("仅移除洗澡服务的本地登录凭据，保留同一主账户已绑定的默认设备，其他校园服务不受影响。") },
            confirmButton = {
                TextButton(
                    enabled = !s.busy,
                    onClick = {
                        confirmLogout = false
                        model.logout()
                    },
                ) { Text("退出", color = DangerFg) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            },
            containerColor = CardWhite,
        )
    }
}

@Composable
private fun ShowerTopBar(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    modifier = Modifier.size(24.dp),
                    tint = InkDark,
                )
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text = title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = InkDark,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

@Composable
private fun ShowerPrimaryControlCard(
    s: ShowerUiState,
    onPickDevice: () -> Unit,
    onBindNearby: () -> Unit,
    onWaterControl: () -> Unit,
) {
    val runningOwner = s.active && s.owner
    val statusBadge = when {
        s.confirming -> if (runningOwner) "正在确认关水…" else "正在确认开水…"
        s.unknown -> "状态待确认"
        runningOwner -> "正在用水"
        s.active -> "上次未结算"
        s.busy -> "更新中…"
        s.refreshFailed -> "更新失败"
        s.device == null -> "未绑定设备"
        else -> "蓝牙就绪"
    }
    val statusIsAlert = s.unknown || s.refreshFailed || (s.active && !s.owner)
    val statusPillBg = when {
        runningOwner -> ServiceTone.Green.container
        statusIsAlert -> MaterialTheme.colorScheme.errorContainer
        else -> ServiceKind.Shower.soft
    }
    val statusPillFg = when {
        runningOwner -> ServiceTone.Green.glyph
        statusIsAlert -> MaterialTheme.colorScheme.error
        else -> ServiceKind.Shower.ink
    }
    val tipText = when {
        s.device == null -> "开启蓝牙靠近热水器，自动识别设备名称并一键绑定"
        runningOwner -> "洗完后请在设备旁点击关水完成结算"
        s.active -> "如设备仍有未结算订单，点击开水将自动结算上一笔并出水"
        else -> "靠近设备，用蓝牙一键开关水"
    }

    LifeCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(enabled = !s.busy, onClick = onPickDevice)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(ServiceKind.Shower.soft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Shower, null, Modifier.size(30.dp), tint = ServiceKind.Shower.ink)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("浴室热水器", color = InkMid, fontSize = 13.sp)
                    Box(
                        modifier = Modifier
                            .clip(ShowerPillShape)
                            .background(statusPillBg)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = statusBadge,
                            color = statusPillFg,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = s.device?.name ?: "还未绑定热水器",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                s.device?.let { device ->
                    Text(
                        text = "设备号 ${device.sn}",
                        color = InkGray,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "选择或管理设备",
                tint = InkGray,
                modifier = Modifier.size(20.dp),
            )
        }

        Spacer(Modifier.height(20.dp))

        if (s.device == null) {
            ServiceActionButton(
                label = "扫描附近热水器",
                icon = Icons.AutoMirrored.Outlined.BluetoothSearching,
                enabled = !s.busy,
                onClick = onBindNearby,
                kind = ServiceKind.Shower,
                busy = s.busy,
            )
        } else {
            val btnColor = if (runningOwner) DangerFg else ServiceKind.Shower.action
            Button(
                onClick = onWaterControl,
                enabled = !s.busy && !s.unknown,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = btnColor, contentColor = Color.White),
            ) {
                if (s.busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Icon(Icons.Outlined.PowerSettingsNew, null, Modifier.size(22.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (runningOwner) "蓝牙关水 · 结算" else "蓝牙开水",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(tipText, color = InkMid, fontSize = 13.sp, lineHeight = 19.sp)
    }
}

@Composable
private fun ShowerSummaryRow(
    s: ShowerUiState,
    onOpenAccountSheet: () -> Unit,
    onRefreshBalance: () -> Unit,
) {
    val activePhone = s.selectedAccountPhone.ifBlank { s.phone }
    val accountLabel = showerAccountDisplayName(activePhone, s.accountNotes[activePhone]).ifBlank { "已登录" }
    val accountSub = if (s.accounts.size > 1) "共 ${s.accounts.size} 个账户 · 点击切换" else "点击切换或管理"
    val balance = s.balance ?: s.accountBalances[activePhone]
    val balanceError = s.balanceError ?: s.accountBalanceErrors[activePhone]
    val balanceText = balance?.let { "¥ ${it.amount}" } ?: if (s.refreshingAccounts) "读取中…" else "点击刷新"
    val balanceSub = balance?.source ?: balanceError ?: "趣智校园余额"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(ShowerCardShape)
                .background(CardWhite)
                .clickable(onClick = onOpenAccountSheet)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("开水账户", fontSize = 12.sp, color = InkMid)
                Icon(Icons.Outlined.PersonOutline, null, tint = ServiceKind.Shower.ink, modifier = Modifier.size(16.dp))
            }
            Text(
                text = accountLabel,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = accountSub,
                fontSize = 11.sp,
                color = InkGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .clip(ShowerCardShape)
                .background(CardWhite)
                .clickable(enabled = !s.refreshingAccounts, onClick = onRefreshBalance)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("账户余额", fontSize = 12.sp, color = InkMid)
                Icon(Icons.Outlined.AccountBalanceWallet, null, tint = ServiceKind.Shower.ink, modifier = Modifier.size(16.dp))
            }
            Text(
                text = balanceText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = balanceSub,
                fontSize = 11.sp,
                color = InkGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShowerAccountSheet(
    s: ShowerUiState,
    onDismiss: () -> Unit,
    onSelectAccount: (String) -> Unit,
    onRefreshBalances: () -> Unit,
    onEditNote: (String) -> Unit,
    onAddSecondAccount: () -> Unit,
    onRequestLogout: () -> Unit,
) {
    val switchEnabled = !s.busy && !s.active && !s.unknown
    val logoutEnabled = !s.busy && canLogoutShower(s.active, s.owner, s.unknown, false)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accounts = s.accounts.ifEmpty { listOf(s.phone).filter { it.isNotBlank() } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("开水账户", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = InkDark)
                TextButton(onClick = onRefreshBalances, enabled = !s.refreshingAccounts) {
                    Text(if (s.refreshingAccounts) "读取中…" else "刷新余额", color = ServiceKind.Shower.ink)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(appBackground()),
            ) {
                accounts.forEachIndexed { idx, phone ->
                    val selected = phone == s.selectedAccountPhone || (s.selectedAccountPhone.isBlank() && idx == 0)
                    val bal = s.accountBalances[phone] ?: if (selected) s.balance else null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = switchEnabled) { onSelectAccount(phone) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = showerAccountDisplayName(phone, s.accountNotes[phone]),
                                    fontSize = 15.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = InkDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (selected) {
                                    Text("当前", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ServiceKind.Shower.ink)
                                }
                            }
                            Text(
                                text = buildString {
                                    append(maskedShowerPhone(phone))
                                    if (bal != null) append(" · ¥ ${bal.amount}")
                                },
                                fontSize = 12.sp,
                                color = InkGray,
                            )
                        }
                        TextButton(onClick = { onEditNote(phone) }) {
                            Text("备注", fontSize = 12.sp, color = InkMid)
                        }
                    }
                    if (idx < accounts.lastIndex) SettingsDivider()
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(appBackground()),
            ) {
                SettingsItem(
                    title = if (accounts.size > 1) "更换第二个账户" else "登录第二个账户",
                    icon = Icons.Outlined.PersonAdd,
                    subtitle = accounts.getOrNull(1)?.let { "已绑定 ${maskedShowerPhone(it)}" } ?: "绑定另一个手机号切换使用",
                    enabled = switchEnabled,
                    divider = true,
                    iconTint = ServiceKind.Shower.ink,
                    onClick = onAddSecondAccount,
                )
                SettingsItem(
                    title = "退出洗澡账户",
                    icon = Icons.AutoMirrored.Outlined.Logout,
                    enabled = logoutEnabled,
                    danger = true,
                    onClick = onRequestLogout,
                )
            }
            if (!switchEnabled) {
                SettingsHint("用水中或状态待确认时，暂不能切换或退出账户")
            }
        }
    }
}

@Composable
private fun ShowerBoundDeviceList(s: ShowerUiState, model: ShowerViewModel) {
    val enabled = !s.busy && !s.active && !s.unknown
    SettingsSection("已绑定设备") {
        s.devices.forEachIndexed { idx, device ->
            val selected = device.sn == s.selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled && !selected) { model.select(device.sn) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shower,
                    contentDescription = null,
                    tint = (if (selected) ServiceKind.Shower.ink else InkGray).copy(alpha = if (enabled || selected) 1f else 0.4f),
                    modifier = Modifier.size(22.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = device.name,
                        color = InkDark,
                        fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Text(
                        text = buildString {
                            append("设备号 ${device.sn}")
                            if (device.mac.isNotBlank()) append(" · ${device.mac}")
                        },
                        color = InkGray,
                        fontSize = 12.sp,
                    )
                }
                if (selected) {
                    Text("当前", color = ServiceKind.Shower.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (idx < s.devices.lastIndex) SettingsDivider()
        }
    }
}

@Composable
private fun ShowerAccountsManager(
    s: ShowerUiState,
    model: ShowerViewModel,
    editNote: (String) -> Unit,
    onAddSecondAccount: () -> Unit,
    onRequestLogout: () -> Unit,
) {
    val switchEnabled = !s.busy && !s.active && !s.unknown
    val logoutEnabled = !s.busy && canLogoutShower(s.active, s.owner, s.unknown, false)

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("洗澡账户", color = InkGray, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 4.dp))
        TextButton(onClick = model::refreshAccountBalances, enabled = !s.refreshingAccounts) {
            Text(if (s.refreshingAccounts) "读取中…" else "刷新余额")
        }
    }
    s.accounts.forEachIndexed { index, phone ->
        val selected = phone == s.selectedAccountPhone || (s.selectedAccountPhone.isBlank() && index == 0)
        LifeCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.PersonOutline, null, tint = ServiceKind.Shower.ink, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = showerAccountDisplayName(phone, s.accountNotes[phone]),
                            color = InkDark,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .clip(ShowerPillShape)
                                    .background(ServiceKind.Shower.soft)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text("当前", color = ServiceKind.Shower.ink, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    Text(
                        text = if (s.accountNotes[phone].isNullOrBlank()) "账户 ${index + 1}" else "账户 ${index + 1} · ${maskedShowerPhone(phone)}",
                        color = InkGray,
                        fontSize = 13.sp,
                    )
                }
                if (!selected && switchEnabled) {
                    TextButton(onClick = { model.selectAccount(phone) }) { Text("切换") }
                }
                TextButton(onClick = { editNote(phone) }) { Text("备注") }
            }
            Spacer(Modifier.height(14.dp))
            val balance = s.accountBalances[phone]
            val error = s.accountBalanceErrors[phone]
            Text(balance?.source ?: "账户余额", color = InkGray, fontSize = 13.sp)
            Text(
                text = balance?.let { "¥ ${it.amount}" } ?: if (s.refreshingAccounts) "读取中…" else "暂未获取",
                color = InkDark,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            if (error != null) Text("余额未更新：$error", color = InkGray, fontSize = 13.sp)
        }
    }
    SettingsSection {
        SettingsItem(
            title = if (s.accounts.size > 1) "更换第二个账户" else "登录第二个账户",
            icon = Icons.Outlined.PersonAdd,
            subtitle = s.accounts.getOrNull(1)?.let { "已绑定 ${maskedShowerPhone(it)}" } ?: "绑定另一个手机号后可选择开水账户",
            enabled = switchEnabled,
            iconTint = ServiceKind.Shower.ink,
            onClick = onAddSecondAccount,
        )
    }
    SettingsSection(danger = true) {
        SettingsItem(
            title = "退出洗澡账户",
            icon = Icons.AutoMirrored.Outlined.Logout,
            enabled = logoutEnabled,
            danger = true,
            onClick = onRequestLogout,
        )
    }
}

@Composable
private fun ShowerDeviceManager(
    s: ShowerUiState,
    model: ShowerViewModel,
    nearby: () -> Unit,
    scan: () -> Unit,
    manual: () -> Unit,
) {
    val enabled = !s.busy && !s.active && !s.unknown
    val boundMacs = remember(s.devices) {
        buildSet {
            s.devices.forEach { d ->
                ShowerApi.deviceCode(d.mac)?.let(::add)
                if (d.controlMac.isNotBlank()) add(d.controlMac)
            }
        }
    }

    SettingsSection("绑定新设备") {
        SettingsItem(
            title = "蓝牙扫描绑定",
            icon = Icons.AutoMirrored.Outlined.BluetoothSearching,
            subtitle = "扫描附近热水器并自动获取设备名称",
            enabled = enabled && !s.scanning,
            divider = true,
            iconTint = ServiceKind.Shower.ink,
            onClick = nearby,
        )
        SettingsItem(
            title = "扫码绑定",
            icon = Icons.Outlined.QrCodeScanner,
            subtitle = "扫描热水器二维码",
            enabled = enabled,
            divider = true,
            iconTint = ServiceKind.Shower.ink,
            onClick = scan,
        )
        SettingsItem(
            title = "手动输入设备编号",
            icon = Icons.Outlined.Edit,
            subtitle = "输入 12 位设备码或二维码内容",
            enabled = enabled,
            iconTint = ServiceKind.Shower.ink,
            onClick = manual,
        )
    }
    if (s.scanning) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("正在扫描附近热水器并识别名称…", color = InkGray, fontSize = 12.sp)
        }
    }
    s.scanError?.let { ServiceMessage(it, true, true, s.busy, nearby) }
    if (s.scanCompleted && s.nearby.isEmpty()) {
        SettingsHint("附近未发现热水器，请靠近设备后重试，或使用扫码绑定")
    }
    if (s.nearby.isNotEmpty()) {
        SettingsSection("附近设备") {
            s.nearby.forEachIndexed { idx, device ->
                NearbyShowerRow(
                    device = device,
                    isBound = normalizeShowerMacKey(device.mac) in boundMacs,
                    enabled = enabled,
                    divider = idx < s.nearby.lastIndex,
                    onClick = { model.bind(device.mac) },
                )
            }
        }
    }
    if (!enabled) {
        SettingsHint("用水中或状态待确认时，不能更换设备或账户")
    }
}

@Composable
private fun NearbyShowerRow(
    device: NearbyShower,
    isBound: Boolean,
    enabled: Boolean,
    divider: Boolean,
    onClick: () -> Unit,
) {
    val subtitle = buildString {
        if (device.resolving) {
            append("正在获取设备名称… · ")
        } else if (isBound) {
            append("已绑定 · ")
        }
        append(device.mac)
        append(" · 信号 ")
        append(device.rssi)
        append(" dBm")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 68.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Bluetooth,
            contentDescription = null,
            tint = ServiceKind.Shower.ink.copy(alpha = if (enabled) 1f else 0.4f),
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = device.displayName,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = InkGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (device.resolving) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = ServiceKind.Shower.ink)
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = InkGray,
                modifier = Modifier.size(20.dp),
            )
        }
    }
    if (divider) SettingsDivider()
}

@Composable
private fun ShowerQuickDeviceSelector(s: ShowerUiState, model: ShowerViewModel) {
    val enabled = !s.busy && !s.active && !s.unknown
    SettingsSection("更换设备") {
        s.devices.forEachIndexed { idx, device ->
            val selected = device.sn == s.selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled && !selected) { model.select(device.sn) }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = { model.select(device.sn) }, enabled = enabled)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp),
                ) {
                    Text(device.name, color = InkDark, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                    Text(
                        text = buildString {
                            append("设备编号 ${device.sn}")
                            if (device.mac.isNotBlank()) append(" · ${device.mac}")
                        },
                        color = InkGray,
                        fontSize = 11.sp,
                    )
                }
            }
            if (idx < s.devices.lastIndex) SettingsDivider()
        }
    }
}

@Composable
internal fun ShowerLogin(
    s: ShowerUiState,
    model: ShowerViewModel,
    showHeading: Boolean = true,
    submitLabel: String = "登录洗澡账户",
) {
    LifeCard {
        if (showHeading) {
            Text("登录洗澡账户", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(6.dp))
            Text("首次登录后，下次直接开水", color = InkGray, fontSize = 12.sp)
            Spacer(Modifier.height(22.dp))
        }
        ShowerLoginFields(
            phone = s.phone,
            secret = s.secret,
            smsMode = s.smsMode,
            smsSeconds = s.smsSeconds,
            busy = s.busy,
            onPhone = model::phone,
            onSecret = model::secret,
            onMode = model::mode,
            onSms = model::sendSms,
            onLogin = model::login,
            submitLabel = submitLabel,
        )
    }
}

@Composable
private fun ShowerLoginFields(
    phone: String,
    secret: String,
    smsMode: Boolean,
    smsSeconds: Int,
    busy: Boolean,
    onPhone: (String) -> Unit,
    onSecret: (String) -> Unit,
    onMode: () -> Unit,
    onSms: () -> Unit,
    onLogin: () -> Unit,
    submitLabel: String,
) {
    OutlinedTextField(
        value = phone,
        onValueChange = onPhone,
        label = { Text("手机号") },
        singleLine = true,
        enabled = !busy,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = secret,
            onValueChange = onSecret,
            label = { Text(if (smsMode) "短信验证码" else "密码") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.weight(1f),
            visualTransformation = if (smsMode) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = if (smsMode) KeyboardType.Number else KeyboardType.Password),
        )
        if (smsMode) {
            TextButton(
                onClick = onSms,
                enabled = !busy && phone.matches(Regex("1\\d{10}")) && smsSeconds == 0,
                modifier = Modifier.width(112.dp),
            ) {
                Text(if (smsSeconds > 0) "${smsSeconds}s 后重发" else "发送验证码", fontSize = 12.sp)
            }
        }
    }
    TextButton(onClick = onMode, enabled = !busy) {
        Text(if (smsMode) "使用密码登录" else "使用验证码登录", fontSize = 12.sp)
    }
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = onLogin,
        enabled = !busy && phone.matches(Regex("1\\d{10}")) && secret.isNotBlank(),
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = ServiceKind.Shower.action, contentColor = Color.White),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
        else Text(submitLabel, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(12.dp))
    Text("登录信息加密保存在本机", color = InkGray, fontSize = 12.sp)
}
