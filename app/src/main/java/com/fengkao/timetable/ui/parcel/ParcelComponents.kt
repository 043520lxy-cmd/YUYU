package com.fengkao.timetable.ui.parcel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.AllInbox
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import com.fengkao.timetable.data.parcel.DeliveryStage
import com.fengkao.timetable.data.parcel.IdentityCodePrefs
import com.fengkao.timetable.data.parcel.IdentityPlatform
import com.fengkao.timetable.data.parcel.ParcelRecord
import com.fengkao.timetable.data.parcel.ParcelSource
import com.fengkao.timetable.data.parcel.ParcelStatus
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.BrandGreenSoft
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.Hairline
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.fengkao.timetable.ui.water.ServiceTone
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

internal val ParcelPrimaryInk: Color
    get() = if (IsDark) ServiceTone.Blue.glyph else BrandGreen

internal val ParcelSegmentedTrack: Color
    get() = if (IsDark) Color(0xFF161820) else Color(0xFFE8ECF3)

internal val ParcelSegmentedActiveBg: Color
    get() = if (IsDark) Color(0xFF262A34) else CardWhite

internal val ParcelSoftPillBg: Color
    get() = if (IsDark) Color(0xFF242730) else Color(0xFFF8FAFC)

internal val ParcelNeutralChipBg: Color
    get() = if (IsDark) Color(0xFF232630) else Color(0xFFF1F5F9)

internal val ParcelDisabledButtonBg: Color
    get() = if (IsDark) Color(0xFF2C2F38) else Color(0xFFE2E5EC)

internal val ParcelSubtleBorder: Color
    get() = if (IsDark) Color(0x1FFFFFFF) else Color(0xFFF0F1F5)

private class PullGestureTracker {
    var rawPullPx: Float = 0f
    var hadListScrollInGesture: Boolean = false
    var consumeNextFling: Boolean = false
    var pullLocked: Boolean = false
    var animTargetPx: Float? = null
    var settleJob: Job? = null
}

/**
 * C1 连续阻尼曲线：
 * - 越过轻量死区后立即平滑跟手（初始阻尼比 ≈ 0.66，绝不快于手指）；
 * - 到达触发阈值（progress = 1）时斜率平滑过渡至渐近阻尼上限，消除突变卡顿感。
 */
internal fun computePullVisualOffset(
    rawPullPx: Float,
    deadZonePx: Float,
    triggerFingerTravelPx: Float,
    triggerVisualPx: Float,
    maxVisualPx: Float,
): Float {
    val effective = (rawPullPx - deadZonePx).coerceAtLeast(0f)
    if (effective <= 0f) return 0f
    val activeSpan = (triggerFingerTravelPx - deadZonePx).coerceAtLeast(1f)
    val progress = effective / activeSpan
    return if (progress <= 1f) {
        triggerVisualPx * (1.25f * progress - 0.25f * progress * progress)
    } else {
        val extra = progress - 1f
        val extraCap = (maxVisualPx - triggerVisualPx).coerceAtLeast(1f)
        val slopeCoeff = (0.75f * triggerVisualPx) / extraCap
        triggerVisualPx + extraCap * (1f - 1f / (1f + slopeCoeff * extra))
    }
}

/**
 * 防误触高性能下拉刷新容器：
 * 1. 拖拽期间同步更新单一浮点位移状态，零逐帧协程分配与互斥锁等待；
 * 2. 所有位移/透明度读取均推迟至 graphicsLayer 绘制阶段，拖拽与回弹期间对内容区（LazyColumn）零重组、零重测布局；
 * 3. 若本次滑动是从列表中部滑回顶部，绝不顺带触发下拉刷新，需在顶部重新下拉；
 * 4. 仅在起手进入下拉前做垂直方向优先校验，进入下拉后锁定通道，避免单手拇指弧形下滑中途丢帧卡顿。
 */
