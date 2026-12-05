package com.fengkao.timetable.ui.laundry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DryCleaning
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.Hairline
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.fengkao.timetable.ui.water.ServiceTone
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CardShape24 = RoundedRectangle(24.dp, RoundedCornerStyle.Continuous)
private val CardShape22 = RoundedRectangle(22.dp, RoundedCornerStyle.Continuous)
private val CardShape20 = RoundedRectangle(20.dp, RoundedCornerStyle.Continuous)
private val CardShape16 = RoundedRectangle(16.dp, RoundedCornerStyle.Continuous)
private val PillShape14 = RoundedRectangle(14.dp, RoundedCornerStyle.Continuous)
private val PillShape10 = RoundedRectangle(10.dp, RoundedCornerStyle.Continuous)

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

    val washerDesc = washerRunning?.remainingSecondsAt(nowMillis)?.let { "运行中 · 剩 ${formatRemainingDuration(it)}" }
        ?: "轻松洗，放心穿"
    val dryerDesc = dryerRunning?.remainingSecondsAt(nowMillis)?.let { "运行中 · 剩 ${formatRemainingDuration(it)}" }
        ?: "温暖，刚刚好"
    val shoeDesc = shoeRunning?.remainingSecondsAt(nowMillis)?.let { "运行中 · 剩 ${formatRemainingDuration(it)}" }
        ?: "鞋履焕新，轻松出发"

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
    val totalSeconds = (order.durationMinutes.coerceAtLeast(1) * 60).toFloat()
    val progress = (1f - remainingSeconds / totalSeconds).coerceIn(0f, 1f)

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
                    text = "剩 ${formatRemainingDuration(remainingSeconds)} · 预计 ${formatShortTime(order.expectedFinishAtMillis)}",
                    fontSize = 13.sp,
                    color = LaundryOrderTintInk,
                    fontWeight = FontWeight.Medium,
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

