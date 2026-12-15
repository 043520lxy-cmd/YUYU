package com.fengkao.timetable.ui.service

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.LocalLibrary
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Shower
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fengkao.timetable.data.laundry.formatRemainingDuration
import com.fengkao.timetable.data.local.reconcileServiceOrder
import com.fengkao.timetable.data.model.CourseBlock
import com.fengkao.timetable.ui.campus.CampusMapScreen
import com.fengkao.timetable.ui.electricity.ElectricityScreen
import com.fengkao.timetable.ui.laundry.LaundryScreen
import com.fengkao.timetable.ui.laundry.LaundryUiState
import com.fengkao.timetable.ui.laundry.LaundryViewModel
import com.fengkao.timetable.ui.navigation.PageStack
import com.fengkao.timetable.ui.parcel.IdentityCodeSheet
import com.fengkao.timetable.ui.parcel.ParcelScreen
import com.fengkao.timetable.ui.parcel.ParcelUiState
import com.fengkao.timetable.ui.parcel.ParcelViewModel
import com.fengkao.timetable.ui.repair.RepairScreen
import com.fengkao.timetable.ui.shower.ShowerScreen
import com.fengkao.timetable.ui.shower.ShowerUiState
import com.fengkao.timetable.ui.shower.ShowerViewModel
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.appBackground
import com.fengkao.timetable.ui.water.ServiceAllTile
import com.fengkao.timetable.ui.water.ServiceIconTile
import com.fengkao.timetable.ui.water.ServiceTone
import com.fengkao.timetable.ui.water.ServiceWidgetCardFrame
import com.fengkao.timetable.ui.water.WaterScreen
import com.fengkao.timetable.ui.water.WaterUiState
import com.fengkao.timetable.ui.water.WaterViewModel
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch

/** 服务目标页：接入新服务时扩展目标或复用 ComingSoon 占位。 */
sealed interface ServiceDestination {
    data object Water : ServiceDestination
    data object Shower : ServiceDestination
    data object Parcel : ServiceDestination
    data object CampusMap : ServiceDestination
    data object Electricity : ServiceDestination
    data object Repair : ServiceDestination
    data object Laundry : ServiceDestination
    data object ComingSoon : ServiceDestination
}

/** 校园服务中央注册条目（统一由 Icons.Rounded.* 与 ServiceTone 驱动）。 */
data class ServiceEntry(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val tone: ServiceTone,
    val destination: ServiceDestination,
)

/**
 * 校园服务中央注册表。
 * 前 7 项默认展示在顶部 2×4 快捷网格；相邻格不重复 ServiceTone。
 */
val ServiceEntries: List<ServiceEntry> = listOf(
    ServiceEntry(
        id = "shower",
        label = "洗澡",
        icon = Icons.Rounded.Shower,
        tone = ServiceTone.Coral,
        destination = ServiceDestination.Shower,
    ),
    ServiceEntry(
        id = "parcel",
        label = "校园快递",
        icon = Icons.Rounded.Inventory2,
        tone = ServiceTone.Purple,
        destination = ServiceDestination.Parcel,
    ),
    ServiceEntry(
        id = "repair",
        label = "报修",
        icon = Icons.Rounded.Build,
        tone = ServiceTone.Indigo,
        destination = ServiceDestination.Repair,
    ),
    ServiceEntry(
        id = "electricity",
        label = "充电费",
        icon = Icons.Rounded.Bolt,
        tone = ServiceTone.Amber,
        destination = ServiceDestination.Electricity,
    ),
    ServiceEntry(
        id = "laundry",
        label = "洗衣",
        icon = Icons.Rounded.LocalLaundryService,
        tone = ServiceTone.Blue,
        destination = ServiceDestination.Laundry,
    ),
    ServiceEntry(
        id = "campus_map",
        label = "校园地图",
        icon = Icons.Rounded.Map,
        tone = ServiceTone.Green,
        destination = ServiceDestination.CampusMap,
    ),
    ServiceEntry(
        id = "library",
        label = "图书馆",
        icon = Icons.Rounded.LocalLibrary,
        tone = ServiceTone.Purple,
        destination = ServiceDestination.ComingSoon,
    ),
    ServiceEntry(
        id = "water",
        label = "喝水",
        icon = Icons.Rounded.WaterDrop,
        tone = ServiceTone.Blue,
        destination = ServiceDestination.Water,
    ),
    ServiceEntry(
        id = "campus_news",
        label = "校园资讯",
        icon = Icons.Rounded.Newspaper,
        tone = ServiceTone.Amber,
        destination = ServiceDestination.ComingSoon,
    ),
)

