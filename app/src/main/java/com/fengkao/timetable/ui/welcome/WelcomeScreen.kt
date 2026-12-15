package com.fengkao.timetable.ui.welcome

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fengkao.timetable.ui.MainViewModel
import com.fengkao.timetable.ui.glass.GlassElevation
import com.fengkao.timetable.ui.glass.liquidGlassSurface
import com.fengkao.timetable.ui.glass.liquidPress
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.GlassEdge
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.fengkao.timetable.ui.theme.appBackground
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor

private enum class WelcomeSlide(
    val title: String,
    val subtitle: String,
    val primaryGlow: Color,
    val secondaryGlow: Color,
) {
    BRAND(
        title = "余屿",
        subtitle = "专为新余学院打造，把课表与校园日常收进一处。",
        primaryGlow = Color(0xFFC4553A),
        secondaryGlow = Color(0xFF174B8E),
    ),
    TIMETABLE(
        title = "课表与通知，一目了然",
        subtitle = "教务同步、画布排课与笔记提醒，学习通异动即时联动。",
        primaryGlow = Color(0xFF174B8E),
        secondaryGlow = Color(0xFF4A8FE7),
    ),
    SERVICES(
        title = "抬手之间，生活尽在掌握",
        subtitle = "洗澡控水、直饮接水、空机洗衣与电费报修一站聚合。",
        primaryGlow = Color(0xFFC4553A),
        secondaryGlow = Color(0xFF2B6CB0),
    ),
    PARCELS(
        title = "快递汇一处，取件快一步",
        subtitle = "自动聚合各平台取件码，常用取件身份码一触即亮。",
        primaryGlow = Color(0xFF6B42C6),
        secondaryGlow = Color(0xFF3F51B5),
    ),
    MAP(
        title = "立体校园，去哪都顺路",
        subtitle = "2D / 3D 校园地图检索楼宇与路线，课表地点一键直达。",
        primaryGlow = Color(0xFFC4553A),
        secondaryGlow = Color(0xFF1F7A4D),
    ),
    WIDGETS_PRIVACY(
        title = "装进桌面，也守住隐私",
        subtitle = "桌面小组件抬眼即用；所有凭据均在本地加密，直连官网。",
        primaryGlow = Color(0xFF174B8E),
        secondaryGlow = Color(0xFF1F7A4D),
    ),
}