@Composable
fun ParcelPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    refreshingText: String = "正在同步包裹…",
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val deadZonePx = 0f
    val triggerFingerTravelPx = remember(density) { with(density) { 104.dp.toPx() } }
    val triggerVisualPx = remember(density) { with(density) { 56.dp.toPx() } }
    val maxVisualPx = remember(density) { with(density) { 84.dp.toPx() } }
    val refreshingVisualPx = remember(density) { with(density) { 48.dp.toPx() } }

    // 仅在 graphicsLayer / derivedStateOf 中读取，避免拖动每帧重组整个容器与 LazyColumn
    val offsetPxState = remember { mutableFloatStateOf(if (isRefreshing) refreshingVisualPx else 0f) }
    val tracker = remember { PullGestureTracker() }
    var crossedThreshold by remember { mutableStateOf(false) }
    var pendingRefresh by remember { mutableStateOf(false) }
    var triggerSeq by remember { mutableIntStateOf(0) }

    val showRefreshing = isRefreshing || pendingRefresh
    val latestIsRefreshing by rememberUpdatedState(isRefreshing)
    val latestShowRefreshing by rememberUpdatedState(showRefreshing)
    val latestOnRefresh by rememberUpdatedState(onRefresh)

    fun animateOffsetTo(targetPx: Float) {
        if (tracker.animTargetPx == targetPx && tracker.settleJob?.isActive == true) return
        if (kotlin.math.abs(offsetPxState.floatValue - targetPx) <= 0.5f) {
            tracker.settleJob?.cancel()
            tracker.settleJob = null
            tracker.animTargetPx = null
            offsetPxState.floatValue = targetPx
            return
        }
        tracker.settleJob?.cancel()
        tracker.animTargetPx = targetPx
        val startValue = offsetPxState.floatValue
        tracker.settleJob = scope.launch {
            try {
                animate(
                    initialValue = startValue,
                    targetValue = targetPx,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                ) { value, _ ->
                    offsetPxState.floatValue = value
                }
                offsetPxState.floatValue = targetPx
            } finally {
                if (tracker.animTargetPx == targetPx) {
                    tracker.animTargetPx = null
                }
            }
        }
    }

    fun settlePullOnRelease(fromPointerUp: Boolean): Boolean {
        val currentOffset = offsetPxState.floatValue
        val hadVisiblePull = currentOffset > 0.5f
        val shouldTrigger = !latestShowRefreshing && !tracker.hadListScrollInGesture && crossedThreshold
        val hadAnyPull = tracker.rawPullPx > 0f || hadVisiblePull
        tracker.rawPullPx = 0f
        tracker.pullLocked = false
        crossedThreshold = false
        tracker.hadListScrollInGesture = false

        if (!hadAnyPull) return false
        if (fromPointerUp && hadVisiblePull) {
            tracker.consumeNextFling = true
        }
        if (shouldTrigger) {
            // 同步切入刷新占位态，松手第 0 帧直接进入转圈，消除等待 IO 置位期间闪回「继续下拉刷新」的顿挫
            pendingRefresh = true
            triggerSeq++
            animateOffsetTo(refreshingVisualPx)
            latestOnRefresh()
        } else if (hadVisiblePull) {
            animateOffsetTo(if (latestShowRefreshing) refreshingVisualPx else 0f)
        }
        return hadVisiblePull
    }

    LaunchedEffect(isRefreshing, triggerSeq) {
        if (isRefreshing) {
            pendingRefresh = false
            animateOffsetTo(refreshingVisualPx)
        } else if (pendingRefresh) {
            // 等待 onRefresh 异步启动同步；若无配置账号未能进入 isRefreshing，则短暂展示后平滑收起
            delay(420L)
            if (!latestIsRefreshing) {
                pendingRefresh = false
                if (tracker.rawPullPx == 0f && offsetPxState.floatValue > 0.5f) {
                    animateOffsetTo(0f)
                }
            }
        } else {
            if (triggerSeq > 0) {
                delay(120L)
            }
            if (!latestIsRefreshing && tracker.rawPullPx == 0f && offsetPxState.floatValue > 0.5f) {
                animateOffsetTo(0f)
            }
        }
    }

    val nestedScrollConnection = remember(
        deadZonePx,
        triggerFingerTravelPx,
        triggerVisualPx,
        maxVisualPx,
        refreshingVisualPx,
    ) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (latestShowRefreshing || source != NestedScrollSource.UserInput) return Offset.Zero
                if (tracker.rawPullPx > 0f && available.y < 0f) {
                    if (offsetPxState.floatValue <= 0.5f) {
                        tracker.rawPullPx = 0f
                        tracker.pullLocked = false
                        crossedThreshold = false
                        return Offset.Zero
                    }
                    tracker.settleJob?.cancel()
                    tracker.animTargetPx = null
                    val prev = tracker.rawPullPx
                    val next = (prev + available.y).coerceAtLeast(deadZonePx)
                    val nextVisual = computePullVisualOffset(
                        rawPullPx = next,
                        deadZonePx = deadZonePx,
                        triggerFingerTravelPx = triggerFingerTravelPx,
                        triggerVisualPx = triggerVisualPx,
                        maxVisualPx = maxVisualPx,
                    )
                    if (nextVisual <= 0.5f) {
                        tracker.rawPullPx = 0f
                        tracker.pullLocked = false
                        offsetPxState.floatValue = 0f
                    } else {
                        tracker.rawPullPx = next
                        offsetPxState.floatValue = nextVisual
                    }
                    crossedThreshold = nextVisual >= triggerVisualPx
                    return Offset(0f, next - prev)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (latestShowRefreshing || source != NestedScrollSource.UserInput) return Offset.Zero
                if (abs(consumed.y) > 0.5f || abs(consumed.x) > 0.5f) {
                    tracker.hadListScrollInGesture = true
                    return Offset.Zero
                }
                if (tracker.hadListScrollInGesture) return Offset.Zero
                val allowVerticalPull = available.y > 0f &&
                    (tracker.pullLocked || available.y > abs(available.x) * 1.25f)
                if (allowVerticalPull) {
                    tracker.settleJob?.cancel()
                    tracker.animTargetPx = null
                    tracker.rawPullPx += available.y
                    if (tracker.rawPullPx > deadZonePx) {
                        tracker.pullLocked = true
                    }
                    val nextVisual = computePullVisualOffset(
                        rawPullPx = tracker.rawPullPx,
                        deadZonePx = deadZonePx,
                        triggerFingerTravelPx = triggerFingerTravelPx,
                        triggerVisualPx = triggerVisualPx,
                        maxVisualPx = maxVisualPx,
                    )
                    val nowCrossed = nextVisual >= triggerVisualPx
                    if (nowCrossed && !crossedThreshold) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    crossedThreshold = nowCrossed
                    offsetPxState.floatValue = nextVisual
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (tracker.consumeNextFling) {
                    tracker.consumeNextFling = false
                    return Velocity(0f, available.y)
                }
                val consumed = settlePullOnRelease(fromPointerUp = false)
                return if (consumed) Velocity(0f, available.y) else Velocity.Zero
            }
        }
    }

    val indicatorVisible by remember {
        derivedStateOf { latestShowRefreshing || offsetPxState.floatValue > 0.5f }
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    tracker.hadListScrollInGesture = false
                    tracker.consumeNextFling = false
                    tracker.pullLocked = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        if (event.changes.none { it.pressed }) {
                            settlePullOnRelease(fromPointerUp = true)
                            break
                        }
                    }
                }
            }
            .nestedScroll(nestedScrollConnection),
    ) {
        // 顶部下拉提示区：固定高度 + 纯 graphicsLayer 位移/淡入，拖拽期间零重测布局
        if (indicatorVisible) {
            ParcelPullIndicator(
                isRefreshing = showRefreshing,
                crossedThreshold = crossedThreshold,
                refreshingText = refreshingText,
                indicatorSlotHeightPx = refreshingVisualPx,
                triggerVisualPx = triggerVisualPx,
                offsetPxProvider = { offsetPxState.floatValue },
            )
        }

        // 关闭内部系统 Overscroll 拉伸，避免 Android 12+ 边缘拉伸效果与自定义下拉位移互相争抢
        CompositionLocalProvider(LocalOverscrollFactory provides null) {
            // 内容区在绘制阶段读取位移，拖拽与回弹全程零重组、零触控坐标抖动
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = offsetPxState.floatValue },
            ) {
                content()
            }
        }
    }
}

