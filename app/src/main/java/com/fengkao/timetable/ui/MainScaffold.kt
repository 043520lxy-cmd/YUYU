package com.fengkao.timetable.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Person
import com.fengkao.timetable.ui.service.ServiceScreen
import com.fengkao.timetable.ui.shower.ShowerViewModel
import com.fengkao.timetable.ui.water.WaterViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fengkao.timetable.ui.glass.DampedDragAnimation
import com.fengkao.timetable.ui.glass.GlassElevation
import com.fengkao.timetable.ui.glass.liquidGlassSurface
import com.fengkao.timetable.ui.glass.InteractiveHighlight
import com.fengkao.timetable.ui.profile.ProfileScreen
import com.fengkao.timetable.ui.navigation.LocalPredictiveBack
import com.fengkao.timetable.ui.navigation.LocalPageActive
import com.fengkao.timetable.ui.schedule.ScheduleScreen
import com.fengkao.timetable.ui.theme.BarCenterVeil
import com.fengkao.timetable.ui.theme.BarScrim
import com.fengkao.timetable.ui.theme.BarTopGlint
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.IsDark
import com.fengkao.timetable.ui.theme.SageBg
import com.fengkao.timetable.ui.theme.appBackground
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sign

private val TabInk: Color
    get() = Color(0xFF9AA3B2)

/** 课表滚动联动：滚动时底栏遮罩加深（ScheduleScreen 写入，底栏读取） */
object GlassBarState {
    var scrimBoost by mutableStateOf(0f)
}
private val BarHeight = 64.dp
private val PillHeight = 56.dp
private const val TabsCount = 3

private val TabDefs = listOf(
    Triple(0, Icons.Outlined.CalendarMonth, "课程"),
    Triple(1, Icons.Outlined.Dashboard, "服务"),
    Triple(2, Icons.Outlined.Person, "我的"),
)

/** 选项内容的按压缩放系数（拖动药丸时图标随之放大） */
val LocalTabPressScale = staticCompositionLocalOf<() -> Float> { { 1f } }

