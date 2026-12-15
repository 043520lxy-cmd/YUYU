package com.fengkao.timetable.ui.campus

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material.icons.outlined.FlightTakeoff
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.fengkao.timetable.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fengkao.timetable.data.campus.CampusCategory
import com.fengkao.timetable.data.campus.CampusFeature
import com.fengkao.timetable.data.campus.CampusGeoMath
import com.fengkao.timetable.data.campus.CampusLocationSnapshot
import com.fengkao.timetable.data.campus.CampusRouteResult
import com.fengkao.timetable.data.model.CourseBlock
import com.fengkao.timetable.ui.LocalArrangeMode
import com.fengkao.timetable.ui.glass.GlassElevation
import com.fengkao.timetable.ui.glass.liquidGlassSurface
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.GlassEdge
import com.fengkao.timetable.ui.theme.GlassElevatedColor
import com.fengkao.timetable.ui.theme.GlassSurfaceColor
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.delay

/**
 * 新余学院 3D / 2D 交互式矢量校园地图页面：
 * - 默认开启 Three.js 本地离线 3D 校园沙盘（360° 俯仰旋转、实时光影、湖面反光、程序化绿树、昼夜联动）
 * - 支持一键丝滑切换 2D 纯 Compose 平面矢量图（保持同一份定位、选中楼栋与分类筛选状态）
 * - 支持实时 GPS 定位 + 指南针朝向 + 当前片区动态识别 + 校外漫游模拟定位 + 今日课表教室联动
 */
