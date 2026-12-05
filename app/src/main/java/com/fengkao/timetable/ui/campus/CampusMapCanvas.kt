package com.fengkao.timetable.ui.campus

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.fengkao.timetable.data.campus.CampusCategory
import com.fengkao.timetable.data.campus.CampusFeature
import com.fengkao.timetable.data.campus.CampusGeoMath
import com.fengkao.timetable.data.campus.CampusGeometryType
import com.fengkao.timetable.data.campus.CampusLocationSnapshot
import com.fengkao.timetable.data.campus.CampusMapData
import com.fengkao.timetable.data.campus.CampusRouteResult
import com.fengkao.timetable.data.campus.MapPoint
import com.fengkao.timetable.ui.theme.IsDark
import kotlinx.coroutines.launch
import kotlin.math.min

private const val MIN_ZOOM = 0.85f
private const val MAX_ZOOM = 5.5f

/**
 * 纯 Compose 矢量校园地图交互画布：
 * - 双指无极缩放 + 拖拽平移 + 双击放大 + 点击选中楼栋 + 长按放置模拟定位点
 * - 分类高亮动态片区（选中分类时对应片区呼吸光晕，无关建筑柔和退后）
 * - 实时定位蓝点 + 指南针朝向光束 + 到目标建筑的步行虚线指引
 * - 分级文字标注（LOD），随缩放动态展开宿舍号/分栋名，不重叠不糊
 */
