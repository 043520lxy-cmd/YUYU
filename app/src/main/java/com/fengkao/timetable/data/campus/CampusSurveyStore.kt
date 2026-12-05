package com.fengkao.timetable.data.campus

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong

enum class SurveyPathType(
    val label: String,
    val geoName: String,
    val roadLevel: String,
) {
    Footway("步道", "人行步道", "footway"),
    Stairs("台阶步道", "台阶步道", "stairs"),
    Invisible("隐形穿行", "隐形步道", "invisible"),
    Secondary("支路", "支路", "secondary"),
}

enum class SurveyPoiKind(
    val label: String,
    val categoryKey: String,
) {
    DrinkFood("餐饮奶茶", "dining"),
    Shop("超市商店", "dining"),
    Express("快递外卖", "service"),
    Print("打印文印", "service"),
    Life("生活服务", "service"),
    Plaza("广场/地标", "service"),
}

@Serializable
data class SurveyCoord(
    val lat: Double,
    val lng: Double,
    val accuracy: Float = 5f,
    val timeMs: Long = 0L,
) {
    fun toGeoPoint(): GeoPoint = GeoPoint(lat = lat, lng = lng)
}

@Serializable
data class SurveyPath(
    val id: String,
    val name: String,
    val type: SurveyPathType,
    val points: List<SurveyCoord>,
    val createdAtMs: Long,
)

@Serializable
data class SurveyPoi(
    val id: String,
    val name: String,
    val kind: SurveyPoiKind,
    val coord: SurveyCoord,
    val tips: String = "",
    val createdAtMs: Long,
)

@Serializable
data class CampusSurveyDraft(
    val paths: List<SurveyPath> = emptyList(),
    val pois: List<SurveyPoi> = emptyList(),
)

/**
 * Debug 专属实地踩点数据存储、轨迹抽稀平滑与标准 GeoJSON 导出器：
 * - 自动落盘至应用私有目录，切后台/杀进程不丢数据
 * - 使用 Douglas-Peucker 算法清理 GPS 微小抖动点，同时保留真实拐点
 * - 导出标准 WGS-84 RFC 7946 GeoJSON，可直接拖入 geojson.io 或并入主地图
 */
object CampusSurveyStore {

    private const val FILE_NAME = "campus_survey_draft.json"
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun load(context: Context): CampusSurveyDraft {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return CampusSurveyDraft()
        return runCatching {
            json.decodeFromString<CampusSurveyDraft>(file.readText(Charsets.UTF_8))
        }.getOrDefault(CampusSurveyDraft())
    }

    fun save(context: Context, draft: CampusSurveyDraft) {
        val file = File(context.filesDir, FILE_NAME)
        runCatching {
            file.writeText(json.encodeToString(draft), Charsets.UTF_8)
        }
    }

    /**
     * Douglas-Peucker 轨迹抽稀：在误差 toleranceMeters（默认 1.6m）内剔除冗余抖动点，
     * 保留直道两端与所有真实拐角。
     */
    fun simplifyTrack(points: List<SurveyCoord>, toleranceMeters: Double = 1.6): List<SurveyCoord> {
        if (points.size <= 2) return points
        val refLat = points.first().lat
        val mPerLng = 111_320.0 * cos(Math.toRadians(refLat))
        val mPerLat = 111_320.0

        fun perpDistMeters(p: SurveyCoord, a: SurveyCoord, b: SurveyCoord): Double {
            val px = (p.lng - a.lng) * mPerLng
            val py = (p.lat - a.lat) * mPerLat
            val bx = (b.lng - a.lng) * mPerLng
            val by = (b.lat - a.lat) * mPerLat
            val lenSq = bx * bx + by * by
            if (lenSq < 1e-6) return hypot(px, py)
            val t = ((px * bx + py * by) / lenSq).coerceIn(0.0, 1.0)
            return hypot(px - bx * t, py - by * t)
        }

        fun dp(list: List<SurveyCoord>): List<SurveyCoord> {
            if (list.size <= 2) return list
            var maxDist = -1.0
            var maxIdx = 0
            val first = list.first()
            val last = list.last()
            for (i in 1 until list.lastIndex) {
                val d = perpDistMeters(list[i], first, last)
                if (d > maxDist) {
                    maxDist = d
                    maxIdx = i
                }
            }
            return if (maxDist > toleranceMeters) {
                val left = dp(list.subList(0, maxIdx + 1))
                val right = dp(list.subList(maxIdx, list.size))
                left.dropLast(1) + right
            } else {
                listOf(first, last)
            }
        }

        return dp(points)
    }

    /** 导出为标准 WGS-84 GeoJSON（小数点保留 6 位，10cm 精度，可直接导入 geojson.io）。 */
    fun exportToGeoJson(draft: CampusSurveyDraft): String {
        val features = mutableListOf<JsonObject>()

        for (path in draft.paths) {
            if (path.points.size < 2) continue
            val coords = JsonArray(
                path.points.map { pt ->
                    JsonArray(listOf(JsonPrimitive(round6(pt.lng)), JsonPrimitive(round6(pt.lat))))
                }
            )
            val props = JsonObject(
                mapOf(
                    "name" to JsonPrimitive(path.name.ifBlank { path.type.geoName }),
                    "category" to JsonPrimitive("road"),
                    "roadLevel" to JsonPrimitive(path.type.roadLevel),
                    "surveyType" to JsonPrimitive(path.type.roadLevel),
                    "source" to JsonPrimitive("field_survey"),
                )
            )
            val geom = JsonObject(
                mapOf(
                    "type" to JsonPrimitive("LineString"),
                    "coordinates" to coords,
                )
            )
            features.add(
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("Feature"),
                        "properties" to props,
                        "geometry" to geom,
                    )
                )
            )
        }

        for (poi in draft.pois) {
            val coords = JsonArray(
                listOf(JsonPrimitive(round6(poi.coord.lng)), JsonPrimitive(round6(poi.coord.lat)))
            )
            val propsMap = linkedMapOf(
                "name" to JsonPrimitive(poi.name),
                "category" to JsonPrimitive(poi.kind.categoryKey),
                "poiKind" to JsonPrimitive(poi.kind.label),
                "source" to JsonPrimitive("field_survey"),
            )
            if (poi.tips.isNotBlank()) {
                propsMap["tips"] = JsonPrimitive(poi.tips)
            }
            val geom = JsonObject(
                mapOf(
                    "type" to JsonPrimitive("Point"),
                    "coordinates" to coords,
                )
            )
            features.add(
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("Feature"),
                        "properties" to JsonObject(propsMap),
                        "geometry" to geom,
                    )
                )
            )
        }

        val root = JsonObject(
            mapOf(
                "type" to JsonPrimitive("FeatureCollection"),
                "features" to JsonArray(features),
            )
        )
        return json.encodeToString(JsonObject.serializer(), root)
    }

    private fun round6(v: Double): Double = (v * 1_000_000.0).roundToLong() / 1_000_000.0
}
