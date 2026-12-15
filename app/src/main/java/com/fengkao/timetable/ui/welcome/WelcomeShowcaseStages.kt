package com.fengkao.timetable.ui.welcome

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fengkao.timetable.R
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.fengkao.timetable.ui.theme.paletteAt
import com.fengkao.timetable.ui.water.ServiceTone
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 钟楼砖红（与余屿 Logo 一致） */
internal val ClocktowerTerra = Color(0xFFC4553A)

/** 深浅模式下均清晰可读的校园蓝强调色 */
internal val WelcomeAccentBlue: Color
    get() = if (IsDark) Color(0xFF6DA6FF) else BrandGreen

internal val WelcomeAccentTerra: Color
    get() = if (IsDark) Color(0xFFEC8A71) else ClocktowerTerra

private val SmoothEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * 透明无框的统一居中安全区：
 * 无底色、无外框、无外盒阴影，仅提供统一参考宽度并允许内容自然呼吸而不被硬裁剪。
 */
@Composable
private fun OpenShowcaseStage(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(stageSize: Dp) -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val stageSize = minOf(maxWidth * 0.88f, maxHeight * 0.92f, 316.dp).coerceAtLeast(240.dp)
        Box(
            modifier = Modifier
                .width(stageSize)
                .heightIn(min = stageSize),
            contentAlignment = Alignment.Center,
        ) {
            content(stageSize)
        }
    }
}

/** 第三方真实 App 图标原色连续圆角展示块（仅用于欢迎页叙事动效）。 */
@Composable
private fun RealAppIconTile(
    @DrawableRes drawableRes: Int,
    contentDescription: String,
    size: Dp,
    corner: Dp,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 10.dp,
) {
    val shape = RoundedRectangle(corner, RoundedCornerStyle.Continuous)
    val borderColor = if (IsDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.05f)
    val shadowColor = if (IsDark) Color.Black.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.16f)
    Box(
        modifier = modifier
            .size(size)
            .shadow(shadowElevation, shape, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .background(Color.White)
            .border(0.75.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(drawableRes),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

// ============================================================================
// 01 · 品牌开场（无圆环，进入 App 时钟楼 Logo 直接从底部弹性弹出到中央）
// ============================================================================

@Composable
internal fun BrandHeroStage(
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(isCurrent) {
        if (isCurrent) {
            rise.snapTo(0f)
            delay(60)
            rise.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.68f,
                    stiffness = 220f,
                ),
            )
        } else {
            rise.snapTo(0f)
        }
    }

    val infinite = rememberInfiniteTransition(label = "brand-sheen")
    val sheen by infinite.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(3800, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "sheen-pos",
    )

    OpenShowcaseStage(modifier) { stageSize ->
        val logoSize = stageSize * 0.46f
        val logoShape = RoundedRectangle(36.dp, RoundedCornerStyle.Continuous)
        val shadowSpot = if (IsDark) Color.Black.copy(alpha = 0.60f) else ClocktowerTerra.copy(alpha = 0.24f)

        Box(
            modifier = Modifier
                .size(logoSize)
                .graphicsLayer {
                    val p = rise.value
                    translationY = (1f - p) * 140.dp.toPx()
                    val s = 0.72f + 0.28f * p
                    scaleX = s
                    scaleY = s
                    alpha = (p * 2.2f).coerceIn(0f, 1f)
                }
                .shadow(24.dp, logoShape, ambientColor = shadowSpot, spotColor = shadowSpot)
                .clip(logoShape)
                .border(
                    1.dp,
                    if (IsDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.92f),
                    logoShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_yuyu_logo),
                contentDescription = "余屿图标",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // 柔和斜向流光扫过图标表面
            Canvas(Modifier.fillMaxSize()) {
                val x = size.width * sheen
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.20f),
                            Color.Transparent,
                        ),
                        start = Offset(x - size.width * 0.35f, 0f),
                        end = Offset(x + size.width * 0.35f, size.height),
                    )
                )
            }
        }
    }
}

// ============================================================================
// 02 · 智能课表（无外框，星期条与马卡龙课程卡直接呼吸感悬浮在页面上）
// ============================================================================

