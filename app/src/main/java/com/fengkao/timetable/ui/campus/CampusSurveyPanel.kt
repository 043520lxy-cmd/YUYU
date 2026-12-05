package com.fengkao.timetable.ui.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fengkao.timetable.data.campus.CampusLocationSnapshot
import com.fengkao.timetable.data.campus.SurveyPathType
import com.fengkao.timetable.data.campus.SurveyPoiKind
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle

/**
 * Debug 专属实地踩点底部浮条（单手友好）：
 * - 实时显示 GPS 精度（绿/琥珀/红）
 * - 支持一键录路（步道 / 台阶步道 / 隐形穿行 / 支路）、手动打拐点、标商铺与导出 GeoJSON
 */
@Composable
fun CampusSurveyToolbar(
    survey: SurveyUiState,
    locationSnapshot: CampusLocationSnapshot?,
    onStartRecording: (SurveyPathType) -> Unit,
    onAddManualVertex: () -> Unit,
    onFinishRecording: () -> Unit,
    onCancelRecording: () -> Unit,
    onOpenPoiDialog: () -> Unit,
    onOpenExportDialog: () -> Unit,
    onClosePanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedPathType by remember { mutableStateOf(SurveyPathType.Footway) }
    val bg = if (IsDark) Color(0xF01C222E) else Color(0xF5FFFFFF)
    val rim = if (IsDark) Color.White.copy(alpha = 0.16f) else Color(0x221A2B45)
    val shape = RoundedCornerShape(22.dp)

    val (accColor, accLabel) = when {
        locationSnapshot == null -> Color(0xFF94A3B8) to "等待 GPS 信号"
        locationSnapshot.simulated -> Color(0xFF7B5CFF) to "模拟定位（可测试）"
        locationSnapshot.accuracyMeters <= 10f -> Color(0xFF10B981) to "GPS ±${locationSnapshot.accuracyMeters.toInt()}m · 优"
        locationSnapshot.accuracyMeters <= 22f -> Color(0xFFF59E0B) to "GPS ±${locationSnapshot.accuracyMeters.toInt()}m · 中"
        else -> Color(0xFFEF4444) to "GPS ±${locationSnapshot.accuracyMeters.toInt()}m · 偏弱"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, rim, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶行：GPS 精度 + 已采集条目入口 + 关闭
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accColor),
                )
                Text(
                    text = "踩点工具 · $accLabel",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(BrandGreen.copy(alpha = if (IsDark) 0.25f else 0.12f))
                        .clickable(onClick = onOpenExportDialog)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileDownload,
                        contentDescription = null,
                        tint = BrandGreen,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "已采 ${survey.totalCount} 条",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = BrandGreen,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClosePanel),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "收起",
                        tint = InkMid,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (survey.isRecording) {
            // 正在录制路径状态
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedRectangle(12.dp, RoundedCornerStyle.Continuous))
                    .background(Color(0xFFFF5722).copy(alpha = if (IsDark) 0.20f else 0.10f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.FiberManualRecord,
                    contentDescription = null,
                    tint = Color(0xFFFF5722),
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "正在录制「${survey.recordingType?.label}」· 已采集 ${survey.activePoints.size} 个点",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionPillButton(
                    label = "打拐点",
                    icon = Icons.Outlined.Flag,
                    container = Color(0xFFF59E0B),
                    contentColor = Color.White,
                    onClick = onAddManualVertex,
                    modifier = Modifier.weight(1f),
                )
                ActionPillButton(
                    label = "完成保存",
                    icon = Icons.Outlined.Stop,
                    container = Color(0xFF10B981),
                    contentColor = Color.White,
                    onClick = onFinishRecording,
                    modifier = Modifier.weight(1.1f),
                )
                ActionPillButton(
                    label = "取消",
                    icon = Icons.Outlined.Close,
                    container = if (IsDark) Color(0xFF2B3240) else Color(0xFFE5E9F0),
                    contentColor = InkDark,
                    onClick = onCancelRecording,
                    modifier = Modifier.weight(0.75f),
                )
            }
        } else {
            // 选择路线类型胶囊
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SurveyPathType.entries.forEach { type ->
                    val selected = selectedPathType == type
                    Box(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(
                                if (selected) BrandGreen
                                else if (IsDark) Color(0xFF283040) else Color(0xFFEDF1F7)
                            )
                            .clickable { selectedPathType = type }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = type.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Color.White else InkMid,
                        )
                    }
                }
            }

            // 两个高频主操作：开始录路 / 标记商铺点位
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ActionPillButton(
                    label = "录制${selectedPathType.label}",
                    icon = Icons.Outlined.Route,
                    container = BrandGreen,
                    contentColor = Color.White,
                    onClick = { onStartRecording(selectedPathType) },
                    modifier = Modifier.weight(1f),
                )
                ActionPillButton(
                    label = "标商铺/点",
                    icon = Icons.Outlined.AddLocationAlt,
                    container = Color(0xFFF59E0B),
                    contentColor = Color.White,
                    onClick = onOpenPoiDialog,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ActionPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    container: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedRectangle(13.dp, RoundedCornerStyle.Continuous))
            .background(container)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 快速标记商铺/地标弹窗。 */
