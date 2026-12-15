package com.fengkao.timetable.ui.welcome

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fengkao.timetable.ui.glass.liquidPress
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.BrandGreenSoft
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 可扩展的聚光灯引导步骤定义：
 * - [secondaryLabel] 为 null 时仅渲染单个主按钮（适合纯认知的「我知道了」巡礼步骤）
 * - 气泡位置根据目标坐标自动决定落在上方（向下指箭头）或下方（向上指箭头）
 */
data class SpotlightStep(
    val id: String,
    val targetBoundsInRoot: Rect,
    val cornerRadius: Dp = 20.dp,
    val cutoutPadding: Dp = 4.dp,
    val badge: String? = "快速开始",
    val title: String,
    val description: String,
    val primaryLabel: String,
    val secondaryLabel: String? = "我知道了",
    val showPrimaryArrow: Boolean = true,
)

/**
 * 全屏黑蒙层挖洞聚光灯气泡引导层：
 * - 渲染在 MainScaffold 顶层，完整覆盖底栏在内的全屏内容
 * - 通过离屏 BlendMode.Clear 精准挖空高亮目标元素，步骤切换时挖洞平滑滑移至下一目标
 * - 点击高亮洞内或气泡主按钮触发主操作；点击黑蒙层空白或次按钮触发次操作；系统返回键触发 [onBackDismiss]
 */