@Composable
fun WelcomeScreen(mainModel: MainViewModel) {
    val main by mainModel.state.collectAsStateWithLifecycle()
    val slides = WelcomeSlide.entries
    val initialPage = main.settings.welcomeStep.coerceIn(0, slides.lastIndex)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { slides.size })
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val ambientBackdrop = rememberLayerBackdrop()

    var settledInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState.settledPage) {
        if (settledInitialized) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else {
            settledInitialized = true
        }
        if (pagerState.settledPage != main.settings.welcomeStep) {
            mainModel.setWelcomeStep(pagerState.settledPage)
        }
    }

    val isLastPage = pagerState.currentPage == slides.lastIndex
    BackHandler(enabled = pagerState.currentPage > 0 || main.welcomeReopened) {
        if (main.welcomeSaving) return@BackHandler
        if (pagerState.currentPage > 0) {
            scope.launch {
                pagerState.animateScrollToPage(
                    page = pagerState.currentPage - 1,
                    animationSpec = tween(420, easing = FastOutSlowInEasing),
                )
            }
        } else if (main.welcomeReopened) {
            mainModel.finishWelcome()
        }
    }

    val continuousPage = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
        .coerceIn(0f, slides.lastIndex.toFloat())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground()),
    ) {
        // 1) 克制纯净的柔光氛围背景（无杂乱点阵）
        AmbientWelcomeGlow(
            continuousPage = continuousPage,
            slides = slides,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(ambientBackdrop),
        )

        // 2) 全居中中轴对称主体结构
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 顶部：仅保留右上角轻量化「跳过」（去掉左上角文字）
            WelcomeSkipBar(
                backdrop = ambientBackdrop,
                visible = !isLastPage,
                enabled = !main.welcomeSaving,
                onSkip = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    mainModel.finishWelcome()
                },
            )

            // 中央全屏横向画廊（带切页关键帧放大缩小转场 + 页内镜头推拉）
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { pageIndex ->
                val slide = slides[pageIndex]
                val pageOffset = (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
                val absOffset = abs(pageOffset).coerceIn(0f, 1f)
                val isCurrent = pagerState.currentPage == pageIndex

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 上半区：统一 1:1 恒定正方形舞台（切页柔和淡入淡出与轻微软视差，去掉生硬整图缩放）
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .graphicsLayer {
                                val gentleScale = 1f - 0.04f * absOffset
                                scaleX = gentleScale
                                scaleY = gentleScale
                                alpha = (1f - absOffset * 0.85f).coerceIn(0f, 1f)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        when (slide) {
                            WelcomeSlide.BRAND -> BrandHeroStage(isCurrent = isCurrent)
                            WelcomeSlide.TIMETABLE -> TimetableStage(isCurrent = isCurrent)
                            WelcomeSlide.SERVICES -> ServicesStage(isCurrent = isCurrent)
                            WelcomeSlide.PARCELS -> ParcelStage(isCurrent = isCurrent)
                            WelcomeSlide.MAP -> CampusMapStage(isCurrent = isCurrent)
                            WelcomeSlide.WIDGETS_PRIVACY -> WidgetsPrivacyStage(isCurrent = isCurrent)
                        }
                    }

                    // 下半区：居中极简标题与一句话副文案
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(top = 12.dp, bottom = 14.dp)
                            .graphicsLayer {
                                alpha = (1f - absOffset * 1.35f).coerceIn(0f, 1f)
                                translationY = absOffset * 8.dp.toPx()
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = slide.title,
                            fontSize = if (slide == WelcomeSlide.BRAND) 32.sp else 25.sp,
                            lineHeight = if (slide == WelcomeSlide.BRAND) 40.sp else 33.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            textAlign = TextAlign.Center,
                            color = InkDark,
                        )
                        Text(
                            text = slide.subtitle,
                            fontSize = 14.5.sp,
                            lineHeight = 22.sp,
                            textAlign = TextAlign.Center,
                            color = InkMid,
                        )
                    }
                }
            }

            // 错误提示（若有）
            main.welcomeError?.let { err ->
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 4.dp),
                )
            }

            // 底部居中：弹性胶囊页码点 + 居中「下一步 / 进入余屿」主按钮
            WelcomeCenteredFooter(
                pageCount = slides.size,
                continuousPage = continuousPage,
                isLastPage = isLastPage,
                saving = main.welcomeSaving,
                onDotClick = { idx ->
                    if (!main.welcomeSaving && idx != pagerState.currentPage) {
                        scope.launch {
                            pagerState.animateScrollToPage(
                                page = idx,
                                animationSpec = tween(420, easing = FastOutSlowInEasing),
                            )
                        }
                    }
                },
                onPrimaryClick = {
                    if (main.welcomeSaving) return@WelcomeCenteredFooter
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (isLastPage) {
                        mainModel.finishWelcome()
                    } else {
                        scope.launch {
                            pagerState.animateScrollToPage(
                                page = pagerState.currentPage + 1,
                                animationSpec = tween(420, easing = FastOutSlowInEasing),
                            )
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun AmbientWelcomeGlow(
    continuousPage: Float,
    slides: List<WelcomeSlide>,
    modifier: Modifier = Modifier,
) {
    val dark = IsDark
    val lower = floor(continuousPage).toInt().coerceIn(0, slides.lastIndex)
    val upper = (lower + 1).coerceAtMost(slides.lastIndex)
    val frac = (continuousPage - lower).coerceIn(0f, 1f)

    val primary = lerp(slides[lower].primaryGlow, slides[upper].primaryGlow, frac)
    val secondary = lerp(slides[lower].secondaryGlow, slides[upper].secondaryGlow, frac)

    Canvas(modifier.background(appBackground())) {
        val w = size.width
        val h = size.height
        val drift = (continuousPage / slides.lastIndex.coerceAtLeast(1))

        val pCenter = Offset(
            x = w * (0.34f + 0.32f * drift),
            y = h * 0.28f,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primary.copy(alpha = if (dark) 0.22f else 0.12f),
                    primary.copy(alpha = if (dark) 0.06f else 0.03f),
                    Color.Transparent,
                ),
                center = pCenter,
                radius = w * 0.86f,
            ),
            radius = w * 0.86f,
            center = pCenter,
        )

        val sCenter = Offset(
            x = w * (0.72f - 0.36f * drift),
            y = h * 0.44f,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    secondary.copy(alpha = if (dark) 0.15f else 0.09f),
                    Color.Transparent,
                ),
                center = sCenter,
                radius = w * 0.72f,
            ),
            radius = w * 0.72f,
            center = sCenter,
        )
    }
}