@Composable
fun CampusMapScreen(
    todayCourses: List<CourseBlock> = emptyList(),
    initialFocusPlace: String? = null,
    onBack: () -> Unit,
    model: CampusMapViewModel = viewModel(),
) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val mapBackdrop = rememberLayerBackdrop()
    val setArrangeMode = LocalArrangeMode.current
    var navChooserTarget by remember { mutableStateOf<CampusFeature?>(null) }
    var is3DMode by rememberSaveable { mutableStateOf(true) }
    val systemDark = IsDark
    var lightingMode by rememberSaveable { mutableStateOf(if (systemDark) "night" else "day") }
    LaunchedEffect(systemDark) {
        lightingMode = if (systemDark) "night" else "day"
    }
    var showPoiDialog by remember { mutableStateOf(false) }
    var showSurveyExportDialog by remember { mutableStateOf(false) }
    val hostView = LocalView.current
    val configuration = LocalConfiguration.current

    // 沉浸式横屏逛校园状态
    var isImmersiveTour by rememberSaveable { mutableStateOf(false) }
    var immersiveMenuOpen by remember { mutableStateOf(false) }
    var immersiveMenuTick by remember { mutableStateOf(0) }
    var tourMode by rememberSaveable { mutableStateOf("orbit") }
    var showTourLabels by rememberSaveable { mutableStateOf(false) }
    var tourCaption by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showImmersiveHint by remember { mutableStateOf(false) }

    fun enterImmersiveTour() {
        is3DMode = true
        model.clearSearch()
        model.selectFeature(null, focusCamera = false)
        if (state.survey.panelOpen) model.toggleSurveyPanel()
        tourMode = "orbit"
        showTourLabels = false
        tourCaption = "缓慢环绕展示" to "360° 全景微缩新余学院沙盘"
        immersiveMenuOpen = false
        showImmersiveHint = true
        isImmersiveTour = true
    }

    fun exitImmersiveTour() {
        isImmersiveTour = false
        immersiveMenuOpen = false
        showImmersiveHint = false
        tourMode = "none"
        tourCaption = null
    }

    // 录制路径或沉浸式逛校园期间保持屏幕常亮
    DisposableEffect(state.survey.isRecording, isImmersiveTour) {
        val shouldKeepOn = (BuildConfig.DEBUG && state.survey.isRecording) || isImmersiveTour
        hostView.keepScreenOn = shouldKeepOn
        onDispose {
            hostView.keepScreenOn = false
        }
    }

    // 沉浸式逛校园自动切换横屏并隐藏系统状态栏/导航栏，退出或离开页面时完整还原
    DisposableEffect(isImmersiveTour) {
        val activity = context.findActivity()
        val window = activity?.window
        if (isImmersiveTour && activity != null && window != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            WindowCompat.getInsetsController(window, hostView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isImmersiveTour && activity != null && window != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(window, hostView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 入场横屏引导提示自动淡出
    LaunchedEffect(isImmersiveTour, showImmersiveHint) {
        if (isImmersiveTour && showImmersiveHint) {
            delay(3600L)
            showImmersiveHint = false
        }
    }

    // 沉浸控制菜单无操作自动隐藏，保持画面纯净
    LaunchedEffect(immersiveMenuOpen, immersiveMenuTick) {
        if (immersiveMenuOpen) {
            delay(7500L)
            immersiveMenuOpen = false
        }
    }

    val saveGeoJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/geo+json"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val geoJsonText = model.exportSurveyGeoJson()
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(geoJsonText.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                Toast.makeText(context, "已导出踩点 GeoJSON 文件", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "导出失败：${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 沉浸式地图视图：暂时收起主框架底部 Tab 栏，退出时恢复
    DisposableEffect(Unit) {
        setArrangeMode(true)
        model.refreshPermissionState()
        onDispose {
            setArrangeMode(false)
            model.stopLocationTracking()
        }
    }

    LaunchedEffect(todayCourses) {
        model.updateTodayCourses(todayCourses)
    }

    LaunchedEffect(initialFocusPlace, state.mapData) {
        if (!initialFocusPlace.isNullOrBlank() && state.mapData != null) {
            model.focusPlaceFromTimetable(initialFocusPlace)
        }
    }

    LaunchedEffect(state.hintBanner) {
        if (state.hintBanner != null) {
            delay(4200L)
            model.dismissHint()
        }
    }

    var permissionReminderOpenSettings by remember { mutableStateOf<Boolean?>(null) }
    var pendingUserLocateRequest by remember { mutableStateOf(false) }
    var lastPermissionLaunchAtMs by remember { mutableStateOf(0L) }
    var pendingFocusAfterSettings by remember { mutableStateOf(false) }

    fun shouldShowLocationRationale(): Boolean {
        val activity = context.findActivity() ?: return false
        return ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) || ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val fromUserClick = pendingUserLocateRequest
        pendingUserLocateRequest = false
        val elapsedMs = SystemClock.elapsedRealtime() - lastPermissionLaunchAtMs
        val focusOnGrant = fromUserClick || initialFocusPlace.isNullOrBlank()
        model.onPermissionResult(granted, focusOnGrant = focusOnGrant)
        if (!granted && fromUserClick && !shouldShowLocationRationale() && elapsedMs < 400L) {
            // 系统未弹授权框即直接返回拒绝（永久拒绝 / 不再询问），立即弹出引导前往设置的提醒
            permissionReminderOpenSettings = true
        }
    }

    fun launchLocationPermission(fromUserClick: Boolean) {
        pendingUserLocateRequest = fromUserClick
        lastPermissionLaunchAtMs = SystemClock.elapsedRealtime()
        model.markLocationPermissionRequested()
        permissionLauncher.launch(CAMPUS_LOCATION_PERMISSIONS)
    }

    // 进入地图时若尚未授予定位权限，主动发起一次位置权限请求
    LaunchedEffect(Unit) {
        val hasPerm = model.refreshPermissionState()
        val action = CampusLocationPermissionPolicy.decideOnMapEntry(
            hasPermission = hasPerm,
            alreadyPromptedThisSession = model.hasAutoPromptedLocationOnEntry,
            hasRequestedBefore = model.hasRequestedLocationPermission(),
            shouldShowRationale = shouldShowLocationRationale(),
        )
        if (action == EntryLocationAction.RequestSystemPermission) {
            model.markEntryLocationPrompted()
            launchLocationPermission(fromUserClick = false)
        }
    }

    // 从系统应用设置页开启定位权限后返回前台，自动恢复定位并聚焦当前位置
    LifecycleResumeEffect(Unit) {
        val nowGranted = model.refreshPermissionState(focusOnGrant = pendingFocusAfterSettings)
        if (nowGranted && pendingFocusAfterSettings) {
            pendingFocusAfterSettings = false
        }
        onPauseOrDispose {}
    }

    fun requestOrFocusLocation() {
        val hasPerm = model.refreshPermissionState()
        when (
            val action = CampusLocationPermissionPolicy.decideOnLocateClick(
                hasPermission = hasPerm,
                hasRequestedBefore = model.hasRequestedLocationPermission(),
                shouldShowRationale = shouldShowLocationRationale(),
            )
        ) {
            LocateClickAction.FocusLocation -> {
                model.startLocationTracking(focusOnFirstFix = true)
                model.focusMyLocation()
            }
            LocateClickAction.RequestSystemPermission -> {
                launchLocationPermission(fromUserClick = true)
            }
            is LocateClickAction.ShowReminderDialog -> {
                permissionReminderOpenSettings = action.openSettings
            }
        }
    }

    BackHandler {
        when {
            isImmersiveTour -> exitImmersiveTour()
            state.searchQuery.isNotBlank() -> model.clearSearch()
            state.selectedFeatureId != null -> model.selectFeature(null, focusCamera = false)
            else -> onBack()
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 1. 全屏地图层：3D Three.js WebGL 沙盘 或 2D 纯 Compose 矢量画布
        val mapLayerModifier = if (is3DMode) {
            Modifier.fillMaxSize()
        } else {
            Modifier
                .fillMaxSize()
                .layerBackdrop(mapBackdrop)
        }
        Box(modifier = mapLayerModifier) {
            val mapData = state.mapData
            when {
                state.loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = BrandGreen)
                    }
                }
                mapData != null && is3DMode -> {
                    CampusMap3DView(
                        mapData = mapData,
                        selectedCategory = if (isImmersiveTour) null else state.selectedCategory,
                        selectedFeatureId = if (isImmersiveTour) null else state.selectedFeatureId,
                        todayCourseFeatureIds = if (isImmersiveTour) emptySet() else state.todayCoursesByFeatureId.keys,
                        locationSnapshot = if (isImmersiveTour) null else state.locationSnapshot,
                        activeRoute = if (isImmersiveTour) null else state.activeRoute,
                        lightingMode = lightingMode,
                        immersiveMode = isImmersiveTour,
                        tourMode = if (isImmersiveTour) tourMode else "none",
                        showLabels = if (isImmersiveTour) showTourLabels else true,
                        surveyOverlay = if (isImmersiveTour) SurveyOverlayData() else state.surveyOverlay,
                        headingDegrees = state.headingDegrees,
                        cameraCommand = if (isImmersiveTour) null else state.cameraCommand,
                        onCameraCommandConsumed = model::consumeCameraCommand,
                        onFeatureTap = { feat -> model.selectFeature(feat, focusCamera = feat != null) },
                        onMapLongPress = { pt -> model.setSimulatedLocationAt(pt) },
                        onImmersiveTap = {
                            showImmersiveHint = false
                            immersiveMenuOpen = !immersiveMenuOpen
                            immersiveMenuTick++
                        },
                        onTourCaption = { title, subtitle ->
                            tourCaption = title to subtitle
                        },
                        onTourModeChanged = { nextMode ->
                            tourMode = nextMode
                            if (nextMode == "none" && isImmersiveTour) {
                                tourCaption = "自由漫游" to "双指缩放旋转 · 轻点屏幕唤出菜单"
                            }
                        },
                    )
                }
                mapData != null -> {
                    CampusMapCanvas(
                        mapData = mapData,
                        selectedCategory = state.selectedCategory,
                        selectedFeatureId = state.selectedFeatureId,
                        todayCourseFeatureIds = state.todayCoursesByFeatureId.keys,
                        locationSnapshot = state.locationSnapshot,
                        activeRoute = state.activeRoute,
                        surveyOverlay = state.surveyOverlay,
                        headingDegrees = state.headingDegrees,
                        cameraCommand = state.cameraCommand,
                        onCameraCommandConsumed = model::consumeCameraCommand,
                        onFeatureTap = { feat -> model.selectFeature(feat, focusCamera = feat != null) },
                        onMapLongPress = { pt -> model.setSimulatedLocationAt(pt) },
                    )
                }
                else -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(state.error ?: "无法加载校园地图", color = InkMid, fontSize = 14.sp)
                    }
                }
            }
        }

        // 2. 顶部悬浮控制区：返回 + 搜索框 + 动态片区分类筛选 + 当前位置胶囊（沉浸模式全部隐藏）
        if (!isImmersiveTour) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MapCircleButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        is3DMode = is3DMode,
                        backdrop = mapBackdrop,
                        onClick = onBack,
                    )
                    MapSearchBar(
                        query = state.searchQuery,
                        onQueryChange = model::updateSearchQuery,
                        onClear = model::clearSearch,
                        is3DMode = is3DMode,
                        backdrop = mapBackdrop,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (state.searchQuery.isNotBlank()) {
                    SearchResultPanel(
                        results = state.searchResults,
                        is3DMode = is3DMode,
                        backdrop = mapBackdrop,
                        onSelect = { feat -> model.selectFeature(feat, focusCamera = true) },
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                } else {
                    CategoryFilterRow(
                        selected = state.selectedCategory,
                        is3DMode = is3DMode,
                        backdrop = mapBackdrop,
                        onSelect = model::selectCategory,
                    )

                    LocationZoneStrip(
                        snapshot = state.locationSnapshot,
                        hintBanner = state.hintBanner,
                        todayCourseCount = state.todayCoursesByFeatureId.size,
                        is3DMode = is3DMode,
                        backdrop = mapBackdrop,
                        onLocateClick = ::requestOrFocusLocation,
                        onJumpFirstCourse = {
                            val firstId = state.todayCoursesByFeatureId.keys.firstOrNull()
                            val feat = state.mapData?.features?.firstOrNull { it.id == firstId }
                            if (feat != null) model.selectFeature(feat, focusCamera = true)
                        },
                    )
                }
            }

            // 3. 右侧悬浮工具组（3D/2D 切换 / 光影 / 沉浸逛校园 / 定位到我 / 模拟定位 / 校园全景）
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .mapFloatingSurface(
                            is3DMode = is3DMode,
                            backdrop = mapBackdrop,
                            elevation = GlassElevation.Control,
                        )
                        .clip(CircleShape)
                        .clickable { is3DMode = !is3DMode },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (is3DMode) "3D" else "2D",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = BrandGreen,
                    )
                }

                if (is3DMode) {
                    val (lightIcon, lightDesc, lightTint) = when (lightingMode) {
                        "sunset" -> Triple(Icons.Outlined.WbTwilight, "切换光影（当前：黄金日落）", Color(0xFFEA580C))
                        "night" -> Triple(Icons.Outlined.DarkMode, "切换光影（当前：万家灯火）", Color(0xFF3B82F6))
                        else -> Triple(Icons.Outlined.WbSunny, "切换光影（当前：晴朗暖阳）", Color(0xFFD97706))
                    }
                    MapCircleButton(
                        icon = lightIcon,
                        contentDescription = lightDesc,
                        is3DMode = is3DMode,
                        backdrop = mapBackdrop,
                        tint = lightTint,
                        onClick = {
                            lightingMode = when (lightingMode) {
                                "day" -> "sunset"
                                "sunset" -> "night"
                                else -> "day"
                            }
                        },
                    )
                }

                MapCircleButton(
                    icon = Icons.Outlined.SlowMotionVideo,
                    contentDescription = "沉浸式逛校园",
                    is3DMode = is3DMode,
                    backdrop = mapBackdrop,
                    tint = Color(0xFF0EA5E9),
                    onClick = ::enterImmersiveTour,
                )

                MapCircleButton(
                    icon = Icons.Outlined.MyLocation,
                    contentDescription = "定位到我",
                    is3DMode = is3DMode,
                    backdrop = mapBackdrop,
                    tint = if (state.locationSnapshot?.insideCampus == true && state.simulatedPoint == null) BrandGreen else InkDark,
                    onClick = ::requestOrFocusLocation,
                )
                MapCircleButton(
                    icon = Icons.Outlined.Explore,
                    contentDescription = "模拟校内定位",
                    is3DMode = is3DMode,
                    backdrop = mapBackdrop,
                    tint = if (state.simulatedPoint != null) Color(0xFF7B5CFF) else InkDark,
                    onClick = model::toggleQuickSimulation,
                )
                MapCircleButton(
                    icon = Icons.Outlined.ZoomOutMap,
                    contentDescription = "校园全景",
                    is3DMode = is3DMode,
                    backdrop = mapBackdrop,
                    onClick = model::resetOverview,
                )
                if (BuildConfig.DEBUG) {
                    MapCircleButton(
                        icon = Icons.Outlined.EditLocationAlt,
                        contentDescription = "实地踩点工具",
                        is3DMode = is3DMode,
                        backdrop = mapBackdrop,
                        tint = when {
                            state.survey.isRecording -> Color(0xFFFF5722)
                            state.survey.panelOpen -> Color(0xFF10B981)
                            else -> InkDark
                        },
                        onClick = {
                            if (!state.hasLocationPermission) {
                                requestOrFocusLocation()
                            }
                            model.toggleSurveyPanel()
                        },
                    )
                }
            }
        }

        // 4. 底部选中建筑/片区详情浮卡（地图页已自动收起底部导航栏，浮卡自然贴近底部）
        AnimatedVisibility(
            visible = !isImmersiveTour && state.selectedFeature != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            state.selectedFeature?.let { feature ->
                FeatureDetailCard(
                    feature = feature,
                    locationSnapshot = state.locationSnapshot,
                    activeRoute = state.activeRoute,
                    todayCourses = state.todayCoursesByFeatureId[feature.id].orEmpty(),
                    is3DMode = is3DMode,
                    backdrop = mapBackdrop,
                    onClose = { model.selectFeature(null, focusCamera = false) },
                    onNavigateExternal = {
                        val apps = CampusExternalNavigator.installedApps(context)
                        if (apps.size <= 1) {
                            CampusExternalNavigator.openNavigation(context, feature, apps.firstOrNull())
                        } else {
                            navChooserTarget = feature
                        }
                    },
                )
            }
        }

        // 5. Debug 专属底部实地踩点控制条（仅 Debug 构建可见）
        if (BuildConfig.DEBUG) {
            AnimatedVisibility(
                visible = !isImmersiveTour && state.survey.panelOpen && state.selectedFeature == null,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            ) {
                CampusSurveyToolbar(
                    survey = state.survey,
                    locationSnapshot = state.locationSnapshot,
                    onStartRecording = { type ->
                        if (!state.hasLocationPermission && state.simulatedPoint == null) {
                            requestOrFocusLocation()
                        }
                        model.startPathRecording(type)
                    },
                    onAddManualVertex = model::addManualPathVertex,
                    onFinishRecording = { model.finishPathRecording() },
                    onCancelRecording = model::cancelPathRecording,
                    onOpenPoiDialog = { showPoiDialog = true },
                    onOpenExportDialog = { showSurveyExportDialog = true },
                    onClosePanel = model::toggleSurveyPanel,
                )
            }
        }

        // 6. 沉浸式横屏逛校园专属叠加层：横屏引导提示 / 电影字幕 / 轻点唤出的极简操控坞
        if (isImmersiveTour) {
            val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

            // 6a. 横屏引导 & 操作提示胶囊（刚进入时显示 3.6s，若当前仍为竖屏则常驻提醒横置手机）
            AnimatedVisibility(
                visible = showImmersiveHint || !isLandscape,
                enter = fadeIn() + slideInVertically(initialOffsetY = { -it / 2 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { -it / 2 }),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .displayCutoutPadding()
                    .padding(top = 18.dp, start = 20.dp, end = 20.dp),
            ) {
                ImmersiveLandscapeGuideBanner(isLandscape = isLandscape)
            }

            // 6b. 电影级左下角极简地标/光影字幕（控制栏收起时静默浮现，不挡视野）
            AnimatedVisibility(
                visible = !immersiveMenuOpen && tourCaption != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .displayCutoutPadding()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
            ) {
                tourCaption?.let { (title, subtitle) ->
                    ImmersiveCinemaSubtitle(
                        title = title,
                        subtitle = subtitle,
                        tourMode = tourMode,
                    )
                }
            }

            // 6c. 轻点屏幕唤出的悬浮影院操控坞（选择展示模式 / 切换光影 / 地标显隐 / 退出展示）
            AnimatedVisibility(
                visible = immersiveMenuOpen,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .displayCutoutPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                ImmersiveTourControlDock(
                    tourMode = tourMode,
                    lightingMode = lightingMode,
                    showLabels = showTourLabels,
                    onSelectTourMode = { mode ->
                        tourMode = mode
                        immersiveMenuTick++
                        if (mode == "none") {
                            tourCaption = "自由漫游" to "双指缩放旋转 · 轻点屏幕唤出菜单"
                        }
                    },
                    onSelectLighting = { mode ->
                        lightingMode = mode
                        if (tourMode == "timelapse") {
                            tourMode = "orbit"
                        }
                        immersiveMenuTick++
                    },
                    onToggleLabels = {
                        showTourLabels = !showTourLabels
                        immersiveMenuTick++
                    },
                    onExit = ::exitImmersiveTour,
                )
            }
        }
    }

    if (BuildConfig.DEBUG && showPoiDialog) {
        SurveyPoiDialog(
            locationSnapshot = state.locationSnapshot,
            onConfirm = { name, kind, tips ->
                showPoiDialog = false
                model.addSurveyPoi(name, kind, tips)
            },
            onDismiss = { showPoiDialog = false },
        )
    }

    if (BuildConfig.DEBUG && showSurveyExportDialog) {
        SurveyExportDialog(
            survey = state.survey,
            onDeletePath = model::deleteSurveyPath,
            onDeletePoi = model::deleteSurveyPoi,
            onSaveGeoJsonFile = {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                saveGeoJsonLauncher.launch("xinyu_survey_$stamp.geojson")
            },
            onCopyGeoJson = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("xinyu_survey.geojson", model.exportSurveyGeoJson()))
                Toast.makeText(context, "已复制 GeoJSON 到剪贴板", Toast.LENGTH_SHORT).show()
            },
            onClearAll = model::clearSurveyDraft,
            onDismiss = { showSurveyExportDialog = false },
        )
    }

    // 未同意位置权限后再次点击「定位到我」时的提醒弹窗（支持重新发起系统授权或跳转应用设置页）
    permissionReminderOpenSettings?.let { openSettings ->
        AlertDialog(
            onDismissRequest = { permissionReminderOpenSettings = null },
            containerColor = CardWhite,
            title = {
                Text(
                    text = if (openSettings) "请开启位置权限" else "需要位置权限",
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
            },
            text = {
                Text(
                    text = if (openSettings) {
                        "你尚未开启位置权限，系统已不再自动弹窗。请前往应用设置开启「位置信息」权限，返回地图即可定位你的当前位置。"
                    } else {
                        "开启位置权限后，可在校园地图中实时显示你的当前位置、识别所在片区并规划校内步行路线。"
                    },
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = InkMid,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        permissionReminderOpenSettings = null
                        if (openSettings) {
                            pendingFocusAfterSettings = true
                            openAppLocationSettings(context)
                        } else {
                            launchLocationPermission(fromUserClick = true)
                        }
                    },
                ) {
                    Text(
                        text = if (openSettings) "前往设置" else "去授权",
                        color = BrandGreen,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { permissionReminderOpenSettings = null }) {
                    Text("暂不开启", color = InkMid)
                }
            },
        )
    }

    // 多个外部地图 App 已安装时的选择弹窗
    navChooserTarget?.let { target ->
        val installed = remember(target) { CampusExternalNavigator.installedApps(context) }
        AlertDialog(
            onDismissRequest = { navChooserTarget = null },
            title = { Text("前往「${target.name}」", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "已自动转换为国内地图坐标（GCJ-02 / BD-09），请选择步行导航应用：",
                        fontSize = 13.sp,
                        color = InkMid,
                    )
                    Spacer(Modifier.height(4.dp))
                    installed.forEach { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedRectangle(12.dp, RoundedCornerStyle.Continuous))
                                .clickable {
                                    navChooserTarget = null
                                    CampusExternalNavigator.openNavigation(context, target, app)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Navigation,
                                contentDescription = null,
                                tint = BrandGreen,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(app.label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = InkDark)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { navChooserTarget = null }) {
                    Text("取消")
                }
            },
        )
    }
}

