package com.fengkao.timetable.data.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CampusGeoMathTest {

    private fun loadRealAssetMap(): CampusMapData {
        val candidates = listOf(
            File("src/main/assets/xinyu_campus.geojson"),
            File("app/src/main/assets/xinyu_campus.geojson"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("xinyu_campus.geojson not found from ${File(".").absolutePath}")
        return CampusMapRepository.parseGeoJson(file.readText(Charsets.UTF_8))
    }

    @Test
    fun parsesAllUpgradedCampusFeaturesHolesRoadsAndStructures() {
        val data = loadRealAssetMap()
        assertNotNull("校园外边界应被正确解析", data.boundary)
        assertTrue("应包含完整校内道路网（>= 90 条），实际=${data.roads.size}", data.roads.size >= 90)
        assertTrue("不应包含校外周边道路", data.roads.none { it.roadLevel == "outer" })
        assertTrue("应包含铺砖步道与台阶步道", data.roads.any { it.roadLevel == "brick_footway" } && data.roads.any { it.roadLevel == "stairs" })
        assertTrue("应包含真实绿化分区、花坛与行道树（>= 55 个），实际=${data.greens.size}", data.greens.size >= 55)
        assertTrue("应包含小花坛绿化要素", data.greens.any { it.subType == "flowerbed" })
        assertTrue("应包含连廊、大台阶与铺砖平地（>= 17 个），实际=${data.structures.size}", data.structures.size >= 17)
        assertTrue("应包含铺砖平地", data.structures.any { it.subType == "brick_plaza" })
        assertTrue("应包含 85 个以上交互建筑/设施要素", data.features.size >= 85)
        assertTrue("应包含标志地标图书馆钟楼", data.features.any { it.id == "library_clock_tower" && it.subType == "clock_tower" })
        assertTrue("应包含天鹅湖看台", data.features.any { it.id == "lake_grandstand" && it.subType == "grandstand" })

        // 行政楼应包含合并进去的露天中庭内环洞
        val admin = data.features.first { it.id == "admin_building" }
        assertEquals("行政楼应含 1 个镂空内环", 1, admin.holesLocal.size)
        val holeCenter = MapPoint(
            x = admin.holesLocal.first().map { it.x }.average().toFloat(),
            y = admin.holesLocal.first().map { it.y }.average().toFloat(),
        )
        assertFalse("镂空中庭中心不应被判为落在实体墙内", CampusGeoMath.pointInFeaturePolygon(holeCenter, admin))
    }

    @Test
    fun routesAlongCampusRoadNetworkBetweenLandmarks() {
        val data = loadRealAssetMap()
        val router = CampusRoadRouter(data)
        val southGate = data.features.first { it.id == "south_gate" }
        val library = data.features.first { it.id == "library" }
        val dorm9 = data.features.first { it.id == "dorm_9" }

        val gateToLib = router.findRoute(southGate.centerLocal, library)
        assertTrue("南门到图书馆应成功沿校内路网规划", gateToLib.alongRoad)
        assertTrue("沿路路径应包含多个拐点", gateToLib.waypoints.size >= 3)
        assertTrue("南门到图书馆步行距离应在合理区间内，实际=${gateToLib.totalMeters}", gateToLib.totalMeters in 400.0..1500.0)

        val libToDorm9 = router.findRoute(library.centerLocal, dorm9)
        assertTrue("图书馆到9栋应成功沿校内路网规划", libToDorm9.alongRoad)
        assertTrue("图书馆到9栋距离应在合理区间内，实际=${libToDorm9.totalMeters}", libToDorm9.totalMeters in 150.0..1200.0)
    }

    @Test
    fun detectsInsideBuildingAndOffCampusCorrectly() {
        val data = loadRealAssetMap()
        val library = data.features.first { it.id == "library" }

        val insideSnap = CampusGeoMath.resolveLocation(
            point = library.centerGeo,
            accuracyMeters = 5f,
            simulated = false,
            data = data,
        )
        assertTrue(insideSnap.insideCampus)
        assertEquals("library", insideSnap.currentFeature?.id)
        assertTrue(insideSnap.zoneLabel.contains("图书馆"))

        val outsideSnap = CampusGeoMath.resolveLocation(
            point = GeoPoint(lat = 28.6829, lng = 115.8582),
            accuracyMeters = 10f,
            simulated = false,
            data = data,
        )
        assertFalse(outsideSnap.insideCampus)
        assertTrue(outsideSnap.zoneLabel.contains("校外"))
    }

    @Test
    fun matchesTimetableClassroomsAccurately() {
        val data = loadRealAssetMap()

        assertEquals("main_a", CampusGeoMath.matchPlaceToFeature("主A-302", data.features)?.id)
        assertEquals("main_c", CampusGeoMath.matchPlaceToFeature("主C 204", data.features)?.id)
        assertEquals("main_d", CampusGeoMath.matchPlaceToFeature("主D楼105", data.features)?.id)
        assertEquals("main_annex_east", CampusGeoMath.matchPlaceToFeature("主附东201", data.features)?.id)
        assertEquals("main_annex_west", CampusGeoMath.matchPlaceToFeature("主附西104", data.features)?.id)
        assertEquals("sci_b", CampusGeoMath.matchPlaceToFeature("理B-405机房", data.features)?.id)
        assertEquals("art_c", CampusGeoMath.matchPlaceToFeature("文C 208", data.features)?.id)
        assertEquals("gymnasium", CampusGeoMath.matchPlaceToFeature("体育馆羽毛球场", data.features)?.id)
        assertEquals("south_stadium", CampusGeoMath.matchPlaceToFeature("南操场", data.features)?.id)
    }

    @Test
    fun localMeterProjectionRoundTripsAndGcj02ShiftsReasonably() {
        val origin = GeoPoint(lat = 27.8619, lng = 114.9911)
        val target = GeoPoint(lat = 27.8640, lng = 114.9930)
        val local = CampusGeoMath.toLocalMeters(target, origin)
        val restored = CampusGeoMath.fromLocalMeters(local, origin)
        assertEquals(target.lat, restored.lat, 1e-6)
        assertEquals(target.lng, restored.lng, 1e-6)

        val gcj = CampusGeoMath.wgs84ToGcj02(origin)
        val shiftMeters = CampusGeoMath.distanceMeters(origin, gcj)
        assertTrue("GCJ-02 偏移量应在合理区间内，实际=$shiftMeters", shiftMeters in 100.0..900.0)
    }

    @Test
    fun surveySimplifierAndGeoJsonExporterWorkCleanly() {
        // 近似直线上的微小抖动点应被抽稀，但 90° 拐点必须保留
        val raw = listOf(
            SurveyCoord(27.86000, 114.99000),
            SurveyCoord(27.86020, 114.990003), // 偏移 ~0.3m，应抽掉
            SurveyCoord(27.86040, 114.989997), // 偏移 ~0.3m，应抽掉
            SurveyCoord(27.86060, 114.99000),  // 90° 拐点，应保留
            SurveyCoord(27.86060, 114.99040),  // 终点
        )
        val simplified = CampusSurveyStore.simplifyTrack(raw, toleranceMeters = 1.6)
        assertEquals(3, simplified.size)
        assertEquals(27.86060, simplified[1].lat, 1e-6)

        val draft = CampusSurveyDraft(
            paths = listOf(
                SurveyPath("p1", "广场穿行", SurveyPathType.Invisible, simplified, 1L)
            ),
            pois = listOf(
                SurveyPoi("s1", "蜜雪冰城", SurveyPoiKind.DrinkFood, SurveyCoord(27.8620, 114.9935), "9:00-22:00", 2L)
            ),
        )
        val exported = CampusSurveyStore.exportToGeoJson(draft)
        val reparsed = CampusMapRepository.parseGeoJson(exported)
        assertEquals(1, reparsed.roads.size)
        assertEquals(1, reparsed.features.size)
        assertEquals("蜜雪冰城", reparsed.features.first().name)
    }
}
