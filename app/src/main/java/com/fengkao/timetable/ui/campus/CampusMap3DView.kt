package com.fengkao.timetable.ui.campus

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.fengkao.timetable.data.campus.CampusCategory
import com.fengkao.timetable.data.campus.CampusFeature
import com.fengkao.timetable.data.campus.CampusLocationSnapshot
import com.fengkao.timetable.data.campus.CampusMapData
import com.fengkao.timetable.data.campus.CampusRouteResult
import com.fengkao.timetable.data.campus.MapPoint
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.IsDark
import org.json.JSONArray
import org.json.JSONObject

private const val CAMPUS_3D_URL = "https://appassets.androidplatform.net/assets/campus3d/index.html"

/**
 * 本地离线 Three.js 3D 校园地图视图（基于 WebViewAssetLoader + WebGL2 + 双向 JS 桥接）：
 * - 100% 离线加载 assets/campus3d/ 与 assets/xinyu_campus.geojson，零网络延迟
 * - 强制修正国产 ROM 下 ES Module (.js) 与 .geojson 的 MIME 类型
 * - 实时同步深浅色昼夜主题、分类高亮、选中建筑、今日课程标记、GPS 蓝点与相机飞行指令
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CampusMap3DView(
    mapData: CampusMapData,
    selectedCategory: CampusCategory?,
    selectedFeatureId: String?,
    todayCourseFeatureIds: Set<String>,
    locationSnapshot: CampusLocationSnapshot?,
    activeRoute: CampusRouteResult?,
    lightingMode: String = if (IsDark) "night" else "day",
    immersiveMode: Boolean = false,
    tourMode: String = "none",
    showLabels: Boolean = true,
    surveyOverlay: SurveyOverlayData = SurveyOverlayData(),
    headingDegrees: Float?,
    cameraCommand: CameraCommand?,
    onCameraCommandConsumed: (Long) -> Unit,
    onFeatureTap: (CampusFeature?) -> Unit,
    onMapLongPress: (MapPoint) -> Unit,
    onImmersiveTap: () -> Unit = {},
    onTourCaption: (String, String) -> Unit = { _, _ -> },
    onTourModeChanged: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val dark = IsDark

    var sceneReady by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val latestMapData by rememberUpdatedState(mapData)
    val latestOnTap by rememberUpdatedState(onFeatureTap)
    val latestOnLongPress by rememberUpdatedState(onMapLongPress)
    val latestOnImmersiveTap by rememberUpdatedState(onImmersiveTap)
    val latestOnTourCaption by rememberUpdatedState(onTourCaption)
    val latestOnTourModeChanged by rememberUpdatedState(onTourModeChanged)

    val assetLoader = remember(context) {
        val rawHandler = WebViewAssetLoader.AssetsPathHandler(context)
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/") { path ->
                val resp = rawHandler.handle(path) ?: return@addPathHandler null
                val fixedMime = when {
                    path.endsWith(".js", ignoreCase = true) || path.endsWith(".mjs", ignoreCase = true) ->
                        "application/javascript"
                    path.endsWith(".geojson", ignoreCase = true) || path.endsWith(".json", ignoreCase = true) ->
                        "application/json"
                    path.endsWith(".css", ignoreCase = true) ->
                        "text/css"
                    path.endsWith(".html", ignoreCase = true) ->
                        "text/html"
                    else -> resp.mimeType
                }
                if (fixedMime != resp.mimeType) {
                    WebResourceResponse(fixedMime, resp.encoding ?: "utf-8", resp.data)
                } else {
                    resp
                }
            }
            .build()
    }

    val webView = remember(context) {
        WebView(context).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            setBackgroundColor(if (dark) AndroidColor.parseColor("#0F1C33") else AndroidColor.parseColor("#C8E4FB"))
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setOnTouchListener { view, _ ->
                view.parent?.requestDisallowInterceptTouchEvent(true)
                false
            }

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
            }

            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun onSceneReady() {
                        mainHandler.post { sceneReady = true }
                    }

                    @JavascriptInterface
                    fun onFeatureSelected(featureId: String) {
                        mainHandler.post {
                            val feat = if (featureId.isBlank()) null
                            else latestMapData.features.firstOrNull { it.id == featureId }
                            if (feat != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            latestOnTap(feat)
                        }
                    }

                    @JavascriptInterface
                    fun onMapLongPress(localX: Double, localZ: Double) {
                        mainHandler.post {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            latestOnLongPress(MapPoint(localX.toFloat(), localZ.toFloat()))
                        }
                    }

                    @JavascriptInterface
                    fun onImmersiveTap() {
                        mainHandler.post {
                            latestOnImmersiveTap()
                        }
                    }

                    @JavascriptInterface
                    fun onTourCaption(title: String, subtitle: String) {
                        mainHandler.post {
                            latestOnTourCaption(title, subtitle)
                        }
                    }

                    @JavascriptInterface
                    fun onTourModeChanged(mode: String) {
                        mainHandler.post {
                            latestOnTourModeChanged(mode)
                        }
                    }
                },
                "AndroidBridge",
            )

            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)
            }

            loadUrl(CAMPUS_3D_URL)
        }
    }

    DisposableEffect(webView) {
        webView.onResume()
        onDispose {
            webView.onPause()
            webView.destroy()
        }
    }

    // 同步模拟城市三态光影（晴朗暖阳 day / 黄金日落 sunset / 万家灯火 night）
    LaunchedEffect(sceneReady, lightingMode) {
        if (!sceneReady) return@LaunchedEffect
        val modeArg = JSONObject.quote(lightingMode)
        webView.evaluateJavascript("window.campus3d?.setLightingMode($modeArg);", null)
    }

    // 同步沉浸式逛校园状态、地标显隐与电影级运镜展示模式
    LaunchedEffect(sceneReady, immersiveMode) {
        if (!sceneReady) return@LaunchedEffect
        webView.evaluateJavascript("window.campus3d?.setImmersiveMode($immersiveMode);", null)
    }

    LaunchedEffect(sceneReady, showLabels) {
        if (!sceneReady) return@LaunchedEffect
        webView.evaluateJavascript("window.campus3d?.setLabelsVisible($showLabels);", null)
    }

    LaunchedEffect(sceneReady, tourMode) {
        if (!sceneReady) return@LaunchedEffect
        val tourArg = JSONObject.quote(tourMode)
        webView.evaluateJavascript("window.campus3d?.setTourMode($tourArg);", null)
    }

    // 同步分类动态片区高亮
    LaunchedEffect(sceneReady, selectedCategory) {
        if (!sceneReady) return@LaunchedEffect
        val keyArg = selectedCategory?.key?.let { JSONObject.quote(it) } ?: "null"
        webView.evaluateJavascript("window.campus3d?.setCategory($keyArg);", null)
    }

    // 同步选中建筑
    LaunchedEffect(sceneReady, selectedFeatureId) {
        if (!sceneReady) return@LaunchedEffect
        val idArg = selectedFeatureId?.let { JSONObject.quote(it) } ?: "null"
        webView.evaluateJavascript("window.campus3d?.setSelectedFeature($idArg, false);", null)
    }

    // 同步沿路步行导航路线
    LaunchedEffect(sceneReady, activeRoute) {
        if (!sceneReady) return@LaunchedEffect
        val route = activeRoute
        if (route == null || route.waypoints.size < 2) {
            webView.evaluateJavascript("window.campus3d?.setRoute(null, false);", null)
        } else {
            val arr = JSONArray()
            route.waypoints.forEach { pt ->
                arr.put(JSONArray().put(pt.x.toDouble()).put(pt.y.toDouble()))
            }
            webView.evaluateJavascript("window.campus3d?.setRoute($arr, ${route.alongRoad});", null)
        }
    }

    // 同步 Debug 踩点实时预览层
    LaunchedEffect(sceneReady, surveyOverlay) {
        if (!sceneReady) return@LaunchedEffect
        val savedArr = JSONArray().apply {
            surveyOverlay.savedPaths.forEach { path ->
                put(JSONArray().apply {
                    path.forEach { pt -> put(JSONArray().put(pt.x.toDouble()).put(pt.y.toDouble())) }
                })
            }
        }
        val activeArr = JSONArray().apply {
            surveyOverlay.activePath.forEach { pt ->
                put(JSONArray().put(pt.x.toDouble()).put(pt.y.toDouble()))
            }
        }
        val poisArr = JSONArray().apply {
            surveyOverlay.pois.forEach { (_, pt) ->
                put(JSONArray().put(pt.x.toDouble()).put(pt.y.toDouble()))
            }
        }
        webView.evaluateJavascript("window.campus3d?.setSurveyOverlay($savedArr, $activeArr, $poisArr);", null)
    }

    // 同步今日课表所在教学楼悬浮标记
    LaunchedEffect(sceneReady, todayCourseFeatureIds) {
        if (!sceneReady) return@LaunchedEffect
        val jsonIds = JSONArray(todayCourseFeatureIds.toList()).toString()
        webView.evaluateJavascript("window.campus3d?.setTodayCourses($jsonIds);", null)
    }

    // 同步实时 / 模拟定位与指南针朝向
    LaunchedEffect(sceneReady, locationSnapshot, headingDegrees) {
        if (!sceneReady) return@LaunchedEffect
        val snap = locationSnapshot
        if (snap == null || !snap.insideCampus) {
            webView.evaluateJavascript("window.campus3d?.setUserLocation(null, null, null, false, false);", null)
        } else {
            val headingJs = headingDegrees?.toString() ?: "null"
            webView.evaluateJavascript(
                "window.campus3d?.setUserLocation(${snap.localPoint.x}, ${snap.localPoint.y}, $headingJs, true, ${snap.simulated});",
                null,
            )
        }
    }

    // 响应相机飞行/复位命令
    LaunchedEffect(sceneReady, cameraCommand?.token) {
        if (!sceneReady) return@LaunchedEffect
        val cmd = cameraCommand ?: return@LaunchedEffect
        when (cmd) {
            is CameraCommand.Overview -> {
                webView.evaluateJavascript("window.campus3d?.resetOverview();", null)
            }
            is CameraCommand.FocusPoint -> {
                webView.evaluateJavascript(
                    "window.campus3d?.focusPoint(${cmd.target.x}, ${cmd.target.y}, ${cmd.targetScale});",
                    null,
                )
            }
        }
        onCameraCommandConsumed(cmd.token)
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize(),
        )
        if (!sceneReady) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BrandGreen)
            }
        }
    }
}