@Composable
fun SpotlightCoachmarkOverlay(
    visible: Boolean,
    step: SpotlightStep?,
    onPrimaryAction: () -> Unit,
    onSecondaryAction: () -> Unit,
    onBackDismiss: () -> Unit = onSecondaryAction,
    modifier: Modifier = Modifier,
) {
    var renderedStep by remember { mutableStateOf(step) }
    if (step != null) renderedStep = step
    val showOverlay = visible && step != null

    BackHandler(enabled = showOverlay, onBack = onBackDismiss)

    AnimatedVisibility(
        visible = showOverlay,
        enter = fadeIn(tween(260, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(180, easing = FastOutSlowInEasing)),
        modifier = modifier.fillMaxSize(),
    ) {
        val active = renderedStep ?: return@AnimatedVisibility
        val density = LocalDensity.current
        val haptic = LocalHapticFeedback.current
        val latestPrimary by rememberUpdatedState(onPrimaryAction)
        val latestSecondary by rememberUpdatedState(onSecondaryAction)
        val latestVisible by rememberUpdatedState(showOverlay)
        var overlayOrigin by remember { mutableStateOf(Offset.Zero) }

        val localTarget = remember(active.targetBoundsInRoot, overlayOrigin) {
            active.targetBoundsInRoot.translate(-overlayOrigin.x, -overlayOrigin.y)
        }
        val padPx = with(density) { active.cutoutPadding.toPx() }
        val targetCutout = remember(localTarget, padPx) {
            Rect(
                left = localTarget.left - padPx,
                top = localTarget.top - padPx,
                right = localTarget.right + padPx,
                bottom = localTarget.bottom + padPx,
            )
        }
        val targetRadiusPx = with(density) { (active.cornerRadius + active.cutoutPadding).toPx() }

        // 聚光灯挖洞平滑滑移：动画值仅在绘制与布局偏移阶段读取，避免每帧触发全层重组
        val animLeft = remember { Animatable(targetCutout.left) }
        val animTop = remember { Animatable(targetCutout.top) }
        val animRight = remember { Animatable(targetCutout.right) }
        val animBottom = remember { Animatable(targetCutout.bottom) }
        val animRadius = remember { Animatable(targetRadiusPx) }

        LaunchedEffect(targetCutout, targetRadiusPx) {
            val spec = tween<Float>(300, easing = FastOutSlowInEasing)
            if (animRight.value - animLeft.value <= 0f) {
                animLeft.snapTo(targetCutout.left)
                animTop.snapTo(targetCutout.top)
                animRight.snapTo(targetCutout.right)
                animBottom.snapTo(targetCutout.bottom)
                animRadius.snapTo(targetRadiusPx)
            } else {
                launch { animLeft.animateTo(targetCutout.left, spec) }
                launch { animTop.animateTo(targetCutout.top, spec) }
                launch { animRight.animateTo(targetCutout.right, spec) }
                launch { animBottom.animateTo(targetCutout.bottom, spec) }
                launch { animRadius.animateTo(targetRadiusPx, spec) }
            }
        }

        val infinite = rememberInfiniteTransition(label = "spotlight-ring")
        val ringPulseState = infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Restart),
            label = "ring-pulse",
        )

        val isDark = IsDark
        val scrimColor = Color.Black.copy(alpha = if (isDark) 0.74f else 0.62f)
        val cutoutStrokeColor = Color.White.copy(alpha = if (isDark) 0.36f else 0.72f)
        val haloBaseAlpha = if (isDark) 0.42f else 0.50f
        val bubbleBg = if (isDark) Color(0xFF1F222C) else Color.White

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    val pos = coords.positionInRoot()
                    if (overlayOrigin != pos) overlayOrigin = pos
                }
                .then(
                    if (showOverlay) {
                        Modifier.pointerInput(targetCutout, active.id) {
                            detectTapGestures { offset ->
                                if (!latestVisible) return@detectTapGestures
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (targetCutout.contains(offset)) latestPrimary() else latestSecondary()
                            }
                        }
                    } else {
                        Modifier
                    }
                ),
        ) {
            val containerW = constraints.maxWidth.toFloat()
            val containerH = constraints.maxHeight.toFloat()

            // 1) 离屏黑蒙层 + 精准圆角挖空 + 呼吸柔光焦点圈（纯 Draw 阶段读取动画值，0 次帧级重组）
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
            ) {
                drawRect(color = scrimColor)

                val left = animLeft.value
                val top = animTop.value
                val width = animRight.value - left
                val height = animBottom.value - top
                val radiusPx = animRadius.value

                if (width > 0f && height > 0f) {
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(left, top),
                        size = Size(width, height),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        blendMode = BlendMode.Clear,
                    )

                    drawRoundRect(
                        color = cutoutStrokeColor,
                        topLeft = Offset(left, top),
                        size = Size(width, height),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = 1.5.dp.toPx()),
                    )

                    val ringPulse = ringPulseState.value
                    val expand = ringPulse * 9.dp.toPx()
                    val haloAlpha = (1f - ringPulse) * haloBaseAlpha
                    drawRoundRect(
                        color = Color.White.copy(alpha = haloAlpha),
                        topLeft = Offset(left - expand, top - expand),
                        size = Size(width + expand * 2f, height + expand * 2f),
                        cornerRadius = CornerRadius(radiusPx + expand, radiusPx + expand),
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            }

            // 2) 自动适配上方/下方落位的提示气泡（底栏高亮时气泡稳稳浮在底栏正上方并向下指）
            if (targetCutout.width > 0f && targetCutout.height > 0f) {
                val placeAbove = targetCutout.center.y >= containerH * 0.54f
                val horizontalMarginPx = with(density) { 20.dp.toPx() }
                val gapPx = with(density) { 10.dp.toPx() }
                val arrowEdgeInsetPx = with(density) { 32.dp.toPx() }
                val bubbleWidthPx = (containerW - horizontalMarginPx * 2f).coerceAtMost(with(density) { 360.dp.toPx() })
                val bubbleLeftPx = ((containerW - bubbleWidthPx) / 2f).coerceAtLeast(horizontalMarginPx)
                val arrowCenterRelXProvider = {
                    val centerX = (animLeft.value + animRight.value) * 0.5f
                    (centerX - bubbleLeftPx).coerceIn(arrowEdgeInsetPx, bubbleWidthPx - arrowEdgeInsetPx)
                }

                val positionModifier = if (placeAbove) {
                    Modifier
                        .align(Alignment.BottomStart)
                        .offset {
                            val offsetUp = -((containerH - animTop.value) + gapPx).roundToInt()
                            IntOffset(bubbleLeftPx.roundToInt(), offsetUp)
                        }
                } else {
                    Modifier
                        .align(Alignment.TopStart)
                        .offset {
                            val offsetDown = (animBottom.value + gapPx).roundToInt()
                            IntOffset(bubbleLeftPx.roundToInt(), offsetDown)
                        }
                }

                AnimatedVisibility(
                    visible = showOverlay,
                    enter = fadeIn(tween(240, delayMillis = 40)) +
                        scaleIn(tween(260, delayMillis = 40, easing = FastOutSlowInEasing), initialScale = 0.95f),
                    exit = fadeOut(tween(140)),
                    modifier = positionModifier.width(with(density) { bubbleWidthPx.toDp() }),
                ) {
                    CoachBubble(
                        step = active,
                        arrowCenterXProvider = arrowCenterRelXProvider,
                        pointDown = placeAbove,
                        bubbleBg = bubbleBg,
                        onPrimary = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestPrimary()
                        },
                        onSecondary = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestSecondary()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CoachBubble(
    step: SpotlightStep,
    arrowCenterXProvider: () -> Float,
    pointDown: Boolean,
    bubbleBg: Color,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
) {
    val bubbleShape = RoundedRectangle(22.dp, RoundedCornerStyle.Continuous)
    val borderColor = if (IsDark) Color.White.copy(alpha = 0.12f) else Color.White
    val primaryFill = if (IsDark) Color(0xFF2866C6) else BrandGreen
    val blockTap = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = blockTap, indication = null) {},
    ) {
        if (!pointDown) {
            BubbleArrow(arrowCenterXProvider = arrowCenterXProvider, pointDown = false, color = bubbleBg)
        }

        AnimatedContent(
            targetState = step,
            contentKey = { it.id },
            transitionSpec = {
                fadeIn(tween(200, easing = FastOutSlowInEasing)) togetherWith
                    fadeOut(tween(130, easing = FastOutSlowInEasing))
            },
            label = "coach-bubble-step",
        ) { currentStep ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 22.dp,
                        shape = bubbleShape,
                        ambientColor = Color.Black.copy(alpha = 0.32f),
                        spotColor = Color.Black.copy(alpha = 0.32f),
                    )
                    .clip(bubbleShape)
                    .background(bubbleBg)
                    .border(1.dp, borderColor, bubbleShape)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                if (!currentStep.badge.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(BrandGreenSoft)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = WelcomeAccentBlue,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = currentStep.badge,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = WelcomeAccentBlue,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                Text(
                    text = currentStep.title,
                    fontSize = 17.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = currentStep.description,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = InkMid,
                )

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    if (!currentStep.secondaryLabel.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .liquidPress(pressedScale = 0.94f, onClick = onSecondary)
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = currentStep.secondaryLabel,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = InkMid,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }

                    Row(
                        modifier = Modifier
                            .widthIn(min = 96.dp)
                            .liquidPress(pressedScale = 0.95f, onClick = onPrimary)
                            .clip(Capsule())
                            .background(primaryFill)
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = currentStep.primaryLabel,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        if (currentStep.showPrimaryArrow) {
                            Spacer(Modifier.width(5.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }

        if (pointDown) {
            BubbleArrow(arrowCenterXProvider = arrowCenterXProvider, pointDown = true, color = bubbleBg)
        }
    }
}

@Composable
private fun BubbleArrow(
    arrowCenterXProvider: () -> Float,
    pointDown: Boolean,
    color: Color,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val halfW = 10.dp.toPx()
        val h = size.height
        val cx = arrowCenterXProvider().coerceIn(halfW + 16.dp.toPx(), size.width - halfW - 16.dp.toPx())
        val path = Path().apply {
            if (pointDown) {
                moveTo(cx - halfW, -1f)
                quadraticTo(cx - halfW * 0.25f, h * 0.55f, cx, h)
                quadraticTo(cx + halfW * 0.25f, h * 0.55f, cx + halfW, -1f)
                close()
            } else {
                moveTo(cx - halfW, h + 1f)
                quadraticTo(cx - halfW * 0.25f, h * 0.45f, cx, 0f)
                quadraticTo(cx + halfW * 0.25f, h * 0.45f, cx + halfW, h + 1f)
                close()
            }
        }
        drawPath(path = path, color = color)
    }
}