/** 画布排课模式开关：开启时底栏让位，把底部空间还给排课表单 */
val LocalArrangeMode = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** 主框架：内容 + 悬浮液态玻璃底栏（backdrop 实时折射课程内容） */
@Composable
fun MainScaffold(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val xuexitongModel: com.fengkao.timetable.ui.xuexitong.XuexitongViewModel = viewModel()
    com.fengkao.timetable.ui.xuexitong.XuexitongNotificationPermissionEffect(xuexitongModel)
    val tabStateHolder = rememberSaveableStateHolder()
    val backdrop = rememberLayerBackdrop()
    // 画布排课模式与校园地图全屏页收起底栏，让底部卡片和表单自然贴底不被遮挡
    var arrangeActive by remember { mutableStateOf(false) }
    // 引导目标坐标与遮挡态独立托管在稳定容器中：仅 MainCoachmarkHost 读取，避免触发 MainScaffold/底栏/页面重组
    val coachBounds = remember { CoachmarkBoundsRegistry() }
    var noticePreferredFace by remember { mutableStateOf<Int?>(null) }
    val hideBottomBar = arrangeActive ||
        (state.selectedTab == 1 && com.fengkao.timetable.ui.service.ServiceSelection.activeId == "campus_map")

    Box(
        Modifier
            .fillMaxSize()
            .background(appBackground())
    ) {
        // 内容注册为玻璃折射源：底栏实时折射滚动的课程卡片
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
        ) {
            AnimatedContent(
                targetState = state.selectedTab,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
                label = "tab",
            ) { tab ->
                tabStateHolder.SaveableStateProvider(tab) {
                    CompositionLocalProvider(LocalPredictiveBack provides state.settings.predictiveBack, LocalPageActive provides (tab == state.selectedTab), LocalArrangeMode provides { on: Boolean -> arrangeActive = on }) {
                    when (tab) {
                        1 -> {
                            val waterModel: WaterViewModel = viewModel()
                            val showerModel: ShowerViewModel = viewModel()
                            val parcelModel: com.fengkao.timetable.ui.parcel.ParcelViewModel = viewModel()
                            val laundryModel: com.fengkao.timetable.ui.laundry.LaundryViewModel = viewModel()
                            val todayCourses = remember(state.schedule, state.settings.customCourses, state.settings.hiddenCourses, state.week) {
                                val todayDow = java.time.LocalDate.now().dayOfWeek.value
                                val synced = state.schedule?.courses.orEmpty()
                                val custom = state.settings.customCourses.map { it.toCourseBlock() }
                                (synced + custom)
                                    .filter { it.stableKey !in state.settings.hiddenCourses }
                                    .filter { it.dayOfWeek == todayDow && it.coversWeek(state.week) }
                                    .sortedBy { it.startPeriod }
                            }
                            ServiceScreen(
                                waterModel = waterModel,
                                showerModel = showerModel,
                                parcelModel = parcelModel,
                                laundryModel = laundryModel,
                                todayCourses = todayCourses,
                                serviceOrder = state.settings.serviceOrder,
                                onServiceOrderChange = viewModel::setServiceOrder,
                                onReturnToTab = viewModel::setTab,
                                onServiceTileBoundsChanged = coachBounds::updateServiceTile,
                                onServiceCoachBlockingChanged = coachBounds::updateServiceBlocked,
                            )
                        }
                        2 -> {
                            val waterModel: WaterViewModel = viewModel()
                            val showerModel: ShowerViewModel = viewModel()
                            val parcelModel: com.fengkao.timetable.ui.parcel.ParcelViewModel = viewModel()
                            val laundryModel: com.fengkao.timetable.ui.laundry.LaundryViewModel = viewModel()
                            ProfileScreen(viewModel, waterModel, showerModel, laundryModel, parcelModel, xuexitongModel)
                        }
                        else -> ScheduleScreen(
                            viewModel = viewModel,
                            xuexitongModel = xuexitongModel,
                            onOpenPlaceOnMap = { place ->
                                com.fengkao.timetable.ui.service.ServiceSelection.mapFocusPlace = place
                                com.fengkao.timetable.ui.service.ServiceSelection.mapReturnServiceId = null
                                com.fengkao.timetable.ui.service.ServiceSelection.mapReturnTab = 0
                                com.fengkao.timetable.ui.service.ServiceSelection.activeId = "campus_map"
                                viewModel.setTab(1)
                            },
                            noticePreferredFace = noticePreferredFace,
                            onNoticeCardBoundsChanged = coachBounds::updateNoticeCard,
                            onCoachBlockingChanged = coachBounds::updateScheduleBlocked,
                        )
                    }
                    }
                }
            }
        }

        // 排课模式与校园地图收起底栏：底部整块让给排课表单与地图详情浮卡
        androidx.compose.animation.AnimatedVisibility(
            visible = !hideBottomBar,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            GlassBottomBar(
                selected = state.selectedTab,
                onTabSelected = viewModel::setTab,
                backdrop = backdrop,
                onServiceTabBoundsChanged = coachBounds::updateServiceTab,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp),
            )
        }

        // 新用户全应用聚光灯巡礼独立宿主：内部读取坐标状态，彻底隔离主框架重组
        MainCoachmarkHost(
            viewModel = viewModel,
            state = state,
            xuexitongModel = xuexitongModel,
            hideBottomBar = hideBottomBar,
            bounds = coachBounds,
            onNoticePreferredFaceChanged = { face ->
                if (noticePreferredFace != face) noticePreferredFace = face
            },
        )
    }

    // 检查更新：首屏课表渲染完成后异步检查一次（不抢冷启动首帧）
    val context = androidx.compose.ui.platform.LocalContext.current
    val downloadState by viewModel.apkDownloadState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1_200L)
        viewModel.launchCheckUpdate()
    }
    if (state.updateDialogVisible) {
        val backend = state.backendUpdate
        val fallback = state.fallbackUpdate
        if (backend != null) {
            com.fengkao.timetable.ui.update.AppUpdateDialog(
                update = backend,
                downloadState = downloadState,
                onStartOrResume = viewModel::startUpdateDownload,
                onPause = viewModel::pauseUpdateDownload,
                onMoveToBackground = viewModel::moveUpdateDownloadToBackground,
                onInstall = { viewModel.installDownloadedApk(context) },
                onOpenInstallPermission = { viewModel.openInstallPermissionSettings(context) },
                onRecheck = { viewModel.checkUpdate(manual = true, forceShowDialog = true) },
                onLater = viewModel::dismissUpdatePrompt,
                onExitApp = { com.fengkao.timetable.ui.update.exitAppGracefully(context) },
            )
        } else if (fallback != null) {
            com.fengkao.timetable.ui.update.UpdateDialog(
                info = fallback,
                onDownload = {
                    com.fengkao.timetable.ui.update.openUpdatePage(context, fallback)
                    viewModel.dismissUpdatePrompt()
                },
                onLater = viewModel::dismissUpdatePrompt,
                onSkipVersion = { viewModel.skipUpdateVersion(fallback.version) },
            )
        }
    }
}