@Composable
internal fun LaundryOrderCard(
    order: LaundryOrder,
    nowMillis: Long,
    onClick: () -> Unit,
) {
    val remaining = order.remainingSecondsAt(nowMillis)
    val statusBadge = when {
        order.status == LaundryOrderStatus.RUNNING && remaining != null ->
            "剩 ${formatRemainingDuration(remaining)}"
        else -> order.status.label
    }
    val (badgeBg, badgeFg) = when (order.status) {
        LaundryOrderStatus.PENDING_PAY -> ServiceTone.Coral.container to ServiceTone.Coral.glyph
        LaundryOrderStatus.RUNNING -> ServiceTone.Amber.container to ServiceTone.Amber.glyph
        else -> LaundryOrderTintBg to LaundryOrderTintInk
    }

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
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = order.orderNo.ifBlank { order.deviceInfo },
                fontSize = 13.sp,
                color = InkGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(
            modifier = Modifier
                .clip(PillShape14)
                .background(badgeBg)
                .padding(horizontal = 13.dp, vertical = 7.dp),
        ) {
            Text(
                text = statusBadge,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = badgeFg,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun LaundryTypeFilterRow(
    selectedType: LaundryDeviceType?,
    onSelect: (LaundryDeviceType?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selectedType == null,
            onClick = { onSelect(null) },
            label = { Text("全部", fontSize = 12.sp) },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = LaundryOrderTintBg,
                selectedLabelColor = LaundryOrderTintInk,
            ),
        )
        LaundryDeviceType.entries.forEach { type ->
            val tone = laundryTypeTone(type)
            FilterChip(
                selected = selectedType == type,
                onClick = { onSelect(type) },
                label = { Text(type.label, fontSize = 12.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = laundryTypeIcon(type),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = tone.container,
                    selectedLabelColor = tone.glyph,
                    selectedLeadingIconColor = tone.glyph,
                ),
            )
        }
    }
}

@Composable
internal fun LaundryDeviceCard(
    device: LaundryDevice,
    nowMillis: Long,
    onClick: () -> Unit,
) {
    val tone = laundryTypeTone(device.type)
    val effectiveStatus = device.effectiveStatusAt(nowMillis)
    val remainingSeconds = if (effectiveStatus == LaundryDeviceStatus.RUNNING) {
        device.remainingSecondsAt(nowMillis)
    } else null

    val (statusContainer, statusInk) = when (effectiveStatus) {
        LaundryDeviceStatus.IDLE -> ServiceTone.Green.container to ServiceTone.Green.glyph
        LaundryDeviceStatus.RUNNING -> ServiceTone.Amber.container to ServiceTone.Amber.glyph
        LaundryDeviceStatus.CLEANING -> ServiceTone.Blue.container to ServiceTone.Blue.glyph
        LaundryDeviceStatus.FAULT, LaundryDeviceStatus.OFFLINE, LaundryDeviceStatus.DISABLED ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
        LaundryDeviceStatus.UNKNOWN -> tone.container to tone.glyph
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape16)
            .background(CardWhite)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MiniMachineOrderIcon(type = device.type, modifier = Modifier.size(46.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = device.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                LaundryPill(
                    text = if (remainingSeconds != null && remainingSeconds > 0) {
                        "剩 ${formatRemainingDuration(remainingSeconds)}"
                    } else {
                        effectiveStatus.label
                    },
                    containerColor = statusContainer,
                    contentColor = statusInk,
                )
            }
            Text(
                text = listOf(device.floorName, device.location)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" · ")
                    .ifBlank { "设备 ID ${device.deviceId}" },
                fontSize = 12.sp,
                color = InkMid,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (effectiveStatus == LaundryDeviceStatus.IDLE && !device.canSelectFromList) {
                Text(
                    text = "仅支持现场扫码使用",
                    fontSize = 11.sp,
                    color = InkGray,
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = InkGray,
            modifier = Modifier.size(18.dp),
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
            .clip(CardShape20)
            .background(CardWhite)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "订单信息",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = InkDark,
        )
        HorizontalDivider(color = Hairline)
        OrderFieldRow("订单状态", order.status.label, highlight = true)
        OrderFieldRow("服务提供", order.serviceProviderName)
        OrderFieldRow("订单号", order.orderNo)
        if (order.phoneMasked.isNotBlank()) {
            OrderFieldRow("手机号", order.phoneMasked)
        }
        OrderFieldRow("设备信息", order.deviceInfo)
        if (order.deviceCode.isNotBlank()) {
            OrderFieldRow("设备编号", order.deviceCode)
        }
        OrderFieldRow(order.deviceType.modeFieldLabel, order.modeName)
        OrderFieldRow("消费时间", formatDateTime(order.createdAtMillis))
        if (order.paidAtMillis != null) {
            OrderFieldRow("付款时间", formatDateTime(order.paidAtMillis))
        }
        if (order.status == LaundryOrderStatus.RUNNING && remaining != null) {
            OrderFieldRow("剩余时间", formatRemainingDuration(remaining), highlight = true)
            OrderFieldRow("预计完成", formatDateTime(order.expectedFinishAtMillis))
        } else if (order.finishedAtMillis != null) {
            OrderFieldRow("完成时间", formatDateTime(order.finishedAtMillis))
        }
        HorizontalDivider(color = Hairline)
        OrderFieldRow("价格", formatCents(order.originalPriceCents))
        if (order.couponDiscountCents > 0) {
            OrderFieldRow("代金券抵扣", "-${formatCents(order.couponDiscountCents)}")
        }
        if (order.status == LaundryOrderStatus.PENDING_PAY && order.pendingAmountCents > 0) {
            OrderFieldRow("待付金额", formatCents(order.pendingAmountCents), highlight = true)
        } else {
            OrderFieldRow("实付", formatCents(order.actualPayCents), highlight = true)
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
            text = "$label：",
            fontSize = 13.sp,
            color = InkGray,
            modifier = Modifier.width(88.dp),
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
            color = if (highlight) LaundryBlueAccent else InkDark,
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
