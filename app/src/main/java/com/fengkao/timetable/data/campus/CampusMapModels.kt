package com.fengkao.timetable.data.campus

/** 地理经纬度坐标（默认 WGS-84，与 Android 原生 GPS 及 OpenStreetMap / geojson.io 一致）。 */
data class GeoPoint(
    val lat: Double,
    val lng: Double,
)

/** 校园局部平面米制坐标：以校园中心为原点，+x 向东，+y 向南（与屏幕坐标系同向）。 */
data class MapPoint(
    val x: Float,
    val y: Float,
)

/** 校园地标分类，驱动地图色彩分级、动态片区高亮与顶部分类筛选。 */
enum class CampusCategory(
    val key: String,
    val label: String,
    val interactive: Boolean = true,
) {
    Teaching("teaching", "教学"),
    Dorm("dorm", "宿舍"),
    Dining("dining", "餐饮"),
    Sports("sports", "运动"),
    Service("service", "服务"),
    Water("water", "景观"),
    Gate("gate", "校门"),
    Parking("parking", "停车", interactive = true),
    Green("green", "绿地", interactive = true),
    Structure("structure", "连廊", interactive = false),
    Boundary("boundary", "校界", interactive = false),
    Road("road", "道路", interactive = false);

    companion object {
        val filterable: List<CampusCategory> = listOf(
            Teaching,
            Dorm,
            Dining,
            Sports,
            Service,
            Water,
            Gate,
            Parking,
        )

        fun fromKey(key: String): CampusCategory =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: Service
    }
}

enum class CampusGeometryType {
    Polygon,
    LineString,
    Point,
}

/** 校园地图中的单个建筑、区域、水系、连廊、停车场、校门或道路要素。 */
data class CampusFeature(
    val id: String,
    val name: String,
    val shortName: String,
    val category: CampusCategory,
    val zone: String,
    val priority: Int,
    val description: String,
    val tips: String,
    val aliases: List<String>,
    val geometryType: CampusGeometryType,
    val geoPoints: List<GeoPoint>,
    val localPoints: List<MapPoint>,
    val holesLocal: List<List<MapPoint>> = emptyList(),
    val centerGeo: GeoPoint,
    val centerLocal: MapPoint,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val height: Float = 16f,
    val baseHeight: Float = 0f,
    val roadLevel: String = "",
    val subType: String = "",
    val showLabel: Boolean = true,
)

/** 完整的校园矢量地图数据集。 */
data class CampusMapData(
    val boundary: CampusFeature?,
    val greens: List<CampusFeature> = emptyList(),
    val roads: List<CampusFeature>,
    val structures: List<CampusFeature>,
    val features: List<CampusFeature>,
    val origin: GeoPoint,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
) {
    val widthMeters: Float get() = (maxX - minX).coerceAtLeast(1f)
    val heightMeters: Float get() = (maxY - minY).coerceAtLeast(1f)
    val centerLocal: MapPoint get() = MapPoint((minX + maxX) / 2f, (minY + maxY) / 2f)
}

/** 实时或模拟定位经过片区识别后的快照。 */
data class CampusLocationSnapshot(
    val point: GeoPoint,
    val localPoint: MapPoint,
    val accuracyMeters: Float,
    val simulated: Boolean,
    val insideCampus: Boolean,
    val currentFeature: CampusFeature?,
    val nearestFeature: CampusFeature?,
    val nearestDistanceMeters: Double?,
    val zoneLabel: String,
)

/** 校内沿路步行导航路径结果。 */
data class CampusRouteResult(
    val waypoints: List<MapPoint>,
    val totalMeters: Double,
    val alongRoad: Boolean,
)