@Stable
private class CoachmarkBoundsRegistry {
    var noticeCardBounds by mutableStateOf<Rect?>(null)
        private set
    var serviceTabBounds by mutableStateOf<Rect?>(null)
        private set
    val serviceTileBounds = mutableStateMapOf<String, Rect>()
    var scheduleCoachBlocked by mutableStateOf(false)
        private set
    var serviceCoachBlocked by mutableStateOf(false)
        private set

    fun updateNoticeCard(rect: Rect) {
        if (!rect.roughlyEquals(noticeCardBounds)) noticeCardBounds = rect
    }

    fun updateServiceTab(rect: Rect) {
        if (!rect.roughlyEquals(serviceTabBounds)) serviceTabBounds = rect
    }

    fun updateServiceTile(id: String, rect: Rect) {
        if (!rect.roughlyEquals(serviceTileBounds[id])) serviceTileBounds[id] = rect
    }

    fun updateScheduleBlocked(blocked: Boolean) {
        if (scheduleCoachBlocked != blocked) scheduleCoachBlocked = blocked
    }

    fun updateServiceBlocked(blocked: Boolean) {
        if (serviceCoachBlocked != blocked) serviceCoachBlocked = blocked
    }
}

private fun Rect.roughlyEquals(other: Rect?): Boolean {
    if (other == null) return false
    return abs(left - other.left) < 0.75f &&
        abs(top - other.top) < 0.75f &&
        abs(right - other.right) < 0.75f &&
        abs(bottom - other.bottom) < 0.75f
}

