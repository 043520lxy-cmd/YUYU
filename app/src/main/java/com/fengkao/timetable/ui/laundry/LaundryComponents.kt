package com.fengkao.timetable.ui.laundry

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DryCleaning
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fengkao.timetable.R
import com.fengkao.timetable.data.laundry.LaundryDevice
import com.fengkao.timetable.data.laundry.LaundryDeviceStatus
import com.fengkao.timetable.data.laundry.LaundryDeviceType
import com.fengkao.timetable.data.laundry.LaundryOrder
import com.fengkao.timetable.data.laundry.LaundryOrderStatus
import com.fengkao.timetable.data.laundry.formatCents
import com.fengkao.timetable.data.laundry.formatRemainingDuration
import com.fengkao.timetable.ui.parcel.ParcelPullToRefreshBox
import com.fengkao.timetable.ui.theme.BrandGreen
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val CardShape24 = RoundedRectangle(24.dp, RoundedCornerStyle.Continuous)
private val CardShape22 = RoundedRectangle(22.dp, RoundedCornerStyle.Continuous)
private val CardShape20 = RoundedRectangle(20.dp, RoundedCornerStyle.Continuous)
private val CardShape16 = RoundedRectangle(16.dp, RoundedCornerStyle.Continuous)
private val PillShape14 = RoundedRectangle(14.dp, RoundedCornerStyle.Continuous)
private val PillShape10 = RoundedRectangle(10.dp, RoundedCornerStyle.Continuous)
private val CapsuleShape = Capsule()

internal val LaundryBlueAccent: Color get() = if (IsDark) Color(0xFF6B9EFF) else Color(0xFF2E6CFF)
internal val LaundryOrderTintBg: Color get() = if (IsDark) Color(0xFF1A2844) else Color(0xFFEEF4FF)
internal val LaundryOrderTintInk: Color get() = if (IsDark) Color(0xFF8AB8FF) else Color(0xFF4B7BED)

private val WasherCardInk = Color(0xFF1D4F9E)
private val DryerCardInk = Color(0xFFA87D2C)
private val ShoeCardInk = Color(0xFF198967)
private val DryCardBg: Color get() = if (IsDark) Color(0xFF3A2D1B) else Color(0xFFFBEFDD)
private val ShoesCardBg: Color get() = if (IsDark) Color(0xFF19352C) else Color(0xFFDFF2EB)
private val ScanCardStart = Color(0xFF0F224D)
private val ScanCardEnd = Color(0xFF162A59)

internal fun laundryTypeIcon(type: LaundryDeviceType): ImageVector = when (type) {
    LaundryDeviceType.WASHER -> Icons.Outlined.LocalLaundryService
    LaundryDeviceType.DRYER -> Icons.Outlined.DryCleaning
    LaundryDeviceType.SHOE_WASHER -> Icons.Outlined.CleaningServices
}

internal fun laundryTypeTone(type: LaundryDeviceType): ServiceTone = when (type) {
    LaundryDeviceType.WASHER -> ServiceTone.Blue
    LaundryDeviceType.DRYER -> ServiceTone.Amber
    LaundryDeviceType.SHOE_WASHER -> ServiceTone.Green
}

internal fun formatDateTime(millis: Long?): String {
    if (millis == null || millis <= 0L) return "—"
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(millis))
}

internal fun formatShortTime(millis: Long?): String {
    if (millis == null || millis <= 0L) return "—"
    return SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(millis))
}

/**
 * 校园洗衣专用下拉刷新容器（复用防误触手势，展示洗护语义刷新文案，避免出现「正在同步包裹」）。
 */
@Composable
internal fun LaundryPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    refreshingText: String = "正在刷新…",
    content: @Composable () -> Unit,
) {
    ParcelPullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        refreshingText = refreshingText,
        content = content,
    )
}

/**
 * 顶部导航栏（与校园快递 `ParcelTopBar` 保持完全一致的返回图标、字号与间距）。
 */
@Composable
internal fun LaundryTopBar(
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            actions()
        }
    }
}

@Composable
internal fun LaundryPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(PillShape10)
            .background(containerColor)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 首页三张洗护设备卡片（WebP 底图 + 顶部/左侧清晰叠字）：
 * - 上排双列竖卡：洗衣（bg_laundry_washer.webp）+ 干衣（bg_laundry_dryer.webp）；
 * - 下排通栏横卡：洗鞋（bg_laundry_shoe.webp）。
 */
