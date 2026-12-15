package com.fengkao.timetable.ui.parcel

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.MoveToInbox
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fengkao.timetable.data.parcel.EcommerceSessionPlatform
import com.fengkao.timetable.data.parcel.HiddenWebViewWarmup
import com.fengkao.timetable.data.parcel.IdentityPlatform
import com.fengkao.timetable.data.parcel.ParcelRecord
import com.fengkao.timetable.data.parcel.ParcelStatus
import com.fengkao.timetable.ui.navigation.PageStack
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.Hairline
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.appBackground
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle

private const val PAGE_PARCEL_MAIN = "parcel_main"
private const val PAGE_PARCEL_ORDERS = "parcel_orders"
private const val PAGE_PARCEL_ACCOUNTS = "parcel_accounts"

/**
 * 校园快递二级主页面：
 * - 顶部：精简导航栏（搜索 / 订单 / 设置）+ 单行「身份码」亮码条；
 * - 中部：待取件 / 已取件 分段控制器 + 原生下拉刷新；
 * - 列表：待取件按驿站聚合（含「一键全取」与撤销提示）、空状态采用方案 B（纯留白 + 单容器在途/驿站时间卡）；
 * - 子页面栈：无缝推入「订单」与「快递设置」。
 */
@Composable
fun ParcelScreen(
    model: ParcelViewModel = viewModel(),
    onBack: () -> Unit = {},
) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val stateHolder = rememberSaveableStateHolder()
    var activeSubPage by rememberSaveable { mutableStateOf<String?>(null) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var logisticsDetailRecord by remember { mutableStateOf<ParcelRecord?>(null) }

    // 进场过渡动画播完后在后台预热 WebView Provider，避免首次下拉刷新时主线程同步加载 Chromium 造成卡顿
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(450L)
        HiddenWebViewWarmup.warmUpIfNeeded(context)
    }

    LaunchedEffect(state.snackbarEvent) {
        val event = state.snackbarEvent ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        val result = snackbarHostState.showSnackbar(
            message = event.message,
            actionLabel = event.actionLabel,
            duration = SnackbarDuration.Short,
        )
        model.consumeSnackbar()
        if (result == SnackbarResult.ActionPerformed && event.undoParcelIds.isNotEmpty()) {
            model.undoMarkPickedUp(event.undoParcelIds)
        }
    }

    BackHandler(enabled = activeSubPage == null && searchOpen) {
        searchOpen = false
        searchQuery = ""
    }

    val subStack = if (activeSubPage != null) {
        listOf(PAGE_PARCEL_MAIN, activeSubPage!!)
    } else {
        listOf(PAGE_PARCEL_MAIN)
    }

    val copyToClipboard: (String, String) -> Unit = { label, value ->
        copyTextToClipboard(context, label, value)
        model.postMessage("已复制$label：$value")
    }

    val handleSelectIdentityPlatform: (IdentityPlatform) -> Unit = { platform ->
        if (state.identityPrefs.directJumpApp) {
            if (IdentityDeepLinks.openPlatformAppIfInstalled(context, platform)) {
                model.postMessage("正在唤起${platform.shortLabel} App…")
            } else {
                model.openIdentitySheet(platform)
            }
        } else {
            model.openIdentitySheet(platform)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground()),
    ) {
        PageStack(
            stack = subStack,
            onBack = { activeSubPage = null },
        ) { page ->
            stateHolder.SaveableStateProvider(page) {
                when (page) {
                    PAGE_PARCEL_ORDERS -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(appBackground())
                            .statusBarsPadding(),
                    ) {
                        ParcelTopBar(
                            title = "订单",
                            onBack = { activeSubPage = null },
                        )
                        ParcelOrdersScreen(
                            state = state,
                            onRefresh = model::syncAll,
                            onCopyText = copyToClipboard,
                            onMarkPickedUp = model::markPickedUp,
                            onRestore = model::restoreToPending,
                            onOpenSettings = { activeSubPage = PAGE_PARCEL_ACCOUNTS },
                        )
                    }

                    PAGE_PARCEL_ACCOUNTS -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(appBackground())
                            .statusBarsPadding(),
                    ) {
                        ParcelTopBar(
                            title = "快递设置",
                            onBack = { activeSubPage = null },
                        )
                        ParcelAccountsScreen(
                            state = state,
                            onToggleBackgroundSync = model::setBackgroundSyncEnabled,
                            onAddAutoRefreshTime = model::addAutoRefreshTime,
                            onRemoveAutoRefreshTime = model::removeAutoRefreshTime,
                            onResetAutoRefreshTimes = model::resetAutoRefreshTimes,
                            onOpenXiaomiLogin = model::openXiaomiLoginDialog,
                            onOpenXiaomiBindPhone = model::openXiaomiPhoneDialog,
                            onRefreshXiaomiPhones = model::refreshXiaomiPhones,
                            onUnbindXiaomiPhone = model::unbindXiaomiPhone,
                            onLogoutXiaomi = model::logoutXiaomi,
                            onOpenEcommerceLogin = model::openEcommerceLoginDialog,
                            onToggleEcommerceEnabled = model::toggleEcommerceSessionEnabled,
                            onLogoutEcommerce = model::logoutEcommerceSession,
                            onOpenPddGuide = model::openPddSubAccountGuide,
                            onLogoutPlatform = model::logoutPlatform,
                            onReorderIdentityPlatforms = model::reorderIdentityPlatforms,
                            onToggleIdentityVisibility = model::toggleIdentityPlatformVisibility,
                            onSetAutoBrighten = model::setAutoBrighten,
                            onSetDirectJumpApp = model::setDirectJumpApp,
                            onSaveAlias = model::saveStationAlias,
                            onRemoveAlias = model::removeStationAlias,
                            onSyncNow = model::syncAll,
                            onClearLogs = model::clearSyncLogs,
                            onResetManualPickups = model::resetManualPickupsAndResync,
                        )
                    }

                    else -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(appBackground())
                            .statusBarsPadding(),
                    ) {
                        ParcelTopBar(
                            title = "校园快递",
                            onBack = onBack,
                            actions = {
                                IconButton(
                                    onClick = {
                                        searchOpen = !searchOpen
                                        if (!searchOpen) searchQuery = ""
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Search,
                                        contentDescription = "搜索包裹与订单",
                                        tint = if (searchOpen) ParcelPrimaryInk else InkDark,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                                IconButton(onClick = { activeSubPage = PAGE_PARCEL_ORDERS }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                                        contentDescription = "订单列表",
                                        tint = InkDark,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                                IconButton(onClick = { activeSubPage = PAGE_PARCEL_ACCOUNTS }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Settings,
                                        contentDescription = "快递设置",
                                        tint = InkDark,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            },
                        )

                        AnimatedVisibility(visible = searchOpen) {
                            ParcelInlineSearchBar(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                onClose = {
                                    searchOpen = false
                                    searchQuery = ""
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }

                        if (searchOpen && searchQuery.isNotBlank()) {
                            ParcelSearchResultList(
                                allParcels = state.allParcels,
                                query = searchQuery,
                                onCopyText = copyToClipboard,
                                onMarkPickedUp = model::markPickedUp,
                                onRestore = model::restoreToPending,
                                onDelete = model::deleteParcel,
                                onViewLogistics = { logisticsDetailRecord = it },
                            )
                        } else {
                            ParcelMainList(
                                state = state,
                                onOpenIdentity = handleSelectIdentityPlatform,
                                onSelectTab = model::selectTab,
                                onCopyText = copyToClipboard,
                                onMarkPickedUp = model::markPickedUp,
                                onPickAllInStation = model::markStationPickedUp,
                                onRestore = model::restoreToPending,
                                onDelete = model::deleteParcel,
                                onClearPickedUp = model::clearPickedUpParcels,
                                onRefresh = model::syncAll,
                            )
                        }
                    }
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
            snackbar = { data ->
                Snackbar(
                    snackbarData = data,
                    shape = RoundedRectangle(14.dp, RoundedCornerStyle.Continuous),
                    containerColor = Color(0xEB0F172A),
                    contentColor = Color.White,
                    actionColor = Color(0xFF93C5FD),
                )
            },
        )
    }

    logisticsDetailRecord?.let { target ->
        ParcelLogisticsSheet(
            record = target,
            onCopyTracking = { no -> copyToClipboard("运单号", no) },
            onMarkPickedUp = { model.markPickedUp(target) },
            onDismiss = { logisticsDetailRecord = null },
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

@Composable
private fun ParcelInlineSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedRectangle(12.dp, RoundedCornerStyle.Continuous)

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(CardWhite)
            .border(0.75.dp, Hairline, shape)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = InkGray,
            modifier = Modifier.size(17.dp),
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) {
                Text(
                    text = "搜索取件码、商品或单号...",
                    fontSize = 13.sp,
                    color = InkGray,
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 13.5.sp,
                    color = InkDark,
                ),
                cursorBrush = SolidColor(BrandGreen),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )
        }
        IconButton(
            onClick = {
                if (query.isNotEmpty()) {
                    onQueryChange("")
                } else {
                    keyboard?.hide()
                    onClose()
                }
            },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = if (query.isNotEmpty()) "清空搜索" else "关闭搜索",
                tint = InkMid,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ParcelSearchResultList(
    allParcels: List<ParcelRecord>,
    query: String,
    onCopyText: (String, String) -> Unit,
    onMarkPickedUp: (ParcelRecord) -> Unit,
    onRestore: (ParcelRecord) -> Unit,
    onDelete: (ParcelRecord) -> Unit,
    onViewLogistics: (ParcelRecord) -> Unit,
) {
    val results = remember(allParcels, query) {
        ParcelOrderClassifier.searchParcels(allParcels, query)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (results.isEmpty()) {
            item(key = "search_empty") {
                ParcelSimpleEmptyState(
                    title = "未找到匹配的包裹",
                    subtitle = "试试更换取件码、商品关键词、单号尾号或平台名",
                )
            }
        } else {
            item(key = "search_count") {
                Text(
                    text = "找到 ${results.size} 条匹配记录",
                    fontSize = 12.sp,
                    color = InkGray,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            items(
                items = results,
                key = { "search_${it.id}" },
            ) { record ->
                when (record.status) {
                    ParcelStatus.PENDING_PICKUP -> PendingParcelCard(
                        record = record,
                        onCopyCode = { code -> onCopyText("取件码", code) },
                        onCopyTracking = { no -> onCopyText("运单号", no) },
                        onMarkPickedUp = { onMarkPickedUp(record) },
                    )
                    ParcelStatus.IN_TRANSIT -> PlatformOrderCard(
                        record = record,
                        onCopyTracking = { no -> onCopyText("运单号", no) },
                        onCopyPickupCode = { code -> onCopyText("取件码", code) },
                        onMarkPickedUp = { onMarkPickedUp(record) },
                        onViewLogistics = { onViewLogistics(record) },
                    )
                    ParcelStatus.PICKED_UP -> PickedUpParcelCard(
                        record = record,
                        onCopyTracking = { no -> onCopyText("运单号", no) },
                        onRestore = { onRestore(record) },
                        onDelete = { onDelete(record) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ParcelTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    modifier = Modifier.size(22.dp),
                    tint = InkDark,
                )
            }
            Text(
                text = title,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            actions()
        }
    }
}

@Composable
private fun ParcelMainList(
    state: ParcelUiState,
    onOpenIdentity: (IdentityPlatform) -> Unit,
    onSelectTab: (ParcelTab) -> Unit,
    onCopyText: (String, String) -> Unit,
    onMarkPickedUp: (ParcelRecord) -> Unit,
    onPickAllInStation: (String) -> Unit,
    onRestore: (ParcelRecord) -> Unit,
    onDelete: (ParcelRecord) -> Unit,
    onClearPickedUp: () -> Unit,
    onRefresh: () -> Unit,
) {
    var showClearPickedConfirm by remember { mutableStateOf(false) }

    if (showClearPickedConfirm) {
        AlertDialog(
            onDismissRequest = { showClearPickedConfirm = false },
            title = { Text("清空已取件归档", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = InkDark) },
            text = {
                Text(
                    text = "将清空全部 ${state.pickedUpParcels.size} 条已取件历史记录，不影响待取件与订单记录。",
                    fontSize = 14.sp,
                    color = InkMid,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearPickedConfirm = false
                        onClearPickedUp()
                    }
                ) {
                    Text("确认清空", fontWeight = FontWeight.SemiBold, color = ParcelPrimaryInk)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearPickedConfirm = false }) {
                    Text("取消", color = InkMid)
                }
            },
            containerColor = CardWhite,
        )
    }

    ParcelPullToRefreshBox(
        isRefreshing = state.isSyncing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. 常驻身份码亮码卡片（四列原生大图标）
            item(key = "identity_quick_bar") {
                IdentityQuickBar(
                    platforms = state.visiblePlatforms,
                    directJumpApp = state.identityPrefs.directJumpApp,
                    autoBrighten = state.identityPrefs.autoBrighten,
                    onSelectPlatform = onOpenIdentity,
                )
            }

            // 2. 两态分段控制器（待取件 / 已取件）
            item(key = "status_tabs") {
                ParcelStatusTabBar(
                    selectedTab = state.selectedTab,
                    pendingCount = state.pendingParcels.size,
                    pickedUpCount = state.pickedUpParcels.size,
                    onSelectTab = onSelectTab,
                )
            }

            // 3. 当前分段下的内容
            when (state.selectedTab) {
                ParcelTab.PENDING_PICKUP -> {
                    if (state.pendingGroups.isEmpty()) {
                        item(key = "empty_pending") {
                            ParcelSimpleEmptyState(
                                title = "暂无待取快递",
                                subtitle = if (state.hasAnyConfiguredSyncAccount) {
                                    "下拉刷新同步，包裹到站后会自动显示在这里"
                                } else {
                                    "在右上角设置中绑定账号后，到站快递会自动同步到这里"
                                },
                                icon = Icons.Outlined.MoveToInbox,
                            )
                        }
                    } else {
                        state.pendingGroups.forEach { group ->
                            item(key = "station_header_${group.stationName}") {
                                StationGroupHeader(
                                    stationName = group.stationName,
                                    count = group.parcels.size,
                                    isPending = true,
                                    onPickAll = { onPickAllInStation(group.stationName) },
                                )
                            }
                            items(
                                items = group.parcels,
                                key = { "pending_${it.id}" },
                            ) { record ->
                                PendingParcelCard(
                                    record = record,
                                    onCopyCode = { code -> onCopyText("取件码", code) },
                                    onCopyTracking = { no -> onCopyText("运单号", no) },
                                    onMarkPickedUp = { onMarkPickedUp(record) },
                                )
                            }
                        }
                    }
                }

                ParcelTab.PICKED_UP -> {
                    if (state.pickedUpParcels.isEmpty()) {
                        item(key = "empty_picked") {
                            ParcelSimpleEmptyState(
                                title = "暂无已取件记录",
                                subtitle = "取件后标记已取会自动归档到这里",
                            )
                        }
                    } else {
                        item(key = "picked_up_clear_bar") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "共 ${state.pickedUpParcels.size} 条已取归档",
                                    fontSize = 12.sp,
                                    color = InkGray,
                                )
                                TextButton(
                                    onClick = { showClearPickedConfirm = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteSweep,
                                        contentDescription = null,
                                        tint = ParcelPrimaryInk,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = " 清空已取件",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = ParcelPrimaryInk,
                                    )
                                }
                            }
                        }
                        state.pickedUpGroups.forEach { group ->
                            item(key = "picked_station_header_${group.stationName}") {
                                StationGroupHeader(
                                    stationName = group.stationName,
                                    count = group.parcels.size,
                                    isPending = false,
                                )
                            }
                            items(
                                items = group.parcels,
                                key = { "picked_${it.id}" },
                            ) { record ->
                                PickedUpParcelCard(
                                    record = record,
                                    onCopyTracking = { no -> onCopyText("运单号", no) },
                                    onRestore = { onRestore(record) },
                                    onDelete = { onDelete(record) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