/** 服务页当前打开的子服务 ID（null 表示位于服务入口总览），切换 Tab 后保留。 */
object ServiceSelection {
    var activeId by mutableStateOf<String?>(null)
    var mapFocusPlace by mutableStateOf<String?>(null)
    var mapReturnServiceId by mutableStateOf<String?>(null)
    var mapReturnTab by mutableStateOf<Int?>(null)
    var pendingLaundryScan by mutableStateOf(false)
    var pendingLaundryOrderId by mutableStateOf<String?>(null)
    var pendingParcelIdentity by mutableStateOf(false)
}

private const val HubPageKey = "service_hub"
private val StatusPillShape = RoundedRectangle(10.dp, RoundedCornerStyle.Continuous)

/**
 * 校园服务入口页：
 * 单一 LazyVerticalStaggeredGrid(2 列) 避免嵌套滚动：
 * - Section 1 (FullLine): 标题「校园服务」+ 固定 2×4 快捷网格（前 7 格服务 + 第 8 格「全部」）
 * - Section 2 (2 列错版瀑布流): 真实状态/快捷服务卡片（点击进入原 WaterScreen / ShowerScreen）
 */
@Composable
fun ServiceScreen(
    waterModel: WaterViewModel,
    showerModel: ShowerViewModel,
    parcelModel: ParcelViewModel = viewModel(),
    laundryModel: LaundryViewModel = viewModel(),
    todayCourses: List<CourseBlock> = emptyList(),
    serviceOrder: List<String> = emptyList(),
    onServiceOrderChange: (List<String>) -> Unit = {},
    onReturnToTab: (Int) -> Unit = {},
    onServiceTileBoundsChanged: (String, Rect) -> Unit = { _, _ -> },
    onServiceCoachBlockingChanged: (Boolean) -> Unit = {},
) {
    val holder = rememberSaveableStateHolder()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showAllSheet by remember { mutableStateOf(false) }
    val parcelState by parcelModel.state.collectAsStateWithLifecycle()
    val laundryState by laundryModel.state.collectAsStateWithLifecycle()

    val orderedEntries = remember(serviceOrder) {
        val byId = ServiceEntries.associateBy { it.id }
        reconcileServiceOrder(serviceOrder, ServiceEntries.map { it.id }).mapNotNull { byId[it] }
    }

    val activeEntry = orderedEntries.firstOrNull { it.id == ServiceSelection.activeId }
    val stack = if (activeEntry != null) listOf(HubPageKey, activeEntry.id) else listOf(HubPageKey)
    val serviceCoachBlocked = activeEntry != null || showAllSheet || parcelState.activeIdentityPlatform != null
    androidx.compose.runtime.LaunchedEffect(serviceCoachBlocked) {
        onServiceCoachBlockingChanged(serviceCoachBlocked)
    }
    androidx.compose.runtime.LaunchedEffect(ServiceSelection.pendingParcelIdentity) {
        if (ServiceSelection.pendingParcelIdentity) {
            ServiceSelection.pendingParcelIdentity = false
            parcelModel.openIdentitySheet()
        }
    }

    fun openEntry(entry: ServiceEntry) {
        when (entry.destination) {
            ServiceDestination.ComingSoon -> {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar("「${entry.label}」功能敬请期待")
                }
            }
            else -> {
                if (entry.destination is ServiceDestination.CampusMap) {
                    ServiceSelection.mapFocusPlace = null
                    ServiceSelection.mapReturnServiceId = null
                    ServiceSelection.mapReturnTab = null
                }
                ServiceSelection.activeId = entry.id
            }
        }
    }

    fun closeCurrentService() {
        val returnTab = ServiceSelection.mapReturnTab
        if (ServiceSelection.activeId == "campus_map" && returnTab != null) {
            ServiceSelection.mapFocusPlace = null
            ServiceSelection.mapReturnServiceId = null
            ServiceSelection.mapReturnTab = null
            ServiceSelection.activeId = null
            onReturnToTab(returnTab)
        } else if (ServiceSelection.activeId == "campus_map" && ServiceSelection.mapReturnServiceId != null) {
            val returnTo = ServiceSelection.mapReturnServiceId
            ServiceSelection.mapFocusPlace = null
            ServiceSelection.mapReturnServiceId = null
            ServiceSelection.mapReturnTab = null
            ServiceSelection.activeId = returnTo
        } else {
            ServiceSelection.mapFocusPlace = null
            ServiceSelection.mapReturnServiceId = null
            ServiceSelection.mapReturnTab = null
            ServiceSelection.activeId = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageStack(
            stack = stack,
            onBack = ::closeCurrentService,
        ) { page ->
            holder.SaveableStateProvider(page) {
                when (page) {
                    HubPageKey -> ServiceHubGrid(
                        entries = orderedEntries,
                        waterModel = waterModel,
                        showerModel = showerModel,
                        parcelState = parcelState,
                        laundryState = laundryState,
                        todayCourses = todayCourses,
                        onOpen = ::openEntry,
                        onOpenAll = { showAllSheet = true },
                        onOpenIdentityCode = { parcelModel.openIdentitySheet() },
                        onTileBoundsChanged = onServiceTileBoundsChanged,
                    )
                    else -> {
                        val entry = orderedEntries.firstOrNull { it.id == page }
                        when (entry?.destination) {
                            ServiceDestination.Parcel -> ParcelScreen(
                                model = parcelModel,
                                onBack = ::closeCurrentService,
                            )
                            ServiceDestination.CampusMap -> CampusMapScreen(
                                todayCourses = todayCourses,
                                initialFocusPlace = ServiceSelection.mapFocusPlace,
                                onBack = ::closeCurrentService,
                            )
                            ServiceDestination.Electricity -> ElectricityScreen(
                                onBack = ::closeCurrentService,
                                onOpenCampusMap = { place ->
                                    ServiceSelection.mapFocusPlace = place
                                    ServiceSelection.mapReturnServiceId = entry.id
                                    ServiceSelection.activeId = "campus_map"
                                },
                            )
                            ServiceDestination.Repair -> RepairScreen(
                                onBack = ::closeCurrentService,
                            )
                            ServiceDestination.Laundry -> LaundryScreen(
                                model = laundryModel,
                                onBack = ::closeCurrentService,
                            )
                            ServiceDestination.Shower -> ShowerScreen(
                                model = showerModel,
                                onBack = ::closeCurrentService,
                            )
                            else -> ServiceDetailShell(
                                title = entry?.label.orEmpty(),
                                onBack = ::closeCurrentService,
                            ) {
                                when (entry?.destination) {
                                    ServiceDestination.Water -> WaterScreen(waterModel, embedded = true)
                                    else -> Unit
                                }
                            }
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
        )
    }

    if (showAllSheet) {
        AllServicesSheet(
            entries = orderedEntries,
            isDefaultOrder = orderedEntries.map { it.id } == ServiceEntries.map { it.id },
            onOrderChange = onServiceOrderChange,
            onResetOrder = { onServiceOrderChange(emptyList()) },
            onSelect = { entry ->
                showAllSheet = false
                openEntry(entry)
            },
            onDismiss = { showAllSheet = false },
        )
    }

    parcelState.activeIdentityPlatform?.let { activePlatform ->
        IdentityCodeSheet(
            selectedPlatform = activePlatform,
            prefs = parcelState.identityPrefs,
            sessionClearedVersions = parcelState.webSessionClearedVersion,
            onSelectPlatform = parcelModel::selectIdentityPlatformInSheet,
            onReorderPlatforms = parcelModel::reorderIdentityPlatforms,
            onToggleVisibility = parcelModel::toggleIdentityPlatformVisibility,
            onSetAutoBrighten = parcelModel::setAutoBrighten,
            onSetDirectJumpApp = parcelModel::setDirectJumpApp,
            onLogoutPlatform = parcelModel::logoutPlatform,
            onHydrateCookies = parcelModel::hydrateIdentityWebCookies,
            onSyncLiveSession = parcelModel::syncLiveIdentitySession,
            onDismiss = parcelModel::closeIdentitySheet,
        )
    }
}

@Composable
private fun ServiceHubGrid(
    entries: List<ServiceEntry>,
    waterModel: WaterViewModel,
    showerModel: ShowerViewModel,
    parcelState: ParcelUiState,
    laundryState: LaundryUiState,
    todayCourses: List<CourseBlock>,
    onOpen: (ServiceEntry) -> Unit,
    onOpenAll: () -> Unit,
    onOpenIdentityCode: () -> Unit,
    onTileBoundsChanged: (String, Rect) -> Unit,
) {
    val waterState by waterModel.state.collectAsStateWithLifecycle()
    val showerState by showerModel.state.collectAsStateWithLifecycle()
    val waterEntry = remember(entries) { entries.first { it.destination is ServiceDestination.Water } }
    val showerEntry = remember(entries) { entries.first { it.destination is ServiceDestination.Shower } }
    val parcelEntry = remember(entries) { entries.first { it.destination is ServiceDestination.Parcel } }
    val mapEntry = remember(entries) { entries.first { it.destination is ServiceDestination.CampusMap } }
    val repairEntry = remember(entries) { entries.first { it.destination is ServiceDestination.Repair } }
    val electricityEntry = remember(entries) { entries.firstOrNull { it.id == "electricity" } }
    val laundryEntry = remember(entries) { entries.firstOrNull { it.destination is ServiceDestination.Laundry } }

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 120.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalItemSpacing = 12.dp,
    ) {
        item(key = "header_quick_grid", span = StaggeredGridItemSpan.FullLine) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "校园服务",
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                    letterSpacing = 0.3.sp,
                )
                ServiceQuickGrid(
                    entries = entries.take(7),
                    onOpen = onOpen,
                    onOpenAll = onOpenAll,
                    onTileBoundsChanged = onTileBoundsChanged,
                )
            }
        }

        // 实时组件卡：校园洗衣（进行中剩余时间 + 三品类常用设备 + 完工提醒）
        if (laundryEntry != null) {
            item(key = "widget_laundry") {
                LaundryWidgetCard(
                    state = laundryState,
                    onClick = { onOpen(laundryEntry) },
                )
            }
        }

        // 右列丰富状态卡：洗澡（含蓝牙/设备/账户信息，自然形成错版高度差）
        item(key = "widget_shower") {
            ShowerWidgetCard(
                state = showerState,
                onClick = { onOpen(showerEntry) },
            )
        }

        // 实时组件卡：校园快递（待取件预览 + 快捷「亮码」直拉 IdentityCodeSheet）
        item(key = "widget_parcel") {
            ParcelWidgetCard(
                state = parcelState,
                onClick = { onOpen(parcelEntry) },
                onOpenIdentityCode = onOpenIdentityCode,
            )
        }

        // 实时组件卡：新余学院矢量校园地图（动态片区 + 定位 + 今日课表教室联动）
        item(key = "widget_campus_map") {
            CampusMapWidgetCard(
                todayCourses = todayCourses,
                onClick = { onOpen(mapEntry) },
            )
        }

        // 实时组件卡：物业报修（报修教程 + 微信入口）
        item(key = "widget_repair") {
            RepairWidgetCard(
                onClick = { onOpen(repairEntry) },
            )
        }

        // 实时组件卡：充电费（充电费教程 + 校园e码通微信入口）
        if (electricityEntry != null) {
            item(key = "widget_electricity") {
                ElectricityWidgetCard(
                    onClick = { onOpen(electricityEntry) },
                )
            }
        }

        // 紧凑状态卡：喝水（置于瀑布流末尾）
        item(key = "widget_water") {
            WaterWidgetCard(
                state = waterState,
                onClick = { onOpen(waterEntry) },
            )
        }
    }
}