@Composable
internal fun LaundryCategoryBentoSection(
    runningOrders: List<LaundryOrder>,
    nowMillis: Long,
    onOpenCategory: (LaundryDeviceType) -> Unit,
) {
    val washerRunning = runningOrders.firstOrNull { it.deviceType == LaundryDeviceType.WASHER }
    val dryerRunning = runningOrders.firstOrNull { it.deviceType == LaundryDeviceType.DRYER }
    val shoeRunning = runningOrders.firstOrNull { it.deviceType == LaundryDeviceType.SHOE_WASHER }

    val washerDesc = washerRunning?.remainingSecondsAt(nowMillis)?.let { sec ->
        if (sec == 0) "即将完成 · 核对状态中" else "运行中 · 剩 ${formatRemainingDuration(sec)}"
    } ?: "轻松洗，放心穿"
    val dryerDesc = dryerRunning?.remainingSecondsAt(nowMillis)?.let { sec ->
        if (sec == 0) "即将完成 · 核对状态中" else "运行中 · 剩 ${formatRemainingDuration(sec)}"
    } ?: "温暖，刚刚好"
    val shoeDesc = shoeRunning?.remainingSecondsAt(nowMillis)?.let { sec ->
        if (sec == 0) "即将完成 · 核对状态中" else "运行中 · 剩 ${formatRemainingDuration(sec)}"
    } ?: "鞋履焕新，轻松出发"

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 上排双列竖卡：洗衣 + 干衣
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LaundryVerticalWebpCard(
                drawableRes = R.drawable.bg_laundry_washer,
                title = "洗衣",
                subtitle = washerDesc,
                textColor = WasherCardInk,
                onClick = { onOpenCategory(LaundryDeviceType.WASHER) },
                modifier = Modifier.weight(1f),
            )
            LaundryVerticalWebpCard(
                drawableRes = R.drawable.bg_laundry_dryer,
                title = "干衣",
                subtitle = dryerDesc,
                textColor = DryerCardInk,
                onClick = { onOpenCategory(LaundryDeviceType.DRYER) },
                modifier = Modifier.weight(1f),
            )
        }

        // 下排通栏横卡：洗鞋
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp)
                .shadow(
                    elevation = if (IsDark) 2.dp else 10.dp,
                    shape = CardShape24,
                    ambientColor = Color(0x1E263864),
                    spotColor = Color(0x1E263864),
                )
                .clip(CardShape24)
                .clickable { onOpenCategory(LaundryDeviceType.SHOE_WASHER) },
        ) {
            Image(
                painter = painterResource(id = R.drawable.bg_laundry_shoe),
                contentDescription = "洗鞋",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Icon(
                imageVector = Icons.Outlined.NorthEast,
                contentDescription = null,
                tint = ShoeCardInk.copy(alpha = 0.9f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(21.dp),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth(0.56f)
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "洗鞋",
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = ShoeCardInk,
                    lineHeight = 27.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = shoeDesc,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = ShoeCardInk.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LaundryVerticalWebpCard(
    drawableRes: Int,
    title: String,
    subtitle: String,
    textColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(216.dp)
            .shadow(
                elevation = if (IsDark) 2.dp else 10.dp,
                shape = CardShape24,
                ambientColor = Color(0x1E263864),
                spotColor = Color(0x1E263864),
            )
            .clip(CardShape24)
            .clickable(onClick = onClick),
    ) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopStart)
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                    lineHeight = 27.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = textColor.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Outlined.NorthEast,
                contentDescription = null,
                tint = textColor.copy(alpha = 0.9f),
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

/**
 * 迷你设备线框图标（用于最近洗护订单与设备列表）。
 */
@Composable
internal fun MiniMachineOrderIcon(
    type: LaundryDeviceType,
    modifier: Modifier = Modifier,
) {
    val accent = when (type) {
        LaundryDeviceType.WASHER -> Color(0xFF2F6BF8)
        LaundryDeviceType.DRYER -> Color(0xFFB77A2A)
        LaundryDeviceType.SHOE_WASHER -> Color(0xFF198967)
    }
    val bg = when (type) {
        LaundryDeviceType.WASHER -> LaundryOrderTintBg
        LaundryDeviceType.DRYER -> DryCardBg
        LaundryDeviceType.SHOE_WASHER -> ShoesCardBg
    }

    Box(
        modifier = modifier
            .size(52.dp)
            .clip(CardShape16)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(28.dp)) {
            val sx = size.width / 128f
            val sy = size.height / 128f
            drawRoundRect(
                color = accent.copy(alpha = 0.14f),
                topLeft = Offset(18f * sx, 12f * sy),
                size = Size(92f * sx, 104f * sy),
                cornerRadius = CornerRadius(18f * sx, 18f * sy),
            )
            drawRoundRect(
                color = accent,
                topLeft = Offset(18f * sx, 12f * sy),
                size = Size(92f * sx, 104f * sy),
                cornerRadius = CornerRadius(18f * sx, 18f * sy),
                style = Stroke(width = 4.5f * sx),
            )
            drawRoundRect(
                color = accent.copy(alpha = 0.45f),
                topLeft = Offset(34f * sx, 25f * sy),
                size = Size(24f * sx, 8f * sy),
                cornerRadius = CornerRadius(4f * sx, 4f * sy),
            )
            drawCircle(
                color = accent.copy(alpha = 0.18f),
                radius = 24f * sx,
                center = Offset(64f * sx, 68f * sy),
            )
            drawCircle(
                color = accent,
                radius = 24f * sx,
                center = Offset(64f * sx, 68f * sy),
                style = Stroke(width = 4.5f * sx),
            )
            when (type) {
                LaundryDeviceType.WASHER -> {
                    val arc = Path().apply {
                        moveTo(54f * sx, 72f * sy)
                        cubicTo(59f * sx, 79f * sy, 69f * sx, 79f * sy, 74f * sx, 72f * sy)
                    }
                    drawPath(arc, accent, style = Stroke(width = 4.5f * sx, cap = StrokeCap.Round))
                }
                LaundryDeviceType.DRYER -> {
                    drawLine(accent, Offset(54f * sx, 58f * sy), Offset(54f * sx, 78f * sy), 4.5f * sx, StrokeCap.Round)
                    drawLine(accent, Offset(64f * sx, 55f * sy), Offset(64f * sx, 81f * sy), 4.5f * sx, StrokeCap.Round)
                    drawLine(accent, Offset(74f * sx, 58f * sy), Offset(74f * sx, 78f * sy), 4.5f * sx, StrokeCap.Round)
                }
                LaundryDeviceType.SHOE_WASHER -> {
                    drawLine(accent, Offset(50f * sx, 72f * sy), Offset(78f * sx, 72f * sy), 4.5f * sx, StrokeCap.Round)
                    drawLine(accent, Offset(56f * sx, 63f * sy), Offset(72f * sx, 63f * sy), 4.5f * sx, StrokeCap.Round)
                }
            }
        }
    }
}

/**
 * 深蓝渐变「扫一扫设备」主按钮。
 */
@Composable
internal fun LaundryScanEntryCard(
    onScanClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (IsDark) 4.dp else 14.dp,
                shape = CardShape24,
                ambientColor = Color(0x300F224D),
                spotColor = Color(0x300F224D),
            )
            .clip(CardShape24)
            .background(Brush.linearGradient(listOf(ScanCardStart, ScanCardEnd)))
            .clickable(onClick = onScanClick)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.Outlined.QrCodeScanner,
                contentDescription = "扫一扫设备",
                modifier = Modifier.size(30.dp),
                tint = Color.White,
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "扫一扫设备",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "识别洗衣、干衣与洗鞋设备",
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
internal fun LaundryRunningOrderCard(
    order: LaundryOrder,
    nowMillis: Long,
    onOpenOrder: () -> Unit,
    onToggleReminder: () -> Unit,
) {
    val tone = laundryTypeTone(order.deviceType)
    val remainingSeconds = order.remainingSecondsAt(nowMillis) ?: 0
    val isOvertime = order.isCountdownEndedAt(nowMillis) || remainingSeconds == 0
    val totalSeconds = (order.durationMinutes.coerceAtLeast(1) * 60).toFloat()
    val progress = if (isOvertime) 0.95f else (1f - remainingSeconds / totalSeconds).coerceIn(0f, 0.99f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (IsDark) 1.dp else 8.dp,
                shape = CardShape22,
                ambientColor = Color(0x14263864),
                spotColor = Color(0x14263864),
            )
            .clip(CardShape22)
            .background(CardWhite)
            .clickable(onClick = onOpenOrder)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MiniMachineOrderIcon(type = order.deviceType)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "${order.deviceType.label} · ${order.modeName}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isOvertime) {
                        if (order.deviceType == LaundryDeviceType.WASHER) {
                            "即将完成 · 预计约 3 分钟后洗好，核对状态中"
                        } else {
                            "即将完成 · 正在核对设备状态"
                        }
                    } else {
                        "剩 ${formatRemainingDuration(remainingSeconds)} · 预计 ${formatShortTime(order.expectedFinishAtMillis)}"
                    },
                    fontSize = 13.sp,
                    color = LaundryOrderTintInk,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onToggleReminder,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = if (order.reminderEnabled) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                    contentDescription = if (order.reminderEnabled) "已开完成提醒" else "未开提醒",
                    tint = if (order.reminderEnabled) tone.glyph else InkGray,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(PillShape10),
            color = LaundryBlueAccent,
            trackColor = LaundryOrderTintBg,
        )
    }
}