private val CAMPUS_LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

private fun openAppLocationSettings(context: Context) {
    val appSettings = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val opened = runCatching {
        context.startActivity(appSettings)
        true
    }.getOrDefault(false)
    if (!opened) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }
}

/**
 * 统一悬浮面板材质：
 * - 2D Compose 画布上启用实时 SDF 液态玻璃折射；
 * - 3D WebView 上使用高通透半透明磨砂面板 + 细高光边与柔和投影，避免 WebView 图层折射黑底。
 */
@Composable
private fun Modifier.mapFloatingSurface(
    is3DMode: Boolean,
    backdrop: Backdrop,
    elevation: GlassElevation,
    corner: Dp? = null,
    tintOverlay: Color? = null,
): Modifier {
    if (!is3DMode) {
        return this.liquidGlassSurface(
            backdrop = backdrop,
            elevation = elevation,
            corner = corner,
            onSurface = tintOverlay?.let { overlay -> { drawRect(overlay) } },
        )
    }
    val shape = corner?.let { RoundedCornerShape(it) } ?: CircleShape
    val bg = when {
        IsDark && elevation == GlassElevation.Elevated -> Color(0xF01C222E)
        IsDark -> Color(0xE01B2230)
        elevation == GlassElevation.Elevated -> Color(0xF5FFFFFF)
        else -> Color(0xEBFFFFFF)
    }
    val rimColor = if (IsDark) Color.White.copy(alpha = 0.16f) else Color(0x221A2B45)
    // 注意：不使用 Modifier.shadow，避免 Android HWUI 对圆形按钮在半透明背景后透出 8 边形阴影轮廓
    return this
        .clip(shape)
        .background(bg)
        .then(if (tintOverlay != null) Modifier.background(tintOverlay) else Modifier)
        .border(1.dp, rimColor, shape)
}

