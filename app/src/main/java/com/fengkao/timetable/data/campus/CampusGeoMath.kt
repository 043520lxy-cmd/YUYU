package com.fengkao.timetable.data.campus

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 校园地图纯数学地理与空间计算引擎（零第三方 SDK 依赖）：
 * - 局部米制投影（WGS-84 ↔ 屏幕平面米）
 * - 射线法 Point-in-Polygon（支持带镂空中庭内环的多边形）
 * - 校园电子围栏判定（区分校内实时定位与校外漫游模式）
 * - 教室名 ↔ 校园建筑智能匹配
 * - WGS-84 → GCJ-02 / BD-09（仅在拉起高德/腾讯/百度外部地图时使用）
 */
object CampusGeoMath {

    private const val EARTH_RADIUS_M = 6_371_000.0
    private const val METERS_PER_DEG_LAT = 111_320.0
    private const val CAMPUS_FENCE_BUFFER_M = 70f
    private const val WALKING_SPEED_M_PER_MIN = 75.0

    fun toLocalMeters(point: GeoPoint, origin: GeoPoint): MapPoint {
        val metersPerDegLng = METERS_PER_DEG_LAT * cos(Math.toRadians(origin.lat))
        val x = ((point.lng - origin.lng) * metersPerDegLng).toFloat()
        val y = ((origin.lat - point.lat) * METERS_PER_DEG_LAT).toFloat()
        return MapPoint(x, y)
    }

    fun fromLocalMeters(local: MapPoint, origin: GeoPoint): GeoPoint {
        val metersPerDegLng = METERS_PER_DEG_LAT * cos(Math.toRadians(origin.lat))
        val lng = origin.lng + local.x / metersPerDegLng
        val lat = origin.lat - local.y / METERS_PER_DEG_LAT
        return GeoPoint(lat = lat, lng = lng)
    }