@Composable
internal fun TimetableStage(
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    val headerProgress = remember { Animatable(0f) }
    val row1 = remember { Animatable(0f) }
    val row2 = remember { Animatable(0f) }
    val row3 = remember { Animatable(0f) }

    LaunchedEffect(isCurrent) {
        if (isCurrent) {
            headerProgress.snapTo(0f)
            row1.snapTo(0f)
            row2.snapTo(0f)
            row3.snapTo(0f)
            delay(50)
            launch { headerProgress.animateTo(1f, tween(380, easing = SmoothEase)) }
            launch {
                delay(70)
                row1.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 280f))
            }
            launch {
                delay(150)
                row2.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 280f))
            }
            launch {
                delay(230)
                row3.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 280f))
            }
        } else {
            headerProgress.snapTo(0f)
            row1.snapTo(0f)
            row2.snapTo(0f)
            row3.snapTo(0f)
        }
    }

    val infinite = rememberInfiniteTransition(label = "timetable-live")
    val livePulse by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "course-live-dot",
    )

    OpenShowcaseStage(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            // 顶部：纯净无框周次 + 周一~周五定位条
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = headerProgress.value
                        translationY = (1f - headerProgress.value) * 10.dp.toPx()
                    },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("第 12 周", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = InkDark)
                    Text("12 月 · 周三", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = InkGray)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    listOf("一" to "7", "二" to "8", "三" to "9", "四" to "10", "五" to "11").forEachIndexed { idx, (day, date) ->
                        val isToday = idx == 2
                        Column(
                            modifier = Modifier
                                .width(44.dp)
                                .clip(RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
                                .background(
                                    if (isToday) WelcomeAccentBlue.copy(alpha = if (IsDark) 0.24f else 0.12f)
                                    else Color.Transparent
                                )
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (isToday) "今" else day,
                                fontSize = 10.sp,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                                color = if (isToday) WelcomeAccentBlue else InkGray,
                            )
                            Text(
                                text = date,
                                fontSize = 12.5.sp,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (isToday) WelcomeAccentBlue else InkDark,
                            )
                        }
                    }
                }
            }

            // 3 条直接悬浮在画布上的马卡龙大课程卡
            CleanCourseRow(
                time = "08:10",
                name = "高等数学（上）",
                room = "主教学楼 A203",
                paletteIndex = 7,
                liveDotAlpha = null,
                modifier = Modifier.graphicsLayer {
                    val p = row1.value
                    alpha = p.coerceIn(0f, 1f)
                    translationY = (1f - p) * 20.dp.toPx()
                    val s = 0.94f + 0.06f * p
                    scaleX = s
                    scaleY = s
                },
            )
            CleanCourseRow(
                time = "10:15",
                name = "数据结构与算法",
                room = "理 B101 · 即将上课",
                paletteIndex = 4,
                liveDotAlpha = livePulse,
                modifier = Modifier.graphicsLayer {
                    val p = row2.value
                    alpha = p.coerceIn(0f, 1f)
                    translationY = (1f - p) * 22.dp.toPx()
                    val s = 0.94f + 0.06f * p
                    scaleX = s
                    scaleY = s
                },
            )
            CleanCourseRow(
                time = "14:00",
                name = "机器学习基础",
                room = "理 B304 实验室",
                paletteIndex = 1,
                liveDotAlpha = null,
                modifier = Modifier.graphicsLayer {
                    val p = row3.value
                    alpha = p.coerceIn(0f, 1f)
                    translationY = (1f - p) * 24.dp.toPx()
                    val s = 0.94f + 0.06f * p
                    scaleX = s
                    scaleY = s
                },
            )
        }
    }
}