@Composable
private fun MainCoachmarkHost(
    viewModel: MainViewModel,
    state: MainUiState,
    xuexitongModel: com.fengkao.timetable.ui.xuexitong.XuexitongViewModel,
    hideBottomBar: Boolean,
    bounds: CoachmarkBoundsRegistry,
    onNoticePreferredFaceChanged: (Int?) -> Unit,
) {
    val xuexitong by xuexitongModel.state.collectAsStateWithLifecycle()
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.fengkao.timetable.TimetableApp
    val hasAnyCourses = state.schedule?.courses.orEmpty().isNotEmpty() || state.settings.customCourses.isNotEmpty()
    val coachStage = state.settings.homeCoachStage
    val homeCoachEnvReady = state.selectedTab == 0 &&
        !state.portalOpen &&
        !bounds.scheduleCoachBlocked &&
        !hideBottomBar &&
        !state.updateDialogVisible
    val serviceCoachEnvReady = state.selectedTab == 1 &&
        !state.portalOpen &&
        !bounds.serviceCoachBlocked &&
        !hideBottomBar &&
        !state.updateDialogVisible

    // 在用户准备前往服务页前，于 IO 线程静默预热快递与洗衣 DataStore 缓存，消除首次切入服务页卡顿
    LaunchedEffect(coachStage) {
        if (coachStage == com.fengkao.timetable.data.local.HomeCoachStage.SERVICE_TAB_PROMPT ||
            coachStage == com.fengkao.timetable.data.local.HomeCoachStage.WAITING_SERVICE_VISIT
        ) {
            withContext(Dispatchers.IO) {
                runCatching { app?.container?.parcel?.store?.accounts() }
                runCatching { app?.container?.laundry?.store?.authState() }
            }
        }
    }

    // 网页教务门户关闭时若仍停留在等待教务登录态，自动推进至下一步
    var hadPortalOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.portalOpen) {
        if (state.portalOpen) {
            hadPortalOpen = true
        } else if (hadPortalOpen) {
            hadPortalOpen = false
            if (coachStage == com.fengkao.timetable.data.local.HomeCoachStage.WAITING_TEACHING_LOGIN) {
                viewModel.setHomeCoachStage(
                    com.fengkao.timetable.data.local.HomeCoachStage.nextAfterTeachingDismiss(xuexitong.loggedIn)
                )
            }
        }
    }

    // 自动状态流转：教务/学习通登录完成，或用户首次进入「服务」总览页时自动启动 6 项服务引导
    LaunchedEffect(coachStage, state.loggedIn, hasAnyCourses, xuexitong.loggedIn, serviceCoachEnvReady) {
        val stage = com.fengkao.timetable.data.local.HomeCoachStage
        if (serviceCoachEnvReady) {
            val nextForService = stage.stageOnEnterServiceHub(coachStage)
            if (nextForService != coachStage) {
                viewModel.setHomeCoachStage(nextForService)
                return@LaunchedEffect
            }
        }
        when (coachStage) {
            stage.TEACHING_PROMPT -> {
                if (state.loggedIn || hasAnyCourses) {
                    viewModel.setHomeCoachStage(stage.nextAfterTeachingDismiss(xuexitong.loggedIn))
                }
            }
            stage.WAITING_TEACHING_LOGIN -> {
                if (state.loggedIn) {
                    viewModel.setHomeCoachStage(stage.nextAfterTeachingDismiss(xuexitong.loggedIn))
                }
            }
            stage.XUEXITONG_PROMPT -> {
                if (xuexitong.loggedIn) {
                    viewModel.setHomeCoachStage(stage.SERVICE_TAB_PROMPT)
                }
            }
        }
    }

    // 兜底：若某项服务被自定义移出顶部 2×4 网格导致无坐标，等待网格布局完成后自动跳到下一项
    LaunchedEffect(coachStage, serviceCoachEnvReady, bounds.serviceTileBounds.size) {
        if (!serviceCoachEnvReady || bounds.serviceTileBounds.isEmpty()) return@LaunchedEffect
        val expectedId = serviceCoachTileIdOf(coachStage) ?: return@LaunchedEffect
        if (expectedId !in bounds.serviceTileBounds) {
            kotlinx.coroutines.delay(250L)
            if (expectedId !in bounds.serviceTileBounds) {
                viewModel.setHomeCoachStage(com.fengkao.timetable.data.local.HomeCoachStage.nextServiceStage(coachStage))
            }
        }
    }

    val activeCoachStep = buildActiveCoachStep(
        stage = coachStage,
        homeEnvReady = homeCoachEnvReady,
        serviceEnvReady = serviceCoachEnvReady,
        teachingLoggedIn = state.loggedIn,
        hasAnyCourses = hasAnyCourses,
        xuexitongLoggedIn = xuexitong.loggedIn,
        noticeCardBounds = bounds.noticeCardBounds,
        serviceTabBounds = bounds.serviceTabBounds,
        serviceTileBounds = bounds.serviceTileBounds,
    )
    val hasActiveCoach = activeCoachStep != null
    var coachReady by remember { mutableStateOf(false) }
    LaunchedEffect(hasActiveCoach) {
        if (hasActiveCoach) {
            kotlinx.coroutines.delay(340L)
            coachReady = true
        } else {
            coachReady = false
        }
    }
    val preferredFace = if (coachReady && activeCoachStep?.id == "home_xuexitong_login") 0 else null
    LaunchedEffect(preferredFace) {
        onNoticePreferredFaceChanged(preferredFace)
    }

    com.fengkao.timetable.ui.welcome.SpotlightCoachmarkOverlay(
        visible = coachReady && activeCoachStep != null,
        step = activeCoachStep,
        onPrimaryAction = {
            val stage = com.fengkao.timetable.data.local.HomeCoachStage
            when (activeCoachStep?.id) {
                "home_teaching_login" -> {
                    viewModel.setHomeCoachStage(stage.WAITING_TEACHING_LOGIN)
                    viewModel.requestTeachingLogin()
                }
                "home_xuexitong_login" -> {
                    viewModel.setHomeCoachStage(stage.WAITING_XUEXITONG_LOGIN)
                    viewModel.requestXuexitongLogin()
                }
                "home_service_tab" -> {
                    viewModel.setTab(1)
                    viewModel.setHomeCoachStage(stage.SERVICE_SHOWER)
                }
                else -> {
                    // 服务页 6 项仅展示「我知道了」，点击依次滑向下一项直至完成
                    viewModel.setHomeCoachStage(stage.nextServiceStage(coachStage))
                }
            }
        },
        onSecondaryAction = {
            viewModel.setHomeCoachStage(
                com.fengkao.timetable.data.local.HomeCoachStage.stageOnSecondaryAction(coachStage, xuexitong.loggedIn)
            )
        },
        onBackDismiss = {
            viewModel.setHomeCoachStage(
                com.fengkao.timetable.data.local.HomeCoachStage.stageOnBackDismiss(coachStage)
            )
        },
    )
}