@Composable
private fun MapCircleButton(
    icon: ImageVector,
    contentDescription: String,
    is3DMode: Boolean,
    backdrop: Backdrop,
    tint: Color = InkDark,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .mapFloatingSurface(
                is3DMode = is3DMode,
                backdrop = backdrop,
                elevation = GlassElevation.Control,
            )
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
    }
}

@Composable
private fun MapSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    is3DMode: Boolean,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(44.dp)
            .mapFloatingSurface(
                is3DMode = is3DMode,
                backdrop = backdrop,
                elevation = GlassElevation.Control,
                corner = 22.dp,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = InkMid,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = "搜教学楼、食堂、宿舍、天鹅湖…",
                    color = InkGray,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = InkDark, fontSize = 14.sp),
                cursorBrush = SolidColor(BrandGreen),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "清除",
                tint = InkMid,
                modifier = Modifier
                    .size(18.dp)
                    .clickable(onClick = onClear),
            )
        }
    }
}

@Composable
private fun CategoryFilterRow(
    selected: CampusCategory?,
    is3DMode: Boolean,
    backdrop: Backdrop,
    onSelect: (CampusCategory?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChipPill(
            label = "全部",
            selected = selected == null,
            accentColor = BrandGreen,
            is3DMode = is3DMode,
            backdrop = backdrop,
            onClick = { onSelect(null) },
        )
        CampusCategory.filterable.forEach { cat ->
            FilterChipPill(
                label = cat.label,
                selected = selected == cat,
                accentColor = categoryStrokeColor(cat, IsDark),
                is3DMode = is3DMode,
                backdrop = backdrop,
                onClick = { onSelect(cat) },
            )
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    accentColor: Color,
    is3DMode: Boolean,
    backdrop: Backdrop,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .mapFloatingSurface(
                is3DMode = is3DMode,
                backdrop = backdrop,
                elevation = GlassElevation.Control,
                corner = 18.dp,
                tintOverlay = if (selected) accentColor.copy(alpha = 0.22f) else null,
            )
            .clip(Capsule())
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (selected) accentColor else accentColor.copy(alpha = 0.65f)),
        )
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) InkDark else InkMid,
        )
    }
}