@Composable
fun CampusMapCanvas(
    mapData: CampusMapData,
    selectedCategory: CampusCategory?,
    selectedFeatureId: String?,
    todayCourseFeatureIds: Set<String>,
    locationSnapshot: CampusLocationSnapshot?,
    activeRoute: CampusRouteResult?,
    surveyOverlay: SurveyOverlayData = SurveyOverlayData(),
    headingDegrees: Float?,
    cameraCommand: CameraCommand?,
    onCameraCommandConsumed: (Long) -> Unit,
    onFeatureTap: (CampusFeature?) -> Unit,
    onMapLongPress: (MapPoint) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val colors = currentCampusMapColors()
    val dark = IsDark

    val zoomAnim = remember { Animatable(1.05f) }
    val panXAnim = remember { Animatable(0f) }
    val panYAnim = remember { Animatable(0f) }

    // 呼吸动画：驱动定位蓝点波纹与选中/片区高亮光晕
    val infinite = rememberInfiniteTransition(label = "campus_pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_ring",
    )
    val glowAlpha by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "zone_glow",
    )

    val latestMapData by rememberUpdatedState(mapData)
    val latestOnTap by rememberUpdatedState(onFeatureTap)
    val latestOnLongPress by rememberUpdatedState(onMapLongPress)

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val viewH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        // 基础缩放：让整个校园舒适地放进屏幕并留出顶部搜索栏与底部呼吸边距
        val basePixelsPerMeter = remember(viewW, viewH, mapData) {
            val padX = viewW * 0.88f
            val padY = viewH * 0.72f
            min(padX / mapData.widthMeters, padY / mapData.heightMeters)
        }
        val centerOffsetX = viewW * 0.5f
        val centerOffsetY = viewH * 0.52f

        fun mapToScreen(pt: MapPoint, zoom: Float, panX: Float, panY: Float): Offset {
            val s = basePixelsPerMeter * zoom
            val sx = centerOffsetX + (pt.x - mapData.centerLocal.x) * s + panX
            val sy = centerOffsetY + (pt.y - mapData.centerLocal.y) * s + panY
            return Offset(sx, sy)
        }

        fun screenToMap(offset: Offset, zoom: Float, panX: Float, panY: Float): MapPoint {
            val s = basePixelsPerMeter * zoom
            val mx = (offset.x - centerOffsetX - panX) / s + mapData.centerLocal.x
            val my = (offset.y - centerOffsetY - panY) / s + mapData.centerLocal.y
            return MapPoint(mx, my)
        }

        fun clampPan(panX: Float, panY: Float, zoom: Float): Pair<Float, Float> {
            val halfW = (mapData.widthMeters * basePixelsPerMeter * zoom) * 0.65f + viewW * 0.15f
            val halfH = (mapData.heightMeters * basePixelsPerMeter * zoom) * 0.65f + viewH * 0.15f
            return panX.coerceIn(-halfW, halfW) to panY.coerceIn(-halfH, halfH)
        }

        // 响应 ViewModel 发出的相机聚焦/复位指令
        LaunchedEffect(cameraCommand?.token, basePixelsPerMeter) {
            val cmd = cameraCommand ?: return@LaunchedEffect
            when (cmd) {
                is CameraCommand.Overview -> {
                    launch { zoomAnim.animateTo(1.05f, tween(380, easing = FastOutSlowInEasing)) }
                    launch { panXAnim.animateTo(0f, tween(380, easing = FastOutSlowInEasing)) }
                    launch { panYAnim.animateTo(0f, tween(380, easing = FastOutSlowInEasing)) }
                }
                is CameraCommand.FocusPoint -> {
                    val targetZoom = cmd.targetScale.coerceIn(MIN_ZOOM, MAX_ZOOM)
                    val s = basePixelsPerMeter * targetZoom
                    val rawPanX = -(cmd.target.x - mapData.centerLocal.x) * s
                    // 聚焦建筑时稍微偏上，给底部详情卡让出空间
                    val rawPanY = -(cmd.target.y - mapData.centerLocal.y) * s - viewH * 0.08f
                    val (clampedX, clampedY) = clampPan(rawPanX, rawPanY, targetZoom)
                    launch { zoomAnim.animateTo(targetZoom, tween(420, easing = FastOutSlowInEasing)) }
                    launch { panXAnim.animateTo(clampedX, tween(420, easing = FastOutSlowInEasing)) }
                    launch { panYAnim.animateTo(clampedY, tween(420, easing = FastOutSlowInEasing)) }
                }
            }
            onCameraCommandConsumed(cmd.token)
        }

        val labelPaint = remember(colors.labelText, density) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
        }
        val haloPaint = remember(colors.labelHalo, density) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(basePixelsPerMeter) {
                    detectTransformGestures { centroid, pan, zoomChange, _ ->
                        val oldZoom = zoomAnim.value
                        val newZoom = (oldZoom * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                        val zoomFactor = newZoom / oldZoom
                        val oldPanX = panXAnim.value
                        val oldPanY = panYAnim.value
                        val dx = centroid.x - centerOffsetX
                        val dy = centroid.y - centerOffsetY
                        val nextPanX = (oldPanX - dx) * zoomFactor + dx + pan.x
                        val nextPanY = (oldPanY - dy) * zoomFactor + dy + pan.y
                        val (clampedX, clampedY) = clampPan(nextPanX, nextPanY, newZoom)
                        scope.launch {
                            zoomAnim.snapTo(newZoom)
                            panXAnim.snapTo(clampedX)
                            panYAnim.snapTo(clampedY)
                        }
                    }
                }
                .pointerInput(basePixelsPerMeter) {
                    detectTapGestures(
                        onTap = { tapOffset ->
                            val zoom = zoomAnim.value
                            val worldPt = screenToMap(tapOffset, zoom, panXAnim.value, panYAnim.value)
                            val toleranceMeters = (22f * density.density) / (basePixelsPerMeter * zoom)
                            val hit = CampusGeoMath.hitTest(worldPt, latestMapData.features, toleranceMeters)
                            if (hit != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            latestOnTap(hit)
                        },
                        onDoubleTap = { tapOffset ->
                            val oldZoom = zoomAnim.value
                            val targetZoom = (if (oldZoom < 2.4f) oldZoom * 1.75f else 1.1f)
                                .coerceIn(MIN_ZOOM, MAX_ZOOM)
                            val factor = targetZoom / oldZoom
                            val dx = tapOffset.x - centerOffsetX
                            val dy = tapOffset.y - centerOffsetY
                            val rawX = (panXAnim.value - dx) * factor + dx
                            val rawY = (panYAnim.value - dy) * factor + dy
                            val (clampedX, clampedY) = clampPan(rawX, rawY, targetZoom)
                            scope.launch {
                                launch { zoomAnim.animateTo(targetZoom, tween(280, easing = FastOutSlowInEasing)) }
                                launch { panXAnim.animateTo(clampedX, tween(280, easing = FastOutSlowInEasing)) }
                                launch { panYAnim.animateTo(clampedY, tween(280, easing = FastOutSlowInEasing)) }
                            }
                        },
                        onLongPress = { pressOffset ->
                            val worldPt = screenToMap(pressOffset, zoomAnim.value, panXAnim.value, panYAnim.value)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            latestOnLongPress(worldPt)
                        },
                    )
                },
        ) {
            val zoom = zoomAnim.value
            val panX = panXAnim.value
            val panY = panYAnim.value

            fun toScreen(pt: MapPoint): Offset = mapToScreen(pt, zoom, panX, panY)

            // 1. 整体背景
            drawRect(color = colors.outerBg)

            // 2. 新余学院校园基底多边形
            mapData.boundary?.let { boundary ->
                val path = buildPath(boundary.localPoints, closed = true, toScreen = ::toScreen)
                drawPath(path, color = colors.campusGround)
                drawPath(
                    path = path,
                    color = colors.campusBorder,
                    style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round),
                )
            }

            // 2b. 真实校园绿化分区（树林 / 稀疏树林 / 草坪 / 花坛 / 行道树）
            for (g in mapData.greens) {
                when (g.geometryType) {
                    CampusGeometryType.Polygon -> {
                        val fill = when (g.subType) {
                            "forest" -> if (dark) Color(0xFF173225) else Color(0xFFAEDB9E)
                            "sparse_woods" -> if (dark) Color(0xFF1B3829) else Color(0xFFC2E3B6)
                            "flowerbed" -> if (dark) Color(0xFF214A34) else Color(0xFF9EDB8F)
                            "lawn" -> if (dark) Color(0xFF1D402C) else Color(0xFFC9E9BD)
                            else -> if (dark) Color(0xFF1E3E2D) else Color(0xFFD2ECC5)
                        }
                        val path = buildPath(g.localPoints, closed = true, toScreen = ::toScreen)
                        drawPath(path, color = fill)
                        if (g.subType == "flowerbed") {
                            drawPath(
                                path = path,
                                color = if (dark) Color(0xFF47695A) else Color(0xFFCBBBA4),
                                style = Stroke(width = 1.1.dp.toPx(), join = StrokeJoin.Round),
                            )
                        }
                    }
                    CampusGeometryType.LineString -> {
                        val treeColor = if (dark) Color(0xFF2F6A4C) else Color(0xFF59AD63)
                        val path = buildPath(g.localPoints, closed = false, toScreen = ::toScreen)
                        drawPath(
                            path = path,
                            color = treeColor.copy(alpha = 0.72f),
                            style = Stroke(
                                width = (2.6f * zoom.coerceIn(0.8f, 2.2f)).dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 12f)),
                            ),
                        )
                    }
                    else -> Unit
                }
            }

            // 2c. 铺砖平地与室外大台阶（画在道路下方/同层，不遮挡建筑与连廊）
            for (st in mapData.structures) {
                if (st.subType != "brick_plaza" && st.subType != "stairs_polygon") continue
                val path = buildPath(st.localPoints, closed = true, toScreen = ::toScreen)
                val fill = if (st.subType == "brick_plaza") {
                    if (dark) Color(0xFF333B46) else Color(0xFFD6D8D3)
                } else {
                    if (dark) Color(0xFF3A414A) else Color(0xFFE2DDD2)
                }
                val stroke = if (st.subType == "brick_plaza") {
                    if (dark) Color(0xFF4D5868) else Color(0xFFB5B8B2)
                } else {
                    if (dark) Color(0xFF586270) else Color(0xFFBDB6A8)
                }
                drawPath(path, color = fill)
                drawPath(path, color = stroke, style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
            }

            // 3. 分级道路网：先画步道/铺砖路/台阶，再画支路/主干道，让人行道自然汇入马路路缘而不插进沥青中心
            val zoomScale = zoom.coerceIn(0.8f, 2.5f)
            fun roadOrder(level: String): Int = when (level) {
                "footway" -> 0
                "brick_footway" -> 1
                "stairs" -> 2
                "secondary" -> 3
                "primary" -> 4
                else -> 3
            }
            fun roadWidthPx(level: String): Float = when (level) {
                "outer" -> (8.2f * zoomScale).dp.toPx()
                "primary" -> (5.4f * zoomScale).dp.toPx()
                "brick_footway" -> (3.1f * zoomScale).dp.toPx()
                "footway", "stairs" -> (2.7f * zoomScale).dp.toPx()
                else -> (3.8f * zoomScale).dp.toPx()
            }
            val orderedRoads = mapData.roads.sortedBy { roadOrder(it.roadLevel) }
            val pedestrianRoads = orderedRoads.filter { roadOrder(it.roadLevel) <= 2 }
            val motorRoads = orderedRoads.filter { roadOrder(it.roadLevel) >= 3 }

            for (road in pedestrianRoads) {
                val path = buildPath(road.localPoints, closed = false, toScreen = ::toScreen)
                val w = roadWidthPx(road.roadLevel) + 1.8.dp.toPx()
                drawPath(path, colors.roadCasing, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            for (road in pedestrianRoads) {
                val path = buildPath(road.localPoints, closed = false, toScreen = ::toScreen)
                val w = roadWidthPx(road.roadLevel)
                val fill = when (road.roadLevel) {
                    "brick_footway" -> if (dark) Color(0xFF6B3E33) else Color(0xFFC4735D)
                    "footway" -> if (dark) Color(0xFF434852) else Color(0xFFE5E0D5)
                    else -> if (dark) Color(0xFF4E535C) else Color(0xFFE6DFD2)
                }
                drawPath(path, fill, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            for (road in motorRoads) {
                val path = buildPath(road.localPoints, closed = false, toScreen = ::toScreen)
                val w = roadWidthPx(road.roadLevel) + 2.4.dp.toPx()
                drawPath(path, colors.roadCasing, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            for (road in motorRoads) {
                val path = buildPath(road.localPoints, closed = false, toScreen = ::toScreen)
                val w = roadWidthPx(road.roadLevel)
                drawPath(path, colors.roadFill, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }

            // 4. 校园连廊 / 风雨连廊
            val corridorFill = if (dark) Color(0xFF334C6B).copy(alpha = 0.78f) else Color(0xFFBBD3EC).copy(alpha = 0.85f)
            val corridorStroke = if (dark) Color(0xFF6698CC) else Color(0xFF6D94BF)
            for (st in mapData.structures) {
                if (st.subType == "brick_plaza" || st.subType == "stairs_polygon") continue
                val path = buildPath(st.localPoints, closed = true, toScreen = ::toScreen)
                drawPath(path, color = corridorFill)
                drawPath(path, color = corridorStroke, style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
            }

            // 5. 按图层顺序绘制交互要素：水系 -> 广场/绿地/停车场 -> 运动场 -> 普通建筑 -> 校门
            val orderedFeatures = mapData.features.sortedBy { layerOrder(it) }
            val selectedFeature = orderedFeatures.firstOrNull { it.id == selectedFeatureId }

            for (feature in orderedFeatures) {
                val isSelected = feature.id == selectedFeatureId
                val matchesFilter = selectedCategory == null || feature.category == selectedCategory
                val alphaFactor = when {
                    isSelected -> 1f
                    matchesFilter -> 1f
                    feature.category == CampusCategory.Water -> 0.55f
                    else -> 0.28f
                }
                val baseFill = categoryFillColor(feature.category, dark).copy(alpha = alphaFactor)
                val baseStroke = categoryStrokeColor(feature.category, dark).copy(alpha = alphaFactor)

                when (feature.geometryType) {
                    CampusGeometryType.Polygon -> {
                        val path = buildPath(feature.localPoints, closed = true, holes = feature.holesLocal, toScreen = ::toScreen)

                        // 非水系/地面建筑增加轻微立体投影（2.5D 质感）
                        if (feature.category != CampusCategory.Water &&
                            feature.category != CampusCategory.Parking &&
                            feature.category != CampusCategory.Green &&
                            feature.id != "dream_plaza" &&
                            feature.subType != "plaza"
                        ) {
                            val shadowShift = (2.2f * zoom.coerceIn(0.9f, 1.8f)).dp.toPx()
                            val shadowPath = buildPath(feature.localPoints, closed = true, holes = feature.holesLocal) { pt ->
                                val o = toScreen(pt)
                                Offset(o.x + shadowShift, o.y + shadowShift * 1.1f)
                            }
                            drawPath(shadowPath, color = colors.shadow.copy(alpha = colors.shadow.alpha * alphaFactor))
                        }

                        // 动态分类片区高亮光晕
                        if (selectedCategory != null && matchesFilter && !isSelected) {
                            drawPath(
                                path = path,
                                color = baseStroke.copy(alpha = glowAlpha * 0.45f),
                                style = Stroke(width = 5.dp.toPx(), join = StrokeJoin.Round),
                            )
                        }

                        drawPath(path, color = baseFill)
                        drawPath(
                            path = path,
                            color = if (isSelected) colors.selectedStroke else baseStroke,
                            style = Stroke(
                                width = if (isSelected) 2.8.dp.toPx() else 1.2.dp.toPx(),
                                join = StrokeJoin.Round,
                            ),
                        )

                        // 选中态外圈脉冲描边
                        if (isSelected) {
                            drawPath(
                                path = path,
                                color = colors.selectedStroke.copy(alpha = (1f - pulse) * 0.55f),
                                style = Stroke(
                                    width = (2.5f + pulse * 6.5f).dp.toPx(),
                                    join = StrokeJoin.Round,
                                ),
                            )
                        }

                        // 今日有课的教学楼角标小圆点
                        if (feature.id in todayCourseFeatureIds) {
                            val c = toScreen(feature.centerLocal)
                            val dotR = (4.2f * zoom.coerceIn(0.9f, 1.5f)).dp.toPx()
                            val badgeCenter = Offset(c.x + (14f * zoom.coerceIn(0.8f, 1.4f)).dp.toPx(), c.y - (10f * zoom.coerceIn(0.8f, 1.4f)).dp.toPx())
                            drawCircle(Color.White, radius = dotR + 1.5.dp.toPx(), center = badgeCenter)
                            drawCircle(colors.courseBadge, radius = dotR, center = badgeCenter)
                        }
                    }

                    CampusGeometryType.LineString -> {
                        // 东1门 / 东2门 校门线 + 中心标记圆点
                        val path = buildPath(feature.localPoints, closed = false, toScreen = ::toScreen)
                        drawPath(
                            path = path,
                            color = if (isSelected) colors.selectedStroke else baseStroke,
                            style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round),
                        )
                        val center = toScreen(feature.centerLocal)
                        drawCircle(Color.White, radius = 6.dp.toPx(), center = center)
                        drawCircle(
                            color = if (isSelected) colors.selectedStroke else baseStroke,
                            radius = 4.2.dp.toPx(),
                            center = center,
                        )
                    }

                    CampusGeometryType.Point -> {
                        val center = toScreen(feature.centerLocal)
                        drawCircle(Color.White, radius = 6.5.dp.toPx(), center = center)
                        drawCircle(baseStroke, radius = 4.5.dp.toPx(), center = center)
                    }
                }
            }

            // 5. 选中建筑且当前有校内/模拟定位：绘制沿路真实步行导航路线
            val loc = locationSnapshot
            if (loc != null && loc.insideCampus && selectedFeature != null) {
                val waypoints = activeRoute?.waypoints?.takeIf { it.size >= 2 }
                    ?: listOf(loc.localPoint, selectedFeature.centerLocal)
                val routePath = buildPath(waypoints, closed = false, toScreen = ::toScreen)
                drawPath(
                    path = routePath,
                    color = colors.routeLine.copy(alpha = 0.22f),
                    style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawPath(
                    path = routePath,
                    color = colors.routeLine.copy(alpha = 0.92f),
                    style = Stroke(
                        width = 3.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f), phase = -pulse * 52f),
                    ),
                )
                val endScreen = toScreen(waypoints.last())
                drawCircle(Color.White, radius = 5.5.dp.toPx(), center = endScreen)
                drawCircle(colors.routeLine, radius = 3.5.dp.toPx(), center = endScreen)
            }

            // 5b. Debug 踩点采集实时预览（已录路径绿线、录制中橙红线、商铺琥珀圆点）
            for (pathPts in surveyOverlay.savedPaths) {
                if (pathPts.size < 2) continue
                val p = buildPath(pathPts, closed = false, toScreen = ::toScreen)
                drawPath(
                    path = p,
                    color = Color(0xFF10B981),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            if (surveyOverlay.activePath.isNotEmpty()) {
                if (surveyOverlay.activePath.size >= 2) {
                    val p = buildPath(surveyOverlay.activePath, closed = false, toScreen = ::toScreen)
                    drawPath(
                        path = p,
                        color = Color(0xFFFF5722),
                        style = Stroke(width = 3.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                surveyOverlay.activePath.forEach { pt ->
                    val s = toScreen(pt)
                    drawCircle(Color.White, radius = 4.5.dp.toPx(), center = s)
                    drawCircle(Color(0xFFFF5722), radius = 3.dp.toPx(), center = s)
                }
            }
            surveyOverlay.pois.forEach { (_, pt) ->
                val s = toScreen(pt)
                drawCircle(Color.White, radius = 6.dp.toPx(), center = s)
                drawCircle(Color(0xFFF59E0B), radius = 4.2.dp.toPx(), center = s)
            }

            // 6. 实时/模拟定位蓝点 + 指南针朝向扇形光束
            if (loc != null && loc.insideCampus) {
                val pos = toScreen(loc.localPoint)
                // 精度脉冲圈
                val maxHaloR = (26f + pulse * 14f).dp.toPx()
                drawCircle(
                    color = colors.locationHalo.copy(alpha = (1f - pulse) * 0.45f),
                    radius = maxHaloR,
                    center = pos,
                )
                // 指南针朝向扇区（仅真实定位或有方向传感器时绘制）
                if (headingDegrees != null && !loc.simulated) {
                    val coneRadius = 38.dp.toPx()
                    rotate(degrees = headingDegrees - 90f, pivot = pos) {
                        drawArc(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    colors.locationBlue.copy(alpha = 0.42f),
                                    colors.locationBlue.copy(alpha = 0f),
                                ),
                                center = pos,
                                radius = coneRadius,
                            ),
                            startAngle = -28f,
                            sweepAngle = 56f,
                            useCenter = true,
                            topLeft = Offset(pos.x - coneRadius, pos.y - coneRadius),
                            size = Size(coneRadius * 2f, coneRadius * 2f),
                        )
                    }
                }
                // 外白环 + 内蓝芯（模拟位置时用紫蓝点区分）
                val dotColor = if (loc.simulated) Color(0xFF7B5CFF) else colors.locationBlue
                drawCircle(Color.White, radius = 9.dp.toPx(), center = pos)
                drawCircle(dotColor, radius = 6.2.dp.toPx(), center = pos)
            }

            // 7. 分级清晰标签（LOD）：根据缩放比例自动显隐，选中项与当前筛选分类始终可见
            drawSmartLabels(
                features = orderedFeatures,
                selectedCategory = selectedCategory,
                selectedFeatureId = selectedFeatureId,
                zoom = zoom,
                colors = colors,
                labelPaint = labelPaint,
                haloPaint = haloPaint,
                toScreen = ::toScreen,
            )
        }
    }
}

private fun layerOrder(feature: CampusFeature): Int = when {
    feature.category == CampusCategory.Water -> 0
    feature.category == CampusCategory.Green -> 1
    feature.category == CampusCategory.Parking -> 1
    feature.id == "dream_plaza" || feature.subType == "plaza" -> 1
    feature.category == CampusCategory.Sports -> 2
    feature.category == CampusCategory.Gate -> 5
    else -> 3
}

private fun buildPath(
    points: List<MapPoint>,
    closed: Boolean,
    holes: List<List<MapPoint>> = emptyList(),
    toScreen: (MapPoint) -> Offset,
): Path {
    val path = Path()
    if (points.isEmpty()) return path
    val first = toScreen(points.first())
    path.moveTo(first.x, first.y)
    for (i in 1 until points.size) {
        val pt = toScreen(points[i])
        path.lineTo(pt.x, pt.y)
    }
    if (closed) path.close()
    if (holes.isNotEmpty()) {
        path.fillType = PathFillType.EvenOdd
        for (hole in holes) {
            if (hole.size < 3) continue
            val hf = toScreen(hole.first())
            path.moveTo(hf.x, hf.y)
            for (i in 1 until hole.size) {
                val pt = toScreen(hole[i])
                path.lineTo(pt.x, pt.y)
            }
            path.close()
        }
    }
    return path
}

private fun DrawScope.drawSmartLabels(
    features: List<CampusFeature>,
    selectedCategory: CampusCategory?,
    selectedFeatureId: String?,
    zoom: Float,
    colors: CampusMapColors,
    labelPaint: Paint,
    haloPaint: Paint,
    toScreen: (MapPoint) -> Offset,
) {
    val placedBoxes = mutableListOf<android.graphics.RectF>()
    val canvas = drawContext.canvas.nativeCanvas

    // 重要地标与选中项优先占位，避免重叠
    val sortedForLabels = features.sortedWith(
        compareByDescending<CampusFeature> { it.id == selectedFeatureId }
            .thenByDescending { selectedCategory != null && it.category == selectedCategory }
            .thenBy { it.priority }
    )

    for (feature in sortedForLabels) {
        val isSelected = feature.id == selectedFeatureId
        if (!feature.showLabel && !isSelected) continue
        val matchesCategory = selectedCategory != null && feature.category == selectedCategory

        // LOD 门槛：缩小时只显示 priority 1 标志地标；放大到 1.45+ 显示教学/食堂；2.1+ 显示每栋宿舍号
        val visible = when {
            isSelected -> true
            matchesCategory && zoom >= 1.0f -> true
            feature.priority <= 1 -> true
            feature.priority == 2 && zoom >= 1.42f -> true
            feature.priority >= 3 && zoom >= 2.05f -> true
            else -> false
        }
        if (!visible) continue

        val pt = toScreen(feature.centerLocal)
        if (pt.x < -80f || pt.x > size.width + 80f || pt.y < -40f || pt.y > size.height + 40f) continue

        val text = if (zoom >= 2.5f || isSelected) feature.shortName else feature.shortName
        val spSize = when {
            isSelected -> 12.5f
            feature.priority <= 1 -> 11.5f
            else -> 10.2f
        }
        val textPx = spSize * density
        labelPaint.textSize = textPx
        haloPaint.textSize = textPx
        haloPaint.strokeWidth = 3.2f * density

        val textAlpha = when {
            isSelected -> 255
            selectedCategory == null || matchesCategory -> 240
            else -> 110
        }
        labelPaint.color = colors.labelText.toArgb()
        labelPaint.alpha = textAlpha
        haloPaint.color = colors.labelHalo.toArgb()
        haloPaint.alpha = textAlpha

        val w = labelPaint.measureText(text)
        val h = textPx * 1.15f
        val rect = android.graphics.RectF(
            pt.x - w / 2f - 4f * density,
            pt.y - h / 2f - 2f * density,
            pt.x + w / 2f + 4f * density,
            pt.y + h / 2f + 2f * density,
        )

        // 选中项强制绘制；其余做简单碰撞避让，防止密密麻麻糊在一起
        if (!isSelected && placedBoxes.any { android.graphics.RectF.intersects(it, rect) }) {
            continue
        }
        placedBoxes.add(rect)

        val baseline = pt.y + textPx * 0.35f
        canvas.drawText(text, pt.x, baseline, haloPaint)
        canvas.drawText(text, pt.x, baseline, labelPaint)
    }
}