@Composable
private fun ParcelPullIndicator(
    isRefreshing: Boolean,
    crossedThreshold: Boolean,
    refreshingText: String,
    indicatorSlotHeightPx: Float,
    triggerVisualPx: Float,
    offsetPxProvider: () -> Float,
) {
    val arrowRotation = animateFloatAsState(
        targetValue = if (crossedThreshold) 180f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "ptr_arrow_rotation",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .graphicsLayer {
                val offset = offsetPxProvider()
                translationY = (offset - indicatorSlotHeightPx) * 0.5f
                alpha = if (isRefreshing) 1f else (offset / (triggerVisualPx * 0.55f)).coerceIn(0f, 1f)
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = ParcelPrimaryInk,
                )
                Text(
                    text = refreshingText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = InkMid,
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.ArrowDownward,
                    contentDescription = null,
                    tint = if (crossedThreshold) ParcelPrimaryInk else InkGray,
                    modifier = Modifier
                        .size(15.dp)
                        .graphicsLayer { rotationZ = arrowRotation.value },
                )
                Text(
                    text = if (crossedThreshold) "松手立即刷新" else "继续下拉刷新",
                    fontSize = 12.sp,
                    fontWeight = if (crossedThreshold) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (crossedThreshold) ParcelPrimaryInk else InkGray,
                )
            }
        }
    }
}

/**
 * 顶部常驻「身份码亮码」卡片：保留原版清晰四列大图标样式，直接使用各平台原生 App 品牌图标。
 */
