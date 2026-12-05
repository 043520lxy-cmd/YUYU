package com.fengkao.timetable.ui.laundry

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fengkao.timetable.data.laundry.LaundryCombinedOrderDetail
import com.fengkao.timetable.data.laundry.LaundryDevice
import com.fengkao.timetable.data.laundry.LaundryDeviceContent
import com.fengkao.timetable.data.laundry.LaundryDeviceType
import com.fengkao.timetable.data.laundry.LaundryMode
import com.fengkao.timetable.data.laundry.LaundryNotifier
import com.fengkao.timetable.data.laundry.LaundryOrder
import com.fengkao.timetable.data.laundry.LaundryOrderStatus
import com.fengkao.timetable.data.laundry.LaundryPaymentChannel
import com.fengkao.timetable.data.laundry.LaundryReminderPrefs
import com.fengkao.timetable.data.laundry.LaundryReservation
import com.fengkao.timetable.data.laundry.formatCents
import com.fengkao.timetable.data.laundry.formatRemainingDuration
import com.fengkao.timetable.ui.navigation.PageStack
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.Hairline
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.appBackground
import com.fengkao.timetable.ui.water.ServiceTone
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle

private const val PAGE_LAUNDRY_MAIN = "laundry_main"
private const val PAGE_LAUNDRY_CATEGORY = "laundry_category"
private const val PAGE_LAUNDRY_DEVICE = "laundry_device"
private const val PAGE_LAUNDRY_ORDERS = "laundry_orders"
private const val PAGE_LAUNDRY_ORDER_DETAIL = "laundry_order_detail"
private const val PAGE_LAUNDRY_MINE = "laundry_mine"

private val DetailCardShape = RoundedRectangle(20.dp, RoundedCornerStyle.Continuous)
private val ActionButtonShape = RoundedRectangle(16.dp, RoundedCornerStyle.Continuous)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 校园洗衣主页面：
 * - 首页：右上角「订单」「我的」+ 三张卡片（洗衣机、烘干机、洗鞋机）+ 扫一扫入口 + 最近洗护订单；
 * - 品类页：楼栋切换、房间筛选与设备分页列表；
 * - 设备模式下单页：模式与价格选择（支持干衣可变时长、桶自洁、下单前验证码）；
 * - 订单与详情页：余额/零元/支付宝付款、双端状态核对、付款后验证码与用户确认启动；
 * - 我的页：智慧笑联密码登录/余额信息与洗护完成提醒设置。
 */