internal data class LaundryStatusBadgeStyle(
    val container: Color,
    val content: Color,
)

/**
 * 统一的订单状态配色体系（首页「最近洗护」与「洗护订单」共用）：
 * - 已完成：柔和绿
 * - 进行中：柔和橙
 * - 待付款：柔和珊瑚红
 * - 已支付 / 待使用 / 扣款中：柔和主题蓝
 * - 手动取消 / 系统取消：柔和中性灰
 * - 手动退单 / 系统退单：柔和淡紫
 * - 异常：柔和警示红
 */
@Composable
internal fun laundryOrderStatusStyle(status: LaundryOrderStatus): LaundryStatusBadgeStyle = when (status) {
    LaundryOrderStatus.COMPLETED -> LaundryStatusBadgeStyle(
        container = ServiceTone.Green.container,
        content = ServiceTone.Green.glyph,
    )
    LaundryOrderStatus.RUNNING -> LaundryStatusBadgeStyle(
        container = ServiceTone.Amber.container,
        content = ServiceTone.Amber.glyph,
    )
    LaundryOrderStatus.PENDING_PAY -> LaundryStatusBadgeStyle(
        container = ServiceTone.Coral.container,
        content = ServiceTone.Coral.glyph,
    )
    LaundryOrderStatus.PAID,
    LaundryOrderStatus.PENDING_USE,
    LaundryOrderStatus.DEDUCTING,
    -> LaundryStatusBadgeStyle(
        container = LaundryOrderTintBg,
        content = LaundryOrderTintInk,
    )
    LaundryOrderStatus.MANUAL_CANCELLED,
    LaundryOrderStatus.SYSTEM_CANCELLED,
    -> LaundryStatusBadgeStyle(
        container = if (IsDark) Color(0xFF282C36) else Color(0xFFF1F3F7),
        content = InkMid,
    )
    LaundryOrderStatus.MANUAL_REFUND,
    LaundryOrderStatus.SYSTEM_REFUND,
    -> LaundryStatusBadgeStyle(
        container = if (IsDark) Color(0xFF28213D) else Color(0xFFF1EDFD),
        content = if (IsDark) Color(0xFFBBA6FF) else Color(0xFF6B4EFF),
    )
    LaundryOrderStatus.ABNORMAL -> LaundryStatusBadgeStyle(
        container = MaterialTheme.colorScheme.errorContainer,
        content = MaterialTheme.colorScheme.error,
    )
}

/**
 * 固定宽度的订单状态胶囊：无论状态文字为 2~4 个字（如「异常」「已完成」「手动取消」），
 * 底纹框尺寸完全一致并水平居中对齐。
 */
@Composable
internal fun LaundryOrderStatusBadge(
    status: LaundryOrderStatus,
    modifier: Modifier = Modifier,
) {
    val style = laundryOrderStatusStyle(status)
    Box(
        modifier = modifier
            .width(76.dp)
            .height(28.dp)
            .clip(PillShape14)
            .background(style.container),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = status.label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = style.content,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun LaundryOrderCard(
    order: LaundryOrder,
    nowMillis: Long,
    onClick: () -> Unit,
) {
    val remaining = order.remainingSecondsAt(nowMillis)
    val runningRemaining = remaining?.takeIf { order.status == LaundryOrderStatus.RUNNING }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (IsDark) 1.dp else 8.dp,
                shape = CardShape22,
                ambientColor = Color(0x14263864),
                spotColor = Color(0x14263864),
            )
            .clip(CardShape22)
            .background(CardWhite)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MiniMachineOrderIcon(type = order.deviceType)

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "${order.deviceType.label}订单",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = when {
                    runningRemaining == 0 -> "即将完成 · 核对状态中 · ${order.modeName.ifBlank { order.orderNo }}"
                    runningRemaining != null -> "剩 ${formatRemainingDuration(runningRemaining)} · ${order.modeName.ifBlank { order.orderNo }}"
                    else -> order.orderNo.ifBlank { order.deviceInfo }
                },
                fontSize = 13.sp,
                fontWeight = if (runningRemaining != null) FontWeight.Medium else FontWeight.Normal,
                color = if (runningRemaining != null) ServiceTone.Amber.glyph else InkGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        LaundryOrderStatusBadge(status = order.status)
    }
}