    /** Haversine 球面距离（米）。 */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val sinLat = sin(dLat / 2.0)
        val sinLng = sin(dLng / 2.0)
        val h = sinLat * sinLat + cos(lat1) * cos(lat2) * sinLng * sinLng
        return 2.0 * EARTH_RADIUS_M * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
    }

    fun walkingMinutes(distanceMeters: Double): Int =
        (distanceMeters / WALKING_SPEED_M_PER_MIN).roundToInt().coerceAtLeast(1)

    fun formatDistance(distanceMeters: Double): String = when {
        distanceMeters < 10.0 -> "10 米内"
        distanceMeters < 1000.0 -> "${distanceMeters.roundToInt()} 米"
        else -> String.format("%.1f 公里", distanceMeters / 1000.0)
    }

    /** 经典射线法（Point-in-Polygon），判定点是否落在单环多边形内部。 */
    fun pointInPolygon(point: MapPoint, polygon: List<MapPoint>): Boolean {
        if (polygon.size < 3) return false
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val xi = polygon[i].x
            val yi = polygon[i].y
            val xj = polygon[j].x
            val yj = polygon[j].y
            val intersects = ((yi > point.y) != (yj > point.y)) &&
                (point.x < (xj - xi) * (point.y - yi) / ((yj - yi).takeIf { abs(it) > 1e-7f } ?: 1e-7f) + xi)
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }

    /** 带镂空中庭的多边形包含判定：落在外环内且不在任何内洞中。 */
    fun pointInFeaturePolygon(point: MapPoint, feature: CampusFeature): Boolean {
        if (feature.geometryType != CampusGeometryType.Polygon) return false
        if (!pointInPolygon(point, feature.localPoints)) return false
        return feature.holesLocal.none { hole -> pointInPolygon(point, hole) }
    }

    /** 点到线段的最短平面距离（米）。 */
    fun distanceToSegment(p: MapPoint, a: MapPoint, b: MapPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 1e-6f) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        val projX = a.x + t * dx
        val projY = a.y + t * dy
        return hypot(p.x - projX, p.y - projY)
    }

    /** 计算局部平面点到指定校园要素边界的最短距离（在多边形实体内部返回 0）。 */
    fun distanceToFeature(point: MapPoint, feature: CampusFeature): Float {
        return when (feature.geometryType) {
            CampusGeometryType.Polygon -> {
                if (pointInFeaturePolygon(point, feature)) return 0f
                var best = Float.MAX_VALUE
                val pts = feature.localPoints
                for (i in pts.indices) {
                    val next = pts[(i + 1) % pts.size]
                    val d = distanceToSegment(point, pts[i], next)
                    if (d < best) best = d
                }
                best
            }
            CampusGeometryType.LineString -> {
                var best = Float.MAX_VALUE
                val pts = feature.localPoints
                if (pts.size < 2) return hypot(point.x - feature.centerLocal.x, point.y - feature.centerLocal.y)
                for (i in 0 until pts.lastIndex) {
                    val d = distanceToSegment(point, pts[i], pts[i + 1])
                    if (d < best) best = d
                }
                best
            }
            CampusGeometryType.Point -> {
                hypot(point.x - feature.centerLocal.x, point.y - feature.centerLocal.y)
            }
        }
    }

    /** 点击命中测试：优先多边形内部，其次容差范围内的校门/建筑边缘。 */
    fun hitTest(point: MapPoint, features: List<CampusFeature>, tapToleranceMeters: Float): CampusFeature? {
        val insideHits = features.filter {
            it.category.interactive &&
                it.geometryType == CampusGeometryType.Polygon &&
                point.x in (it.minX - 2f)..(it.maxX + 2f) &&
                point.y in (it.minY - 2f)..(it.maxY + 2f) &&
                pointInFeaturePolygon(point, it)
        }
        if (insideHits.isNotEmpty()) {
            return insideHits.minByOrNull { (it.maxX - it.minX) * (it.maxY - it.minY) }
        }

        var bestFeature: CampusFeature? = null
        var bestDist = tapToleranceMeters
        for (feature in features) {
            if (!feature.category.interactive) continue
            val d = distanceToFeature(point, feature)
            if (d < bestDist) {
                bestDist = d
                bestFeature = feature
            }
        }
        return bestFeature
    }

    /** 将 GPS 或模拟经纬度解析为「当前所在建筑 / 所属片区 / 是否在校内」状态快照。 */
    fun resolveLocation(
        point: GeoPoint,
        accuracyMeters: Float,
        simulated: Boolean,
        data: CampusMapData,
    ): CampusLocationSnapshot {
        val local = toLocalMeters(point, data.origin)
        val insideCampus = data.boundary?.let { boundary ->
            distanceToFeature(local, boundary) <= CAMPUS_FENCE_BUFFER_M
        } ?: (local.x in (data.minX - CAMPUS_FENCE_BUFFER_M)..(data.maxX + CAMPUS_FENCE_BUFFER_M) &&
            local.y in (data.minY - CAMPUS_FENCE_BUFFER_M)..(data.maxY + CAMPUS_FENCE_BUFFER_M))

        val interactive = data.features.filter { it.category.interactive && it.category != CampusCategory.Parking }
        val insideFeature = interactive
            .filter { pointInFeaturePolygon(local, it) }
            .minByOrNull { (it.maxX - it.minX) * (it.maxY - it.minY) }

        val nearestPair = interactive
            .map { feat -> feat to distanceToFeature(local, feat).toDouble() }
            .minByOrNull { it.second }
        val nearestFeature = insideFeature ?: nearestPair?.first
        val nearestDist = if (insideFeature != null) 0.0 else nearestPair?.second

        val prefix = if (simulated) "模拟位置 · " else ""
        val zoneLabel = when {
            !insideCampus -> "当前位于校外 · 校园漫游模式"
            insideFeature != null -> "${prefix}当前位于 ${insideFeature.shortName} · ${insideFeature.zone}"
            nearestFeature != null && nearestDist != null && nearestDist <= 55.0 ->
                "${prefix}靠近 ${nearestFeature.shortName}（约 ${nearestDist.roundToInt()} 米）· ${nearestFeature.zone}"
            nearestFeature != null ->
                "${prefix}${nearestFeature.zone}"
            else -> "${prefix}新余学院主校区"
        }

        return CampusLocationSnapshot(
            point = point,
            localPoint = local,
            accuracyMeters = accuracyMeters,
            simulated = simulated,
            insideCampus = insideCampus,
            currentFeature = insideFeature,
            nearestFeature = nearestFeature,
            nearestDistanceMeters = nearestDist,
            zoneLabel = zoneLabel,
        )
    }

    /**
     * 将课表里的教室字符串匹配到对应的校园建筑（按最长别名优先）。
     */
    fun matchPlaceToFeature(place: String, features: List<CampusFeature>): CampusFeature? {
        val normalized = normalizePlace(place)
        if (normalized.isBlank()) return null

        var bestFeature: CampusFeature? = null
        var bestScore = -1

        for (feature in features) {
            if (!feature.category.interactive) continue
            val candidates = (feature.aliases + listOf(feature.name, feature.shortName))
                .map(::normalizePlace)
                .filter { it.isNotBlank() }
                .distinct()

            for (alias in candidates) {
                val matched = when {
                    normalized == alias -> 1000 + alias.length * 10
                    normalized.startsWith(alias) -> 500 + alias.length * 10
                    alias.length >= 2 && normalized.contains(alias) -> 200 + alias.length * 10
                    else -> -1
                }
                if (matched > bestScore) {
                    bestScore = matched
                    bestFeature = feature
                }
            }
        }
        return bestFeature
    }

    private fun normalizePlace(raw: String): String =
        raw.trim()
            .uppercase()
            .replace("（", "(")
            .replace("）", ")")
            .replace(Regex("[\\s\\-_·—]+"), "")

    // ---------------- 中国大陆坐标系转换（仅用于跳转高德 / 腾讯 / 百度外部导航） ----------------

    private const val A_AXIS = 6378245.0
    private const val EE = 0.00669342162296594323

    fun wgs84ToGcj02(point: GeoPoint): GeoPoint {
        if (outOfChina(point.lat, point.lng)) return point
        var dLat = transformLat(point.lng - 105.0, point.lat - 35.0)
        var dLng = transformLng(point.lng - 105.0, point.lat - 35.0)
        val radLat = point.lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1.0 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((A_AXIS * (1.0 - EE)) / (magic * sqrtMagic) * PI)
        dLng = (dLng * 180.0) / (A_AXIS / sqrtMagic * cos(radLat) * PI)
        return GeoPoint(lat = point.lat + dLat, lng = point.lng + dLng)
    }

    fun wgs84ToBd09(point: GeoPoint): GeoPoint {
        val gcj = wgs84ToGcj02(point)
        val x = gcj.lng
        val y = gcj.lat
        val z = sqrt(x * x + y * y) + 0.00002 * sin(y * PI * 3000.0 / 180.0)
        val theta = atan2(y, x) + 0.000003 * cos(x * PI * 3000.0 / 180.0)
        return GeoPoint(
            lat = z * sin(theta) + 0.006,
            lng = z * cos(theta) + 0.0065,
        )
    }

    private fun outOfChina(lat: Double, lng: Double): Boolean =
        lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