@Composable
fun LaundryScreen(
    model: LaundryViewModel = viewModel(),
    onBack: () -> Unit = {},
) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val stateHolder = rememberSaveableStateHolder()

    var subStack by rememberSaveable { mutableStateOf(listOf(PAGE_LAUNDRY_MAIN)) }
    var activeCategory by rememberSaveable { mutableStateOf(LaundryDeviceType.WASHER) }
    var selectedOrderId by rememberSaveable { mutableStateOf<String?>(null) }

    fun pushPage(page: String) {
        if (subStack.lastOrNull() != page) {
            subStack = subStack + page
        }
    }

    fun popPage() {
        if (subStack.size > 1) {
            subStack = subStack.dropLast(1)
        } else {
            onBack()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            model.showMessage("未授予通知权限，将无法推送洗护完成提醒", isError = true)
        }
    }

    fun ensureNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val qrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val raw = result.contents ?: return@rememberLauncherForActivityResult
        model.handleQrScan(raw) {
            pushPage(PAGE_LAUNDRY_DEVICE)
        }
    }

    fun launchScanner() {
        qrScanner.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt("扫描洗衣机 / 烘干机 / 洗鞋机二维码")
                .setBeepEnabled(false)
                .setOrientationLocked(false),
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) launchScanner()
        else model.showMessage("请开启相机权限以扫描设备二维码", isError = true)
    }

    fun requestQrScan() {
        if (!state.loggedIn) {
            model.showMessage("请先登录账号后再扫码使用设备")
            pushPage(PAGE_LAUNDRY_MINE)
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            launchScanner()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(state.loggedIn) {
        if (state.loggedIn) {
            model.refreshHomeIfLoggedIn()
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(msg)
        model.clearMessage()
    }

    Box(Modifier.fillMaxSize()) {
        PageStack(
            stack = subStack,
            onBack = ::popPage,
        ) { page ->
            stateHolder.SaveableStateProvider(page) {
                when (page) {
                    PAGE_LAUNDRY_MAIN -> LaundryMainPage(
                        state = state,
                        onBack = onBack,
                        onOpenOrders = {
                            if (state.loggedIn) model.refreshOrders(append = false)
                            pushPage(PAGE_LAUNDRY_ORDERS)
                        },
                        onOpenMine = { pushPage(PAGE_LAUNDRY_MINE) },
                        onOpenCategory = { type ->
                            if (!state.loggedIn) {
                                model.showMessage("请先登录智慧笑联账号")
                                pushPage(PAGE_LAUNDRY_MINE)
                            } else {
                                activeCategory = type
                                model.loadCategory(type)
                                pushPage(PAGE_LAUNDRY_CATEGORY)
                            }
                        },
                        onScanQr = ::requestQrScan,
                        onOpenOrder = { order ->
                            selectedOrderId = order.orderId
                            model.loadOrderDetail(order.orderId)
                            pushPage(PAGE_LAUNDRY_ORDER_DETAIL)
                        },
                        onToggleOrderReminder = { order ->
                            if (!order.reminderEnabled) ensureNotificationPermissionIfNeeded()
                            model.toggleOrderReminder(order.orderId, !order.reminderEnabled)
                        },
                    )

                    PAGE_LAUNDRY_CATEGORY -> LaundryCategoryPage(
                        category = activeCategory,
                        state = state,
                        onBack = ::popPage,
                        onRefresh = {
                            model.loadCategory(
                                type = activeCategory,
                                overrideBuildingId = state.categoryState.activeBuilding?.id,
                                roomId = state.categoryState.selectedRoomId,
                            )
                        },
                        onScanQr = ::requestQrScan,
                        onSelectBuilding = { buildingId ->
                            model.loadCategory(type = activeCategory, overrideBuildingId = buildingId, roomId = 0L)
                        },
                        onSelectRoom = { roomId ->
                            model.loadCategory(
                                type = activeCategory,
                                overrideBuildingId = state.categoryState.activeBuilding?.id,
                                roomId = roomId,
                            )
                        },
                        onLoadMore = model::loadMoreCategoryDevices,
                        onSelectDevice = { device ->
                            model.openDeviceFromList(device) {
                                pushPage(PAGE_LAUNDRY_DEVICE)
                            }
                        },
                    )

                    PAGE_LAUNDRY_DEVICE -> {
                        val content = state.activeDeviceContent
                        if (content == null && !state.activeDeviceLoading) {
                            LaunchedEffect(Unit) { popPage() }
                        } else {
                            LaundryDeviceOrderPage(
                                content = content,
                                loading = state.activeDeviceLoading,
                                busy = state.busy,
                                preOrderVerified = content != null && state.preOrderVerifiedDeviceId == content.deviceId,
                                onBack = ::popPage,
                                onRequestVerifyCode = { deviceId -> model.requestPreOrderVerifyCode(deviceId) },
                                onCreateOrder = { mode, cleanSelf, dryMinutes ->
                                    if (content != null) {
                                        model.createOrder(
                                            content = content,
                                            mode = mode,
                                            cleanSelfMode = cleanSelf,
                                            dryMinutes = dryMinutes,
                                        ) { orderId ->
                                            selectedOrderId = orderId
                                            pushPage(PAGE_LAUNDRY_ORDER_DETAIL)
                                        }
                                    }
                                },
                            )
                        }
                    }

                    PAGE_LAUNDRY_ORDERS -> LaundryOrdersPage(
                        orders = state.orders,
                        hasMore = state.hasMoreOrders,
                        busy = state.busy,
                        nowMillis = state.nowMillis,
                        onBack = ::popPage,
                        onRefresh = { model.refreshOrders(append = false) },
                        onLoadMore = { model.refreshOrders(append = true) },
                        onOpenOrder = { order ->
                            selectedOrderId = order.orderId
                            model.loadOrderDetail(order.orderId)
                            pushPage(PAGE_LAUNDRY_ORDER_DETAIL)
                        },
                    )

                    PAGE_LAUNDRY_ORDER_DETAIL -> {
                        val orderId = selectedOrderId
                        val detail = state.activeOrderDetail?.takeIf { it.order.orderId == orderId }
                        val fallbackOrder = state.orders.firstOrNull { it.orderId == orderId }
                        if (orderId == null || (detail == null && fallbackOrder == null && !state.activeOrderLoading)) {
                            LaunchedEffect(Unit) { popPage() }
                        } else {
                            LaundryOrderDetailPage(
                                detail = detail,
                                fallbackOrder = fallbackOrder,
                                channels = state.activePaymentChannels,
                                balanceCents = state.authState.balanceCents,
                                loading = state.activeOrderLoading,
                                busy = state.busy,
                                postPayVerified = state.postPayVerifiedOrderId == orderId,
                                nowMillis = state.nowMillis,
                                onBack = ::popPage,
                                onRefresh = { model.loadOrderDetail(orderId) },
                                onPayZero = { model.payZero(orderId) },
                                onPayBalance = { fen -> model.payWithBalance(orderId, fen) },
                                onPayAlipay = { fen ->
                                    val activity = context.findActivity()
                                    if (activity == null) {
                                        model.showMessage("无法获取页面上下文以拉起支付宝", isError = true)
                                    } else {
                                        model.payWithAlipay(activity, orderId, fen)
                                    }
                                },
                                onCancelOrder = { model.cancelPendingOrder(orderId) },
                                onRequestVerifyCode = { model.requestPostPayVerifyCode(orderId) },
                                onConfirmStart = {
                                    ensureNotificationPermissionIfNeeded()
                                    model.confirmOpenDevice(orderId)
                                },
                                onToggleReminder = { current ->
                                    if (!current.reminderEnabled) ensureNotificationPermissionIfNeeded()
                                    model.toggleOrderReminder(current.orderId, !current.reminderEnabled)
                                },
                            )
                        }
                    }

                    PAGE_LAUNDRY_MINE -> LaundryMinePage(
                        state = state,
                        notificationsEnabled = LaundryNotifier.canNotify(context),
                        onBack = ::popPage,
                        onLogin = { mobile, password ->
                            model.login(mobile, password) { popPage() }
                        },
                        onRefreshAccount = { model.refreshHomeIfLoggedIn() },
                        onLogout = model::logout,
                        onUpdateReminderPrefs = { prefs ->
                            if (prefs.enabled) ensureNotificationPermissionIfNeeded()
                            model.updateReminderPrefs(prefs)
                        },
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 86.dp),
        )
    }

    if (state.verifyCodePrompt != null) {
        VerifyCodeDialog(
            onDismiss = model::dismissVerifyPrompt,
            onSubmit = { input -> model.submitVerifyCodeInput(input) },
        )
    }
}

@Composable
private fun LaundryMainPage(
    state: LaundryUiState,
    onBack: () -> Unit,
    onOpenOrders: () -> Unit,
    onOpenMine: () -> Unit,
    onOpenCategory: (LaundryDeviceType) -> Unit,
    onScanQr: () -> Unit,
    onOpenOrder: (LaundryOrder) -> Unit,
    onToggleOrderReminder: (LaundryOrder) -> Unit,
) {
    val runningOrders = state.runningOrders
    val recentFinishedOrders = remember(state.orders, runningOrders) {
        val runningIds = runningOrders.map { it.orderId }.toSet()
        state.orders.filterNot { it.orderId in runningIds }.take(5)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        // 与校园快递保持一致的顶部栏：返回 +「校园洗衣」+ 右上角「订单」「设置」
        LaundryTopBar(
            title = "校园洗衣",
            onBack = onBack,
            actions = {
                IconButton(onClick = onOpenOrders) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                        contentDescription = "订单列表",
                        tint = InkDark,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(onClick = onOpenMine) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "洗衣设置",
                        tint = InkDark,
                        modifier = Modifier.size(21.dp),
                    )
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 三张 WebP 设备卡片：上排「洗衣」「干衣」，下排通栏「洗鞋」
            item(key = "category_bento") {
                LaundryCategoryBentoSection(
                    runningOrders = runningOrders,
                    nowMillis = state.nowMillis,
                    onOpenCategory = onOpenCategory,
                )
            }

            // 深蓝渐变扫一扫入口
            item(key = "scan_entry") {
                LaundryScanEntryCard(onScanClick = onScanQr)
            }

            // 最近洗护标题行
            item(key = "recent_orders_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "最近洗护",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedRectangle(8.dp, RoundedCornerStyle.Continuous))
                            .clickable(onClick = onOpenOrders)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "全部订单",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = LaundryBlueAccent,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = null,
                            tint = LaundryBlueAccent,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }

            if (runningOrders.isEmpty() && recentFinishedOrders.isEmpty()) {
                item(key = "recent_orders_empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .clickable(enabled = !state.loggedIn, onClick = onOpenMine)
                            .padding(horizontal = 20.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                            contentDescription = null,
                            modifier = Modifier.size(30.dp),
                            tint = InkGray,
                        )
                        Text(
                            text = if (state.loggedIn) "暂无最近洗护订单" else "登录后查看最近洗护订单",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = InkMid,
                        )
                    }
                }
            } else {
                items(runningOrders, key = { "recent_running_${it.orderId}" }) { order ->
                    LaundryRunningOrderCard(
                        order = order,
                        nowMillis = state.nowMillis,
                        onOpenOrder = { onOpenOrder(order) },
                        onToggleReminder = { onToggleOrderReminder(order) },
                    )
                }
                items(recentFinishedOrders, key = { "recent_history_${it.orderId}" }) { order ->
                    LaundryOrderCard(
                        order = order,
                        nowMillis = state.nowMillis,
                        onClick = { onOpenOrder(order) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LaundryCategoryPage(
    category: LaundryDeviceType,
    state: LaundryUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onScanQr: () -> Unit,
    onSelectBuilding: (Long) -> Unit,
    onSelectRoom: (Long) -> Unit,
    onLoadMore: () -> Unit,
    onSelectDevice: (LaundryDevice) -> Unit,
) {
    val cat = state.categoryState
    val tone = laundryTypeTone(category)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        LaundryTopBar(
            title = category.label,
            onBack = onBack,
            actions = {
                IconButton(onClick = onScanQr) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = "扫一扫", tint = InkDark, modifier = Modifier.size(21.dp))
                }
                IconButton(onClick = onRefresh, enabled = !cat.loading) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = InkDark, modifier = Modifier.size(21.dp))
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (cat.buildings.isNotEmpty()) {
                item(key = "building_selector") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        cat.buildings.forEach { b ->
                            FilterChip(
                                selected = cat.activeBuilding?.id == b.id,
                                onClick = { onSelectBuilding(b.id) },
                                label = { Text(b.name, fontSize = 12.sp) },
                            )
                        }
                    }
                }
            }

            if (cat.rooms.isNotEmpty()) {
                item(key = "room_selector") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = cat.selectedRoomId == 0L,
                            onClick = { onSelectRoom(0L) },
                            label = { Text("全部房间", fontSize = 12.sp) },
                        )
                        cat.rooms.forEach { room ->
                            FilterChip(
                                selected = cat.selectedRoomId == room.id,
                                onClick = { onSelectRoom(room.id) },
                                label = { Text(room.displayName, fontSize = 12.sp) },
                            )
                        }
                    }
                }
            }

            if (cat.deviceNum > 0 || cat.activeBuilding != null) {
                item(key = "summary_line") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = cat.activeBuilding?.name ?: category.label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = InkDark,
                        )
                        Text(
                            text = "空闲 ${cat.freeNum} / 共 ${cat.deviceNum} 台",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = tone.glyph,
                        )
                    }
                }
            }

            if (cat.loading && cat.devices.isEmpty()) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = tone.glyph)
                    }
                }
            } else if (cat.devices.isEmpty()) {
                item(key = "empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .padding(horizontal = 20.dp, vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = laundryTypeIcon(category),
                            contentDescription = null,
                            modifier = Modifier.size(30.dp),
                            tint = tone.glyph,
                        )
                        Text("当前楼栋暂无${category.label}", fontSize = 14.sp, color = InkMid)
                    }
                }
            } else {
                items(cat.devices, key = { it.deviceId }) { device ->
                    LaundryDeviceCard(
                        device = device,
                        nowMillis = state.nowMillis,
                        onClick = { onSelectDevice(device) },
                    )
                }
                if (cat.hasMore) {
                    item(key = "load_more") {
                        OutlinedButton(
                            onClick = onLoadMore,
                            enabled = !cat.loading,
                            shape = ActionButtonShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (cat.loading) "加载中…" else "加载更多设备", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LaundryDeviceOrderPage(
    content: LaundryDeviceContent?,
    loading: Boolean,
    busy: Boolean,
    preOrderVerified: Boolean,
    onBack: () -> Unit,
    onRequestVerifyCode: (String) -> Unit,
    onCreateOrder: (mode: LaundryMode, cleanSelf: LaundryMode?, dryMinutes: Int?) -> Unit,
) {
    var selectedModeIndex by rememberSaveable(content?.deviceId) { mutableIntStateOf(0) }
    var useCleanSelf by rememberSaveable(content?.deviceId) { mutableStateOf(false) }
    val selectedMode = content?.modes?.getOrNull(selectedModeIndex)
    var dryMinutes by rememberSaveable(content?.deviceId, selectedModeIndex) {
        mutableIntStateOf(selectedMode?.durationMinutes ?: 30)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        LaundryTopBar(title = "选择模式", onBack = onBack)

        if (loading || content == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ServiceTone.Green.glyph)
            }
            return
        }

        val tone = laundryTypeTone(content.deviceType)
        val cleanSelfMode = if (useCleanSelf) content.cleanSelfModes.firstOrNull() else null
        val estimatedTotalFen = (selectedMode?.priceForDryMinutes(dryMinutes) ?: 0) + (cleanSelfMode?.priceCents ?: 0)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "device_info") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DetailCardShape)
                        .background(CardWhite)
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(ActionButtonShape)
                            .background(tone.container),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(laundryTypeIcon(content.deviceType), contentDescription = null, modifier = Modifier.size(26.dp), tint = tone.glyph)
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(content.deviceName, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = InkDark)
                        Text(
                            text = buildString {
                                append(content.deviceType.label)
                                append(" · ")
                                append(if (content.reservation == LaundryReservation.QR_SCAN) "现场扫码" else "列表选用")
                                if (content.location.isNotBlank()) {
                                    append(" · ")
                                    append(content.location)
                                }
                            },
                            fontSize = 12.sp,
                            color = InkMid,
                        )
                        if (content.needButton) {
                            Text("该设备启动时可能需配合实体机身按键确认", fontSize = 11.sp, color = ServiceTone.Amber.glyph)
                        }
                    }
                }
            }

            item(key = "modes_list") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DetailCardShape)
                        .background(CardWhite)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(content.deviceType.modeFieldLabel, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = InkDark)
                    if (content.modes.isEmpty()) {
                        Text("该设备暂未返回可用模式", fontSize = 13.sp, color = InkGray)
                    } else {
                        content.modes.forEachIndexed { idx, mode ->
                            val selected = idx == selectedModeIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ActionButtonShape)
                                    .then(
                                        if (selected) Modifier.background(tone.container)
                                        else Modifier.background(appBackground()),
                                    )
                                    .then(if (selected) Modifier.border(1.5.dp, tone.glyph, ActionButtonShape) else Modifier)
                                    .clickable { selectedModeIndex = idx }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(mode.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = InkDark)
                                    Text(
                                        text = if (mode.isVariableDry) {
                                            "可选 ${mode.minDryMinutes}-${mode.maxDryMinutes} 分钟"
                                        } else {
                                            "约 ${mode.durationMinutes} 分钟"
                                        },
                                        fontSize = 12.sp,
                                        color = InkMid,
                                    )
                                }
                                Text(
                                    text = mode.formatPrice(if (selected && mode.isVariableDry) dryMinutes else null),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = tone.glyph,
                                )
                            }
                        }
                    }
                }
            }

            // 干衣可变时长选择
            if (content.deviceType == LaundryDeviceType.DRYER && selectedMode?.isVariableDry == true) {
                item(key = "dry_time_stepper") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("烘干时长", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = InkDark)
                            Text("步长 ${selectedMode.stepMinutes} 分钟", fontSize = 12.sp, color = InkGray)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconButton(
                                onClick = { dryMinutes = (dryMinutes - selectedMode.stepMinutes).coerceAtLeast(selectedMode.minDryMinutes) },
                                enabled = dryMinutes > selectedMode.minDryMinutes,
                            ) {
                                Icon(Icons.Outlined.Remove, contentDescription = "减少时长", tint = InkDark)
                            }
                            Text("${dryMinutes} 分钟", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = InkDark)
                            IconButton(
                                onClick = { dryMinutes = (dryMinutes + selectedMode.stepMinutes).coerceAtMost(selectedMode.maxDryMinutes) },
                                enabled = dryMinutes < selectedMode.maxDryMinutes,
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "增加时长", tint = InkDark)
                            }
                        }
                    }
                }
            }

            // 可选桶自洁
            if (content.cleanSelfModes.isNotEmpty()) {
                val firstClean = content.cleanSelfModes.first()
                item(key = "clean_self") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("附加${firstClean.name}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = InkDark)
                            Text("约 ${firstClean.durationMinutes} 分钟 · ${firstClean.formatPrice()}", fontSize = 12.sp, color = InkGray)
                        }
                        Switch(checked = useCleanSelf, onCheckedChange = { useCleanSelf = it })
                    }
                }
            }

            // 下单前设备验证码
            if (content.requiresPreOrderVerifyCode && !preOrderVerified) {
                item(key = "pre_verify") {
                    OutlinedButton(
                        onClick = { onRequestVerifyCode(content.deviceId) },
                        enabled = !busy,
                        shape = ActionButtonShape,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("获取设备屏幕验证码并核对", fontSize = 13.sp)
                    }
                }
            }

            item(key = "submit_order") {
                Button(
                    onClick = {
                        selectedMode?.let { mode ->
                            onCreateOrder(
                                mode,
                                cleanSelfMode,
                                if (content.deviceType == LaundryDeviceType.DRYER) dryMinutes else null,
                            )
                        }
                    },
                    enabled = !busy && selectedMode != null,
                    shape = ActionButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tone.glyph,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text(
                            text = "确认下单 · ${formatCents(estimatedTotalFen)}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LaundryOrdersPage(
    orders: List<LaundryOrder>,
    hasMore: Boolean,
    busy: Boolean,
    nowMillis: Long,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenOrder: (LaundryOrder) -> Unit,
) {
    var showActiveOnly by rememberSaveable { mutableStateOf(false) }
    var typeFilter by rememberSaveable { mutableStateOf<LaundryDeviceType?>(null) }

    val filtered = remember(orders, showActiveOnly, typeFilter) {
        orders.filter { order ->
            val tabOk = !showActiveOnly || order.status.isActive
            val typeOk = typeFilter == null || order.deviceType == typeFilter
            tabOk && typeOk
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        LaundryTopBar(
            title = "洗护订单",
            onBack = onBack,
            actions = {
                IconButton(onClick = onRefresh, enabled = !busy) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新订单", tint = InkDark, modifier = Modifier.size(21.dp))
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "order_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !showActiveOnly,
                            onClick = { showActiveOnly = false },
                            label = { Text("全部（${orders.size}）", fontSize = 12.sp) },
                        )
                        val activeCount = orders.count { it.status.isActive }
                        FilterChip(
                            selected = showActiveOnly,
                            onClick = { showActiveOnly = true },
                            label = { Text("待处理/进行中（$activeCount）", fontSize = 12.sp) },
                        )
                    }
                    LaundryTypeFilterRow(selectedType = typeFilter, onSelect = { typeFilter = it })
                }
            }

            if (filtered.isEmpty()) {
                item(key = "empty_orders") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .padding(vertical = 30.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ReceiptLong, contentDescription = null, modifier = Modifier.size(32.dp), tint = InkGray)
                        Text("暂无洗护订单", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = InkMid)
                    }
                }
            } else {
                items(filtered, key = { it.orderId }) { order ->
                    LaundryOrderCard(
                        order = order,
                        nowMillis = nowMillis,
                        onClick = { onOpenOrder(order) },
                    )
                }
                if (hasMore) {
                    item(key = "load_more_orders") {
                        OutlinedButton(
                            onClick = onLoadMore,
                            enabled = !busy,
                            shape = ActionButtonShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (busy) "加载中…" else "加载更多订单", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LaundryOrderDetailPage(
    detail: LaundryCombinedOrderDetail?,
    fallbackOrder: LaundryOrder?,
    channels: List<LaundryPaymentChannel>,
    balanceCents: Long,
    loading: Boolean,
    busy: Boolean,
    postPayVerified: Boolean,
    nowMillis: Long,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onPayZero: () -> Unit,
    onPayBalance: (Int) -> Unit,
    onPayAlipay: (Int) -> Unit,
    onCancelOrder: () -> Unit,
    onRequestVerifyCode: () -> Unit,
    onConfirmStart: () -> Unit,
    onToggleReminder: (LaundryOrder) -> Unit,
) {
    val order = detail?.order ?: fallbackOrder
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        LaundryTopBar(
            title = "订单详情",
            onBack = onBack,
            actions = {
                IconButton(onClick = onRefresh, enabled = !loading && !busy) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新查单", tint = InkDark, modifier = Modifier.size(21.dp))
                }
            },
        )

        if (order == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ServiceTone.Green.glyph)
            }
            return
        }

        val tone = laundryTypeTone(order.deviceType)
        val platformStatus = detail?.platformStatus ?: order.status
        val payableFen = detail?.payableAmountFen ?: order.pendingAmountCents.takeIf { it > 0 } ?: order.actualPayCents

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 状态 2：进行中实时剩余时间进度卡
            if (order.status == LaundryOrderStatus.RUNNING) {
                val remainSec = order.remainingSecondsAt(nowMillis) ?: detail?.remainingSeconds ?: 0
                val totalSec = (order.durationMinutes.coerceAtLeast(1) * 60).toFloat()
                val progress = (1f - remainSec / totalSec).coerceIn(0f, 1f)
                item(key = "running_progress") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DetailCardShape)
                            .background(tone.container)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("设备运行中 · 剩余时间", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = tone.glyph)
                        Text(formatRemainingDuration(remainSec), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = InkDark)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedRectangle(6.dp, RoundedCornerStyle.Continuous)),
                            color = tone.glyph,
                            trackColor = CardWhite.copy(alpha = 0.7f),
                        )
                    }
                }
            }

            // 状态 0：待付款 -> 零元确认 / 余额支付 / 支付宝支付 / 取消订单
            if (platformStatus == LaundryOrderStatus.PENDING_PAY) {
                item(key = "payment_panel") {
                    val alipaySupported = channels.any { it.isAlipayAppSupported }
                    val hasWechat = channels.any { it.isWeChat }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("订单待付款 · ${formatCents(payableFen)}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = InkDark)
                        if (payableFen <= 0) {
                            Button(
                                onClick = onPayZero,
                                enabled = !busy,
                                shape = ActionButtonShape,
                                colors = ButtonDefaults.buttonColors(containerColor = ServiceTone.Green.glyph, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text("确认零元订单", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Button(
                                onClick = { onPayBalance(payableFen) },
                                enabled = !busy,
                                shape = ActionButtonShape,
                                colors = ButtonDefaults.buttonColors(containerColor = ServiceTone.Green.glyph, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text("余额支付（可用 ${formatCents(balanceCents)}）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (alipaySupported) {
                                Button(
                                    onClick = { onPayAlipay(payableFen) },
                                    enabled = !busy,
                                    shape = ActionButtonShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = ServiceTone.Blue.glyph, contentColor = Color.White),
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                ) {
                                    Text("支付宝支付", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (hasWechat) {
                                Text("微信支付暂未在聚合端独立开放，请使用余额或支付宝", fontSize = 11.sp, color = InkGray)
                            }
                        }
                        OutlinedButton(
                            onClick = onCancelOrder,
                            enabled = !busy,
                            shape = ActionButtonShape,
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) {
                            Text("取消待付款订单", fontSize = 13.sp)
                        }
                    }
                }
            }

            // 状态 1：已支付 -> 核对两侧状态、桶自洁、验证码与用户确认启动
            if (platformStatus == LaundryOrderStatus.PAID) {
                item(key = "start_device_panel") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("订单已支付，准备启动设备", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = InkDark)
                        Text(
                            text = "平台状态：${detail?.platformStatus?.label ?: "已支付"} · 设备侧状态：${detail?.deviceStatus?.label ?: "查询中"}",
                            fontSize = 12.sp,
                            color = InkMid,
                        )
                        if (detail?.needButton == true) {
                            Text("提示：请按机器提示确认舱门已关好及实体按键状态", fontSize = 12.sp, color = ServiceTone.Amber.glyph)
                        }
                        if (detail?.isSelfCleaningInProgress == true) {
                            Text(
                                text = "当前正在进行桶自洁，请等待自洁结束后点击右上角刷新，再确认启动正式洗护。",
                                fontSize = 12.sp,
                                color = ServiceTone.Blue.glyph,
                            )
                        } else {
                            if (detail?.requiresPostPayVerifyCode == true && !postPayVerified) {
                                OutlinedButton(
                                    onClick = onRequestVerifyCode,
                                    enabled = !busy,
                                    shape = ActionButtonShape,
                                    modifier = Modifier.fillMaxWidth().height(46.dp),
                                ) {
                                    Text("下发设备验证码并核对", fontSize = 13.sp)
                                }
                            }
                            Button(
                                onClick = onConfirmStart,
                                enabled = !busy && detail?.bothSidesPaid == true,
                                shape = ActionButtonShape,
                                colors = ButtonDefaults.buttonColors(containerColor = tone.glyph, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("确认启动设备", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            item(key = "receipt") {
                LaundryOrderDetailCard(order = order, nowMillis = nowMillis)
            }

            if (order.status == LaundryOrderStatus.RUNNING) {
                item(key = "running_reminder") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = ServiceTone.Green.glyph)
                            Text("洗护完成提醒", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = InkDark)
                        }
                        Switch(checked = order.reminderEnabled, onCheckedChange = { onToggleReminder(order) })
                    }
                }
            }
        }
    }
}

/**
 * 极简「我的」页：账号密码登录 / 个人余额 + 洗护完成提醒设置。
 */
@Composable
private fun LaundryMinePage(
    state: LaundryUiState,
    notificationsEnabled: Boolean,
    onBack: () -> Unit,
    onLogin: (mobile: String, password: String) -> Unit,
    onRefreshAccount: () -> Unit,
    onLogout: () -> Unit,
    onUpdateReminderPrefs: (LaundryReminderPrefs) -> Unit,
) {
    val prefs = state.reminderPrefs
    val auth = state.authState
    var mobile by rememberSaveable { mutableStateOf(auth.mobile) }
    var password by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        LaundryTopBar(
            title = "洗衣设置",
            onBack = onBack,
            actions = {
                if (auth.loggedIn) {
                    IconButton(onClick = onRefreshAccount) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新账号", tint = InkDark, modifier = Modifier.size(21.dp))
                    }
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "account_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DetailCardShape)
                        .background(CardWhite)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (auth.loggedIn) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(ActionButtonShape)
                                    .background(ServiceTone.Green.container),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Person, contentDescription = null, tint = ServiceTone.Green.glyph, modifier = Modifier.size(24.dp))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = auth.nickName.ifBlank { auth.maskedMobile.ifBlank { "已登录账号" } },
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = InkDark,
                                )
                                Text(
                                    text = listOf(auth.schoolName, auth.maskedMobile).filter { it.isNotBlank() }.joinToString(" · "),
                                    fontSize = 12.sp,
                                    color = InkGray,
                                )
                            }
                        }

                        HorizontalDivider(color = Hairline)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text("账户余额", fontSize = 12.sp, color = InkGray)
                                Text(formatCents(auth.balanceCents), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = ServiceTone.Green.glyph)
                            }
                            if (auth.frozenCents > 0L) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("冻结金额", fontSize = 12.sp, color = InkGray)
                                    Text(formatCents(auth.frozenCents), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = InkMid)
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onLogout,
                            enabled = !state.busy,
                            shape = ActionButtonShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("退出登录", fontSize = 13.sp)
                        }
                    } else {
                        Text("登录智慧笑联账号", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = InkDark)
                        Text("密码仅用于本次认证，不会保存在本地", fontSize = 12.sp, color = InkGray)
                        OutlinedTextField(
                            value = mobile,
                            onValueChange = { mobile = it.filter(Char::isDigit).take(11) },
                            label = { Text("手机号") },
                            singleLine = true,
                            enabled = !state.busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("密码") },
                            singleLine = true,
                            enabled = !state.busy,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { onLogin(mobile, password) },
                            enabled = !state.busy && mobile.length == 11 && password.isNotBlank(),
                            shape = ActionButtonShape,
                            colors = ButtonDefaults.buttonColors(containerColor = ServiceTone.Green.glyph, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            if (state.busy) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Text("登录", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            item(key = "reminder_prefs") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DetailCardShape)
                        .background(CardWhite)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("洗护完成提醒", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = InkDark)
                    if (!notificationsEnabled) {
                        Text("系统通知权限尚未开启，开启提醒后请允许推送通知。", fontSize = 12.sp, color = ServiceTone.Amber.glyph)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("开启完成提醒", fontSize = 14.sp, color = InkDark)
                            Text("洗护即将结束及完成时发送系统通知", fontSize = 12.sp, color = InkGray)
                        }
                        Switch(
                            checked = prefs.enabled,
                            onCheckedChange = { onUpdateReminderPrefs(prefs.copy(enabled = it)) },
                        )
                    }
                    HorizontalDivider(color = Hairline)
                    Text("提前预警时间", fontSize = 13.sp, color = InkMid)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 3, 5, 10).forEach { mins ->
                            FilterChip(
                                selected = prefs.preNotifyMinutes == mins,
                                onClick = { onUpdateReminderPrefs(prefs.copy(preNotifyMinutes = mins)) },
                                label = { Text(if (mins == 0) "不提前" else "提前 ${mins} 分", fontSize = 12.sp) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("运行结束准点提醒", fontSize = 14.sp, color = InkDark)
                        Switch(
                            checked = prefs.notifyOnFinish,
                            onCheckedChange = { onUpdateReminderPrefs(prefs.copy(notifyOnFinish = it)) },
                        )
                    }
                }
            }
        }
    }
}