@Composable
private fun CleanCourseRow(
    time: String,
    name: String,
    room: String,
    paletteIndex: Int,
    liveDotAlpha: Float?,
    modifier: Modifier = Modifier,
) {
    val pal = paletteAt(paletteIndex)
    val cardBg = if (IsDark) pal.title.copy(alpha = 0.24f) else pal.container
    val titleColor = if (IsDark) pal.container else pal.title
    val bodyColor = if (IsDark) pal.container.copy(alpha = 0.78f) else pal.body
    val shape = RoundedRectangle(18.dp, RoundedCornerStyle.Continuous)
    val shadowSpot = if (IsDark) Color.Black.copy(alpha = 0.4f) else pal.title.copy(alpha = 0.14f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 8.dp, shape = shape, ambientColor = shadowSpot, spotColor = shadowSpot)
            .clip(shape)
            .background(cardBg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = time,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = titleColor,
        )
        Box(
            Modifier
                .width(2.5.dp)
                .height(26.dp)
                .clip(CircleShape)
                .background(titleColor.copy(alpha = 0.55f))
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = room,
                fontSize = 11.5.sp,
                color = bodyColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (liveDotAlpha != null) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(titleColor.copy(alpha = liveDotAlpha))
            )
        }
    }
}

// ============================================================================
// 03 · 校园生活服务（无外框、无连线：初始聚拢在中央 → 切入时错峰不规则弹出 → 各自失重微浮）
// ============================================================================

private data class ScatterCampusApp(
    val name: String,
    @DrawableRes val iconRes: Int,
    /** 相对 stageSize 的自然不规则散落坐标（刻意错落非对称，避免生硬方阵感） */
    val offsetXFraction: Float,
    val offsetYFraction: Float,
    val iconSize: Dp,
    val corner: Dp,
    val popDelayMs: Long,
    val floatPhaseRad: Double,
    val floatAmpDp: Float,
)

private val ScatterApps = listOf(
    ScatterCampusApp("趣智校园", R.drawable.ic_welcome_app_quzhi, -0.34f, -0.27f, 56.dp, 16.dp, 50L, 0.0, 5.5f),
    ScatterCampusApp("智慧笑联", R.drawable.ic_welcome_app_xiaolian, 0.36f, -0.19f, 50.dp, 14.dp, 120L, 1.7, 6.5f),
    ScatterCampusApp("慧生活798", R.drawable.ic_welcome_app_huishenghuo, 0.29f, 0.31f, 54.dp, 15.dp, 185L, 3.2, 5.0f),
    ScatterCampusApp("学习通", R.drawable.ic_welcome_app_xuexitong, -0.31f, 0.26f, 52.dp, 15.dp, 245L, 4.8, 6.0f),
)

@Composable
internal fun ServicesStage(
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    val hubScale = remember { Animatable(1f) }
    val pops = remember { ScatterApps.map { Animatable(0f) } }

    LaunchedEffect(isCurrent) {
        if (isCurrent) {
            hubScale.snapTo(0.92f)
            pops.forEach { it.snapTo(0f) }
            delay(50)
            // 中央余屿轻弹一下，触发四周 App 依次从中央弹射散开
            launch {
                hubScale.animateTo(1.07f, tween(220, easing = SmoothEase))
                hubScale.animateTo(1.0f, spring(dampingRatio = 0.70f, stiffness = 260f))
            }
            ScatterApps.forEachIndexed { idx, app ->
                launch {
                    delay(app.popDelayMs)
                    pops[idx].animateTo(
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = 0.62f,
                            stiffness = 210f,
                        ),
                    )
                }
            }
        } else {
            hubScale.snapTo(0.92f)
            pops.forEach { it.snapTo(0f) }
        }
    }

    // 落位后 VisionOS 风格独立失重微浮（各自不同相位与幅度的轻柔呼吸）
    val infinite = rememberInfiniteTransition(label = "vision-float")
    val floatTick by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "float-rad",
    )

    OpenShowcaseStage(modifier) { stageSize ->
        val density = LocalDensity.current
        val stagePx = with(density) { stageSize.toPx() }

        // 1) 四大真实校园 App 图标：初始聚拢在中央后方，进入后不规则弹出并失重微浮
        // 注意：水平与垂直分量均使用整数倍频（1×），确保 2π 周期首尾严格连续、绝不跳位
        ScatterApps.forEachIndexed { idx, app ->
            val p = pops[idx].value
            val settledWeight = p.coerceIn(0f, 1f)
            val bobY = sin(floatTick.toDouble() + app.floatPhaseRad).toFloat() * app.floatAmpDp * settledWeight
            val bobX = cos(floatTick.toDouble() + app.floatPhaseRad).toFloat() * (app.floatAmpDp * 0.40f) * settledWeight
            val dx = (stagePx * app.offsetXFraction * p + with(density) { bobX.dp.toPx() }).roundToInt()
            val dy = (stagePx * app.offsetYFraction * p + with(density) { bobY.dp.toPx() }).roundToInt()
            val iconScale = (0.35f + 0.65f * p).coerceAtLeast(0.01f)
            val iconAlpha = (p * 1.6f).coerceIn(0f, 1f)

            if (iconAlpha > 0.01f) {
                RealAppIconTile(
                    drawableRes = app.iconRes,
                    contentDescription = app.name,
                    size = app.iconSize,
                    corner = app.corner,
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset { IntOffset(dx, dy) }
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                            alpha = iconAlpha
                        },
                )
            }
        }

        // 2) 中央主角：余屿钟楼 Logo（绘制在上层，初始完美遮住聚拢中的图标）
        val hubShape = RoundedRectangle(26.dp, RoundedCornerStyle.Continuous)
        val hubShadow = if (IsDark) Color.Black.copy(alpha = 0.62f) else ClocktowerTerra.copy(alpha = 0.28f)
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(84.dp)
                .graphicsLayer {
                    scaleX = hubScale.value
                    scaleY = hubScale.value
                }
                .shadow(20.dp, hubShape, ambientColor = hubShadow, spotColor = hubShadow)
                .clip(hubShape)
                .border(
                    width = 1.dp,
                    color = if (IsDark) Color.White.copy(alpha = 0.20f) else Color.White,
                    shape = hubShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_yuyu_logo),
                contentDescription = "余屿图标",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// ============================================================================