internal enum class LaundryOrderFilter(val label: String) {
    ALL("全部"),
    ACTIVE("进行中"),
    WASHER("洗衣机"),
    DRYER("烘干机"),
    SHOE_WASHER("洗鞋机");

    fun matches(order: LaundryOrder): Boolean = when (this) {
        ALL -> true
        ACTIVE -> order.status.isActive
        WASHER -> order.deviceType == LaundryDeviceType.WASHER
        DRYER -> order.deviceType == LaundryDeviceType.DRYER
        SHOE_WASHER -> order.deviceType == LaundryDeviceType.SHOE_WASHER
    }
}

/**
 * 订单页顶部单行圆角胶囊筛选条（风格对齐快递订单页）。
 */
@Composable
internal fun LaundryOrderFilterBar(
    selected: LaundryOrderFilter,
    activeCount: Int,
    onSelect: (LaundryOrderFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedBg = if (IsDark) LaundryBlueAccent else BrandGreen
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(LaundryOrderFilter.entries, key = { it.name }) { filter ->
            val isSelected = selected == filter
            val text = if (filter == LaundryOrderFilter.ACTIVE && activeCount > 0) {
                "${filter.label} · $activeCount"
            } else {
                filter.label
            }
            Box(
                modifier = Modifier
                    .clip(CapsuleShape)
                    .background(if (isSelected) selectedBg else CardWhite)
                    .clickable { onSelect(filter) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = text,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) Color.White else InkMid,
                    maxLines = 1,
                )
            }
        }
    }
}

internal data class LaundryDropdownOption<T>(
    val value: T,
    val label: String,
)

/**
 * 轻量化胶囊下拉筛选按钮（用于设备页楼栋 / 房间切换）。
 */
@Composable
internal fun <T> LaundryDropdownPill(
    label: String,
    options: List<LaundryDropdownOption<T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val borderColor = if (IsDark) Color(0x26FFFFFF) else Color(0xFFE5EAF2)

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .clip(CapsuleShape)
                .background(CardWhite)
                .border(1.dp, borderColor, CapsuleShape)
                .clickable(enabled = options.isNotEmpty()) { expanded = true }
                .padding(start = 13.dp, end = 9.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 112.dp),
            )
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = "展开选择",
                tint = InkMid,
                modifier = Modifier.size(17.dp),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = CardWhite,
            shape = CardShape16,
        ) {
            options.forEach { option ->
                val isSelected = option.value == selectedValue
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.label,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) LaundryBlueAccent else InkDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = LaundryBlueAccent,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    } else null,
                    onClick = {
                        expanded = false
                        if (!isSelected) onSelect(option.value)
                    },
                )
            }
        }
    }
}

/**
 * 动态洗护机舱图示：
 * - 空闲（IDLE）：敞开向右的立体舱门 + 柔和呼吸光 + 绿色就绪指示灯；
 * - 使用中（RUNNING）：紧闭舱门 + 按品类区分的动态运行画面（洗衣旋转水流气泡 / 烘干上升暖波 / 洗鞋泡沫律动）+ 橙色工作灯；
 * - 清洁中（CLEANING）：紧闭舱门 + 蓝色自洁水波动画；
 * - 离线/故障/停用（OFFLINE/FAULT/DISABLED）：低饱和度灰暗机身 + 静止关闭态（不耗电）。
 */
