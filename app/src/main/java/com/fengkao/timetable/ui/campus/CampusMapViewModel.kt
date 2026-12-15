package com.fengkao.timetable.ui.campus

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fengkao.timetable.BuildConfig
import com.fengkao.timetable.data.campus.CampusCategory
import com.fengkao.timetable.data.campus.CampusFeature
import com.fengkao.timetable.data.campus.CampusGeoMath
import com.fengkao.timetable.data.campus.CampusLocationSnapshot
import com.fengkao.timetable.data.campus.CampusLocationTracker
import com.fengkao.timetable.data.campus.CampusMapData
import com.fengkao.timetable.data.campus.CampusMapRepository
import com.fengkao.timetable.data.campus.CampusRoadRouter
import com.fengkao.timetable.data.campus.CampusRouteResult
import com.fengkao.timetable.data.campus.CampusSurveyDraft
import com.fengkao.timetable.data.campus.CampusSurveyStore
import com.fengkao.timetable.data.campus.GeoPoint
import com.fengkao.timetable.data.campus.MapPoint
import com.fengkao.timetable.data.campus.SurveyCoord
import com.fengkao.timetable.data.campus.SurveyPath
import com.fengkao.timetable.data.campus.SurveyPathType
import com.fengkao.timetable.data.campus.SurveyPoi
import com.fengkao.timetable.data.campus.SurveyPoiKind
import com.fengkao.timetable.data.model.CourseBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface EntryLocationAction {
    data object StartTracking : EntryLocationAction
    data object RequestSystemPermission : EntryLocationAction
    data object Skip : EntryLocationAction
}

sealed interface LocateClickAction {
    data object FocusLocation : LocateClickAction
    data object RequestSystemPermission : LocateClickAction
    data class ShowReminderDialog(val openSettings: Boolean) : LocateClickAction
}

/**
 * 校园地图位置权限流转策略（纯函数，便于单测）：
 * 1. 进入地图时若尚未授权且未被系统永久拒绝，则先主动发起一次系统位置权限请求；
 * 2. 若用户未同意，后续点击「定位到我」或顶部位置条时再次弹出明确提醒（可重新授权或跳转系统设置）。
 */
internal object CampusLocationPermissionPolicy {

    fun decideOnMapEntry(
        hasPermission: Boolean,
        alreadyPromptedThisSession: Boolean,
        hasRequestedBefore: Boolean,
        shouldShowRationale: Boolean,
    ): EntryLocationAction = when {
        hasPermission -> EntryLocationAction.StartTracking
        alreadyPromptedThisSession -> EntryLocationAction.Skip
        !hasRequestedBefore || shouldShowRationale -> EntryLocationAction.RequestSystemPermission
        else -> EntryLocationAction.Skip
    }

    fun decideOnLocateClick(
        hasPermission: Boolean,
        hasRequestedBefore: Boolean,
        shouldShowRationale: Boolean,
    ): LocateClickAction = when {
        hasPermission -> LocateClickAction.FocusLocation
        !hasRequestedBefore -> LocateClickAction.RequestSystemPermission
        shouldShowRationale -> LocateClickAction.ShowReminderDialog(openSettings = false)
        else -> LocateClickAction.ShowReminderDialog(openSettings = true)
    }
}

sealed interface CameraCommand {
    val token: Long

    data class Overview(override val token: Long) : CameraCommand
    data class FocusPoint(
        val target: MapPoint,
        val targetScale: Float,
        override val token: Long,
    ) : CameraCommand
}

data class SurveyOverlayData(
    val savedPaths: List<List<MapPoint>> = emptyList(),
    val activePath: List<MapPoint> = emptyList(),
    val pois: List<Pair<String, MapPoint>> = emptyList(),
)

data class SurveyUiState(
    val panelOpen: Boolean = false,
    val draft: CampusSurveyDraft = CampusSurveyDraft(),
    val recordingType: SurveyPathType? = null,
    val activePoints: List<SurveyCoord> = emptyList(),
) {
    val isRecording: Boolean get() = recordingType != null
    val totalCount: Int get() = draft.paths.size + draft.pois.size
}