// 04 · 校园快递与亮码（无外框、无连线 · 三段式：中央弹出 4 平台图标 → 整体上移 → 下方展露取件码与亮码）
// ============================================================================

@Composable
internal fun ParcelStage(
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    val brands = listOf(
        "淘宝" to R.drawable.ic_parcel_brand_taobao,
        "京东" to R.drawable.ic_parcel_brand_jd,
        "拼多多" to R.drawable.ic_parcel_brand_pdd,
        "菜鸟" to R.drawable.ic_parcel_brand_cainiao,
    )

    val brandPops = remember { brands.map { Animatable(0f) } }
    val liftUp = remember { Animatable(0f) }
    val ticketReveal = remember { Animatable(0f) }

    LaunchedEffect(isCurrent) {
        if (isCurrent) {
            brandPops.forEach { it.snapTo(0f) }
            liftUp.snapTo(0f)
            ticketReveal.snapTo(0f)

            delay(60)
            // 第一拍：4 个真实平台图标在画面正中央依次弹性弹出亮相
            brands.indices.forEach { idx ->
                launch {
                    delay(idx * 65L)
                    brandPops[idx].animateTo(
                        targetValue = 1f,
                        animationSpec = spring(dampingRatio = 0.66f, stiffness = 290f),
                    )
                }
            }

            // 短暂停顿让用户看清 4 个平台图标，随后整体平滑向上挪动
            delay(640)
            launch {
                liftUp.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(500, easing = SmoothEase),
                )
            }

            // 第三拍：顺势在下方弹性展露干净的取件码卡与亮码条
            delay(200)
            ticketReveal.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.76f, stiffness = 240f),
            )
        } else {
            brandPops.forEach { it.snapTo(0f) }
            liftUp.snapTo(0f)
            ticketReveal.snapTo(0f)
        }
    }

    OpenShowcaseStage(modifier) { stageSize ->
        val density = LocalDensity.current
        // 顶部图标区从正中央（0）平滑向上挪动到顶部位置（约 -33% 舞台高度）
        val liftShiftPx = with(density) { -(stageSize * 0.32f).toPx() }
        val lift = liftUp.value

        // 1) 4 个真实平台图标（先在中央弹出，随后丝滑上移并微缩整理）
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = liftShiftPx * lift
                    val rowScale = 1f - 0.12f * lift
                    scaleX = rowScale
                    scaleY = rowScale
                },
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            brands.forEachIndexed { idx, (label, res) ->
                val pop = brandPops[idx].value
                RealAppIconTile(
                    drawableRes = res,
                    contentDescription = label,
                    size = 52.dp,
                    corner = 14.dp,
                    shadowElevation = 10.dp,
                    modifier = Modifier.graphicsLayer {
                        val s = (0.35f + 0.65f * pop).coerceAtLeast(0.01f)
                        scaleX = s
                        scaleY = s
                        alpha = (pop * 1.5f).coerceIn(0f, 1f)
                        translationY = (1f - pop) * 18.dp.toPx()
                    },
                )
            }
        }

        // 2) 下方展露：无外盒直接悬浮的大取件码卡 + 柔光扫掠「取件身份码」
        val rev = ticketReveal.value
        if (rev > 0.01f) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(top = 66.dp, start = 4.dp, end = 4.dp)
                    .graphicsLayer {
                        alpha = rev.coerceIn(0f, 1f)
                        translationY = (1f - rev) * 38.dp.toPx()
                        val s = 0.90f + 0.10f * rev
                        scaleX = s
                        scaleY = s
                    },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 纯净悬浮取件码卡
                val ticketShape = RoundedRectangle(22.dp, RoundedCornerStyle.Continuous)
                val ticketShadow = if (IsDark) Color.Black.copy(alpha = 0.50f) else ServiceTone.Purple.glyph.copy(alpha = 0.12f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(14.dp, ticketShape, ambientColor = ticketShadow, spotColor = ticketShadow)
                        .clip(ticketShape)
                        .background(CardWhite)
                        .border(1.dp, ServiceTone.Purple.glyph.copy(alpha = if (IsDark) 0.24f else 0.12f), ticketShape)
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("菜鸟驿站", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = InkMid)
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(ServiceTone.Purple.container)
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        ) {
                            Text("2 件待取", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = ServiceTone.Purple.glyph)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "12-3-4086",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                        color = InkDark,
                    )
                }

                // 底部：纯净「取件身份码」胶囊（无流光干扰）
                val qrShape = RoundedRectangle(18.dp, RoundedCornerStyle.Continuous)
                val qrShadow = ServiceTone.Purple.glyph.copy(alpha = if (IsDark) 0.42f else 0.26f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .shadow(12.dp, qrShape, ambientColor = qrShadow, spotColor = qrShadow)
                        .clip(qrShape)
                        .background(ServiceTone.Purple.glyph),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.QrCode2, null, tint = Color.White, modifier = Modifier.size(19.dp))
                        Text(
                            text = "取件身份码 · 一触即亮",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// 05 · 2D / 3D 校园地图（柔和无边 28dp 大圆角 3D 校园浮图 + 钟楼雷达脉冲定位）
// ============================================================================

@Composable
internal fun CampusMapStage(
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "campus-radar")
    val radar1 by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "radar-1",
    )
    val radar2 by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, delayMillis = 1200, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "radar-2",
    )
    val hover by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "map-hover",
    )

    OpenShowcaseStage(modifier) { stageSize ->
        val mapShape = RoundedRectangle(28.dp, RoundedCornerStyle.Continuous)
        val mapShadow = if (IsDark) Color.Black.copy(alpha = 0.55f) else ClocktowerTerra.copy(alpha = 0.16f)

        Box(
            modifier = Modifier
                .size(stageSize)
                .shadow(elevation = if (IsDark) 24.dp else 18.dp, shape = mapShape, ambientColor = mapShadow, spotColor = mapShadow)
                .clip(mapShape),
        ) {
            // 无外框线、无白底：3D 新余学院实景直接柔和悬浮
            Image(
                painter = painterResource(R.drawable.welcome_stage_campus3d),
                contentDescription = "新余学院 3D 校园地图",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.03f
                        scaleY = 1.03f
                        if (isCurrent) {
                            translationY = hover * 2.dp.toPx()
                        }
                    },
            )

            // 锚定湖畔红砖钟楼的双层雷达脉冲定位点
            Canvas(Modifier.fillMaxSize()) {
                val pinCenter = Offset(size.width * 0.65f, size.height * 0.36f)
                val maxR = size.minDimension * 0.17f
                val pinAccent = Color(0xFFD94B34)

                listOf(radar1, radar2).forEach { r ->
                    val alpha = (1f - r).coerceIn(0f, 1f)
                    drawCircle(
                        color = pinAccent.copy(alpha = alpha * 0.30f),
                        radius = maxR * (0.22f + 0.88f * r),
                        center = pinCenter,
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = alpha * 0.72f),
                        radius = maxR * (0.22f + 0.88f * r),
                        center = pinCenter,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }

                val bobY = if (isCurrent) hover * 1.8.dp.toPx() else 0f
                val dotCenter = Offset(pinCenter.x, pinCenter.y + bobY)
                drawCircle(Color.Black.copy(alpha = 0.22f), radius = 8.5.dp.toPx(), center = Offset(dotCenter.x, dotCenter.y + 2.dp.toPx()))
                drawCircle(Color.White, radius = 8.dp.toPx(), center = dotCenter)
                drawCircle(pinAccent, radius = 5.dp.toPx(), center = dotCenter)
            }

            // 左下角轻盈悬浮步行摘要浮标
            val chipShape = RoundedRectangle(16.dp, RoundedCornerStyle.Continuous)
            val chipBg = if (IsDark) Color(0xDD171922) else Color(0xEBFFFFFF)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(14.dp)
                    .shadow(10.dp, chipShape, ambientColor = Color.Black.copy(alpha = 0.18f), spotColor = Color.Black.copy(alpha = 0.18f))
                    .clip(chipShape)
                    .background(chipBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(RoundedRectangle(8.dp, RoundedCornerStyle.Continuous))
                        .background(ServiceTone.Green.container),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.DirectionsWalk,
                        contentDescription = null,
                        tint = ServiceTone.Green.glyph,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Column {
                    Text("图书馆钟楼", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = InkDark)
                    Text("3D 实景定位 · 步行约 3 分钟", fontSize = 10.sp, color = InkMid)
                }
            }
        }
    }
}