/**
 * 液态玻璃底栏（AndroidLiquidGlass 官方 LiquidBottomTabs 交互）：
 * - 药丸可随手指在选项间无极拖动，松手回弹到最近档位，边缘经过时 lens 色散折射
 * - 手指按下时整体微微放大，药丸带阻尼压缩 + 速度挤压形变
 * - 高光跟随手指位置（AGSL 镜面反射）
 */
@Composable
private fun GlassBottomBar(
    selected: Int,
    onTabSelected: (Int) -> Unit,
    backdrop: Backdrop,
    onServiceTabBoundsChanged: (Rect) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tabsBackdrop = rememberLayerBackdrop()
    val barBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val density = LocalDensity.current
        val tabWidth = with(density) {
            (constraints.maxWidth.toFloat() - 8f.dp.toPx()) / TabsCount
        }

        // 边缘挤压位移：药丸拖到边缘时整体内容被轻微“推挤”
        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(density) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / constraints.maxWidth).fastCoerceIn(-1f, 1f)
                with(density) {
                    4f.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                }
            }
        }
        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        val dampedDragAnimation = remember(animationScope) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = selected.toFloat(),
                valueRange = 0f..(TabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 61.5f / 56f, // 按压放大约 1.1 倍（用户要求再降 50%）
                onDragStarted = {},
                onDragStopped = {
                    val targetIndex = targetValue.fastRoundToInt().fastCoerceIn(0, TabsCount - 1)
                    animateToValue(targetIndex.toFloat())
                    animationScope.launch {
                        offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                    }
                    onTabSelected(targetIndex)
                },
                onDrag = { _, dragAmount ->
                    updateValue(
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (TabsCount - 1).toFloat())
                    )
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                },
            )
        }
        // 外部（点击 tab）驱动的选择同步：首次直接落位，之后带弹性动画
        var firstSync by remember { mutableStateOf(true) }
        LaunchedEffect(selected) {
            if (firstSync) {
                firstSync = false
                dampedDragAnimation.updateValue(selected.toFloat())
            } else {
                dampedDragAnimation.animateToValue(selected.toFloat())
            }
        }
        // 镜面高光：高光中心始终跟随药丸当前位置
        val interactiveHighlight = remember(animationScope) {
            InteractiveHighlight(animationScope = animationScope, position = { size, offset ->
                Offset(
                    if (isLtr) (dampedDragAnimation.value + 0.5f) * tabWidth + panelOffset
                    else size.width - (dampedDragAnimation.value + 0.5f) * tabWidth + panelOffset,
                    size.height / 2f,
                )
            })
        }
        // 拖动经过时按压缩放系数提供给 tab 内容
        val tabPressScale = { lerp(1f, 1.1f, dampedDragAnimation.pressProgress) }
        // 手指按在底栏任意位置时整体微微放大
        val barPress = remember { Animatable(0f) }

        CompositionLocalProvider(LocalTabPressScale provides tabPressScale) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(BarHeight)
                .graphicsLayer {
                    val s = 1f + 0.015f * barPress.value
                    scaleX = s
                    scaleY = s
                }
                .pointerInput(animationScope) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        animationScope.launch { barPress.animateTo(1f, spring(1f, 500f, 0.001f)) }
                        waitForUpOrCancellation(PointerEventPass.Initial)
                        animationScope.launch { barPress.animateTo(0f, spring(0.8f, 320f, 0.001f)) }
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
                // 1) 隐藏的品牌色内容层：被药丸折射后，选中项呈现品牌色
                Row(
                    Modifier
                        .clearAndSetSemantics {}
                        .alpha(0f)
                        .layerBackdrop(tabsBackdrop)
                        .graphicsLayer {
                            translationX = panelOffset
                            colorFilter = ColorFilter.tint(Color(0xFF4E6EF2))
                        }
                        .padding(horizontal = 4.dp)
                        .fillMaxWidth()
                        .height(PillHeight),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TabDefs.forEach { (i, icon, label) ->
                        TabContent(i, icon, label, Modifier.weight(1f))
                    }
                }

                // 2) 玻璃底板：统一 LiquidGlassSurface（Chrome 层）；onSurface 三层动态遮罩
                Row(
                    Modifier
                        .graphicsLayer { translationX = panelOffset }
                        .layerBackdrop(barBackdrop)
                        .liquidGlassSurface(
                            backdrop = backdrop,
                            elevation = GlassElevation.Chrome,
                            lensDp = 26.dp,
                            chromatic = true,
                            pressProgress = { dampedDragAnimation.pressProgress },
                            onSurface = {
                                // ① 滚动联动基础遮罩
                                drawRect(
                                    BarScrim.copy(
                                        alpha = BarScrim.alpha + 0.18f * GlassBarState.scrimBoost
                                    )
                                )
                                // ② 分区渲染：中心 80% 内容区垫层，边缘 10% 通透
                                drawRect(
                                    Brush.horizontalGradient(
                                        listOf(
                                            BarCenterVeil.copy(alpha = 0f),
                                            BarCenterVeil,
                                            BarCenterVeil,
                                            BarCenterVeil.copy(alpha = 0f),
                                        ),
                                        startX = 0f,
                                        endX = size.width,
                                    )
                                )
                                // ③ 顶缘 1~2dp 高光条
                                drawRect(
                                    Brush.verticalGradient(
                                        listOf(BarTopGlint, Color.Transparent),
                                        startY = 0f,
                                        endY = 2f.dp.toPx(),
                                    )
                                )
                            },
                        )
                        .then(interactiveHighlight.modifier)
                        .height(BarHeight)
                        .fillMaxWidth(),
                ) {}

                // 3) 可见 tab 文字（可点击），绘制在玻璃板之上
                Row(
                    Modifier
                        .graphicsLayer { translationX = panelOffset }
                        .height(BarHeight)
                        .fillMaxWidth()
                        .padding(4f.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TabDefs.forEach { (i, icon, label) ->
                        val tabModifier = if (i == 1) {
                            Modifier
                                .weight(1f)
                                .onGloballyPositioned { coords ->
                                    val r = coords.boundsInRoot()
                                    if (r.width > 0f && r.height > 0f) onServiceTabBoundsChanged(r)
                                }
                        } else {
                            Modifier.weight(1f)
                        }
                        SelectableTab(i, icon, label, onTabSelected, tabModifier)
                    }
                }

                // 3) 可拖动放大镜药丸：lens 色散折射 + 按压压缩 + 速度形变
                Box(
                    Modifier
                        .padding(horizontal = 4f.dp)
                        .graphicsLayer {
                            translationX =
                                if (isLtr) dampedDragAnimation.value * tabWidth + panelOffset
                                else size.width - (dampedDragAnimation.value + 1f) * tabWidth + panelOffset
                        }
                        .then(interactiveHighlight.gestureModifier)
                        .then(dampedDragAnimation.modifier)
                        .drawBackdrop(
                            // 场景 + 底栏自身 + 品牌色内容层：透过药丸能看到底栏边缘被折射"缩小"
                            backdrop = rememberCombinedBackdrop(backdrop, barBackdrop, tabsBackdrop),
                            shape = { Capsule() },
                            effects = {
                                val progress = dampedDragAnimation.pressProgress
                                lens(
                                    10f.dp.toPx() * progress,
                                    14f.dp.toPx() * progress,
                                    chromaticAberration = true
                                )
                            },
                            highlight = {
                                val progress = dampedDragAnimation.pressProgress
                                Highlight.Default.copy(alpha = progress)
                            },
                            shadow = {
                                val progress = dampedDragAnimation.pressProgress
                                Shadow(alpha = progress)
                            },
                            innerShadow = {
                                val progress = dampedDragAnimation.pressProgress
                                InnerShadow(
                                    radius = 8f.dp * progress,
                                    alpha = progress
                                )
                            },
                            layerBlock = {
                                scaleX = dampedDragAnimation.scaleX
                                scaleY = dampedDragAnimation.scaleY
                                val velocity = dampedDragAnimation.velocity / 10f
                                scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                                scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                            },
                            onDrawSurface = {
                                val progress = dampedDragAnimation.pressProgress
                                // 底栏自身的奶白层已在折射背景中，这里只补极薄的一层
                                drawRect(
                                    Color.White.copy(alpha = 0.05f),
                                    alpha = 1f - progress
                                )
                                drawRect(Color.Black.copy(alpha = 0.03f * progress))
                            },
                        )
                        .height(PillHeight)
                        .fillMaxWidth(1f / TabsCount)
                )
            }
        }
    }
}

