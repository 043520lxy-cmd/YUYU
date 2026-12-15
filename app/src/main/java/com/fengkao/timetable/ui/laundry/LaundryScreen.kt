package com.fengkao.timetable.ui.laundry

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AlarmOn
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fengkao.timetable.notify.BackgroundHealth
import com.fengkao.timetable.data.laundry.LaundryAddOn
import com.fengkao.timetable.data.laundry.LaundryAddOnGroup
import com.fengkao.timetable.data.laundry.LaundryCombinedOrderDetail
import com.fengkao.timetable.data.laundry.LaundryDevice
import com.fengkao.timetable.data.laundry.LaundryDeviceContent
import com.fengkao.timetable.data.laundry.LaundryDeviceStatus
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
import com.fengkao.timetable.ui.profile.AccountItem
import com.fengkao.timetable.ui.profile.DangerFg
import com.fengkao.timetable.ui.profile.SettingsDivider
import com.fengkao.timetable.ui.profile.SettingsHint
import com.fengkao.timetable.ui.profile.SettingsItem
import com.fengkao.timetable.ui.profile.SettingsSection
import com.fengkao.timetable.ui.profile.SettingsSwitchItem
import com.fengkao.timetable.ui.profile.SettingsTheme
import com.fengkao.timetable.ui.profile.SettingsValue
import com.fengkao.timetable.ui.scan.createQrScanOptions
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.Hairline
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.fengkao.timetable.ui.theme.appBackground
import com.fengkao.timetable.ui.water.ServiceTone
import com.journeyapps.barcodescanner.ScanContract
import com.kyant.shapes.Capsule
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
private val SubListShape = RoundedRectangle(12.dp, RoundedCornerStyle.Continuous)
private val DosageChipShape = RoundedRectangle(9.dp, RoundedCornerStyle.Continuous)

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
        qrScanner.launch(createQrScanOptions("扫描洗衣机 / 烘干机 / 洗鞋机二维码"))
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

    // 进入洗衣页查看状态时自动消退桌面组件「洗好请取衣」高亮窗口
    LaunchedEffect(state.orders) {
        if (state.orders.isNotEmpty()) {
            com.fengkao.timetable.widget.LaundryWidgetPrefs(context).dismissCompletedOrders(state.orders)
            com.fengkao.timetable.widget.LaundryWidgetUpdater.requestUpdateAll(context)
        }
    }

    // 响应桌面洗衣 2×2「扫码洗衣」或指定订单深链（冷启动时等待一次本地登录态校验，避免未水合误判未登录）
    LaunchedEffect(
        com.fengkao.timetable.ui.service.ServiceSelection.pendingLaundryScan,
        com.fengkao.timetable.ui.service.ServiceSelection.pendingLaundryOrderId,
    ) {
        if (com.fengkao.timetable.ui.service.ServiceSelection.pendingLaundryScan) {
            com.fengkao.timetable.ui.service.ServiceSelection.pendingLaundryScan = false
            val authed = state.loggedIn || kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    (context.applicationContext as? com.fengkao.timetable.TimetableApp)?.container?.laundryStore?.authState()?.loggedIn
                        ?: com.fengkao.timetable.data.laundry.LaundryStore(context).authState().loggedIn
                }.getOrDefault(false)
            }
            if (authed) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    launchScanner()
                } else {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            } else {
                requestQrScan()
            }
        } else {
            val orderId = com.fengkao.timetable.ui.service.ServiceSelection.pendingLaundryOrderId
            if (!orderId.isNullOrBlank()) {
                com.fengkao.timetable.ui.service.ServiceSelection.pendingLaundryOrderId = null
                selectedOrderId = orderId
                model.loadOrderDetail(orderId)
                pushPage(PAGE_LAUNDRY_ORDER_DETAIL)
            }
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
                                fromPullRefresh = true,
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
                                onCreateOrder = { mode, cleanSelf, dryMinutes, addOns ->
                                    if (content != null) {
                                        model.createOrder(
                                            content = content,
                                            mode = mode,
                                            cleanSelfMode = cleanSelf,
                                            dryMinutes = dryMinutes,
                                            addOns = addOns,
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
                        refreshing = state.ordersRefreshing,
                        nowMillis = state.nowMillis,
                        onBack = ::popPage,
                        onRefresh = { model.refreshOrders(append = false, fromPullRefresh = true) },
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
                                refreshing = state.orderDetailRefreshing,
                                busy = state.busy,
                                postPayVerified = state.postPayVerifiedOrderId == orderId,
                                nowMillis = state.nowMillis,
                                onBack = ::popPage,
                                onRefresh = { model.loadOrderDetail(orderId, fromPullRefresh = true) },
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
                        onRefreshAccount = { model.refreshAccount() },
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
    val rawCat = state.categoryState
    // 防闪烁兜底：若状态仍是上一品类的数据，立即视为空列表加载中
    val cat = if (rawCat.type == category) rawCat else LaundryCategoryUiState(type = category, loading = true)
    val tone = laundryTypeTone(category)

    val buildingOptions = remember(cat.buildings) {
        cat.buildings.map { LaundryDropdownOption(value = it.id, label = it.name) }
    }
    val hasRoomRail = cat.rooms.isNotEmpty()
    val railBg = if (IsDark) Color(0xFF151923) else Color(0xFFF1F4FA)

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
                    Icon(
                        imageVector = Icons.Outlined.QrCodeScanner,
                        contentDescription = "扫一扫",
                        tint = InkDark,
                        modifier = Modifier.size(21.dp),
                    )
                }
            },
        )

        // 顶部楼栋下拉条 + 右侧空闲统计
        if (cat.buildings.isNotEmpty() || cat.deviceNum > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (buildingOptions.isNotEmpty()) {
                    LaundryDropdownPill(
                        label = cat.activeBuilding?.name ?: "选择楼栋",
                        options = buildingOptions,
                        selectedValue = cat.activeBuilding?.id ?: -1L,
                        onSelect = onSelectBuilding,
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                if (cat.deviceNum > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (cat.freeNum > 0) Color(0xFF1FBF75) else InkGray),
                        )
                        Text(
                            text = "空闲 ${cat.freeNum}/${cat.deviceNum}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (cat.freeNum > 0) ServiceTone.Green.glyph else InkGray,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            // 左侧房间/楼层竖向导航栏
            if (hasRoomRail) {
                LazyColumn(
                    modifier = Modifier
                        .width(90.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(topEnd = 18.dp))
                        .background(railBg),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 120.dp),
                ) {
                    item(key = "room_all") {
                        RoomRailItem(
                            label = "全部",
                            selected = cat.selectedRoomId == 0L,
                            accent = tone.glyph,
                            onClick = { onSelectRoom(0L) },
                        )
                    }
                    items(cat.rooms, key = { it.id }) { room ->
                        RoomRailItem(
                            label = room.railLabel,
                            selected = cat.selectedRoomId == room.id,
                            accent = tone.glyph,
                            onClick = { onSelectRoom(room.id) },
                        )
                    }
                }
            }

            // 右侧设备双列网格 + 洗护语义下拉刷新
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                if (cat.loading && !cat.refreshing && cat.devices.isNotEmpty()) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp),
                        color = tone.glyph,
                        trackColor = Color.Transparent,
                    )
                }

                LaundryPullToRefreshBox(
                    isRefreshing = cat.refreshing,
                    onRefresh = onRefresh,
                    refreshingText = "正在刷新设备状态…",
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = if (hasRoomRail) 10.dp else 16.dp,
                            end = 14.dp,
                            top = 4.dp,
                            bottom = 120.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (cat.loading && cat.devices.isEmpty()) {
                            item(key = "loading", span = { GridItemSpan(2) }) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 56.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp), color = tone.glyph)
                                }
                            }
                        } else if (cat.devices.isEmpty()) {
                            item(key = "empty", span = { GridItemSpan(2) }) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(DetailCardShape)
                                        .background(CardWhite)
                                        .padding(horizontal = 18.dp, vertical = 34.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = laundryTypeIcon(category),
                                        contentDescription = null,
                                        modifier = Modifier.size(30.dp),
                                        tint = tone.glyph,
                                    )
                                    Text("当前区域暂无${category.label}", fontSize = 13.sp, color = InkMid)
                                }
                            }
                        } else {
                            gridItems(cat.devices, key = { it.deviceId }) { device ->
                                LaundryDeviceGridCard(
                                    device = device,
                                    nowMillis = state.nowMillis,
                                    onClick = { onSelectDevice(device) },
                                )
                            }
                            if (cat.hasMore) {
                                item(key = "load_more", span = { GridItemSpan(2) }) {
                                    OutlinedButton(
                                        onClick = onLoadMore,
                                        enabled = !cat.loading,
                                        shape = ActionButtonShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                    ) {
                                        Text(if (cat.loading) "加载中…" else "加载更多设备", fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomRailItem(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) CardWhite else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 15.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.5.dp)
                    .height(20.dp)
                    .clip(Capsule())
                    .background(accent),
            )
        }
        Text(
            text = label,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) InkDark else InkMid,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp),
        )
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
    onCreateOrder: (mode: LaundryMode, cleanSelf: LaundryMode?, dryMinutes: Int?, addOns: List<LaundryAddOn>) -> Unit,
) {
    val allModes = content?.modes.orEmpty()
    val distinctGroups = remember(allModes) {
        allModes.map { it.groupName }.filter { it.isNotBlank() }.distinct()
    }
    val hasMultipleGroups = distinctGroups.size > 1
    var selectedGroup by rememberSaveable(content?.deviceId) {
        mutableStateOf(distinctGroups.firstOrNull().orEmpty())
    }
    LaunchedEffect(distinctGroups) {
        if (hasMultipleGroups && selectedGroup !in distinctGroups) {
            selectedGroup = distinctGroups.first()
        }
    }

    val visibleModes = remember(allModes, hasMultipleGroups, selectedGroup) {
        if (hasMultipleGroups) {
            allModes.filter { it.groupName == selectedGroup || it.groupName.isBlank() }
        } else {
            allModes
        }
    }

    fun LaundryMode.selectionKey(): String = "${id}_${isVariableDry}"
    fun LaundryMode.nonEmptyAddOnGroups(): List<LaundryAddOnGroup> =
        addOnGroups.filter { it.items.isNotEmpty() }.distinctBy { it.key }

    val initialMode = allModes.firstOrNull { it.enabled } ?: allModes.firstOrNull()
    var selectedModeKey by rememberSaveable(content?.deviceId) {
        mutableStateOf(initialMode?.selectionKey().orEmpty())
    }
    var expandedAddOnModeKey by rememberSaveable(content?.deviceId) {
        mutableStateOf(
            initialMode?.takeIf { it.nonEmptyAddOnGroups().isNotEmpty() }?.selectionKey(),
        )
    }
    LaunchedEffect(visibleModes) {
        if (visibleModes.isNotEmpty() && visibleModes.none { it.selectionKey() == selectedModeKey && it.enabled }) {
            val fallback = visibleModes.firstOrNull { it.enabled } ?: visibleModes.first()
            selectedModeKey = fallback.selectionKey()
            expandedAddOnModeKey = fallback.takeIf { it.nonEmptyAddOnGroups().isNotEmpty() }?.selectionKey()
        }
    }

    val selectedMode = visibleModes.firstOrNull { it.selectionKey() == selectedModeKey }
        ?: allModes.firstOrNull { it.selectionKey() == selectedModeKey }
        ?: visibleModes.firstOrNull { it.enabled }
    var useCleanSelf by rememberSaveable(content?.deviceId) { mutableStateOf(false) }
    var dryMinutes by rememberSaveable(content?.deviceId) {
        mutableIntStateOf(selectedMode?.snapDryMinutes(null) ?: 30)
    }
    var selectedAddOnByGroup by remember(content?.deviceId) { mutableStateOf<Map<String, String>>(emptyMap()) }

    val availableAddOnGroups = remember(content, selectedMode, useCleanSelf) {
        content?.addOnGroupsFor(selectedMode, useCleanSelf).orEmpty()
    }
    val cleanSelfOnlyAddOnGroups = remember(content, selectedMode, useCleanSelf) {
        if (!useCleanSelf || content == null) {
            emptyList()
        } else {
            val modeGroupKeys = selectedMode?.nonEmptyAddOnGroups().orEmpty().map { it.key }.toSet()
            buildList {
                content.cleanSelfModes.firstOrNull { it.enabled }?.let { addAll(it.addOnGroups) }
                addAll(content.cleanSelfAddOnGroups)
            }
                .filter { it.items.isNotEmpty() && it.key !in modeGroupKeys }
                .distinctBy { it.key }
        }
    }
    val addOnHintLabel = remember(visibleModes) {
        visibleModes
            .flatMap { it.nonEmptyAddOnGroups() }
            .map { it.title }
            .distinct()
            .joinToString("/")
    }

    // 切换模式或桶自洁时，清理失效投放选项并为必选分组自动匹配首个可用规格
    LaunchedEffect(availableAddOnGroups, content?.mustUseDispenser) {
        val currentMap = selectedAddOnByGroup
        val updated = buildMap {
            availableAddOnGroups.forEach { group ->
                val prevId = currentMap[group.key]
                val validPrev = prevId?.takeIf { id -> group.items.any { it.id == id && it.enabled } }
                if (validPrev != null) {
                    put(group.key, validPrev)
                } else if (content?.isAddOnGroupRequired(group) == true) {
                    group.items.firstOrNull { it.enabled }?.let { put(group.key, it.id) }
                }
            }
        }
        if (updated != currentMap) {
            selectedAddOnByGroup = updated
        }
    }

    val selectedAddOns = remember(availableAddOnGroups, selectedAddOnByGroup) {
        availableAddOnGroups.mapNotNull { group ->
            val chosenId = selectedAddOnByGroup[group.key] ?: return@mapNotNull null
            group.items.firstOrNull { it.id == chosenId && it.enabled }
        }
    }
    val missingRequiredAddOnGroup = remember(content, availableAddOnGroups, selectedAddOnByGroup) {
        availableAddOnGroups.firstOrNull { group ->
            content?.isAddOnGroupRequired(group) == true && selectedAddOnByGroup[group.key].isNullOrBlank()
        }
    }

    // 切换干衣温度/模式时，将时长自动吸附到该温度模式支持的合法分钟数
    LaunchedEffect(selectedMode?.selectionKey(), selectedMode?.minDryMinutes, selectedMode?.maxDryMinutes, selectedMode?.stepMinutes) {
        selectedMode?.let { mode ->
            if (mode.isVariableDry) {
                dryMinutes = mode.snapDryMinutes(dryMinutes)
            } else {
                dryMinutes = mode.durationMinutes
            }
        }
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
        val cleanSelfMode = if (useCleanSelf) content.cleanSelfModes.firstOrNull { it.enabled } else null
        val addOnsTotalFen = selectedAddOns.sumOf { it.priceCents }
        val estimatedTotalFen = (selectedMode?.priceForDryMinutes(dryMinutes) ?: 0) +
            (cleanSelfMode?.priceCents ?: 0) +
            addOnsTotalFen
        val isDryer = content.deviceType == LaundryDeviceType.DRYER
        val validDryOptions = remember(selectedMode) { selectedMode?.validDryMinutes().orEmpty() }
        val onSelectAddOn: (groupKey: String, itemId: String?) -> Unit = { groupKey, itemId ->
            selectedAddOnByGroup = if (itemId == null) {
                selectedAddOnByGroup - groupKey
            } else {
                selectedAddOnByGroup + (groupKey to itemId)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "device_info") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (IsDark) 1.dp else 8.dp,
                            shape = DetailCardShape,
                            ambientColor = Color(0x14263864),
                            spotColor = Color(0x14263864),
                        )
                        .clip(DetailCardShape)
                        .background(CardWhite)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    MiniMachineOrderIcon(type = content.deviceType, modifier = Modifier.size(50.dp))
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

            // 若接口按 washFoldMode 分组返回（例如按不同温度/分类分组），提供顶部胶囊切换栏
            if (hasMultipleGroups) {
                item(key = "mode_groups") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(distinctGroups, key = { it }) { group ->
                            val isChosen = group == selectedGroup
                            Box(
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(if (isChosen) tone.glyph else CardWhite)
                                    .clickable { selectedGroup = group }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = group,
                                    fontSize = 13.sp,
                                    fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isChosen) Color.White else InkMid,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "modes_list") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (IsDark) 1.dp else 8.dp,
                            shape = DetailCardShape,
                            ambientColor = Color(0x14263864),
                            spotColor = Color(0x14263864),
                        )
                        .clip(DetailCardShape)
                        .background(CardWhite)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isDryer && visibleModes.any { it.isVariableDry }) "选择烘干温度 / 模式" else content.deviceType.modeFieldLabel,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkDark,
                        )
                        if (isDryer && selectedMode?.isVariableDry == true) {
                            Text(
                                text = "不同温度可自选时长",
                                fontSize = 11.sp,
                                color = InkGray,
                            )
                        } else if (addOnHintLabel.isNotBlank()) {
                            Text(
                                text = "点击模式可选$addOnHintLabel",
                                fontSize = 11.sp,
                                color = InkGray,
                            )
                        }
                    }

                    if (visibleModes.isEmpty()) {
                        Text("该设备暂未返回可用模式", fontSize = 13.sp, color = InkGray)
                    } else {
                        val selectedAccent = if (content.deviceType == LaundryDeviceType.WASHER) {
                            LaundryBlueAccent
                        } else {
                            tone.glyph
                        }
                        visibleModes.forEach { mode ->
                            val modeKey = mode.selectionKey()
                            val selected = modeKey == selectedMode?.selectionKey()
                            val modeAddOnGroups = mode.nonEmptyAddOnGroups()
                            val hasAddOns = mode.enabled && modeAddOnGroups.isNotEmpty()
                            val isExpanded = selected && hasAddOns && expandedAddOnModeKey == modeKey
                            val chevronRotation by animateFloatAsState(
                                targetValue = if (isExpanded) 180f else 0f,
                                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                                label = "mode_chevron_$modeKey",
                            )
                            val addOnNamesLabel = modeAddOnGroups.joinToString("/") { it.title }
                            val hasRequiredAddOn = modeAddOnGroups.any { content.isAddOnGroupRequired(it) }
                            val chosenAddOnSummary = if (selected && hasAddOns) {
                                modeAddOnGroups.mapNotNull { group ->
                                    val chosenId = selectedAddOnByGroup[group.key] ?: return@mapNotNull null
                                    val item = group.items.firstOrNull { it.id == chosenId && it.enabled }
                                        ?: return@mapNotNull null
                                    "${group.title}·${item.name}"
                                }
                            } else {
                                emptyList()
                            }

                            // 选中且存在附加投放时，采用顶部主题色头栏 + 下方纯白二级投放面板的一体化卡片风格
                            val useSolidHeader = selected && !IsDark
                            val headerTitleColor = if (useSolidHeader) Color.White else InkDark
                            val headerSubColor = if (useSolidHeader) Color.White.copy(alpha = 0.86f) else InkMid
                            val headerPriceColor = if (useSolidHeader) Color.White else selectedAccent
                            val headerOrigPriceColor = if (useSolidHeader) Color.White.copy(alpha = 0.7f) else InkGray
                            val headerChevronColor = when {
                                useSolidHeader -> Color.White.copy(alpha = 0.9f)
                                selected -> selectedAccent
                                else -> InkGray
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (mode.enabled) 1f else 0.5f)
                                    .clip(ActionButtonShape)
                                    .then(
                                        if (selected) Modifier.background(CardWhite)
                                        else Modifier.background(appBackground()),
                                    )
                                    .then(
                                        if (selected) Modifier.border(1.5.dp, selectedAccent, ActionButtonShape)
                                        else Modifier,
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            when {
                                                useSolidHeader -> Modifier.background(selectedAccent)
                                                selected -> Modifier.background(tone.container)
                                                else -> Modifier
                                            },
                                        )
                                        .clickable(enabled = mode.enabled) {
                                            if (selected) {
                                                if (hasAddOns) {
                                                    expandedAddOnModeKey = if (expandedAddOnModeKey == modeKey) null else modeKey
                                                }
                                            } else {
                                                selectedModeKey = modeKey
                                                expandedAddOnModeKey = if (hasAddOns) modeKey else null
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = mode.name,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = headerTitleColor,
                                            )
                                            if (!mode.enabled) {
                                                Text("暂未开放", fontSize = 11.sp, color = headerSubColor)
                                            }
                                        }
                                        Text(
                                            text = when {
                                                !mode.enabled -> "该模式当前不可用"
                                                mode.isVariableDry -> "${formatCents(mode.unitPriceCents.takeIf { it > 0 } ?: mode.priceCents)} / ${mode.stepMinutes}分钟 · 可选 ${mode.minDryMinutes}~${mode.maxDryMinutes} 分钟"
                                                !selected && hasAddOns -> {
                                                    val prefix = if (hasRequiredAddOn) "含" else "可选"
                                                    "预计 ${mode.durationMinutes} 分钟 · $prefix$addOnNamesLabel"
                                                }
                                                else -> "预计 ${mode.durationMinutes} 分钟"
                                            },
                                            fontSize = 12.sp,
                                            color = headerSubColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (selected && hasAddOns && !isExpanded) {
                                            Text(
                                                text = if (chosenAddOnSummary.isNotEmpty()) {
                                                    "已选：${chosenAddOnSummary.joinToString(" + ")}"
                                                } else {
                                                    "点击展开选择$addOnNamesLabel"
                                                },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (useSolidHeader) Color.White else selectedAccent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = if (selected && mode.isVariableDry) {
                                                    mode.formatPrice(dryMinutes)
                                                } else if (mode.isVariableDry) {
                                                    "${formatCents(mode.unitPriceCents.takeIf { it > 0 } ?: mode.priceCents)}起"
                                                } else {
                                                    mode.formatPrice()
                                                },
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = headerPriceColor,
                                            )
                                            if (!mode.isVariableDry && mode.originalPriceCents > mode.priceCents) {
                                                Text(
                                                    text = formatCents(mode.originalPriceCents),
                                                    fontSize = 11.sp,
                                                    color = headerOrigPriceColor,
                                                    textDecoration = TextDecoration.LineThrough,
                                                )
                                            }
                                        }
                                        if (hasAddOns) {
                                            Icon(
                                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                                contentDescription = if (isExpanded) "收起投放选项" else "展开投放选项",
                                                tint = headerChevronColor,
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .rotate(chevronRotation),
                                            )
                                        }
                                    }
                                }

                                // 点击洗衣模式后在其下方平滑展开的二级横向投放面板（洗衣液 / 除菌液）
                                AnimatedVisibility(
                                    visible = isExpanded,
                                    enter = expandVertically(
                                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                    ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                                    exit = shrinkVertically(
                                        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                                    ) + fadeOut(animationSpec = tween(durationMillis = 120)),
                                ) {
                                    LaundryAddOnSubList(
                                        groups = modeAddOnGroups,
                                        selectedAddOnByGroup = selectedAddOnByGroup,
                                        isGroupRequired = { content.isAddOnGroupRequired(it) },
                                        onSelectItem = onSelectAddOn,
                                        modifier = Modifier.padding(8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 干衣可变时长选择（按当前所选温度的步长与合法区间提供快捷分钟胶囊 + 步进微调）
            if (isDryer && selectedMode?.isVariableDry == true) {
                item(key = "dry_time_picker") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(
                                elevation = if (IsDark) 1.dp else 8.dp,
                                shape = DetailCardShape,
                                ambientColor = Color(0x14263864),
                                spotColor = Color(0x14263864),
                            )
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("选择烘干时长", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = InkDark)
                                Text(
                                    text = "${selectedMode.name} · 每 ${selectedMode.stepMinutes} 分钟 ${formatCents(selectedMode.unitPriceCents.takeIf { it > 0 } ?: selectedMode.priceCents)}",
                                    fontSize = 12.sp,
                                    color = InkGray,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                IconButton(
                                    onClick = {
                                        val idx = validDryOptions.indexOf(dryMinutes)
                                        if (idx > 0) dryMinutes = validDryOptions[idx - 1]
                                    },
                                    enabled = validDryOptions.indexOf(dryMinutes) > 0,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(Icons.Outlined.Remove, contentDescription = "减少时长", tint = InkDark, modifier = Modifier.size(18.dp))
                                }
                                Text(
                                    text = "${dryMinutes}分",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = tone.glyph,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                IconButton(
                                    onClick = {
                                        val idx = validDryOptions.indexOf(dryMinutes)
                                        if (idx in 0 until validDryOptions.lastIndex) dryMinutes = validDryOptions[idx + 1]
                                    },
                                    enabled = validDryOptions.indexOf(dryMinutes) in 0 until validDryOptions.lastIndex,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = "增加时长", tint = InkDark, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        if (validDryOptions.size > 1) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(validDryOptions, key = { it }) { mins ->
                                    val isChosen = mins == dryMinutes
                                    Column(
                                        modifier = Modifier
                                            .clip(ActionButtonShape)
                                            .then(
                                                if (isChosen) Modifier.background(tone.container)
                                                else Modifier.background(appBackground()),
                                            )
                                            .then(if (isChosen) Modifier.border(1.5.dp, tone.glyph, ActionButtonShape) else Modifier)
                                            .clickable { dryMinutes = mins }
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = "${mins}分钟",
                                            fontSize = 13.sp,
                                            fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isChosen) tone.glyph else InkDark,
                                        )
                                        Text(
                                            text = selectedMode.formatPrice(mins),
                                            fontSize = 11.sp,
                                            color = if (isChosen) tone.glyph else InkGray,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 可选桶自洁
            val availableClean = content.cleanSelfModes.firstOrNull { it.enabled }
            if (availableClean != null) {
                item(key = "clean_self") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(
                                elevation = if (IsDark) 1.dp else 8.dp,
                                shape = DetailCardShape,
                                ambientColor = Color(0x14263864),
                                spotColor = Color(0x14263864),
                            )
                            .clip(DetailCardShape)
                            .background(CardWhite)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("附加${availableClean.name}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = InkDark)
                                Text("约 ${availableClean.durationMinutes} 分钟 · ${availableClean.formatPrice()}", fontSize = 12.sp, color = InkGray)
                            }
                            Switch(checked = useCleanSelf, onCheckedChange = { useCleanSelf = it })
                        }

                        AnimatedVisibility(
                            visible = useCleanSelf && cleanSelfOnlyAddOnGroups.isNotEmpty(),
                            enter = expandVertically(
                                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                            ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                            exit = shrinkVertically(
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                            ) + fadeOut(animationSpec = tween(durationMillis = 120)),
                        ) {
                            LaundryAddOnSubList(
                                groups = cleanSelfOnlyAddOnGroups,
                                selectedAddOnByGroup = selectedAddOnByGroup,
                                isGroupRequired = { content.isAddOnGroupRequired(it) },
                                onSelectItem = onSelectAddOn,
                            )
                        }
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Text("获取设备屏幕验证码并核对", fontSize = 13.sp)
                    }
                }
            }

            item(key = "submit_order") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (missingRequiredAddOnGroup != null) {
                        Text(
                            text = "该设备要求选择${missingRequiredAddOnGroup.title}用量",
                            fontSize = 12.sp,
                            color = ServiceTone.Coral.glyph,
                        )
                    }
                    Button(
                        onClick = {
                            selectedMode?.takeIf { it.enabled }?.let { mode ->
                                onCreateOrder(
                                    mode,
                                    cleanSelfMode,
                                    if (isDryer) {
                                        if (mode.isVariableDry) dryMinutes else mode.durationMinutes
                                    } else null,
                                    selectedAddOns,
                                )
                            }
                        },
                        enabled = !busy && selectedMode?.enabled == true && missingRequiredAddOnGroup == null,
                        shape = ActionButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tone.glyph,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            val summarySuffix = if (isDryer && selectedMode != null) {
                                val mins = if (selectedMode.isVariableDry) dryMinutes else selectedMode.durationMinutes
                                " · ${selectedMode.name} ${mins}分"
                            } else if (selectedAddOns.isNotEmpty()) {
                                " · 含${selectedAddOns.size}项投放"
                            } else ""
                            Text(
                                text = "去支付 ${formatCents(estimatedTotalFen)}$summarySuffix",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = "创建订单后支持支付宝或钱包余额支付",
                        fontSize = 12.sp,
                        color = InkGray,
                    )
                }
            }
        }
    }
}

@Composable
private fun LaundryAddOnSubList(
    groups: List<LaundryAddOnGroup>,
    selectedAddOnByGroup: Map<String, String>,
    isGroupRequired: (LaundryAddOnGroup) -> Boolean,
    onSelectItem: (groupKey: String, itemId: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        groups.forEach { group ->
            LaundryAddOnHorizontalStrip(
                group = group,
                selectedItemId = selectedAddOnByGroup[group.key],
                required = isGroupRequired(group),
                onSelectItem = { itemId -> onSelectItem(group.key, itemId) },
            )
        }
    }
}

@Composable
private fun LaundryAddOnHorizontalStrip(
    group: LaundryAddOnGroup,
    selectedItemId: String?,
    required: Boolean,
    onSelectItem: (String?) -> Unit,
) {
    val selectedItem = group.items.firstOrNull { it.id == selectedItemId && it.enabled }
    val groupAccent = when (group.type) {
        1 -> LaundryBlueAccent
        2 -> ServiceTone.Green.glyph
        else -> ServiceTone.Amber.glyph
    }
    val groupTint = when (group.type) {
        1 -> LaundryOrderTintBg
        2 -> ServiceTone.Green.container
        else -> ServiceTone.Amber.container
    }
    val groupIcon = when (group.type) {
        1 -> Icons.Outlined.WaterDrop
        2 -> Icons.Outlined.HealthAndSafety
        else -> Icons.Outlined.AutoAwesome
    }
    val priceColor = ServiceTone.Amber.glyph
    val stripBrush = Brush.horizontalGradient(
        colors = listOf(
            groupTint,
            groupTint.copy(alpha = if (IsDark) 0.35f else 0.45f),
            CardWhite,
        ),
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SubListShape)
            .background(stripBrush)
            .border(0.9.dp, groupAccent.copy(alpha = if (IsDark) 0.32f else 0.2f), SubListShape)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 左侧品类标识区（图标 + 名称 + 必选/可选标签）
        Column(
            modifier = Modifier.widthIn(min = 66.dp, max = 90.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = groupIcon,
                    contentDescription = null,
                    tint = groupAccent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = group.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = groupAccent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (required) {
                LaundryPill(
                    text = "必选",
                    containerColor = ServiceTone.Coral.container,
                    contentColor = ServiceTone.Coral.glyph,
                )
            } else {
                LaundryPill(
                    text = "可选",
                    containerColor = CardWhite.copy(alpha = 0.85f),
                    contentColor = groupAccent,
                )
            }
        }

        // 右侧价格 + 横向用量按钮 + 动态说明
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!required && selectedItem != null) {
                    Box(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(appBackground())
                            .clickable { onSelectItem(null) }
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "不添加",
                            fontSize = 10.sp,
                            color = InkMid,
                        )
                    }
                }
                if (selectedItem != null) {
                    if (selectedItem.originalPriceCents > selectedItem.priceCents) {
                        Text(
                            text = formatCents(selectedItem.originalPriceCents),
                            fontSize = 11.sp,
                            color = InkGray,
                            textDecoration = TextDecoration.LineThrough,
                        )
                    }
                    Text(
                        text = selectedItem.formatPrice(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = priceColor,
                    )
                } else {
                    Text(
                        text = "未添加",
                        fontSize = 12.sp,
                        color = InkGray,
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                group.items.forEach { item ->
                    val isSelected = selectedItem?.id == item.id
                    Box(
                        modifier = Modifier
                            .alpha(if (item.enabled) 1f else 0.45f)
                            .heightIn(min = 38.dp)
                            .widthIn(min = 50.dp)
                            .clip(DosageChipShape)
                            .then(
                                if (isSelected) Modifier.background(LaundryBlueAccent)
                                else Modifier
                                    .background(CardWhite)
                                    .border(1.dp, LaundryBlueAccent.copy(alpha = if (IsDark) 0.55f else 0.4f), DosageChipShape),
                            )
                            .clickable(enabled = item.enabled) {
                                if (isSelected && !required) {
                                    onSelectItem(null)
                                } else {
                                    onSelectItem(item.id)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.name,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) Color.White else InkDark,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        )
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(13.dp)
                                    .clip(RoundedCornerShape(topStart = 7.dp))
                                    .background(priceColor),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "已选择",
                                    tint = Color.White,
                                    modifier = Modifier.size(9.dp),
                                )
                            }
                        }
                    }
                }
            }

            val bottomNote = if (selectedItem != null) {
                listOf(selectedItem.volumeText, selectedItem.label)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            } else {
                "点击选择${group.title}用量"
            }
            if (bottomNote.isNotBlank()) {
                Text(
                    text = bottomNote,
                    fontSize = 11.sp,
                    color = if (selectedItem != null) LaundryBlueAccent else InkGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

@Composable
private fun LaundryOrdersPage(
    orders: List<LaundryOrder>,
    hasMore: Boolean,
    busy: Boolean,
    refreshing: Boolean,
    nowMillis: Long,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenOrder: (LaundryOrder) -> Unit,
) {
    var selectedFilter by rememberSaveable { mutableStateOf(LaundryOrderFilter.ALL) }
    val activeCount = remember(orders) { orders.count { it.status.isActive } }
    val filtered = remember(orders, selectedFilter) {
        orders.filter { selectedFilter.matches(it) }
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
        )

        LaundryOrderFilterBar(
            selected = selectedFilter,
            activeCount = activeCount,
            onSelect = { selectedFilter = it },
            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )

        LaundryPullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            refreshingText = "正在刷新洗护订单…",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (filtered.isEmpty()) {
                    item(key = "empty_orders") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DetailCardShape)
                                .background(CardWhite)
                                .padding(vertical = 34.dp, horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = InkGray,
                            )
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                            ) {
                                Text(if (busy) "加载中…" else "加载更多订单", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class CheckoutPaymentMethod {
    ALIPAY,
    BALANCE,
}

@Composable
private fun LaundryOrderDetailPage(
    detail: LaundryCombinedOrderDetail?,
    fallbackOrder: LaundryOrder?,
    channels: List<LaundryPaymentChannel>,
    balanceCents: Long,
    refreshing: Boolean,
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
    var showCancelConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        val platformStatus = detail?.platformStatus ?: order?.status
        LaundryTopBar(
            title = if (platformStatus == LaundryOrderStatus.PENDING_PAY) "确认支付" else "订单详情",
            onBack = onBack,
        )

        if (order == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ServiceTone.Green.glyph)
            }
            return
        }

        val tone = laundryTypeTone(order.deviceType)
        val currentStatus = platformStatus ?: order.status
        val payableFen = detail?.payableAmountFen ?: order.pendingAmountCents.takeIf { it > 0 } ?: order.actualPayCents
        val alipayChannel = channels.firstOrNull { it.isAlipay }
        val alipayExplicitlyDisabled = alipayChannel != null && !alipayChannel.isAlipayAppSupported
        val hasEnoughBalance = balanceCents >= payableFen.toLong()
        val hasWechat = channels.any { it.isWeChat }

        var chosenPayMethod by rememberSaveable(order.orderId) {
            mutableStateOf(
                if (!alipayExplicitlyDisabled) CheckoutPaymentMethod.ALIPAY else CheckoutPaymentMethod.BALANCE,
            )
        }
        LaunchedEffect(alipayExplicitlyDisabled, hasEnoughBalance) {
            if (chosenPayMethod == CheckoutPaymentMethod.ALIPAY && alipayExplicitlyDisabled && hasEnoughBalance) {
                chosenPayMethod = CheckoutPaymentMethod.BALANCE
            }
        }

        LaundryPullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            refreshingText = "正在同步订单状态…",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 顶部状态头卡（按订单状态展示不同视觉重心）
                item(key = "order_hero") {
                    when (currentStatus) {
                        LaundryOrderStatus.PENDING_PAY -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(
                                        elevation = if (IsDark) 1.dp else 10.dp,
                                        shape = DetailCardShape,
                                        ambientColor = Color(0x16263864),
                                        spotColor = Color(0x16263864),
                                    )
                                    .clip(DetailCardShape)
                                    .background(CardWhite)
                                    .padding(horizontal = 20.dp, vertical = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                LaundryOrderStatusBadge(status = LaundryOrderStatus.PENDING_PAY)
                                Text(
                                    text = formatCents(payableFen),
                                    fontSize = 36.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = InkDark,
                                )
                                Text(
                                    text = "${order.deviceType.label} · ${order.modeName}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = InkMid,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (order.deviceInfo.isNotBlank()) {
                                    Text(
                                        text = order.deviceInfo,
                                        fontSize = 12.sp,
                                        color = InkGray,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        LaundryOrderStatus.RUNNING -> {
                            val remainSec = order.remainingSecondsAt(nowMillis) ?: detail?.remainingSeconds ?: 0
                            val isOvertime = order.isCountdownEndedAt(nowMillis) || remainSec == 0
                            val totalSec = (order.durationMinutes.coerceAtLeast(1) * 60).toFloat()
                            val progress = if (isOvertime) 0.95f else (1f - remainSec / totalSec).coerceIn(0f, 0.99f)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(
                                        elevation = if (IsDark) 1.dp else 8.dp,
                                        shape = DetailCardShape,
                                        ambientColor = Color(0x14263864),
                                        spotColor = Color(0x14263864),
                                    )
                                    .clip(DetailCardShape)
                                    .background(CardWhite)
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    AnimatedLaundryMachineIllustration(
                                        type = order.deviceType,
                                        status = LaundryDeviceStatus.RUNNING,
                                        modifier = Modifier.size(68.dp),
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = if (isOvertime) {
                                                if (order.deviceType == LaundryDeviceType.WASHER) {
                                                    "倒计时已结束 · 预计还需约 3 分钟，核对状态中"
                                                } else {
                                                    "倒计时已结束 · 正在核对设备状态"
                                                }
                                            } else {
                                                "设备运行中 · 预计 ${formatShortTime(order.expectedFinishAtMillis)} 完成"
                                            },
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = tone.glyph,
                                        )
                                        Text(
                                            text = formatRemainingDuration(remainSec),
                                            fontSize = 28.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = InkDark,
                                        )
                                        Text(
                                            text = "${order.deviceType.label} · ${order.modeName}",
                                            fontSize = 12.sp,
                                            color = InkMid,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onToggleReminder(order) },
                                        modifier = Modifier.size(38.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (order.reminderEnabled) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                                            contentDescription = if (order.reminderEnabled) "已开完成提醒" else "未开提醒",
                                            tint = if (order.reminderEnabled) tone.glyph else InkGray,
                                            modifier = Modifier.size(21.dp),
                                        )
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(Capsule()),
                                    color = tone.glyph,
                                    trackColor = tone.container,
                                )
                            }
                        }

                        else -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(
                                        elevation = if (IsDark) 1.dp else 8.dp,
                                        shape = DetailCardShape,
                                        ambientColor = Color(0x14263864),
                                        spotColor = Color(0x14263864),
                                    )
                                    .clip(DetailCardShape)
                                    .background(CardWhite)
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                MiniMachineOrderIcon(type = order.deviceType, modifier = Modifier.size(52.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "${order.deviceType.label} · ${order.modeName}",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = InkDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "实付 ${formatCents(order.actualPayCents)} · ${order.deviceInfo}",
                                        fontSize = 12.sp,
                                        color = InkMid,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                LaundryOrderStatusBadge(status = currentStatus)
                            }
                        }
                    }
                }

                // 状态 0：待付款 -> 支付方式选择卡片 + 主付款按钮 + 取消订单
                if (currentStatus == LaundryOrderStatus.PENDING_PAY) {
                    item(key = "payment_panel") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(
                                    elevation = if (IsDark) 1.dp else 8.dp,
                                    shape = DetailCardShape,
                                    ambientColor = Color(0x14263864),
                                    spotColor = Color(0x14263864),
                                )
                                .clip(DetailCardShape)
                                .background(CardWhite)
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (payableFen <= 0) {
                                Text("零元优惠订单", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = InkDark)
                                Text("当前订单无需额外扣费，确认后即可启动设备。", fontSize = 12.sp, color = InkMid)
                                Button(
                                    onClick = onPayZero,
                                    enabled = !busy,
                                    shape = ActionButtonShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ServiceTone.Green.glyph,
                                        contentColor = Color.White,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp),
                                ) {
                                    if (busy) {
                                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                                    } else {
                                        Text("确认零元订单", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            } else {
                                Text("选择支付方式", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = InkDark)

                                PaymentOptionRow(
                                    icon = Icons.Outlined.Payments,
                                    iconBg = LaundryOrderTintBg,
                                    iconTint = LaundryBlueAccent,
                                    title = "支付宝支付",
                                    subtitle = if (alipayExplicitlyDisabled) "当前订单暂不可用" else "推荐 · 拉起支付宝安全快捷付款",
                                    selected = chosenPayMethod == CheckoutPaymentMethod.ALIPAY && !alipayExplicitlyDisabled,
                                    enabled = !busy && !alipayExplicitlyDisabled,
                                    accent = LaundryBlueAccent,
                                    onClick = { chosenPayMethod = CheckoutPaymentMethod.ALIPAY },
                                )

                                HorizontalDivider(color = Hairline)

                                PaymentOptionRow(
                                    icon = Icons.Outlined.AccountBalanceWallet,
                                    iconBg = ServiceTone.Green.container,
                                    iconTint = ServiceTone.Green.glyph,
                                    title = "钱包余额支付",
                                    subtitle = if (hasEnoughBalance) {
                                        "可用余额 ${formatCents(balanceCents)}"
                                    } else {
                                        "余额不足（可用 ${formatCents(balanceCents)}）"
                                    },
                                    selected = chosenPayMethod == CheckoutPaymentMethod.BALANCE && hasEnoughBalance,
                                    enabled = !busy && hasEnoughBalance,
                                    accent = ServiceTone.Green.glyph,
                                    onClick = { chosenPayMethod = CheckoutPaymentMethod.BALANCE },
                                )

                                if (hasWechat) {
                                    Text(
                                        text = "微信支付暂未独立开放，请使用支付宝或钱包余额",
                                        fontSize = 11.sp,
                                        color = InkGray,
                                    )
                                }

                                val canPay = when (chosenPayMethod) {
                                    CheckoutPaymentMethod.ALIPAY -> !alipayExplicitlyDisabled
                                    CheckoutPaymentMethod.BALANCE -> hasEnoughBalance
                                }
                                val ctaBg = if (chosenPayMethod == CheckoutPaymentMethod.ALIPAY) {
                                    LaundryBlueAccent
                                } else {
                                    ServiceTone.Green.glyph
                                }

                                Spacer(Modifier.height(2.dp))
                                Button(
                                    onClick = {
                                        when (chosenPayMethod) {
                                            CheckoutPaymentMethod.ALIPAY -> onPayAlipay(payableFen)
                                            CheckoutPaymentMethod.BALANCE -> onPayBalance(payableFen)
                                        }
                                    },
                                    enabled = !busy && canPay,
                                    shape = ActionButtonShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ctaBg,
                                        contentColor = Color.White,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp),
                                ) {
                                    if (busy) {
                                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                                    } else {
                                        val payPrefix = if (chosenPayMethod == CheckoutPaymentMethod.ALIPAY) "支付宝支付" else "余额支付"
                                        Text(
                                            text = "$payPrefix · ${formatCents(payableFen)}",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }

                            TextButton(
                                onClick = { showCancelConfirm = true },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("取消待付款订单", fontSize = 13.sp, color = InkMid)
                            }
                        }
                    }
                }

                // 状态 1：已支付 -> 核对两侧状态、桶自洁、验证码与用户确认启动
                if (currentStatus == LaundryOrderStatus.PAID) {
                    item(key = "start_device_panel") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(
                                    elevation = if (IsDark) 1.dp else 8.dp,
                                    shape = DetailCardShape,
                                    ambientColor = Color(0x14263864),
                                    spotColor = Color(0x14263864),
                                )
                                .clip(DetailCardShape)
                                .background(CardWhite)
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("准备启动设备", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = InkDark)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LaundryPill(
                                    text = "平台：${detail?.platformStatus?.label ?: "已支付"}",
                                    containerColor = LaundryOrderTintBg,
                                    contentColor = LaundryOrderTintInk,
                                )
                                LaundryPill(
                                    text = "设备：${detail?.deviceStatus?.label ?: "同步中"}",
                                    containerColor = if (detail?.bothSidesPaid == true) ServiceTone.Green.container else ServiceTone.Amber.container,
                                    contentColor = if (detail?.bothSidesPaid == true) ServiceTone.Green.glyph else ServiceTone.Amber.glyph,
                                )
                            }
                            if (detail?.needButton == true) {
                                Text("提示：请确认舱门已关好，并留意实体机身按键提示。", fontSize = 12.sp, color = ServiceTone.Amber.glyph)
                            }
                            if (detail?.isSelfCleaningInProgress == true) {
                                Text(
                                    text = "当前正在进行桶自洁，自洁结束后下拉刷新页面，再确认启动正式洗护。",
                                    fontSize = 12.sp,
                                    color = LaundryBlueAccent,
                                )
                            } else {
                                if (detail?.requiresPostPayVerifyCode == true && !postPayVerified) {
                                    OutlinedButton(
                                        onClick = onRequestVerifyCode,
                                        enabled = !busy,
                                        shape = ActionButtonShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(46.dp),
                                    ) {
                                        Text("下发设备验证码并核对", fontSize = 13.sp)
                                    }
                                }
                                Button(
                                    onClick = onConfirmStart,
                                    enabled = !busy && detail?.bothSidesPaid == true,
                                    shape = ActionButtonShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = tone.glyph, contentColor = Color.White),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp),
                                ) {
                                    if (busy) {
                                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                                    } else {
                                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("确认启动设备", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                if (detail?.bothSidesPaid != true) {
                                    Text(
                                        text = "如状态尚未同步完成，可下拉页面刷新核对。",
                                        fontSize = 11.sp,
                                        color = InkGray,
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "receipt") {
                    LaundryOrderDetailCard(order = order, nowMillis = nowMillis)
                }
            }
        }
    }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            containerColor = CardWhite,
            title = { Text("取消待付款订单", color = InkDark, fontWeight = FontWeight.SemiBold) },
            text = { Text("确定要取消当前未支付的洗护订单吗？", fontSize = 14.sp, color = InkMid) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCancelConfirm = false
                        onCancelOrder()
                    },
                    enabled = !busy,
                ) {
                    Text("确认取消", color = DangerFg, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) {
                    Text("继续支付", color = InkMid)
                }
            },
        )
    }
}

@Composable
private fun PaymentOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f)
            .clip(ActionButtonShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedRectangle(12.dp, RoundedCornerStyle.Continuous))
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(21.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = InkDark)
            Text(subtitle, fontSize = 12.sp, color = InkGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled,
            colors = RadioButtonDefaults.colors(selectedColor = accent),
        )
    }
}

/**
 * 洗衣设置页：严格对齐 App 整体设置页风格（SettingsSection 分组白卡 + SettingsItem / SettingsSwitchItem）。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var health by remember { mutableStateOf(BackgroundHealth.inspect(context)) }
    var showLoginSheet by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                health = BackgroundHealth.inspect(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(auth.loggedIn) {
        if (auth.loggedIn) showLoginSheet = false
    }

    SettingsTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(appBackground())
                .statusBarsPadding(),
        ) {
            LaundryTopBar(
                title = "洗衣设置",
                onBack = onBack,
            )

            LaundryPullToRefreshBox(
                isRefreshing = state.accountRefreshing,
                onRefresh = { if (auth.loggedIn) onRefreshAccount() },
                refreshingText = "正在刷新账号信息…",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 分组一：智慧笑联账号
                    item(key = "section_account") {
                        SettingsSection(title = "智慧笑联账号") {
                            if (auth.loggedIn) {
                                AccountItem(
                                    title = auth.nickName.ifBlank { "智慧笑联" },
                                    icon = Icons.Outlined.Person,
                                    account = listOf(auth.schoolName, auth.maskedMobile)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · "),
                                    loggedIn = true,
                                    busy = state.accountRefreshing,
                                    onClick = onRefreshAccount,
                                    divider = true,
                                )
                                SettingsValue(
                                    label = "账户余额",
                                    value = formatCents(auth.balanceCents),
                                    valueColor = ServiceTone.Green.glyph,
                                )
                                if (auth.frozenCents > 0L) {
                                    SettingsDivider()
                                    SettingsValue(
                                        label = "冻结金额",
                                        value = formatCents(auth.frozenCents),
                                    )
                                }
                            } else {
                                AccountItem(
                                    title = "智慧笑联账号",
                                    icon = Icons.Outlined.Person,
                                    account = "登录后可查看空机、下单与洗护进度",
                                    loggedIn = false,
                                    busy = state.busy,
                                    onClick = { showLoginSheet = true },
                                )
                            }
                        }
                    }

                    // 分组二：洗护完成提醒
                    item(key = "section_reminder") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SettingsSection(title = "洗护提醒") {
                                SettingsSwitchItem(
                                    title = "开启洗护提醒",
                                    icon = Icons.Outlined.NotificationsActive,
                                    subtitle = "洗护即将结束及完成时发送系统通知",
                                    checked = prefs.enabled,
                                    onChange = { onUpdateReminderPrefs(prefs.copy(enabled = it)) },
                                    divider = true,
                                )
                                SettingsSwitchItem(
                                    title = "实时倒计时监听",
                                    icon = Icons.Outlined.Bolt,
                                    subtitle = "洗护进行中常驻静音进度条防止锁屏休眠，洗完自动关闭",
                                    checked = prefs.liveMonitorEnabled,
                                    enabled = prefs.enabled,
                                    onChange = { onUpdateReminderPrefs(prefs.copy(liveMonitorEnabled = it)) },
                                    divider = true,
                                )
                                SettingsSwitchItem(
                                    title = "即将完成提醒",
                                    icon = Icons.Outlined.Timer,
                                    subtitle = "倒计时归零时提醒预计约 3 分钟后洗好",
                                    checked = prefs.notifyBeforeFinish,
                                    enabled = prefs.enabled,
                                    onChange = { onUpdateReminderPrefs(prefs.copy(notifyBeforeFinish = it)) },
                                    divider = true,
                                )
                                val needExact = prefs.enabled && !health.exactAlarmGranted
                                val needBattery = prefs.enabled && !health.batteryOptimizationIgnored
                                SettingsSwitchItem(
                                    title = "已完成取衣提醒",
                                    icon = Icons.Outlined.AlarmOn,
                                    subtitle = "核对订单变为「已完成」后立即发送取衣通知",
                                    checked = prefs.notifyOnFinish,
                                    enabled = prefs.enabled,
                                    onChange = { onUpdateReminderPrefs(prefs.copy(notifyOnFinish = it)) },
                                    divider = needExact || needBattery,
                                )
                                if (needExact) {
                                    SettingsItem(
                                        title = "开启精确闹钟权限",
                                        icon = Icons.Outlined.Alarm,
                                        subtitle = "避免锁屏后洗衣倒计时被系统延迟提醒",
                                        value = "去开启",
                                        valueColor = DangerFg,
                                        divider = needBattery,
                                    ) { BackgroundHealth.openExactAlarmSettings(context) }
                                }
                                if (needBattery) {
                                    SettingsItem(
                                        title = "忽略电池优化",
                                        icon = Icons.Outlined.BatteryChargingFull,
                                        subtitle = "防止后台洗护查单被系统省电策略冻结",
                                        value = "去开启",
                                        valueColor = DangerFg,
                                    ) { BackgroundHealth.openBatteryOptimizationSettings(context) }
                                }
                            }
                            if (!notificationsEnabled || !health.notificationGranted) {
                                SettingsHint("系统通知权限尚未开启，开启提醒后请在系统弹窗中允许通知。")
                            }
                        }
                    }

                    // 分组三：退出登录（危险操作分组）
                    if (auth.loggedIn) {
                        item(key = "section_logout") {
                            SettingsSection(danger = true) {
                                SettingsItem(
                                    title = "退出登录",
                                    icon = Icons.AutoMirrored.Outlined.Logout,
                                    danger = true,
                                    onClick = { showLogoutConfirm = true },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLoginSheet) {
        LaundryLoginBottomSheet(
            initialMobile = auth.mobile,
            busy = state.busy,
            onDismiss = { if (!state.busy) showLoginSheet = false },
            onSubmit = { mobile, password -> onLogin(mobile, password) },
        )
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            containerColor = CardWhite,
            title = { Text("退出智慧笑联账号", color = InkDark, fontWeight = FontWeight.SemiBold) },
            text = { Text("退出后将清除本地登录凭证，再次使用需重新登录。", fontSize = 14.sp, color = InkMid) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutConfirm = false
                        onLogout()
                    },
                    enabled = !state.busy,
                ) {
                    Text("退出登录", color = DangerFg, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text("取消", color = InkMid)
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LaundryLoginBottomSheet(
    initialMobile: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (mobile: String, password: String) -> Unit,
) {
    var mobile by rememberSaveable { mutableStateOf(initialMobile) }
    var password by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accentBg = if (IsDark) LaundryBlueAccent else BrandGreen

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "登录智慧笑联账号",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
            Text(
                text = "密码仅用于本次认证，不会保存在本地",
                fontSize = 12.sp,
                color = InkGray,
            )
            OutlinedTextField(
                value = mobile,
                onValueChange = { mobile = it.filter(Char::isDigit).take(11) },
                label = { Text("手机号") },
                singleLine = true,
                enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("密码") },
                singleLine = true,
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { onSubmit(mobile, password) },
                enabled = !busy && mobile.length == 11 && password.isNotBlank(),
                shape = ActionButtonShape,
                colors = ButtonDefaults.buttonColors(containerColor = accentBg, contentColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text("登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