@Composable
fun IdentityQuickBar(
    platforms: List<IdentityPlatform>,
    directJumpApp: Boolean = false,
    autoBrighten: Boolean = true,
    onSelectPlatform: (IdentityPlatform) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedRectangle(20.dp, RoundedCornerStyle.Continuous)
    val rightHint = when {
        directJumpApp -> "点击直跳 · 官方 App"
        autoBrighten -> "点击亮码 · 自动提亮"
        else -> "点击快捷亮码"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(CardWhite)
            .border(0.5.dp, ParcelSubtleBorder, cardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.QrCode2,
                    contentDescription = null,
                    tint = ParcelPrimaryInk,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "身份码亮码",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
            }
            Text(
                text = rightHint,
                fontSize = 12.sp,
                color = InkGray,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            platforms.forEach { platform ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
                        .clickable { onSelectPlatform(platform) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ParcelBrandIcon(
                        brand = platform.parcelBrand,
                        size = 46.dp,
                        corner = 14.dp,
                        contentDescription = platform.shortLabel,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = platform.shortLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = InkDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 中部两态分段控制器（待取件 / 已取件）。
 */
@Composable
fun ParcelStatusTabBar(
    selectedTab: ParcelTab,
    pendingCount: Int,
    pickedUpCount: Int,
    onSelectTab: (ParcelTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val counts = mapOf(
        ParcelTab.PENDING_PICKUP to pendingCount,
        ParcelTab.PICKED_UP to pickedUpCount,
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
            .background(ParcelSegmentedTrack)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ParcelTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            val count = counts[tab] ?: 0
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedRectangle(10.dp, RoundedCornerStyle.Continuous))
                    .background(if (selected) ParcelSegmentedActiveBg else Color.Transparent)
                    .clickable { onSelectTab(tab) }
                    .padding(vertical = 8.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tab.label,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) ParcelPrimaryInk else InkMid,
                )
                if (count > 0) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(
                                if (selected) BrandGreen
                                else if (IsDark) Color(0xFF2C313D) else Color(0xFFCBD5E1)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = count.toString(),
                            fontSize = 11.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color.White else InkMid,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 驿站分组头（支持待取件「一键全取」批量操作与件数胶囊）。
 */
@Composable
fun StationGroupHeader(
    stationName: String,
    count: Int,
    isPending: Boolean = true,
    onPickAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedRectangle(7.dp, RoundedCornerStyle.Continuous))
                    .background(if (IsDark) Color(0xFF232732) else Color(0xFFE2E8F0)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = stationBadgeIcon(stationName),
                    contentDescription = null,
                    tint = InkMid,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = stationName,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (isPending && onPickAll != null) {
                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(BrandGreenSoft)
                        .clickable(onClick = onPickAll)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "一键全取",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ParcelPrimaryInk,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(Capsule())
                    .background(ParcelSegmentedTrack)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (isPending) "$count 件待取" else "$count 件已取",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkMid,
                )
            }
        }
    }
}

/**
 * 待取件包裹卡片：大号取件码点击复制 + 「标记已取」胶囊 + 商品封面与信息 + 底栏左下角裸露平台 Logo 与运单号。
 */
@Composable
fun PendingParcelCard(
    record: ParcelRecord,
    onCopyCode: (String) -> Unit,
    onCopyTracking: (String) -> Unit,
    onMarkPickedUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pickupCode = record.pickupCode ?: "凭手机号取件"
    val cardShape = RoundedRectangle(18.dp, RoundedCornerStyle.Continuous)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(CardWhite)
            .border(0.5.dp, ParcelSubtleBorder, cardShape)
            .padding(horizontal = 15.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶行：大号取件码 + 标记已取胶囊
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedRectangle(8.dp, RoundedCornerStyle.Continuous))
                    .clickable(enabled = record.pickupCode != null) {
                        record.pickupCode?.let(onCopyCode)
                    }
                    .padding(end = 8.dp),
            ) {
                Text(
                    text = pickupCode,
                    style = TextStyle(
                        fontSize = 23.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ParcelPrimaryInk,
                        letterSpacing = 0.3.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (record.pickupCode != null) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "复制取件码",
                        tint = InkGray,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            ParcelActionPill(
                text = "标记已取",
                primary = true,
                onClick = onMarkPickedUp,
            )
        }

        // 中部：商品封面 + 商品名 + 快递公司副文
        val hasCover = !record.imageUrl.isNullOrBlank()
        val displayTitle = record.title?.takeIf(String::isNotBlank)
            ?: listOfNotNull(record.carrier, record.station).joinToString(" · ").takeIf(String::isNotBlank)
        val carrierSub = record.carrier?.takeIf { it.isNotBlank() && it != displayTitle }
        if (hasCover || displayTitle != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasCover) {
                    ParcelCoverThumbnail(
                        imageUrl = record.imageUrl,
                        size = 54.dp,
                        corner = 12.dp,
                        contentDescription = record.title,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (displayTitle != null) {
                        Text(
                            text = displayTitle,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = InkDark,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (carrierSub != null) {
                        Text(
                            text = carrierSub,
                            fontSize = 11.5.sp,
                            color = InkGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 底栏：左下角纯平台 Logo + 可复制运单号 + 右下角时间
        ParcelCardFooter(
            record = record,
            onCopyTracking = onCopyTracking,
        )
    }
}

/**
 * 平台订单卡片（用于「订单」页与全局搜索结果）：
 * - 订单状态（待取件 / 未发货 / 已发货 / 运输中 / 派送中 / 已取件）无底纹展示于卡片右上角；
 * - 底部左下角直接展示归属平台原生 Logo（无额外底纹包裹）+ 可复制运单号 + 时间。
 */
@Composable
fun PlatformOrderCard(
    record: ParcelRecord,
    onCopyTracking: (String) -> Unit,
    onCopyPickupCode: (String) -> Unit,
    onMarkPickedUp: () -> Unit,
    onRestore: () -> Unit = {},
    onViewLogistics: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedRectangle(18.dp, RoundedCornerStyle.Continuous)
    val isPending = record.status == ParcelStatus.PENDING_PICKUP
    val isPicked = record.status == ParcelStatus.PICKED_UP
    val isInTransit = record.status == ParcelStatus.IN_TRANSIT

    val (statusText, statusColor) = when {
        isPending -> "待取件" to ServiceTone.Green.glyph
        isPicked -> "已取件" to InkGray
        else -> {
            val stageLabel = record.deliveryStage?.label ?: "运输中"
            val color = when (record.deliveryStage) {
                DeliveryStage.DELIVERING -> ServiceTone.Green.glyph
                DeliveryStage.UNSHIPPED -> ServiceTone.Amber.glyph
                else -> ParcelPrimaryInk
            }
            stageLabel to color
        }
    }

    val headerLeftText = buildList {
        val lead = record.carrier?.takeIf(String::isNotBlank)
            ?: record.station?.takeIf(String::isNotBlank)
            ?: ParcelOrderClassifier.primaryPlatformOf(record)?.label
            ?: "快递订单"
        add(lead)
        if (isInTransit && !record.etaText.isNullOrBlank()) {
            add(record.etaText)
        }
    }.joinToString(" · ")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(CardWhite)
            .border(0.5.dp, ParcelSubtleBorder, cardShape)
            .clickable(enabled = isInTransit, onClick = onViewLogistics)
            .padding(horizontal = 15.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        // 顶行：左侧快递/来源信息，右上角无底纹纯文字展示订单状态
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = headerLeftText,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = InkMid,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            )
            Text(
                text = statusText,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = statusColor,
                maxLines = 1,
            )
        }

        // 中部：商品封面 + 标题 + 运输中最新物流节点
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!record.imageUrl.isNullOrBlank()) {
                ParcelCoverThumbnail(
                    imageUrl = record.imageUrl,
                    size = if (isPicked) 50.dp else 56.dp,
                    corner = 12.dp,
                    contentDescription = record.title,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = record.title ?: record.trackingNo ?: "快递订单",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = if (isPicked) FontWeight.Medium else FontWeight.SemiBold,
                    color = if (isPicked) InkDark.copy(alpha = 0.82f) else InkDark,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isInTransit && !record.latestTrace.isNullOrBlank()) {
                    Text(
                        text = record.latestTrace,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = InkMid,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 待取件：取件码条 + 标记已取；已取件：轻量化恢复待取入口
        if (isPending) {
            if (!record.pickupCode.isNullOrBlank()) {
                val stripShape = RoundedRectangle(11.dp, RoundedCornerStyle.Continuous)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(stripShape)
                        .background(ParcelSoftPillBg)
                        .border(0.5.dp, Hairline.copy(alpha = 0.7f), stripShape)
                        .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedRectangle(8.dp, RoundedCornerStyle.Continuous))
                            .clickable { onCopyPickupCode(record.pickupCode) }
                            .padding(end = 6.dp),
                    ) {
                        Text(
                            text = record.station?.takeIf(String::isNotBlank) ?: "取件码",
                            fontSize = 12.sp,
                            color = InkMid,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = record.pickupCode,
                            style = TextStyle(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ParcelPrimaryInk,
                                fontFeatureSettings = "tnum",
                            ),
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "复制取件码",
                            tint = InkGray,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    ParcelActionPill(
                        text = "标记已取",
                        primary = true,
                        onClick = onMarkPickedUp,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    ParcelActionPill(
                        text = "标记已取",
                        primary = true,
                        onClick = onMarkPickedUp,
                    )
                }
            }
        } else if (isPicked) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                ParcelActionPill(
                    text = "恢复待取",
                    primary = false,
                    onClick = onRestore,
                )
            }
        }

        // 底栏：左下角纯平台 Logo + 可复制运单号 + 右下角时间
        ParcelCardFooter(
            record = record,
            onCopyTracking = onCopyTracking,
        )
    }
}

/**
 * 已取件归档卡片：轻量沉静层次（删除线取件码 + 恢复待取 + 封面与标题 + 底栏左下角纯平台 Logo 与运单号）。
 */
@Composable
fun PickedUpParcelCard(
    record: ParcelRecord,
    onCopyTracking: (String) -> Unit = {},
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedRectangle(18.dp, RoundedCornerStyle.Continuous)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(CardWhite)
            .border(0.5.dp, ParcelSubtleBorder, cardShape)
            .padding(horizontal = 15.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        // 顶行：删除线取件码 + 恢复待取 + 删除
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (!record.pickupCode.isNullOrBlank()) {
                Text(
                    text = record.pickupCode,
                    style = TextStyle(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkGray,
                        textDecoration = TextDecoration.LineThrough,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(
                    text = "已取件",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkGray,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ParcelActionPill(
                    text = "恢复待取",
                    primary = false,
                    onClick = onRestore,
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = "删除记录",
                        tint = InkGray,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // 中部：商品封面 + 标题
        val hasCover = !record.imageUrl.isNullOrBlank()
        val displayTitle = record.title?.takeIf(String::isNotBlank)
            ?: listOfNotNull(record.station, record.carrier).joinToString(" · ").takeIf(String::isNotBlank)
        if (hasCover || displayTitle != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasCover) {
                    ParcelCoverThumbnail(
                        imageUrl = record.imageUrl,
                        size = 48.dp,
                        corner = 11.dp,
                        contentDescription = record.title,
                    )
                }
                if (displayTitle != null) {
                    Text(
                        text = displayTitle,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Medium,
                        color = InkDark.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        ParcelCardFooter(
            record = record,
            onCopyTracking = onCopyTracking,
        )
    }
}

/**
 * 极简留白空状态（用于待取件、已取件、订单空列表与搜索无结果）。
 */
@Composable
fun ParcelSimpleEmptyState(
    title: String,
    subtitle: String,
    icon: ImageVector = Icons.Outlined.Inventory2,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedRectangle(18.dp, RoundedCornerStyle.Continuous))
                .background(if (IsDark) Color(0xFF1A1D26) else Color(0x59CBD5E1)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = InkGray,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = InkGray,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 物流轨迹底部抽屉（订单页点击运输中订单卡片打开）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParcelLogisticsSheet(
    record: ParcelRecord,
    onCopyTracking: (String) -> Unit,
    onMarkPickedUp: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardWhite,
        dragHandle = { BottomSheetDefaults.DragHandle(color = InkGray.copy(alpha = 0.4f)) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ParcelPlatformLogo(record = record, size = 20.dp)
                    Text(
                        text = "${record.carrier ?: "快递"} · 物流轨迹",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭",
                        tint = InkMid,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // 运单号与复制
            val trackingLabel = record.trackingNo ?: record.trackingTail?.let { "尾号 $it" } ?: "暂无运单号"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedRectangle(6.dp, RoundedCornerStyle.Continuous))
                    .clickable(enabled = record.trackingNo != null) {
                        record.trackingNo?.let(onCopyTracking)
                    },
            ) {
                Text(
                    text = "运单号：$trackingLabel",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = InkMid,
                )
                if (record.trackingNo != null) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "复制运单号",
                        tint = InkGray,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }

            // 商品概要
            if (!record.title.isNullOrBlank() || !record.imageUrl.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedRectangle(12.dp, RoundedCornerStyle.Continuous))
                        .background(ParcelSoftPillBg)
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!record.imageUrl.isNullOrBlank()) {
                        ParcelCoverThumbnail(
                            imageUrl = record.imageUrl,
                            size = 44.dp,
                            corner = 10.dp,
                            contentDescription = record.title,
                        )
                    }
                    Text(
                        text = record.title ?: "快递包裹",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = InkDark,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 时间轴节点
            val timelineItems = buildList {
                if (!record.latestTrace.isNullOrBlank()) {
                    add(record.latestTrace to formatParcelTime(record.updatedAt))
                }
                if (!record.etaText.isNullOrBlank()) {
                    add("预计送达：${record.etaText}" to (record.deliveryStage?.label ?: "运输中"))
                }
                if (!record.station.isNullOrBlank()) {
                    val codePart = record.pickupCode?.let { "（取件码 $it）" }.orEmpty()
                    add("驿站信息：${record.station}$codePart" to "")
                }
                if (isEmpty()) {
                    val stageDesc = when (record.deliveryStage) {
                        DeliveryStage.UNSHIPPED -> "商家正在准备发货，暂无物流轨迹"
                        DeliveryStage.SHIPPED -> "包裹已发货，正在发往转运中心"
                        else -> "包裹正在运输途中"
                    }
                    add(stageDesc to formatParcelTime(record.updatedAt))
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                timelineItems.forEachIndexed { idx, (desc, time) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .size(if (idx == 0) 10.dp else 8.dp)
                                .clip(CircleShape)
                                .background(if (idx == 0) BrandGreen else InkGray.copy(alpha = 0.45f)),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = desc,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                fontWeight = if (idx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (idx == 0) InkDark else InkMid,
                            )
                            if (time.isNotBlank()) {
                                Text(
                                    text = time,
                                    fontSize = 11.sp,
                                    color = InkGray,
                                )
                            }
                        }
                    }
                }
            }

            if (record.status != ParcelStatus.PICKED_UP) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onMarkPickedUp()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedRectangle(12.dp, RoundedCornerStyle.Continuous),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = ParcelPrimaryInk,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "已收到此件，标记为已取件",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = ParcelPrimaryInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun ParcelActionPill(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val shape = Capsule()
    val bg = if (primary) BrandGreenSoft else ParcelSoftPillBg
    val borderColor = if (primary) ParcelPrimaryInk.copy(alpha = 0.22f) else Hairline
    val fg = if (primary) ParcelPrimaryInk else InkMid
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(0.75.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}

/**
 * 卡片统一底栏：左下角直接呈现归属平台原生 Logo（无额外底纹包裹） + 可点击复制运单号 + 右下角时间。
 */
@Composable
private fun ParcelCardFooter(
    record: ParcelRecord,
    onCopyTracking: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(thickness = 0.5.dp, color = ParcelSubtleBorder)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                ParcelPlatformLogo(record = record, size = 18.dp)

                val trackingDisplay = record.trackingNo
                    ?: record.trackingTail?.let { "尾号 $it" }
                    ?: record.carrier
                    ?: "本地记录"
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedRectangle(6.dp, RoundedCornerStyle.Continuous))
                        .clickable(enabled = record.trackingNo != null) {
                            record.trackingNo?.let(onCopyTracking)
                        },
                ) {
                    Text(
                        text = trackingDisplay,
                        fontSize = 11.5.sp,
                        fontFamily = if (record.trackingNo != null) FontFamily.Monospace else FontFamily.Default,
                        color = InkMid,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (record.trackingNo != null) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "复制运单号",
                            tint = InkGray,
                            modifier = Modifier.size(12.5.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatParcelTime(record.updatedAt),
                style = TextStyle(
                    fontSize = 11.sp,
                    color = InkGray,
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
            )
        }
    }
}

/**
 * 纯净平台 Logo 展示（不套额外底纹/胶囊容器）：
 * 第三方原生 App（淘宝/京东/拼多多）直接使用官方原生图标，其余来源使用无底纹 Material 图标。
 */
@Composable
internal fun ParcelPlatformLogo(
    record: ParcelRecord,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    val primary = ParcelOrderClassifier.primaryPlatformOf(record)
    val brand = primary?.parcelBrand
    when {
        brand != null -> ParcelBrandIcon(
            brand = brand,
            size = size,
            corner = (size * 0.28f),
            contentDescription = primary.label,
            modifier = modifier,
        )
        primary == OrderPlatformGroup.XIAOMI -> Icon(
            imageVector = Icons.Rounded.AllInbox,
            contentDescription = primary.label,
            tint = ServiceTone.Blue.glyph,
            modifier = modifier.size(size),
        )
        ParcelSource.NOTIFICATION in record.sources -> Icon(
            imageVector = Icons.Outlined.Sms,
            contentDescription = "通知识别",
            tint = InkMid,
            modifier = modifier.size(size - 2.dp),
        )
        ParcelSource.CLIPBOARD in record.sources || ParcelSource.MANUAL in record.sources -> Icon(
            imageVector = Icons.Outlined.EditNote,
            contentDescription = "手动记录",
            tint = InkMid,
            modifier = modifier.size(size - 1.dp),
        )
    }
}

fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

internal fun formatParcelTime(millis: Long): String {
    if (millis <= 0L) return ""
    return runCatching {
        SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))
    }.getOrDefault("")
}

internal fun formatParcelHourMinute(millis: Long): String {
    if (millis <= 0L) return ""
    return runCatching {
        SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(millis))
    }.getOrDefault("")
}

// 扫码枪专用白底色值：深浅色模式下均严格固定纯白背景与高对比度深色前景，绝不随系统深色反转
internal val PureQrCanvasWhite = Color(0xFFFFFFFF)
internal val PureQrCanvasInk = Color(0xFF1D1D1F)

@Composable
internal fun AdjustResizeDialogEffect() {
    val dialogView = LocalView.current
    DisposableEffect(dialogView) {
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
        val prevSoftInput = dialogWindow?.attributes?.softInputMode
        dialogWindow?.let { win ->
            @Suppress("DEPRECATION")
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        onDispose {
            if (dialogWindow != null && prevSoftInput != null) {
                dialogWindow.setSoftInputMode(prevSoftInput)
            }
        }
    }
}

@Composable
internal fun ParcelPlatformReorderList(
    prefs: IdentityCodePrefs,
    onReorder: (List<IdentityPlatform>) -> Unit,
    onToggleVisibility: (IdentityPlatform) -> Unit,
    rowContainerColor: Color = Color.Transparent,
    dragContainerColor: Color = if (IsDark) Color(0xFF282C36) else Color.White,
    showDividers: Boolean = false,
    horizontalPadding: Dp = 6.dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val ordered = remember(prefs) { prefs.orderedPlatforms() }
    var workingOrder by remember { mutableStateOf(ordered) }
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(ordered) {
        if (draggingIndex == null) {
            workingOrder = ordered
        }
    }

    val latestOrder by rememberUpdatedState(workingOrder)
    val latestCommittedOrder by rememberUpdatedState(ordered)
    val latestOnReorder by rememberUpdatedState(onReorder)

    val rowHeight = 48.dp
    val rowHeightPx = remember(density) { with(density) { rowHeight.toPx() } }
    val handleHitWidthPx = remember(density, horizontalPadding) {
        with(density) { (horizontalPadding + 48.dp).toPx() }
    }
    val dragCardShape = remember { RoundedCornerShape(12.dp) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(rowHeightPx, handleHitWidthPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.position.x > handleHitWidthPx) return@awaitEachGesture

                    val activeList = latestOrder.toMutableList()
                    var activeIdx = (down.position.y / rowHeightPx).toInt()
                    if (activeIdx !in activeList.indices) return@awaitEachGesture

                    var initialOver = 0f
                    val dragStart = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                        change.consume()
                        initialOver = over
                    } ?: return@awaitEachGesture

                    draggingIndex = activeIdx
                    dragOffsetY = initialOver
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                    try {
                        verticalDrag(dragStart.id) { change ->
                            val deltaY = change.positionChange().y
                            change.consume()

                            val rawNext = dragOffsetY + deltaY
                            val minOffset = if (activeIdx == 0) 0f else -rowHeightPx * 1.35f
                            val maxOffset = if (activeIdx == activeList.lastIndex) 0f else rowHeightPx * 1.35f
                            dragOffsetY = rawNext.coerceIn(minOffset, maxOffset)

                            if (dragOffsetY > rowHeightPx * 0.5f && activeIdx < activeList.lastIndex) {
                                activeList.add(activeIdx + 1, activeList.removeAt(activeIdx))
                                activeIdx += 1
                                workingOrder = activeList.toList()
                                draggingIndex = activeIdx
                                dragOffsetY -= rowHeightPx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else if (dragOffsetY < -rowHeightPx * 0.5f && activeIdx > 0) {
                                activeList.add(activeIdx - 1, activeList.removeAt(activeIdx))
                                activeIdx -= 1
                                workingOrder = activeList.toList()
                                draggingIndex = activeIdx
                                dragOffsetY += rowHeightPx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    } finally {
                        val finalOrder = activeList.toList()
                        draggingIndex = null
                        dragOffsetY = 0f
                        workingOrder = finalOrder
                        if (finalOrder != latestCommittedOrder) {
                            latestOnReorder(finalOrder)
                        }
                    }
                }
            },
    ) {
        workingOrder.forEachIndexed { index, platform ->
            val isDragging = draggingIndex == index
            val anyDragging = draggingIndex != null
            val hidden = platform.id in prefs.hiddenIds

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .zIndex(if (isDragging) 4f else 0f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationY = if (isDragging) dragOffsetY else 0f
                            shape = dragCardShape
                            clip = isDragging
                            shadowElevation = if (isDragging) 12f else 0f
                            alpha = if (anyDragging && !isDragging) 0.55f else 1f
                        }
                        .clip(dragCardShape)
                        .background(if (isDragging) dragContainerColor else rowContainerColor)
                        .then(
                            if (isDragging) Modifier.border(1.dp, ParcelPrimaryInk.copy(alpha = 0.28f), dragCardShape)
                            else Modifier
                        )
                        .padding(horizontal = horizontalPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 最左侧拖拽排序引导手柄
                    Box(
                        modifier = Modifier.size(width = 34.dp, height = 40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DragIndicator,
                            contentDescription = "按住拖拽排序",
                            tint = if (isDragging) ParcelPrimaryInk else InkGray,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    ParcelBrandIcon(
                        brand = platform.parcelBrand,
                        size = 24.dp,
                        corner = 6.5.dp,
                        contentDescription = platform.label,
                        alpha = if (hidden) 0.42f else 1f,
                    )
                    Text(
                        text = platform.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (hidden) InkGray else InkDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { if (draggingIndex == null) onToggleVisibility(platform) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (hidden) "显示平台" else "隐藏平台",
                            tint = if (hidden) InkGray else ParcelPrimaryInk,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (showDividers && !anyDragging && index < workingOrder.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = 52.dp, end = 16.dp),
                        thickness = 0.5.dp,
                        color = ParcelSubtleBorder,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ParcelSegmentTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    corner: Dp = 10.dp,
    horizontalPadding: Dp = 8.dp,
) {
    Box(
        modifier = modifier
            .clip(RoundedRectangle(corner, RoundedCornerStyle.Continuous))
            .background(if (selected) CardWhite else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) InkDark else InkMid,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