/** 底栏 tab 内容（隐藏层与可见层共用，保证折射对位） */
@Composable
private fun TabContent(
    index: Int,
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
) {
    val pressScale = LocalTabPressScale.current
    Row(
        modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.graphicsLayer {
                val s = pressScale()
                scaleX = s
                scaleY = s
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = TabInk,
                modifier = Modifier.size(21.dp),
            )
            Spacer(Modifier.size(4.dp))
            Text(
                label,
                fontSize = 12.sp,
                color = TabInk,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun SelectableTab(
    index: Int,
    icon: ImageVector,
    label: String,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    TabContent(
        index,
        icon,
        label,
        modifier.clickable(interactionSource = interaction, indication = null) { onSelected(index) },
    )
}

private fun serviceCoachTileIdOf(stage: Int): String? = when (stage) {
    com.fengkao.timetable.data.local.HomeCoachStage.SERVICE_SHOWER -> "shower"
    com.fengkao.timetable.data.local.HomeCoachStage.SERVICE_LAUNDRY -> "laundry"
    com.fengkao.timetable.data.local.HomeCoachStage.SERVICE_PARCEL -> "parcel"
    com.fengkao.timetable.data.local.HomeCoachStage.SERVICE_MAP -> "campus_map"
    com.fengkao.timetable.data.local.HomeCoachStage.SERVICE_REPAIR -> "repair"
    com.fengkao.timetable.data.local.HomeCoachStage.SERVICE_ELECTRICITY -> "electricity"
    else -> null
}

private fun buildActiveCoachStep(
    stage: Int,
    homeEnvReady: Boolean,
    serviceEnvReady: Boolean,
    teachingLoggedIn: Boolean,
    hasAnyCourses: Boolean,
    xuexitongLoggedIn: Boolean,
    noticeCardBounds: Rect?,
    serviceTabBounds: Rect?,
    serviceTileBounds: Map<String, Rect>,
): com.fengkao.timetable.ui.welcome.SpotlightStep? {
    val s = com.fengkao.timetable.data.local.HomeCoachStage
    return when (stage) {
        s.TEACHING_PROMPT -> {
            val bounds = noticeCardBounds ?: return null
            if (!homeEnvReady || teachingLoggedIn || hasAnyCourses) return null
            com.fengkao.timetable.ui.welcome.SpotlightStep(
                id = "home_teaching_login",
                targetBoundsInRoot = bounds,
                cornerRadius = 20.dp,
                cutoutPadding = 4.dp,
                badge = "教务课表",
                title = "登录教务系统，导入课表",
                description = "点击上方高亮卡片登录新余学院手机门户，即可一键同步本学期全部课程。",
                primaryLabel = "立即登录",
                secondaryLabel = "我知道了",
                showPrimaryArrow = true,
            )
        }
        s.XUEXITONG_PROMPT -> {
            val bounds = noticeCardBounds ?: return null
            if (!homeEnvReady || xuexitongLoggedIn) return null
            com.fengkao.timetable.ui.welcome.SpotlightStep(
                id = "home_xuexitong_login",
                targetBoundsInRoot = bounds,
                cornerRadius = 20.dp,
                cutoutPadding = 4.dp,
                badge = "学习通通知",
                title = "连接学习通，不错过通知",
                description = if (teachingLoggedIn) {
                    "点击上方高亮卡片登录学习通，作业截止、签到与调课异动会自动汇总在这里。"
                } else {
                    "上滑卡片可切换教务与学习通；点击上方即可连接学习通，自动聚合作业、签到与调课提醒。"
                },
                primaryLabel = "立即连接",
                secondaryLabel = "我知道了",
                showPrimaryArrow = true,
            )
        }
        s.SERVICE_TAB_PROMPT -> {
            val bounds = serviceTabBounds ?: return null
            if (!homeEnvReady) return null
            com.fengkao.timetable.ui.welcome.SpotlightStep(
                id = "home_service_tab",
                targetBoundsInRoot = bounds,
                cornerRadius = 26.dp,
                cutoutPadding = 4.dp,
                badge = "探索更多",
                title = "点击服务，探索校园生活",
                description = "洗澡、洗衣、快递、地图与电费报修都汇聚在这里，带你快速认识一下。",
                primaryLabel = "前往服务",
                secondaryLabel = "跳过",
                showPrimaryArrow = true,
            )
        }
        s.SERVICE_SHOWER -> serviceStep(serviceEnvReady, serviceTileBounds, "shower", "1 / 6 · 洗澡", "蓝牙洗澡控水", "连接趣智校园账户后，靠近浴室热水器即可蓝牙一键开关水并查询余额。")
        s.SERVICE_LAUNDRY -> serviceStep(serviceEnvReady, serviceTileBounds, "laundry", "2 / 6 · 洗衣", "校园洗衣提醒", "绑定智慧笑联账户，随时查看空余洗衣机、烘干机与洗鞋机，洗完自动提醒。")
        s.SERVICE_PARCEL -> serviceStep(serviceEnvReady, serviceTileBounds, "parcel", "3 / 6 · 校园快递", "快递聚合与亮码", "自动汇总各平台取件码与驿站信息，支持淘宝、京东、拼多多、菜鸟一键亮码取件。")
        s.SERVICE_MAP -> serviceStep(serviceEnvReady, serviceTileBounds, "campus_map", "4 / 6 · 校园地图", "2D / 3D 校园地图", "内置新余学院实景建筑检索与校内步行路线规划，课表上课地点可一键直达。")
        s.SERVICE_REPAIR -> serviceStep(serviceEnvReady, serviceTileBounds, "repair", "5 / 6 · 报修", "宿舍快速报修", "内置清晰图文报修指引，宿舍水电与设施故障时按步骤即可快速直达报修入口。")
        s.SERVICE_ELECTRICITY -> serviceStep(serviceEnvReady, serviceTileBounds, "electricity", "6 / 6 · 充电费", "寝室电费充值", "内置校园 e 码通图文充值指引，查宿舍电量与线上充电费一步直达。")
        else -> null
    }
}

private fun serviceStep(
    envReady: Boolean,
    boundsMap: Map<String, Rect>,
    id: String,
    badge: String,
    title: String,
    description: String,
): com.fengkao.timetable.ui.welcome.SpotlightStep? {
    if (!envReady) return null
    val bounds = boundsMap[id] ?: return null
    return com.fengkao.timetable.ui.welcome.SpotlightStep(
        id = "service_coach_$id",
        targetBoundsInRoot = bounds,
        cornerRadius = 18.dp,
        cutoutPadding = 6.dp,
        badge = badge,
        title = title,
        description = description,
        primaryLabel = "我知道了",
        secondaryLabel = null,
        showPrimaryArrow = false,
    )
}