@Composable
private fun LocationZoneStrip(
    snapshot: CampusLocationSnapshot?,
    hintBanner: String?,
    todayCourseCount: Int,
    is3DMode: Boolean,
    backdrop: Backdrop,
    onLocateClick: () -> Unit,
    onJumpFirstCourse: () -> Unit,
) {
    val label = hintBanner ?: snapshot?.zoneLabel ?: "点击定位，识别你当前所在的校园片区"
    val dotColor = when {
        snapshot?.simulated == true -> Color(0xFF7B5CFF)
        snapshot?.insideCampus == true -> Color(0xFF1F9D55)
        else -> BrandGreen
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .mapFloatingSurface(
                    is3DMode = is3DMode,
                    backdrop = backdrop,
                    elevation = GlassElevation.Control,
                    corner = 16.dp,
                )
                .clip(RoundedRectangle(16.dp, RoundedCornerStyle.Continuous))
                .clickable(onClick = onLocateClick)
                .padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (todayCourseCount > 0) {
            Row(
                modifier = Modifier
                    .mapFloatingSurface(
                        is3DMode = is3DMode,
                        backdrop = backdrop,
                        elevation = GlassElevation.Control,
                        corner = 16.dp,
                    )
                    .clip(RoundedRectangle(16.dp, RoundedCornerStyle.Continuous))
                    .clickable(onClick = onJumpFirstCourse)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.School,
                    contentDescription = null,
                    tint = Color(0xFFE55336),
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "今日课表",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
            }
        }
    }
}