@Composable
private fun WelcomeSkipBar(
    backdrop: Backdrop,
    visible: Boolean,
    enabled: Boolean,
    onSkip: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 10.dp)
            .height(38.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(160)),
        ) {
            Box(
                modifier = Modifier
                    .liquidPress(enabled = enabled, pressedScale = 0.94f, onClick = onSkip)
                    .liquidGlassSurface(
                        backdrop = backdrop,
                        elevation = GlassElevation.Control,
                        lensDp = 10.dp,
                        chromatic = false,
                        corner = null,
                        shadowAlpha = 0f,
                        highlightAlpha = if (IsDark) 0f else 0.70f,
                        edgeColor = if (IsDark) Color.White.copy(alpha = 0.12f) else GlassEdge,
                    )
                    .clip(Capsule())
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "跳过",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = InkMid,
                )
            }
        }
    }
}

@Composable
private fun WelcomeCenteredFooter(
    pageCount: Int,
    continuousPage: Float,
    isLastPage: Boolean,
    saving: Boolean,
    onDotClick: (Int) -> Unit,
    onPrimaryClick: () -> Unit,
) {
    val buttonWidth by animateDpAsState(
        targetValue = if (isLastPage) 224.dp else 196.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "welcome-btn-width",
    )
    val buttonColor = if (IsDark) Color(0xFF2866C6) else BrandGreen
    val shadowSpot = if (IsDark) Color(0xFF2866C6).copy(alpha = 0.42f) else BrandGreen.copy(alpha = 0.28f)
    val label = if (isLastPage) "进入余屿" else "下一步"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WelcomePageIndicator(
            pageCount = pageCount,
            continuousPage = continuousPage,
            onDotClick = onDotClick,
        )

        Spacer(Modifier.height(18.dp))

        Box(
            modifier = Modifier
                .width(buttonWidth)
                .height(54.dp)
                .liquidPress(enabled = !saving, pressedScale = 0.95f, onClick = onPrimaryClick)
                .shadow(elevation = 14.dp, shape = Capsule(), ambientColor = shadowSpot, spotColor = shadowSpot)
                .clip(Capsule())
                .background(
                    Brush.verticalGradient(
                        listOf(
                            lerp(buttonColor, Color.White, 0.08f),
                            buttonColor,
                        )
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (saving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = Color.White,
                )
            } else {
                AnimatedContent(
                    targetState = label,
                    transitionSpec = {
                        (fadeIn(tween(200)) + scaleIn(tween(220), initialScale = 0.92f)) togetherWith
                            (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 1.05f))
                    },
                    label = "welcome-cta-label",
                ) { text ->
                    Text(
                        text = text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.4.sp,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomePageIndicator(
    pageCount: Int,
    continuousPage: Float,
    onDotClick: (Int) -> Unit,
) {
    val activeColor = WelcomeAccentBlue
    val idleColor = if (IsDark) Color.White.copy(alpha = 0.22f) else Color(0xFF174B8E).copy(alpha = 0.18f)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        repeat(pageCount) { index ->
            val proximity = (1f - abs(continuousPage - index)).coerceIn(0f, 1f)
            val width = (7f + 19f * proximity).dp
            val color = lerp(idleColor, activeColor, proximity)
            val interaction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .height(22.dp)
                    .clickable(interactionSource = interaction, indication = null) { onDotClick(index) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(width)
                        .height(7.dp)
                        .clip(CircleShape)
                        .background(color),
                )
            }
        }
    }
}
