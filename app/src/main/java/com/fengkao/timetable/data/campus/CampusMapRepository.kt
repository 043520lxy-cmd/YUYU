package com.fengkao.timetable.data.campus

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 本地离线校园 GeoJSON 数据加载与解析仓库（支持多边形内环洞、道路分级、连廊与停车场）。
 */
object CampusMapRepository {

    private const val ASSET_NAME = "xinyu_campus.geojson"

    @Volatile
    private var cached: CampusMapData? = null

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(context: Context): CampusMapData {
        cached?.let { return it }
        return withContext(Dispatchers.IO) {
            cached?.let { return@withContext it }
            val raw = context.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseGeoJson(raw).also { cached = it }
        }
    }

    /** 纯函数解析器（便于 JVM 单元测试直接验证真实 GeoJSON 资产）。 */
    fun parseGeoJson(rawJson: String): CampusMapData {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val rawFeatures = root["features"]?.jsonArray.orEmpty()

        data class RawEntry(
            val props: JsonObject,
            val geometryType: CampusGeometryType,
            val geoPoints: List<GeoPoint>,
            val geoHoles: List<List<GeoPoint>>,
        )

        val entries = rawFeatures.mapNotNull { element ->
            val obj = element.jsonObject
            val props = obj["properties"]?.jsonObject ?: JsonObject(emptyMap())
            val geom = obj["geometry"]?.jsonObject ?: return@mapNotNull null
            val typeStr = geom["type"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val coordsEl = geom["coordinates"] ?: return@mapNotNull null
            when (typeStr) {
                "Polygon" -> {
                    val rings = coordsEl.jsonArray
                    val outerRing = rings.firstOrNull()?.jsonArray ?: return@mapNotNull null
                    val pts = cleanRing(parsePointList(outerRing))
                    if (pts.size < 3) return@mapNotNull null
                    val holes = rings.drop(1).mapNotNull { h ->
                        val hPts = cleanRing(parsePointList(h.jsonArray))
                        hPts.takeIf { it.size >= 3 }
                    }
                    RawEntry(props, CampusGeometryType.Polygon, pts, holes)
                }
                "LineString" -> {
                    val pts = parsePointList(coordsEl.jsonArray)
                    if (pts.size < 2) return@mapNotNull null
                    RawEntry(props, CampusGeometryType.LineString, pts, emptyList())
                }
                "Point" -> {
                    val pt = parsePoint(coordsEl.jsonArray) ?: return@mapNotNull null
                    RawEntry(props, CampusGeometryType.Point, listOf(pt), emptyList())
                }
                else -> null
            }
        }

        val boundaryRaw = entries.firstOrNull {
            it.props["category"]?.jsonPrimitive?.contentOrNull == CampusCategory.Boundary.key
        }
        val originPoints = boundaryRaw?.geoPoints ?: entries.flatMap { it.geoPoints }
        val minLat = originPoints.minOfOrNull { it.lat } ?: 27.8566
        val maxLat = originPoints.maxOfOrNull { it.lat } ?: 27.8673
        val minLng = originPoints.minOfOrNull { it.lng } ?: 114.9864
        val maxLng = originPoints.maxOfOrNull { it.lng } ?: 114.9958
        val origin = GeoPoint(lat = (minLat + maxLat) / 2.0, lng = (minLng + maxLng) / 2.0)

        val built = entries.mapIndexed { idx, entry ->
            val props = entry.props
            val id = props["id"]?.jsonPrimitive?.contentOrNull ?: "feature_$idx"
            val name = props["name"]?.jsonPrimitive?.contentOrNull ?: "未命名区域"
            val shortName = props["shortName"]?.jsonPrimitive?.contentOrNull ?: name
            val category = CampusCategory.fromKey(props["category"]?.jsonPrimitive?.contentOrNull.orEmpty())
            val zone = props["zone"]?.jsonPrimitive?.contentOrNull ?: "新余学院主校区"
            val priority = props["priority"]?.jsonPrimitive?.intOrNull ?: 2
            val description = props["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val tips = props["tips"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val aliases = props["aliases"]?.let { el ->
                (el as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
            } ?: listOf(name)
            val height = props["height"]?.jsonPrimitive?.floatOrNull ?: 16f
            val baseHeight = props["baseHeight"]?.jsonPrimitive?.floatOrNull ?: 0f
            val roadLevel = props["roadLevel"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val subType = props["subType"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val showLabel = props["showLabel"]?.jsonPrimitive?.booleanOrNull ?: true

            val localPoints = entry.geoPoints.map { CampusGeoMath.toLocalMeters(it, origin) }
            val holesLocal = entry.geoHoles.map { ring -> ring.map { CampusGeoMath.toLocalMeters(it, origin) } }
            val centerLocal = computeCentroid(localPoints, entry.geometryType)
            val centerGeo = CampusGeoMath.fromLocalMeters(centerLocal, origin)

            CampusFeature(
                id = id,
                name = name,
                shortName = shortName,
                category = category,
                zone = zone,
                priority = priority,
                description = description,
                tips = tips,
                aliases = aliases,
                geometryType = entry.geometryType,
                geoPoints = entry.geoPoints,
                localPoints = localPoints,
                holesLocal = holesLocal,
                centerGeo = centerGeo,
                centerLocal = centerLocal,
                minX = localPoints.minOf { it.x },
                maxX = localPoints.maxOf { it.x },
                minY = localPoints.minOf { it.y },
                maxY = localPoints.maxOf { it.y },
                height = height,
                baseHeight = baseHeight,
                roadLevel = roadLevel,
                subType = subType,
                showLabel = showLabel,
            )
        }

        val boundary = built.firstOrNull { it.category == CampusCategory.Boundary }
        val greens = built.filter { it.category == CampusCategory.Green && it.subType != "field" }
        val roads = built.filter { it.category == CampusCategory.Road }
        val structures = built.filter { it.category == CampusCategory.Structure }
        val interactive = built.filter {
            it.category.interactive && !(it.category == CampusCategory.Green && it.subType != "field")
        }

        val boundsSource = if (boundary != null) listOf(boundary) else interactive
        val minX = boundsSource.minOfOrNull { it.minX } ?: -500f
        val maxX = boundsSource.maxOfOrNull { it.maxX } ?: 500f
        val minY = boundsSource.minOfOrNull { it.minY } ?: -600f
        val maxY = boundsSource.maxOfOrNull { it.maxY } ?: 600f

        return CampusMapData(
            boundary = boundary,
            greens = greens,
            roads = roads,
            structures = structures,
            features = interactive,
            origin = origin,
            minX = minX,
            maxX = maxX,
            minY = minY,
            maxY = maxY,
        )
    }

    private fun cleanRing(pts: List<GeoPoint>): List<GeoPoint> =
        if (pts.size > 3 && pts.first() == pts.last()) pts.dropLast(1) else pts

    private fun parsePointList(array: JsonArray): List<GeoPoint> =
        array.mapNotNull { (it as? JsonArray)?.let(::parsePoint) }

    private fun parsePoint(pair: JsonArray): GeoPoint? {
        if (pair.size < 2) return null
        val lng = pair[0].jsonPrimitive.doubleOrNull ?: return null
        val lat = pair[1].jsonPrimitive.doubleOrNull ?: return null
        return GeoPoint(lat = lat, lng = lng)
    }

    private fun computeCentroid(points: List<MapPoint>, type: CampusGeometryType): MapPoint {
        if (points.isEmpty()) return MapPoint(0f, 0f)
        if (type != CampusGeometryType.Polygon || points.size < 3) {
            return MapPoint(
                x = points.map { it.x }.average().toFloat(),
                y = points.map { it.y }.average().toFloat(),
            )
        }
        var area2 = 0.0
        var cx = 0.0
        var cy = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            val cross = a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble()
            area2 += cross
            cx += (a.x + b.x) * cross
            cy += (a.y + b.y) * cross
        }
        if (kotlin.math.abs(area2) < 1e-4) {
            return MapPoint(
                x = points.map { it.x }.average().toFloat(),
                y = points.map { it.y }.average().toFloat(),
            )
        }
        return MapPoint(
            x = (cx / (3.0 * area2)).toFloat(),
            y = (cy / (3.0 * area2)).toFloat(),
        )
    }
}