/**
 * 固定 2×4 快捷入口网格（无外层卡片容器，直接铺在页面背景画布上，左右与下方瀑布流对齐）：
 * 前 7 格展示服务，第 8 格（右下角）固定为「全部」。
 */
@Composable
private fun ServiceQuickGrid(
    entries: List<ServiceEntry>,
    onOpen: (ServiceEntry) -> Unit,
    onOpenAll: () -> Unit,
    onTileBoundsChanged: (String, Rect) -> Unit,
) {
    val firstRow = entries.take(4)
    val secondRow = entries.drop(4).take(3)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // 第 1 行：槽位 1–4
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            firstRow.forEach { entry ->
                ServiceIconTile(
                    icon = entry.icon,
                    tone = entry.tone,
                    label = entry.label,
                    muted = entry.destination is ServiceDestination.ComingSoon,
                    onClick = { onOpen(entry) },
                    modifier = Modifier
                        .weight(1f)
                        .onGloballyPositioned { coords ->
                            val r = coords.boundsInRoot()
                            if (r.width > 0f && r.height > 0f) onTileBoundsChanged(entry.id, r)
                        },
                )
            }
            repeat(4 - firstRow.size) {
                Spacer(Modifier.weight(1f))
            }
        }

        // 第 2 行：槽位 5–7 + 固定第 8 格「全部」
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            secondRow.forEach { entry ->
                ServiceIconTile(
                    icon = entry.icon,
                    tone = entry.tone,
                    label = entry.label,
                    muted = entry.destination is ServiceDestination.ComingSoon,
                    onClick = { onOpen(entry) },
                    modifier = Modifier
                        .weight(1f)
                        .onGloballyPositioned { coords ->
                            val r = coords.boundsInRoot()
                            if (r.width > 0f && r.height > 0f) onTileBoundsChanged(entry.id, r)
                        },
                )
            }
            repeat(3 - secondRow.size) {
                Spacer(Modifier.weight(1f))
            }
            ServiceAllTile(
                icon = Icons.Rounded.GridView,
                label = "全部",
                onClick = onOpenAll,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun WaterWidgetCard(
    state: WaterUiState,
    onClick: () -> Unit,
) {
    val device = state.device
    val headline = when {
        !state.loggedIn -> "点击登录账户"
        device != null -> device.name
        else -> "待绑定饮水机"
    }
    val statusText = when {
        !state.loggedIn -> "绑定后一键接水"
        state.startSeconds > 0 -> "已启动 · ${state.startSeconds}s"
        state.busy -> "正在同步设备…"
        device != null -> "点击快速启动接水"
        else -> "扫码添加第一台设备"
    }

    ServiceWidgetCardFrame(
        tone = ServiceTone.Blue,
        title = "喝水",
        footerIcon = Icons.Rounded.WaterDrop,
        footerLabel = "校园饮水",
        onClick = onClick,
    ) {
        Text(
            text = headline,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        StatusChip(
            text = statusText,
            tone = ServiceTone.Blue,
        )
    }
}

@Composable
private fun ShowerWidgetCard(
    state: ShowerUiState,
    onClick: () -> Unit,
) {
    val device = state.device
    val headline = when {
        !state.loggedIn -> "点击登录账户"
        device != null -> device.name
        else -> "待绑定热水器"
    }
    val badgeLabel = when {
        !state.loggedIn -> "未登录"
        state.confirming -> "确认状态中…"
        state.active && state.owner -> "正在用水"
        state.active -> "设备占用中"
        state.unknown -> "状态待确认"
        device != null -> "蓝牙就绪"
        else -> "未绑定设备"
    }
    val accountHint = when {
        !state.loggedIn -> "支持蓝牙一键开关水"
        state.accounts.size > 1 -> "已绑定 ${state.accounts.size} 个洗澡账户"
        else -> "靠近热水器蓝牙开关水"
    }
    val deviceHint = when {
        !state.loggedIn -> "登录后可扫码或蓝牙发现附近设备"
        state.devices.size > 1 -> "共 ${state.devices.size} 台常用热水器可切换"
        device != null -> "点击进入控制开关水与账户管理"
        else -> "支持扫描附近蓝牙热水器快速绑定"
    }

    ServiceWidgetCardFrame(
        tone = ServiceTone.Coral,
        title = "洗澡",
        footerIcon = Icons.Rounded.Shower,
        footerLabel = "浴室热水",
        onClick = onClick,
    ) {
        Text(
            text = headline,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        StatusChip(
            text = badgeLabel,
            tone = ServiceTone.Coral,
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = accountHint,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = deviceHint,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = InkMid,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ParcelWidgetCard(
    state: ParcelUiState,
    onClick: () -> Unit,
    onOpenIdentityCode: () -> Unit,
) {
    val pending = state.pendingParcels
    val transit = state.inTransitParcels
    val statusBadge = when {
        pending.isNotEmpty() -> "${pending.size} 件待取"
        transit.isNotEmpty() -> "${transit.size} 件运输中"
        else -> "暂无待取"
    }

    ServiceWidgetCardFrame(
        tone = ServiceTone.Purple,
        title = "校园快递",
        footerIcon = Icons.Rounded.Inventory2,
        footerLabel = "取件聚合 · 身份码",
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            StatusChip(
                text = statusBadge,
                tone = ServiceTone.Purple,
            )
            Row(
                modifier = Modifier
                    .clip(StatusPillShape)
                    .background(CardWhite)
                    .clickable(onClick = onOpenIdentityCode)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.QrCode2,
                    contentDescription = "亮出身份码",
                    modifier = Modifier.size(14.dp),
                    tint = ServiceTone.Purple.glyph,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "亮码",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ServiceTone.Purple.glyph,
                )
            }
        }

        when {
            pending.isNotEmpty() -> {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    pending.take(2).forEach { item ->
                        val stationLabel = item.station?.takeIf(String::isNotBlank) ?: "驿站"
                        val codeLabel = item.pickupCode ?: "待取"
                        Text(
                            text = "$stationLabel · $codeLabel",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 17.sp,
                            color = InkDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (pending.size > 2) {
                        Text(
                            text = "还有 ${pending.size - 2} 件待取包裹",
                            fontSize = 11.sp,
                            color = InkMid,
                        )
                    }
                }
            }

            transit.isNotEmpty() -> {
                val latest = transit.first()
                val titleOrCarrier = latest.title ?: latest.carrier ?: latest.trackingNo ?: "在途包裹"
                val detail = latest.latestTrace ?: latest.etaText ?: "正在派送运输途中"
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = titleOrCarrier,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = InkDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = detail,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = InkMid,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            else -> {
                Text(
                    text = "自动识别取件码，一站集中亮码",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = InkMid,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CampusMapWidgetCard(
    todayCourses: List<CourseBlock>,
    onClick: () -> Unit,
) {
    val distinctPlaces = remember(todayCourses) {
        todayCourses.mapNotNull { it.place.trim().takeIf(String::isNotBlank) }.distinct()
    }
    val badge = if (distinctPlaces.isNotEmpty()) {
        "今日 ${distinctPlaces.size} 处上课点"
    } else {
        "60 个校园地标"
    }
    val headline = if (distinctPlaces.isNotEmpty()) {
        distinctPlaces.take(2).joinToString(" · ")
    } else {
        "新余学院主校区"
    }
    val hint = if (distinctPlaces.isNotEmpty()) {
        "点击查看教室所在 3D 教学楼与步行距离"
    } else {
        "3D 立体沙盘 · 实时定位与动态片区"
    }

    ServiceWidgetCardFrame(
        tone = ServiceTone.Green,
        title = "校园地图",
        footerIcon = Icons.Rounded.Map,
        footerLabel = "3D 校园 · 动态片区",
        onClick = onClick,
    ) {
        Text(
            text = headline,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        StatusChip(
            text = badge,
            tone = ServiceTone.Green,
        )
        Text(
            text = hint,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = InkMid,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RepairWidgetCard(
    onClick: () -> Unit,
) {
    ServiceWidgetCardFrame(
        tone = ServiceTone.Indigo,
        title = "报修",
        footerIcon = Icons.Rounded.Build,
        footerLabel = "湘诚小智 · 微信报修",
        onClick = onClick,
    ) {
        Text(
            text = "报修教程",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        StatusChip(
            text = "复制公众号直达微信",
            tone = ServiceTone.Indigo,
        )
    }
}

@Composable
private fun ElectricityWidgetCard(
    onClick: () -> Unit,
) {
    ServiceWidgetCardFrame(
        tone = ServiceTone.Amber,
        title = "充电费",
        footerIcon = Icons.Rounded.Bolt,
        footerLabel = "校园e码通 · 微信充电",
        onClick = onClick,
    ) {
        Text(
            text = "充电费教程",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        StatusChip(
            text = "复制小程序直达微信",
            tone = ServiceTone.Amber,
        )
    }
}

@Composable
private fun LaundryWidgetCard(
    state: LaundryUiState,
    onClick: () -> Unit,
) {
    val running = state.primaryRunningOrder
    val remainingSeconds = running?.remainingSecondsAt(state.nowMillis)
    val headline = when {
        running != null -> "${running.deviceType.label} · ${running.modeName}"
        else -> "洗衣 · 烘干 · 洗鞋"
    }
    val statusBadge = when {
        running != null && remainingSeconds == 0 -> "即将完成 · 核对状态中"
        running != null && remainingSeconds != null -> "剩余 ${formatRemainingDuration(remainingSeconds)}"
        state.orders.isNotEmpty() -> "最近 ${state.orders.size} 笔洗护订单"
        else -> "扫码使用 · 完工提醒"
    }
    val hint = when {
        running != null -> "${running.deviceInfo}，完成后自动提醒取衣"
        else -> "查看洗衣机、烘干机、洗鞋机与最近订单"
    }

    ServiceWidgetCardFrame(
        tone = ServiceTone.Blue,
        title = "洗衣",
        footerIcon = Icons.Rounded.LocalLaundryService,
        footerLabel = "校园洗衣",
        onClick = onClick,
    ) {
        Text(
            text = headline,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        StatusChip(
            text = statusBadge,
            tone = ServiceTone.Blue,
        )
        Text(
            text = hint,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = InkMid,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StatusChip(
    text: String,
    tone: ServiceTone,
) {
    Box(
        modifier = Modifier
            .clip(StatusPillShape)
            .background(CardWhite)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = tone.glyph,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllServicesSheet(
    entries: List<ServiceEntry>,
    isDefaultOrder: Boolean,
    onOrderChange: (List<String>) -> Unit,
    onResetOrder: () -> Unit,
    onSelect: (ServiceEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptic = LocalHapticFeedback.current
    val latestEntries by rememberUpdatedState(entries)
    val latestOnOrderChange by rememberUpdatedState(onOrderChange)

    var gridCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val cellBounds = remember { mutableStateMapOf<Int, Rect>() }
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "全部服务",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                    )
                    Text(
                        text = "长按拖动图标排序 · 前 7 项展示在首页",
                        fontSize = 12.sp,
                        color = InkGray,
                    )
                }
                if (!isDefaultOrder) {
                    TextButton(onClick = onResetOrder) {
                        Text("恢复默认", fontSize = 13.sp)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { gridCoords = it }
                    .pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { startOffset ->
                                val startInRoot = gridCoords?.takeIf { it.isAttached }?.localToRoot(startOffset)
                                    ?: return@detectDragGesturesAfterLongPress
                                val hit = cellBounds.entries.firstOrNull { (idx, rect) ->
                                    idx in latestEntries.indices && rect.contains(startInRoot)
                                }?.key
                                if (hit != null) {
                                    draggingIndex = hit
                                    dragOffset = Offset.Zero
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            },
                            onDrag = { change, dragAmount ->
                                val currentIdx = draggingIndex ?: return@detectDragGesturesAfterLongPress
                                change.consume()
                                dragOffset += dragAmount
                                val currentRect = cellBounds[currentIdx] ?: return@detectDragGesturesAfterLongPress
                                val draggedCenter = currentRect.center + dragOffset
                                val targetIdx = cellBounds.entries.firstOrNull { (idx, rect) ->
                                    idx != currentIdx &&
                                        idx in latestEntries.indices &&
                                        rect.contains(draggedCenter)
                                }?.key
                                if (targetIdx != null) {
                                    val targetRect = cellBounds[targetIdx]
                                    val updated = latestEntries.toMutableList().apply {
                                        add(targetIdx, removeAt(currentIdx))
                                    }
                                    if (targetRect != null) {
                                        dragOffset += (currentRect.center - targetRect.center)
                                    }
                                    draggingIndex = targetIdx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnOrderChange(updated.map { it.id })
                                }
                            },
                            onDragEnd = {
                                draggingIndex = null
                                dragOffset = Offset.Zero
                            },
                            onDragCancel = {
                                draggingIndex = null
                                dragOffset = Offset.Zero
                            },
                        )
                    },
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                entries.chunked(4).forEachIndexed { rowIndex, rowEntries ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowEntries.forEachIndexed { colIndex, entry ->
                            val index = rowIndex * 4 + colIndex
                            val isDragging = draggingIndex == index
                            val anyDragging = draggingIndex != null
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .zIndex(if (isDragging) 10f else 0f)
                                    .onGloballyPositioned { coords ->
                                        if (coords.isAttached) {
                                            cellBounds[index] = coords.boundsInRoot()
                                        }
                                    }
                                    .graphicsLayer {
                                        if (isDragging) {
                                            translationX = dragOffset.x
                                            translationY = dragOffset.y
                                            scaleX = 1.08f
                                            scaleY = 1.08f
                                            alpha = 0.96f
                                        } else if (anyDragging) {
                                            alpha = 0.78f
                                        }
                                    },
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                ServiceIconTile(
                                    icon = entry.icon,
                                    tone = entry.tone,
                                    label = entry.label,
                                    muted = entry.destination is ServiceDestination.ComingSoon,
                                    onClick = {
                                        if (draggingIndex == null) onSelect(entry)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        repeat(4 - rowEntries.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceDetailShell(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    modifier = Modifier.size(24.dp),
                    tint = InkDark,
                )
            }
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
        }
        Box(Modifier.weight(1f)) {
            content()
        }
    }
}