// ============================================================================
// 06 · 桌面组件与隐私收官（三段式：中央先弹出最大 4×2 桌面小组件 → 平滑上移 → 展露下方 2×2 组件与安全盾）
// ============================================================================

@Composable
internal fun WidgetsPrivacyStage(
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    val widePop = remember { Animatable(0f) }
    val liftUp = remember { Animatable(0f) }
    val smallPop = remember { Animatable(0f) }
    val shieldPop = remember { Animatable(0f) }

    LaunchedEffect(isCurrent) {
        if (isCurrent) {
            widePop.snapTo(0f)
            liftUp.snapTo(0f)
            smallPop.snapTo(0f)
            shieldPop.snapTo(0f)

            delay(60)
            // 第一拍：先在舞台正中央弹性弹出最大的 4×2 桌面小组件
            widePop.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.68f, stiffness = 260f),
            )

            // 短暂停顿让用户看清主组件，随后平滑向上挪动
            delay(280)
            launch {
                liftUp.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(480, easing = SmoothEase),
                )
            }

            // 第三拍：顺势在下方错峰弹起 2×2 小组件与本机加密安全盾
            delay(180)
            launch {
                smallPop.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 250f),
                )
            }
            delay(95)
            shieldPop.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 250f),
            )
        } else {
            widePop.snapTo(0f)
            liftUp.snapTo(0f)
            smallPop.snapTo(0f)
            shieldPop.snapTo(0f)
        }
    }

    val infinite = rememberInfiniteTransition(label = "widgets-privacy")
    val floatPhase by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "widget-float",
    )
    val shieldSheen by infinite.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(3000, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "shield-sheen",
    )

    OpenShowcaseStage(modifier) { stageSize ->
        val widgetShadow = if (IsDark) Color.Black.copy(alpha = 0.50f) else Color(0xFF174B8E).copy(alpha = 0.14f)
        val innerWidth = stageSize - 8.dp
        val wideHeight = innerWidth / 2f
        val smallSize = (stageSize * 0.35f).coerceIn(90.dp, 112.dp)
        val gap = 14.dp
        val wideTargetShiftY = -((gap + smallSize) / 2f)
        val bottomTargetShiftY = (gap + wideHeight) / 2f

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(wideHeight + gap + smallSize + 24.dp)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            // 1) 最大 4×2 桌面课程组件（先居中弹出，随后平滑上移到上半区）
            val wideShape = RoundedRectangle(22.dp, RoundedCornerStyle.Continuous)
            val wp = widePop.value
            val lu = liftUp.value
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(wideHeight)
                    .graphicsLayer {
                        val popScale = (0.76f + 0.24f * wp).coerceAtLeast(0.01f)
                        scaleX = popScale
                        scaleY = popScale
                        alpha = (wp * 1.8f).coerceIn(0f, 1f)
                        val hoverY = if (isCurrent) floatPhase * 2.2.dp.toPx() * lu else 0f
                        translationY = wideTargetShiftY.toPx() * lu + (1f - wp) * 20.dp.toPx() + hoverY
                    }
                    .shadow(16.dp, wideShape, ambientColor = widgetShadow, spotColor = widgetShadow)
                    .clip(wideShape)
                    .background(Color.White),
            ) {
                Image(
                    painter = painterResource(R.drawable.widget_preview_4x2),
                    contentDescription = "4×2 桌面课表小组件",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // 2) 下方两枚组件（大组件上移后顺势在下方错峰弹现）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(smallSize)
                    .graphicsLayer {
                        translationY = bottomTargetShiftY.toPx()
                    },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 左：原生 2×2 桌面小组件
                val sp = smallPop.value
                val smallShape = RoundedRectangle(22.dp, RoundedCornerStyle.Continuous)
                Box(
                    modifier = Modifier
                        .size(smallSize)
                        .graphicsLayer {
                            val s = (0.80f + 0.20f * sp).coerceAtLeast(0.01f)
                            scaleX = s
                            scaleY = s
                            alpha = (sp * 1.6f).coerceIn(0f, 1f)
                            val hoverY = if (isCurrent) -floatPhase * 2.dp.toPx() * sp.coerceIn(0f, 1f) else 0f
                            translationY = (1f - sp) * 28.dp.toPx() + hoverY
                        }
                        .shadow(14.dp, smallShape, ambientColor = widgetShadow, spotColor = widgetShadow)
                        .clip(smallShape)
                        .background(Color.White),
                ) {
                    Image(
                        painter = painterResource(R.drawable.widget_preview_2x2),
                        contentDescription = "2×2 桌面小组件",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // 右：本机 Keystore 安全盾卡
                val shp = shieldPop.value
                val shieldShape = RoundedRectangle(22.dp, RoundedCornerStyle.Continuous)
                val shieldBg = if (IsDark) Color(0xFF192722) else CardWhite
                val shieldShadow = if (IsDark) Color.Black.copy(alpha = 0.45f) else ServiceTone.Green.glyph.copy(alpha = 0.14f)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            val s = (0.80f + 0.20f * shp).coerceAtLeast(0.01f)
                            scaleX = s
                            scaleY = s
                            alpha = (shp * 1.6f).coerceIn(0f, 1f)
                            translationY = (1f - shp) * 28.dp.toPx()
                        }
                        .shadow(14.dp, shieldShape, ambientColor = shieldShadow, spotColor = shieldShadow)
                        .clip(shieldShape)
                        .background(shieldBg)
                        .border(1.dp, ServiceTone.Green.glyph.copy(alpha = if (IsDark) 0.28f else 0.16f), shieldShape),
                ) {
                    if (isCurrent && shp > 0.8f) {
                        Canvas(Modifier.fillMaxSize()) {
                            val x = size.width * shieldSheen
                            drawRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        ServiceTone.Green.glyph.copy(alpha = if (IsDark) 0.14f else 0.08f),
                                        Color.Transparent,
                                    ),
                                    start = Offset(x - size.width * 0.4f, 0f),
                                    end = Offset(x + size.width * 0.4f, size.height),
                                )
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.fillMaxSize().padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(RoundedRectangle(11.dp, RoundedCornerStyle.Continuous))
                                .background(ServiceTone.Green.container),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = ServiceTone.Green.glyph,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Column {
                            Text("本机加密", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = InkDark)
                            Text(
                                text = "Keystore 直连官网",
                                fontSize = 11.sp,
                                color = InkMid,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