@Composable
private fun SearchResultPanel(
    results: List<CampusFeature>,
    is3DMode: Boolean,
    backdrop: Backdrop,
    onSelect: (CampusFeature) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .mapFloatingSurface(
                is3DMode = is3DMode,
                backdrop = backdrop,
                elevation = GlassElevation.Elevated,
                corner = 20.dp,
            )
            .padding(vertical = 6.dp),
    ) {
        if (results.isEmpty()) {
            Text(
                text = "没有找到匹配的校园地点",
                fontSize = 13.sp,
                color = InkMid,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(results, key = { it.id }) { feat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(feat) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Place,
                            contentDescription = null,
                            tint = categoryStrokeColor(feat.category, IsDark),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = feat.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = InkDark,
                            )
                            Text(
                                text = "${feat.category.label} · ${feat.zone}",
                                fontSize = 12.sp,
                                color = InkMid,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureDetailCard(
    feature: CampusFeature,
    locationSnapshot: CampusLocationSnapshot?,
    activeRoute: CampusRouteResult?,
    todayCourses: List<CourseBlock>,
    is3DMode: Boolean,
    backdrop: Backdrop,
    onClose: () -> Unit,
    onNavigateExternal: () -> Unit,
) {
    val accent = categoryStrokeColor(feature.category, IsDark)
    val distanceInfo = remember(feature, locationSnapshot, activeRoute) {
        val loc = locationSnapshot ?: return@remember null
        if (!loc.insideCampus) return@remember null
        val meters = activeRoute?.totalMeters ?: CampusGeoMath.distanceMeters(loc.point, feature.centerGeo)
        val mins = CampusGeoMath.walkingMinutes(meters)
        val modePrefix = if (activeRoute?.alongRoad == true) "沿路步行 " else "距你约 "
        "$modePrefix${CampusGeoMath.formatDistance(meters)} · 约 $mins 分钟"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .mapFloatingSurface(
                is3DMode = is3DMode,
                backdrop = backdrop,
                elevation = GlassElevation.Elevated,
                corner = 24.dp,
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = feature.name,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(accent.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = feature.category.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                        )
                    }
                }
                Text(
                    text = buildString {
                        append(feature.zone)
                        if (distanceInfo != null) {
                            append(" · ")
                            append(distanceInfo)
                        }
                    },
                    fontSize = 12.5.sp,
                    color = InkMid,
                )
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "关闭",
                    tint = InkMid,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (todayCourses.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
                    .background(Color(0xFFE55336).copy(alpha = if (IsDark) 0.18f else 0.10f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "今日在此楼上课",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFE55336),
                )
                todayCourses.take(2).forEach { c ->
                    Text(
                        text = "第 ${c.startPeriod}-${c.endPeriod} 节 · ${c.name}（${c.place}）",
                        fontSize = 12.5.sp,
                        color = InkDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (feature.description.isNotBlank()) {
            Text(
                text = feature.description,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                color = InkDark,
            )
        }

        if (feature.tips.isNotBlank()) {
            Text(
                text = "新生贴士：${feature.tips}",
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = InkMid,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
                .background(BrandGreen)
                .clickable(onClick = onNavigateExternal)
                .padding(vertical = 11.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Navigation,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "步行导航到这里",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun ImmersiveLandscapeGuideBanner(isLandscape: Boolean) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(0xD60F172A))
            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.ScreenRotation,
            contentDescription = null,
            tint = Color(0xFF38BDF8),
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = if (isLandscape) {
                "已进入横屏沉浸逛校园 · 轻点屏幕切换展示模式或退出"
            } else {
                "请横置手机进入全屏横屏视野 · 轻点屏幕切换展示或退出"
            },
            color = Color.White,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ImmersiveCinemaSubtitle(
    title: String,
    subtitle: String,
    tourMode: String,
) {
    val accentDot = when (tourMode) {
        "drone_tour" -> Color(0xFF38BDF8)
        "timelapse" -> Color(0xFFF59E0B)
        "shuttle_chase" -> Color(0xFF34D399)
        "orbit" -> BrandGreen
        else -> Color(0xFF94A3B8)
    }
    Column(
        modifier = Modifier
            .clip(RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
            .background(Color(0x9E0B1324))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accentDot),
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class TourModeOption(
    val id: String,
    val label: String,
    val icon: ImageVector,
)

private val IMMERSIVE_TOUR_MODES = listOf(
    TourModeOption("orbit", "缓慢环绕", Icons.Outlined.Autorenew),
    TourModeOption("drone_tour", "电影航拍", Icons.Outlined.FlightTakeoff),
    TourModeOption("timelapse", "24h光影", Icons.Outlined.AutoAwesome),
    TourModeOption("shuttle_chase", "校巴跟拍", Icons.Outlined.DirectionsBus),
    TourModeOption("none", "自由漫游", Icons.Outlined.TouchApp),
)

@Composable
private fun ImmersiveTourControlDock(
    tourMode: String,
    lightingMode: String,
    showLabels: Boolean,
    onSelectTourMode: (String) -> Unit,
    onSelectLighting: (String) -> Unit,
    onToggleLabels: () -> Unit,
    onExit: () -> Unit,
) {
    val dockShape = RoundedRectangle(20.dp, RoundedCornerStyle.Continuous)
    Column(
        modifier = Modifier
            .widthIn(max = 660.dp)
            .clip(dockShape)
            .background(Color(0xDE0F172A))
            .border(1.dp, Color.White.copy(alpha = 0.16f), dockShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 第一行：五大沉浸式展示模式
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IMMERSIVE_TOUR_MODES.forEach { option ->
                val selected = tourMode == option.id
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) BrandGreen else Color.White.copy(alpha = 0.11f))
                        .border(
                            width = 0.8.dp,
                            color = if (selected) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.14f),
                            shape = CircleShape,
                        )
                        .clickable { onSelectTourMode(option.id) }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = option.icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = option.label,
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }

        // 第二行：三态光影快切 / 地标名开关 / 退出展示
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isTimelapse = tourMode == "timelapse"
            ImmersiveQuickChip(
                label = "暖阳",
                icon = Icons.Outlined.WbSunny,
                selected = !isTimelapse && lightingMode == "day",
                selectedColor = Color(0xFFD97706),
                onClick = { onSelectLighting("day") },
            )
            ImmersiveQuickChip(
                label = "日落",
                icon = Icons.Outlined.WbTwilight,
                selected = !isTimelapse && lightingMode == "sunset",
                selectedColor = Color(0xFFEA580C),
                onClick = { onSelectLighting("sunset") },
            )
            ImmersiveQuickChip(
                label = "夜景",
                icon = Icons.Outlined.DarkMode,
                selected = !isTimelapse && lightingMode == "night",
                selectedColor = Color(0xFF2563EB),
                onClick = { onSelectLighting("night") },
            )
            ImmersiveQuickChip(
                label = if (showLabels) "地标开" else "地标关",
                icon = Icons.Outlined.Label,
                selected = showLabels,
                selectedColor = Color(0xFF0EA5E9),
                onClick = onToggleLabels,
            )

            Spacer(Modifier.width(6.dp))

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xD9E11D48))
                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                    .clickable(onClick = onExit)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "退出展示",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ImmersiveQuickChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    selectedColor: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) selectedColor else Color.White.copy(alpha = 0.09f))
            .border(
                width = 0.75.dp,
                color = if (selected) Color.White.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.12f),
                shape = CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = if (selected) 1f else 0.84f),
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            color = Color.White.copy(alpha = if (selected) 1f else 0.86f),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}