data class CampusMapUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val mapData: CampusMapData? = null,
    val selectedCategory: CampusCategory? = null,
    val selectedFeatureId: String? = null,
    val searchQuery: String = "",
    val hasLocationPermission: Boolean = false,
    val trackingLocation: Boolean = false,
    val simulatedPoint: GeoPoint? = null,
    val locationSnapshot: CampusLocationSnapshot? = null,
    val activeRoute: CampusRouteResult? = null,
    val headingDegrees: Float? = null,
    val todayCoursesByFeatureId: Map<String, List<CourseBlock>> = emptyMap(),
    val cameraCommand: CameraCommand? = null,
    val hintBanner: String? = null,
    val survey: SurveyUiState = SurveyUiState(),
) {
    val surveyOverlay: SurveyOverlayData
        get() {
            // 仅在打开 Debug 踩点工具面板或正在录制路径时显示采集辅助覆盖层，避免平时在正式地图上浮出细绿线
            if (!survey.panelOpen && !survey.isRecording) return SurveyOverlayData()
            val origin = mapData?.origin ?: return SurveyOverlayData()
            val saved = survey.draft.paths.map { path ->
                path.points.map { CampusGeoMath.toLocalMeters(it.toGeoPoint(), origin) }
            }
            val active = survey.activePoints.map { CampusGeoMath.toLocalMeters(it.toGeoPoint(), origin) }
            val pois = survey.draft.pois.map { poi ->
                poi.name to CampusGeoMath.toLocalMeters(poi.coord.toGeoPoint(), origin)
            }
            return SurveyOverlayData(savedPaths = saved, activePath = active, pois = pois)
        }

    val selectedFeature: CampusFeature?
        get() = mapData?.features?.firstOrNull { it.id == selectedFeatureId }

    val searchResults: List<CampusFeature>
        get() {
            val q = searchQuery.trim()
            val features = mapData?.features ?: return emptyList()
            if (q.isEmpty()) return emptyList()
            return features
                .filter { feat ->
                    feat.name.contains(q, ignoreCase = true) ||
                        feat.shortName.contains(q, ignoreCase = true) ||
                        feat.zone.contains(q, ignoreCase = true) ||
                        feat.aliases.any { it.contains(q, ignoreCase = true) }
                }
                .sortedWith(
                    compareByDescending<CampusFeature> {
                        it.shortName.equals(q, ignoreCase = true) || it.name.equals(q, ignoreCase = true)
                    }.thenBy { it.priority }
                )
                .take(8)
        }
}

class CampusMapViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(CampusMapUiState())
    val state: StateFlow<CampusMapUiState> = _state.asStateFlow()

    private val mapPrefs by lazy {
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private var locationJob: Job? = null
    private var headingJob: Job? = null
    private var lastRealFix: Pair<GeoPoint, Float>? = null
    private var pendingCourses: List<CourseBlock> = emptyList()
    private var roadRouter: CampusRoadRouter? = null
    private var commandSeq = 1L

    var hasAutoPromptedLocationOnEntry: Boolean = false
        private set

    fun markEntryLocationPrompted() {
        hasAutoPromptedLocationOnEntry = true
    }

    fun hasRequestedLocationPermission(): Boolean =
        mapPrefs.getBoolean(KEY_LOCATION_PERMISSION_REQUESTED, false)

    fun markLocationPermissionRequested() {
        mapPrefs.edit().putBoolean(KEY_LOCATION_PERMISSION_REQUESTED, true).apply()
    }

    init {
        loadMapData()
        if (BuildConfig.DEBUG) {
            loadSurveyDraft()
        }
        refreshPermissionState()
    }

    private fun loadSurveyDraft() = viewModelScope.launch {
        val loaded = withContext(Dispatchers.IO) { CampusSurveyStore.load(getApplication()) }
        _state.update { it.copy(survey = it.survey.copy(draft = loaded)) }
    }

    private fun persistSurveyDraft(draft: CampusSurveyDraft) = viewModelScope.launch(Dispatchers.IO) {
        CampusSurveyStore.save(getApplication(), draft)
    }

    private fun loadMapData() = viewModelScope.launch {
        runCatching {
            CampusMapRepository.load(getApplication())
        }.onSuccess { data ->
            roadRouter = CampusRoadRouter(data)
            _state.update { cur ->
                val matched = buildCourseMapping(pendingCourses, data.features)
                val snapshot = resolveCurrentSnapshot(cur.simulatedPoint, lastRealFix, data)
                val next = cur.copy(
                    loading = false,
                    error = null,
                    mapData = data,
                    todayCoursesByFeatureId = matched,
                    locationSnapshot = snapshot,
                )
                next.copy(activeRoute = computeActiveRoute(next))
            }
        }.onFailure { err ->
            _state.update { it.copy(loading = false, error = err.message ?: "校园地图数据加载失败") }
        }
    }

    fun updateTodayCourses(courses: List<CourseBlock>) {
        pendingCourses = courses
        val data = _state.value.mapData ?: return
        _state.update { it.copy(todayCoursesByFeatureId = buildCourseMapping(courses, data.features)) }
    }

    fun refreshPermissionState(focusOnGrant: Boolean = false): Boolean {
        val prevGranted = _state.value.hasLocationPermission
        val granted = CampusLocationTracker.hasLocationPermission(getApplication())
        _state.update {
            it.copy(
                hasLocationPermission = granted,
                hintBanner = if (granted && !prevGranted) null else it.hintBanner,
            )
        }
        if (granted) {
            startLocationTracking(focusOnFirstFix = focusOnGrant && !prevGranted)
        }
        return granted
    }

    fun onPermissionResult(granted: Boolean, focusOnGrant: Boolean = true) {
        _state.update {
            it.copy(
                hasLocationPermission = granted,
                hintBanner = if (granted) null else "未授予定位权限，点击定位按钮可再次开启，或长按地图体验模拟定位",
            )
        }
        if (granted) {
            startLocationTracking(focusOnFirstFix = focusOnGrant)
        }
    }

    fun startLocationTracking(focusOnFirstFix: Boolean = false) {
        if (!CampusLocationTracker.hasLocationPermission(getApplication())) return
        if (locationJob?.isActive == true) {
            if (focusOnFirstFix) focusMyLocation()
            return
        }
        _state.update { it.copy(trackingLocation = true) }

        var pendingFocus = focusOnFirstFix
        locationJob = viewModelScope.launch {
            CampusLocationTracker.locationFlow(getApplication()).collect { fix ->
                lastRealFix = fix.point to fix.accuracyMeters
                _state.update { cur ->
                    val data = cur.mapData ?: return@update cur
                    val snapshot = resolveCurrentSnapshot(cur.simulatedPoint, lastRealFix, data)
                    val cmd = if (pendingFocus && snapshot != null && snapshot.insideCampus && cur.simulatedPoint == null) {
                        pendingFocus = false
                        CameraCommand.FocusPoint(snapshot.localPoint, 1.8f, nextToken())
                    } else {
                        cur.cameraCommand
                    }
                    val updatedSurvey = appendSurveyPointIfRecording(
                        cur.survey,
                        fix.point,
                        fix.accuracyMeters,
                        force = false,
                    )
                    val next = cur.copy(
                        locationSnapshot = snapshot,
                        cameraCommand = cmd,
                        survey = updatedSurvey,
                    )
                    next.copy(activeRoute = computeActiveRoute(next))
                }
            }
        }

        if (headingJob?.isActive != true) {
            headingJob = viewModelScope.launch {
                CampusLocationTracker.headingFlow(getApplication()).collect { deg ->
                    _state.update { it.copy(headingDegrees = deg) }
                }
            }
        }
    }

    fun stopLocationTracking() {
        locationJob?.cancel()
        locationJob = null
        headingJob?.cancel()
        headingJob = null
        _state.update { it.copy(trackingLocation = false) }
    }

    fun selectCategory(category: CampusCategory?) {
        _state.update { cur ->
            val next = if (cur.selectedCategory == category) null else category
            cur.copy(selectedCategory = next)
        }
    }

    fun selectFeature(feature: CampusFeature?, focusCamera: Boolean = true) {
        _state.update { cur ->
            val cmd = if (focusCamera && feature != null) {
                val targetScale = when {
                    feature.category == CampusCategory.Water -> 1.8f
                    feature.category == CampusCategory.Sports -> 2.0f
                    else -> 2.55f
                }
                CameraCommand.FocusPoint(feature.centerLocal, targetScale, nextToken())
            } else {
                cur.cameraCommand
            }
            val next = cur.copy(
                selectedFeatureId = feature?.id,
                searchQuery = if (feature != null) "" else cur.searchQuery,
                cameraCommand = cmd,
            )
            next.copy(activeRoute = computeActiveRoute(next))
        }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun clearSearch() {
        _state.update { it.copy(searchQuery = "") }
    }

    /** 定位按钮：若在校园内（或处于模拟位置）聚焦自己；若在校外给出友好提示并复位校园全景。 */
    fun focusMyLocation() {
        val cur = _state.value
        val snap = cur.locationSnapshot
        when {
            snap != null && snap.insideCampus -> {
                _state.update {
                    it.copy(
                        cameraCommand = CameraCommand.FocusPoint(snap.localPoint, 1.8f, nextToken()),
                        hintBanner = null,
                    )
                }
            }
            snap != null && !snap.insideCampus -> {
                _state.update {
                    it.copy(
                        cameraCommand = CameraCommand.Overview(nextToken()),
                        hintBanner = "检测到你当前位于校外，长按校园任意处可体验模拟定位",
                    )
                }
            }
            else -> {
                _state.update {
                    it.copy(
                        hintBanner = "正在获取定位信号，也可长按地图体验模拟定位",
                    )
                }
            }
        }
    }

    /** 长按地图设置模拟位置（方便新生在校外提前探索距离与片区）。 */
    fun setSimulatedLocationAt(localPoint: MapPoint) {
        val data = _state.value.mapData ?: return
        val geo = CampusGeoMath.fromLocalMeters(localPoint, data.origin)
        _state.update { cur ->
            val snap = CampusGeoMath.resolveLocation(geo, 5f, simulated = true, data = data)
            val updatedSurvey = appendSurveyPointIfRecording(cur.survey, geo, 5f, force = false)
            val next = cur.copy(
                simulatedPoint = geo,
                locationSnapshot = snap,
                survey = updatedSurvey,
                hintBanner = "已切换模拟位置：${snap.zoneLabel.removePrefix("模拟位置 · ")}",
            )
            next.copy(activeRoute = computeActiveRoute(next))
        }
    }

    /** 快捷演示漫游：一键模拟站在南门（适合在校外的新生体验）。 */
    fun toggleQuickSimulation() {
        val cur = _state.value
        val data = cur.mapData ?: return
        if (cur.simulatedPoint != null) {
            _state.update {
                val next = it.copy(
                    simulatedPoint = null,
                    locationSnapshot = resolveCurrentSnapshot(null, lastRealFix, data),
                    hintBanner = "已退出模拟定位",
                )
                next.copy(activeRoute = computeActiveRoute(next))
            }
        } else {
            val southGate = data.features.firstOrNull { it.id == "south_gate" }
            val targetGeo = southGate?.centerGeo ?: data.origin
            val snap = CampusGeoMath.resolveLocation(targetGeo, 5f, simulated = true, data = data)
            _state.update {
                val next = it.copy(
                    simulatedPoint = targetGeo,
                    locationSnapshot = snap,
                    cameraCommand = CameraCommand.FocusPoint(snap.localPoint, 1.8f, nextToken()),
                    hintBanner = "已模拟位于南门，长按地图任意位置可随时移动",
                )
                next.copy(activeRoute = computeActiveRoute(next))
            }
        }
    }

    fun resetOverview() {
        _state.update {
            it.copy(
                cameraCommand = CameraCommand.Overview(nextToken()),
            )
        }
    }

    fun focusPlaceFromTimetable(place: String) {
        val data = _state.value.mapData ?: return
        val matched = CampusGeoMath.matchPlaceToFeature(place, data.features) ?: return
        selectFeature(matched, focusCamera = true)
    }

    fun dismissHint() {
        _state.update { it.copy(hintBanner = null) }
    }

    fun consumeCameraCommand(token: Long) {
        _state.update { cur ->
            if (cur.cameraCommand?.token == token) cur.copy(cameraCommand = null) else cur
        }
    }

    // ---------------- Debug 专属实地踩点工具 ----------------

    fun toggleSurveyPanel() {
        if (!BuildConfig.DEBUG) return
        _state.update { cur ->
            cur.copy(survey = cur.survey.copy(panelOpen = !cur.survey.panelOpen))
        }
    }

    fun startPathRecording(type: SurveyPathType) {
        if (!BuildConfig.DEBUG) return
        _state.update { cur ->
            val loc = cur.locationSnapshot
            val initial = if (loc != null && loc.accuracyMeters <= 30f) {
                listOf(
                    SurveyCoord(
                        lat = loc.point.lat,
                        lng = loc.point.lng,
                        accuracy = loc.accuracyMeters,
                        timeMs = System.currentTimeMillis(),
                    )
                )
            } else {
                emptyList()
            }
            cur.copy(
                survey = cur.survey.copy(
                    panelOpen = true,
                    recordingType = type,
                    activePoints = initial,
                ),
                hintBanner = "开始录制「${type.label}」，沿路行走即可自动打点",
            )
        }
    }

    fun addManualPathVertex() {
        if (!BuildConfig.DEBUG) return
        _state.update { cur ->
            val loc = cur.locationSnapshot
            if (loc == null) {
                return@update cur.copy(hintBanner = "暂无定位信号，请先打开定位或长按模拟位置")
            }
            val updated = appendSurveyPointIfRecording(cur.survey, loc.point, loc.accuracyMeters, force = true)
            cur.copy(
                survey = updated,
                hintBanner = "已记录拐点（共 ${updated.activePoints.size} 个点）",
            )
        }
    }

    fun finishPathRecording(customName: String = "") {
        if (!BuildConfig.DEBUG) return
        val cur = _state.value
        val type = cur.survey.recordingType ?: return
        val rawPts = cur.survey.activePoints
        if (rawPts.size < 2) {
            _state.update {
                it.copy(
                    survey = it.survey.copy(recordingType = null, activePoints = emptyList()),
                    hintBanner = "采集点数不足 2 个，已取消本次路线录制",
                )
            }
            return
        }
        val simplified = CampusSurveyStore.simplifyTrack(rawPts, toleranceMeters = 1.6)
        val newPath = SurveyPath(
            id = "path_${System.currentTimeMillis()}",
            name = customName.trim().ifBlank { type.geoName },
            type = type,
            points = simplified,
            createdAtMs = System.currentTimeMillis(),
        )
        val newDraft = cur.survey.draft.copy(paths = cur.survey.draft.paths + newPath)
        persistSurveyDraft(newDraft)
        _state.update {
            it.copy(
                survey = it.survey.copy(
                    draft = newDraft,
                    recordingType = null,
                    activePoints = emptyList(),
                ),
                hintBanner = "已保存「${newPath.name}」（${rawPts.size} 点抽稀为 ${simplified.size} 点）",
            )
        }
    }

    fun cancelPathRecording() {
        if (!BuildConfig.DEBUG) return
        _state.update {
            it.copy(
                survey = it.survey.copy(recordingType = null, activePoints = emptyList()),
                hintBanner = "已取消当前路线录制",
            )
        }
    }

    fun addSurveyPoi(name: String, kind: SurveyPoiKind, tips: String = "") {
        if (!BuildConfig.DEBUG) return
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val cur = _state.value
        val loc = cur.locationSnapshot
        if (loc == null) {
            _state.update { it.copy(hintBanner = "暂无定位信号，请先打开定位或长按模拟位置") }
            return
        }
        val poi = SurveyPoi(
            id = "poi_${System.currentTimeMillis()}",
            name = cleanName,
            kind = kind,
            coord = SurveyCoord(
                lat = loc.point.lat,
                lng = loc.point.lng,
                accuracy = loc.accuracyMeters,
                timeMs = System.currentTimeMillis(),
            ),
            tips = tips.trim(),
            createdAtMs = System.currentTimeMillis(),
        )
        val newDraft = cur.survey.draft.copy(pois = cur.survey.draft.pois + poi)
        persistSurveyDraft(newDraft)
        _state.update {
            it.copy(
                survey = it.survey.copy(draft = newDraft),
                hintBanner = "已标记「$cleanName」（精度 ±${loc.accuracyMeters.toInt()}m）",
            )
        }
    }

    fun deleteSurveyPath(id: String) {
        val newDraft = _state.value.survey.draft.copy(
            paths = _state.value.survey.draft.paths.filterNot { it.id == id }
        )
        persistSurveyDraft(newDraft)
        _state.update { it.copy(survey = it.survey.copy(draft = newDraft)) }
    }

    fun deleteSurveyPoi(id: String) {
        val newDraft = _state.value.survey.draft.copy(
            pois = _state.value.survey.draft.pois.filterNot { it.id == id }
        )
        persistSurveyDraft(newDraft)
        _state.update { it.copy(survey = it.survey.copy(draft = newDraft)) }
    }

    fun clearSurveyDraft() {
        val empty = CampusSurveyDraft()
        persistSurveyDraft(empty)
        _state.update {
            it.copy(
                survey = it.survey.copy(draft = empty, recordingType = null, activePoints = emptyList()),
                hintBanner = "已清空全部踩点记录",
            )
        }
    }

    fun exportSurveyGeoJson(): String = CampusSurveyStore.exportToGeoJson(_state.value.survey.draft)

    private fun appendSurveyPointIfRecording(
        survey: SurveyUiState,
        point: GeoPoint,
        accuracyMeters: Float,
        force: Boolean,
    ): SurveyUiState {
        if (!survey.isRecording) return survey
        if (!force && accuracyMeters > 26f) return survey
        val last = survey.activePoints.lastOrNull()
        if (!force && last != null) {
            val dist = CampusGeoMath.distanceMeters(last.toGeoPoint(), point)
            if (dist < 3.0) return survey
        }
        val coord = SurveyCoord(
            lat = point.lat,
            lng = point.lng,
            accuracy = accuracyMeters,
            timeMs = System.currentTimeMillis(),
        )
        return survey.copy(activePoints = survey.activePoints + coord)
    }

    private fun nextToken(): Long = ++commandSeq

    private fun computeActiveRoute(uiState: CampusMapUiState): CampusRouteResult? {
        val router = roadRouter ?: return null
        val loc = uiState.locationSnapshot ?: return null
        if (!loc.insideCampus) return null
        val target = uiState.selectedFeature ?: return null
        return router.findRoute(loc.localPoint, target)
    }

    private fun resolveCurrentSnapshot(
        simulatedPoint: GeoPoint?,
        realFix: Pair<GeoPoint, Float>?,
        data: CampusMapData,
    ): CampusLocationSnapshot? {
        if (simulatedPoint != null) {
            return CampusGeoMath.resolveLocation(simulatedPoint, 5f, simulated = true, data = data)
        }
        val (pt, acc) = realFix ?: return null
        return CampusGeoMath.resolveLocation(pt, acc, simulated = false, data = data)
    }

    private fun buildCourseMapping(
        courses: List<CourseBlock>,
        features: List<CampusFeature>,
    ): Map<String, List<CourseBlock>> {
        if (courses.isEmpty() || features.isEmpty()) return emptyMap()
        val result = linkedMapOf<String, MutableList<CourseBlock>>()
        for (course in courses) {
            val matched = CampusGeoMath.matchPlaceToFeature(course.place, features) ?: continue
            result.getOrPut(matched.id) { mutableListOf() }.add(course)
        }
        return result
    }

    override fun onCleared() {
        stopLocationTracking()
        super.onCleared()
    }

    private companion object {
        const val PREFS_NAME = "campus_map_prefs"
        const val KEY_LOCATION_PERMISSION_REQUESTED = "location_permission_requested"
    }
}