@Composable
internal fun AnimatedLaundryMachineIllustration(
    type: LaundryDeviceType,
    status: LaundryDeviceStatus,
    modifier: Modifier = Modifier,
) {
    val isAvailable = status == LaundryDeviceStatus.IDLE
    val isRunning = status == LaundryDeviceStatus.RUNNING
    val isCleaning = status == LaundryDeviceStatus.CLEANING
    val isInactive = !isAvailable && !isRunning && !isCleaning

    val shouldAnimate = isAvailable || isRunning || isCleaning
    val phase = if (shouldAnimate) {
        val transition = rememberInfiniteTransition(label = "machine_phase")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when {
                        isRunning -> 2200
                        isCleaning -> 2600
                        else -> 2800
                    },
                    easing = if (isAvailable) FastOutSlowInEasing else LinearEasing,
                ),
                repeatMode = if (isAvailable) RepeatMode.Reverse else RepeatMode.Restart,
            ),
            label = "phase",
        )
        p
    } else {
        0f
    }

    val accent = when {
        isInactive -> if (IsDark) Color(0xFF6B7280) else Color(0xFF94A3B8)
        isCleaning -> Color(0xFF2F7BFF)
        type == LaundryDeviceType.WASHER -> Color(0xFF2E6CFF)
        type == LaundryDeviceType.DRYER -> Color(0xFFD9821E)
        else -> Color(0xFF17926E)
    }
    val bodyFill = when {
        isInactive -> if (IsDark) Color(0xFF252831) else Color(0xFFF3F5F8)
        IsDark -> Color(0xFF202531)
        else -> Color(0xFFFAFBFD)
    }
    val topBarFill = when {
        isInactive -> if (IsDark) Color(0xFF2E323D) else Color(0xFFE7EBF1)
        else -> accent.copy(alpha = if (IsDark) 0.22f else 0.12f)
    }
    val statusLedColor = when (status) {
        LaundryDeviceStatus.IDLE -> Color(0xFF1FBF75)
        LaundryDeviceStatus.RUNNING -> Color(0xFFF59E0B)
        LaundryDeviceStatus.CLEANING -> Color(0xFF3B82F6)
        LaundryDeviceStatus.FAULT -> Color(0xFFEF4444)
        else -> Color(0xFF9CA3AF)
    }
    val darkTheme = IsDark

    Canvas(
        modifier = modifier
            .size(86.dp)
            .alpha(if (isInactive) 0.68f else 1f),
    ) {
        val sx = size.width / 120f
        val sy = size.height / 120f

        // 机身底部投影
        drawOval(
            color = accent.copy(alpha = if (isInactive) 0.08f else 0.14f),
            topLeft = Offset(18f * sx, 104f * sy),
            size = Size(72f * sx, 10f * sy),
        )

        // 空闲态：机舱背后的柔和呼吸光环
        if (isAvailable) {
            val haloAlpha = 0.08f + 0.12f * phase
            val haloRadius = (31f + 4f * phase) * sx
            drawCircle(
                color = accent.copy(alpha = haloAlpha),
                radius = haloRadius,
                center = Offset(54f * sx, 68f * sy),
            )
        }

        // 机脚
        drawRoundRect(
            color = accent.copy(alpha = 0.55f),
            topLeft = Offset(24f * sx, 99f * sy),
            size = Size(12f * sx, 7f * sy),
            cornerRadius = CornerRadius(3f * sx, 3f * sy),
        )
        drawRoundRect(
            color = accent.copy(alpha = 0.55f),
            topLeft = Offset(72f * sx, 99f * sy),
            size = Size(12f * sx, 7f * sy),
            cornerRadius = CornerRadius(3f * sx, 3f * sy),
        )

        // 主机身（略偏左以给右侧敞开的舱门留出立体空间）
        val bodyLeft = 14f * sx
        val bodyTop = 10f * sy
        val bodyWidth = 80f * sx
        val bodyHeight = 92f * sy
        val bodyRadius = 15f * sx

        drawRoundRect(
            color = bodyFill,
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyWidth, bodyHeight),
            cornerRadius = CornerRadius(bodyRadius, bodyRadius),
        )
        // 顶部控制面板区
        drawRoundRect(
            color = topBarFill,
            topLeft = Offset(bodyLeft + 3f * sx, bodyTop + 3f * sy),
            size = Size(bodyWidth - 6f * sx, 20f * sy),
            cornerRadius = CornerRadius(12f * sx, 12f * sy),
        )
        // 机身外描边
        drawRoundRect(
            color = accent.copy(alpha = if (isInactive) 0.45f else 0.85f),
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyWidth, bodyHeight),
            cornerRadius = CornerRadius(bodyRadius, bodyRadius),
            style = Stroke(width = 2.6f * sx),
        )
        // 顶部面板分割线
        drawLine(
            color = accent.copy(alpha = 0.28f),
            start = Offset(bodyLeft + 4f * sx, bodyTop + 24f * sy),
            end = Offset(bodyLeft + bodyWidth - 4f * sx, bodyTop + 24f * sy),
            strokeWidth = 1.6f * sx,
        )
        // 左侧洗涤剂盒槽
        drawRoundRect(
            color = accent.copy(alpha = 0.36f),
            topLeft = Offset(bodyLeft + 11f * sx, bodyTop + 9f * sy),
            size = Size(24f * sx, 7f * sy),
            cornerRadius = CornerRadius(3.5f * sx, 3.5f * sy),
        )
        // 旋钮与状态指示灯
        drawCircle(
            color = accent.copy(alpha = 0.6f),
            radius = 4.6f * sx,
            center = Offset(bodyLeft + bodyWidth - 22f * sx, bodyTop + 12.5f * sy),
        )
        val ledAlpha = if (isAvailable || isRunning || isCleaning) 0.7f + 0.3f * sin(phase * PI.toFloat()) else 0.75f
        drawCircle(
            color = statusLedColor.copy(alpha = ledAlpha.coerceIn(0.45f, 1f)),
            radius = 3.2f * sx,
            center = Offset(bodyLeft + bodyWidth - 11f * sx, bodyTop + 12.5f * sy),
        )

        // 滚筒圆心与半径
        val drumCenter = Offset(bodyLeft + bodyWidth / 2f, bodyTop + 58f * sy)
        val drumOuterR = 25f * sx
        val drumInnerR = 19.5f * sx

        if (isAvailable) {
            // 空闲态：敞开的机舱口 + 深邃清爽内筒 + 向右打开的立体透视舱门
            drawCircle(
                color = accent.copy(alpha = if (darkTheme) 0.24f else 0.14f),
                radius = drumOuterR,
                center = drumCenter,
            )
            drawCircle(
                color = if (darkTheme) Color(0xFF151923) else Color(0xFFEAF2FF).copy(alpha = 0.9f),
                radius = drumInnerR,
                center = drumCenter,
            )
            // 内筒柔和金属弧光
            drawArc(
                color = accent.copy(alpha = 0.22f + 0.16f * phase),
                startAngle = 210f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(drumCenter.x - 13f * sx, drumCenter.y - 13f * sy),
                size = Size(26f * sx, 26f * sy),
                style = Stroke(width = 2.6f * sx, cap = StrokeCap.Round),
            )
            // 内筒底部浅阴影（增强开口纵深感）
            drawArc(
                color = accent.copy(alpha = 0.18f),
                startAngle = 25f,
                sweepAngle = 130f,
                useCenter = false,
                topLeft = Offset(drumCenter.x - 14f * sx, drumCenter.y - 14f * sy),
                size = Size(28f * sx, 28f * sy),
                style = Stroke(width = 3f * sx, cap = StrokeCap.Round),
            )
            // 舱口外圈
            drawCircle(
                color = accent.copy(alpha = 0.85f),
                radius = drumOuterR,
                center = drumCenter,
                style = Stroke(width = 2.6f * sx),
            )

            // 铰链（右侧边缘）
            val hingeX = drumCenter.x + drumOuterR - 1.5f * sx
            drawRoundRect(
                color = accent,
                topLeft = Offset(hingeX - 2f * sx, drumCenter.y - 8f * sy),
                size = Size(4.5f * sx, 16f * sy),
                cornerRadius = CornerRadius(2f * sx, 2f * sy),
            )

            // 向右敞开的立体椭圆玻璃门（随呼吸微幅摆动 1.5px 增添灵动感）
            val doorSwing = 1.6f * phase * sx
            val doorLeft = hingeX + 1.5f * sx
            val doorWidth = 22f * sx + doorSwing
            val doorHeight = 47f * sy
            val doorTop = drumCenter.y - doorHeight / 2f

            // 门板半透明玻璃底
            drawOval(
                color = if (darkTheme) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.92f),
                topLeft = Offset(doorLeft, doorTop),
                size = Size(doorWidth, doorHeight),
            )
            // 玻璃内圈反光
            drawOval(
                color = accent.copy(alpha = 0.16f),
                topLeft = Offset(doorLeft + 4f * sx, doorTop + 5f * sy),
                size = Size((doorWidth - 8f * sx).coerceAtLeast(4f), doorHeight - 10f * sy),
            )
            // 门框立体描边
            drawOval(
                color = accent,
                topLeft = Offset(doorLeft, doorTop),
                size = Size(doorWidth, doorHeight),
                style = Stroke(width = 2.8f * sx),
            )
            // 门把手高光
            drawLine(
                color = accent,
                start = Offset(doorLeft + doorWidth - 5.5f * sx, drumCenter.y - 7f * sy),
                end = Offset(doorLeft + doorWidth - 5.5f * sx, drumCenter.y + 7f * sy),
                strokeWidth = 2.4f * sx,
                cap = StrokeCap.Round,
            )
        } else {
            // 关闭态（使用中 / 清洁中 / 离线 / 故障 / 停用）
            drawCircle(
                color = accent.copy(alpha = if (isInactive) 0.12f else 0.18f),
                radius = drumOuterR,
                center = drumCenter,
            )
            val innerClip = Path().apply {
                addOval(
                    androidx.compose.ui.geometry.Rect(
                        left = drumCenter.x - drumInnerR,
                        top = drumCenter.y - drumInnerR,
                        right = drumCenter.x + drumInnerR,
                        bottom = drumCenter.y + drumInnerR,
                    ),
                )
            }
            drawCircle(
                color = if (darkTheme) Color(0xFF171C28) else Color.White,
                radius = drumInnerR,
                center = drumCenter,
            )

            clipPath(innerClip) {
                when {
                    isCleaning -> drawCleaningWave(drumCenter, drumInnerR, accent, phase, sx)
                    isRunning -> when (type) {
                        LaundryDeviceType.WASHER -> drawRunningWasher(drumCenter, drumInnerR, accent, phase, sx)
                        LaundryDeviceType.DRYER -> drawRunningDryer(drumCenter, drumInnerR, accent, phase, sx)
                        LaundryDeviceType.SHOE_WASHER -> drawRunningShoeWasher(drumCenter, drumInnerR, accent, phase, sx)
                    }
                    else -> {
                        // 离线 / 故障 / 停用：静置斜线标记
                        drawLine(
                            color = accent.copy(alpha = 0.5f),
                            start = Offset(drumCenter.x - 9f * sx, drumCenter.y + 9f * sy),
                            end = Offset(drumCenter.x + 9f * sx, drumCenter.y - 9f * sy),
                            strokeWidth = 2.6f * sx,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }

            // 玻璃门反光弧
            drawArc(
                color = Color.White.copy(alpha = if (darkTheme) 0.22f else 0.7f),
                startAngle = 212f,
                sweepAngle = 52f,
                useCenter = false,
                topLeft = Offset(drumCenter.x - 14.5f * sx, drumCenter.y - 14.5f * sy),
                size = Size(29f * sx, 29f * sy),
                style = Stroke(width = 2.4f * sx, cap = StrokeCap.Round),
            )
            // 闭合门框外环 + 内环
            drawCircle(
                color = accent.copy(alpha = if (isInactive) 0.55f else 0.92f),
                radius = drumOuterR,
                center = drumCenter,
                style = Stroke(width = 3f * sx),
            )
            drawCircle(
                color = accent.copy(alpha = if (isInactive) 0.25f else 0.4f),
                radius = drumInnerR,
                center = drumCenter,
                style = Stroke(width = 1.4f * sx),
            )
            // 右侧闭合门锁把手
            drawRoundRect(
                color = accent.copy(alpha = if (isInactive) 0.5f else 0.92f),
                topLeft = Offset(drumCenter.x + drumOuterR - 5.5f * sx, drumCenter.y - 7.5f * sy),
                size = Size(5f * sx, 15f * sy),
                cornerRadius = CornerRadius(2.5f * sx, 2.5f * sy),
            )
        }
    }
}

private fun DrawScope.drawRunningWasher(
    center: Offset,
    radius: Float,
    accent: Color,
    phase: Float,
    sx: Float,
) {
    val angleRad = phase * 2f * PI.toFloat()
    // 旋转滚筒叶片
    rotate(degrees = phase * 360f, pivot = center) {
        for (i in 0 until 3) {
            val a = i * 120f * (PI.toFloat() / 180f)
            drawLine(
                color = accent.copy(alpha = 0.22f),
                start = center,
                end = Offset(center.x + cos(a) * radius * 0.85f, center.y + sin(a) * radius * 0.85f),
                strokeWidth = 3f * sx,
                cap = StrokeCap.Round,
            )
        }
    }
    // 律动水波
    val waveY = center.y + 3f * sx
    val wavePath = Path().apply {
        moveTo(center.x - radius, waveY + sin(angleRad) * 3.5f * sx)
        cubicTo(
            center.x - radius * 0.35f,
            waveY - cos(angleRad) * 6f * sx,
            center.x + radius * 0.35f,
            waveY + cos(angleRad) * 6f * sx,
            center.x + radius,
            waveY - sin(angleRad) * 3.5f * sx,
        )
        lineTo(center.x + radius, center.y + radius)
        lineTo(center.x - radius, center.y + radius)
        close()
    }
    drawPath(wavePath, color = accent.copy(alpha = 0.34f))
    // 漂浮气泡
    val b1y = center.y + 8f * sx - ((phase * 18f) % 18f) * sx
    val b2y = center.y + 10f * sx - (((phase + 0.5f) * 18f) % 18f) * sx
    drawCircle(Color.White.copy(alpha = 0.85f), 2.2f * sx, Offset(center.x - 6f * sx, b1y))
    drawCircle(Color.White.copy(alpha = 0.7f), 1.8f * sx, Offset(center.x + 6f * sx, b2y))
}

private fun DrawScope.drawRunningDryer(
    center: Offset,
    radius: Float,
    accent: Color,
    phase: Float,
    sx: Float,
) {
    // 温暖底色脉动
    val pulse = 0.16f + 0.1f * sin(phase * 2f * PI.toFloat())
    drawCircle(color = accent.copy(alpha = pulse), radius = radius, center = center)
    // 三条上升暖风波纹
    for (i in -1..1) {
        val x = center.x + i * 7.5f * sx
        val offset = ((phase + (i + 1) * 0.25f) % 1f)
        val topY = center.y + 8f * sx - offset * 16f * sx
        val alpha = sin(offset * PI.toFloat()).coerceIn(0f, 1f) * 0.85f
        val heatPath = Path().apply {
            moveTo(x, topY + 9f * sx)
            cubicTo(
                x - 2.6f * sx,
                topY + 6f * sx,
                x + 2.6f * sx,
                topY + 3f * sx,
                x,
                topY,
            )
        }
        drawPath(
            path = heatPath,
            color = accent.copy(alpha = alpha),
            style = Stroke(width = 2.4f * sx, cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawRunningShoeWasher(
    center: Offset,
    radius: Float,
    accent: Color,
    phase: Float,
    sx: Float,
) {
    val angleRad = phase * 2f * PI.toFloat()
    // 底部清绿泡沫水波
    val waveY = center.y + 5f * sx
    val wavePath = Path().apply {
        moveTo(center.x - radius, waveY + sin(angleRad) * 3f * sx)
        cubicTo(
            center.x - radius * 0.3f,
            waveY - cos(angleRad) * 5f * sx,
            center.x + radius * 0.3f,
            waveY + cos(angleRad) * 5f * sx,
            center.x + radius,
            waveY - sin(angleRad) * 3f * sx,
        )
        lineTo(center.x + radius, center.y + radius)
        lineTo(center.x - radius, center.y + radius)
        close()
    }
    drawPath(wavePath, color = accent.copy(alpha = 0.34f))
    // 轻盈晃动的鞋履剪影
    val bobY = sin(angleRad) * 2.5f * sx
    rotate(degrees = sin(angleRad) * 8f, pivot = Offset(center.x, center.y + bobY)) {
        val shoe = Path().apply {
            moveTo(center.x - 10f * sx, center.y + 3f * sx + bobY)
            lineTo(center.x + 10f * sx, center.y + 3f * sx + bobY)
            lineTo(center.x + 10f * sx, center.y - 1f * sx + bobY)
            lineTo(center.x + 3f * sx, center.y - 3f * sx + bobY)
            lineTo(center.x - 2f * sx, center.y - 7f * sx + bobY)
            lineTo(center.x - 9f * sx, center.y - 4f * sx + bobY)
            close()
        }
        drawPath(shoe, color = accent.copy(alpha = 0.85f))
    }
    // 气泡
    drawCircle(Color.White.copy(alpha = 0.85f), 2f * sx, Offset(center.x + 7f * sx, center.y - 7f * sx + cos(angleRad) * 2f * sx))
}

private fun DrawScope.drawCleaningWave(
    center: Offset,
    radius: Float,
    accent: Color,
    phase: Float,
    sx: Float,
) {
    val angleRad = phase * 2f * PI.toFloat()
    val waveY = center.y + 2f * sx
    val wavePath = Path().apply {
        moveTo(center.x - radius, waveY + sin(angleRad) * 4f * sx)
        cubicTo(
            center.x - radius * 0.3f,
            waveY + cos(angleRad) * 5.5f * sx,
            center.x + radius * 0.3f,
            waveY - cos(angleRad) * 5.5f * sx,
            center.x + radius,
            waveY - sin(angleRad) * 4f * sx,
        )
        lineTo(center.x + radius, center.y + radius)
        lineTo(center.x - radius, center.y + radius)
        close()
    }
    drawPath(wavePath, color = accent.copy(alpha = 0.32f))
    drawCircle(accent.copy(alpha = 0.65f), 2f * sx, Offset(center.x - 5f * sx, center.y - 6f * sx + sin(angleRad) * 2f * sx))
    drawCircle(accent.copy(alpha = 0.55f), 1.6f * sx, Offset(center.x + 5f * sx, center.y - 8f * sx + cos(angleRad) * 2f * sx))
}

/**
 * 双列网格设备卡片：顶部状态标签 + 中央动态机舱图示 + 底部设备名与位置。
 */
@Composable
internal fun LaundryDeviceGridCard(
    device: LaundryDevice,
    nowMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val effectiveStatus = device.effectiveStatusAt(nowMillis)
    val remainingSeconds = if (effectiveStatus == LaundryDeviceStatus.RUNNING) {
        device.remainingSecondsAt(nowMillis)
    } else null

    val (statusContainer, statusInk, dotColor) = when (effectiveStatus) {
        LaundryDeviceStatus.IDLE -> Triple(ServiceTone.Green.container, ServiceTone.Green.glyph, Color(0xFF1FBF75))
        LaundryDeviceStatus.RUNNING -> Triple(ServiceTone.Amber.container, ServiceTone.Amber.glyph, Color(0xFFF59E0B))
        LaundryDeviceStatus.CLEANING -> Triple(ServiceTone.Blue.container, ServiceTone.Blue.glyph, Color(0xFF3B82F6))
        LaundryDeviceStatus.FAULT -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.error,
        )
        LaundryDeviceStatus.OFFLINE,
        LaundryDeviceStatus.DISABLED,
        LaundryDeviceStatus.UNKNOWN,
        -> Triple(
            if (IsDark) Color(0xFF282C36) else Color(0xFFF1F3F7),
            InkMid,
            InkGray,
        )
    }

    val statusText = when {
        remainingSeconds != null && remainingSeconds > 0 -> "剩 ${formatRemainingDuration(remainingSeconds)}"
        else -> effectiveStatus.label
    }
    val locationCaption = listOf(device.floorName, device.location)
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" · ")
        .ifBlank { device.storeName.ifBlank { "设备 #${device.deviceId.takeLast(4)}" } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (IsDark) 1.dp else 7.dp,
                shape = CardShape20,
                ambientColor = Color(0x14263864),
                spotColor = Color(0x14263864),
            )
            .clip(CardShape20)
            .background(CardWhite)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 顶部状态胶囊 + 仅扫码提示
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .clip(CapsuleShape)
                    .background(statusContainer)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(5.5.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Text(
                    text = statusText,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (effectiveStatus == LaundryDeviceStatus.IDLE && !device.canSelectFromList) {
                Text(
                    text = "扫码",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = InkGray,
                    maxLines = 1,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // 动态机舱图示
        AnimatedLaundryMachineIllustration(
            type = device.type,
            status = effectiveStatus,
            modifier = Modifier.size(76.dp),
        )

        Spacer(Modifier.height(8.dp))

        // 设备名称与位置
        Text(
            text = device.name,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (effectiveStatus == LaundryDeviceStatus.IDLE || effectiveStatus == LaundryDeviceStatus.RUNNING) InkDark else InkMid,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = locationCaption,
            fontSize = 10.5.sp,
            color = InkGray,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun LaundryOrderDetailCard(
    order: LaundryOrder,
    nowMillis: Long,
) {
    val remaining = order.remainingSecondsAt(nowMillis)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (IsDark) 1.dp else 8.dp,
                shape = CardShape22,
                ambientColor = Color(0x14263864),
                spotColor = Color(0x14263864),
            )
            .clip(CardShape22)
            .background(CardWhite)
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Text(
            text = "订单明细",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = InkDark,
        )
        HorizontalDivider(color = Hairline)
        OrderFieldRow("设备信息", order.deviceInfo)
        if (order.deviceCode.isNotBlank()) {
            OrderFieldRow("设备编号", order.deviceCode)
        }
        OrderFieldRow(order.deviceType.modeFieldLabel, order.modeName)
        OrderFieldRow("订单号", order.orderNo)
        OrderFieldRow("下单时间", formatDateTime(order.createdAtMillis))
        if (order.paidAtMillis != null) {
            OrderFieldRow("付款时间", formatDateTime(order.paidAtMillis))
        }
        if (order.status == LaundryOrderStatus.RUNNING && remaining != null) {
            OrderFieldRow(
                "剩余时间",
                if (remaining == 0) "即将完成（核对状态中）" else formatRemainingDuration(remaining),
                highlight = true,
            )
            OrderFieldRow("预计完成", formatDateTime(order.expectedFinishAtMillis))
        } else if (order.finishedAtMillis != null) {
            OrderFieldRow("完成时间", formatDateTime(order.finishedAtMillis))
        }
        if (order.phoneMasked.isNotBlank()) {
            OrderFieldRow("手机号", order.phoneMasked)
        }
        OrderFieldRow("服务提供", order.serviceProviderName)
        HorizontalDivider(color = Hairline)
        OrderFieldRow("订单原价", formatCents(order.originalPriceCents))
        if (order.couponDiscountCents > 0) {
            OrderFieldRow("优惠抵扣", "-${formatCents(order.couponDiscountCents)}")
        }
        if (order.status == LaundryOrderStatus.PENDING_PAY && order.pendingAmountCents > 0) {
            OrderFieldRow("应付金额", formatCents(order.pendingAmountCents), highlight = true)
        } else {
            OrderFieldRow("实付金额", formatCents(order.actualPayCents), highlight = true)
        }
        if (order.paymentMethod.isNotBlank()) {
            OrderFieldRow("支付方式", order.paymentMethod)
        }
    }
}

@Composable
private fun OrderFieldRow(
    label: String,
    value: String,
    highlight: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = InkGray,
            modifier = Modifier.width(76.dp),
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
            color = if (highlight) LaundryBlueAccent else InkDark,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun VerifyCodeDialog(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("输入设备屏幕验证码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "请查看洗衣设备实体屏幕显示的验证码并输入核对，确认操作的是面前的机器。",
                    fontSize = 13.sp,
                    color = InkMid,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.take(12) },
                    label = { Text("设备验证码") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(input) }, enabled = input.isNotBlank()) {
                Text("核对")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