@Composable
fun SurveyPoiDialog(
    locationSnapshot: CampusLocationSnapshot?,
    onConfirm: (name: String, kind: SurveyPoiKind, tips: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var tips by remember { mutableStateOf("") }
    var selectedKind by remember { mutableStateOf(SurveyPoiKind.DrinkFood) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("标记当前位置商铺/点位", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (locationSnapshot != null) {
                        val acc = locationSnapshot.accuracyMeters.toInt()
                        "将记录当前位置（${if (locationSnapshot.simulated) "模拟坐标" else "GPS 精度 ±${acc}m"}）"
                    } else {
                        "当前暂无定位信号，请先打开定位或长按地图模拟位置"
                    },
                    fontSize = 12.sp,
                    color = InkMid,
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("店名 / 点位名（如 蜜雪冰城、菜鸟驿站）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SurveyPoiKind.entries.forEach { kind ->
                        val sel = selectedKind == kind
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(if (sel) Color(0xFFF59E0B) else if (IsDark) Color(0xFF283040) else Color(0xFFEDF1F7))
                                .clickable { selectedKind = kind }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = kind.label,
                                fontSize = 12.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (sel) Color.White else InkMid,
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = tips,
                    onValueChange = { tips = it },
                    label = { Text("备注/营业时间（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isNotBlank()) {
                        onConfirm(name, selectedKind, tips)
                    }
                },
                enabled = name.isNotBlank() && locationSnapshot != null,
            ) {
                Text("保存点位", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 采集清单查看、单条删除与一键导出标准 GeoJSON 弹窗。 */
@Composable
fun SurveyExportDialog(
    survey: SurveyUiState,
    onDeletePath: (String) -> Unit,
    onDeletePoi: (String) -> Unit,
    onSaveGeoJsonFile: () -> Unit,
    onCopyGeoJson: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "踩点记录（${survey.draft.paths.size} 条路 · ${survey.draft.pois.size} 个点）",
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (survey.totalCount == 0) {
                    Text(
                        text = "还没有采集记录。出门绕校园走一圈，点「录制步道」或「标商铺/点」即可自动保存标准 WGS-84 坐标。",
                        fontSize = 13.sp,
                        color = InkMid,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(survey.draft.paths, key = { it.id }) { p ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedRectangle(10.dp, RoundedCornerStyle.Continuous))
                                    .background(if (IsDark) Color(0xFF232B3A) else Color(0xFFF3F6FA))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Route,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = InkDark)
                                    Text("${p.type.label} · ${p.points.size} 个节点", fontSize = 11.5.sp, color = InkMid)
                                }
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除",
                                    tint = InkMid,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { onDeletePath(p.id) },
                                )
                            }
                        }

                        items(survey.draft.pois, key = { it.id }) { poi ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedRectangle(10.dp, RoundedCornerStyle.Continuous))
                                    .background(if (IsDark) Color(0xFF232B3A) else Color(0xFFF3F6FA))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AddLocationAlt,
                                    contentDescription = null,
                                    tint = Color(0xFFF59E0B),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(poi.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = InkDark)
                                    Text(
                                        text = buildString {
                                            append(poi.kind.label)
                                            if (poi.tips.isNotBlank()) append(" · ${poi.tips}")
                                        },
                                        fontSize = 11.5.sp,
                                        color = InkMid,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除",
                                    tint = InkMid,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { onDeletePoi(poi.id) },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ActionPillButton(
                            label = "保存文件",
                            icon = Icons.Outlined.FileDownload,
                            container = BrandGreen,
                            contentColor = Color.White,
                            onClick = onSaveGeoJsonFile,
                            modifier = Modifier.weight(1f),
                        )
                        ActionPillButton(
                            label = "复制 JSON",
                            icon = Icons.Outlined.ContentCopy,
                            container = if (IsDark) Color(0xFF2B3446) else Color(0xFFE7EDF6),
                            contentColor = InkDark,
                            onClick = onCopyGeoJson,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
        dismissButton = {
            if (survey.totalCount > 0) {
                TextButton(
                    onClick = {
                        if (confirmClear) {
                            confirmClear = false
                            onClearAll()
                        } else {
                            confirmClear = true
                        }
                    }
                ) {
                    Text(
                        text = if (confirmClear) "确认清空全部？" else "清空",
                        color = Color(0xFFEF4444),
                    )
                }
            }
        },
    )
}
