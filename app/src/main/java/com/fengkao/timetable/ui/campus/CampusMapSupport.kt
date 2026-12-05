package com.fengkao.timetable.ui.campus

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.graphics.Color
import com.fengkao.timetable.data.campus.CampusCategory
import com.fengkao.timetable.data.campus.CampusFeature
import com.fengkao.timetable.data.campus.CampusGeoMath
import com.fengkao.timetable.ui.theme.IsDark

/**
 * 校园矢量地图双主题配色（浅色：淡雅苹果地图风；深色：沉稳暗石板蓝绿风）。
 * 保持与液态玻璃浮层的高对比度与层次感。
 */
data class CampusMapColors(
    val outerBg: Color,
    val campusGround: Color,
    val campusBorder: Color,
    val roadCasing: Color,
    val roadFill: Color,
    val shadow: Color,
    val labelText: Color,
    val labelHalo: Color,
    val selectedStroke: Color,
    val routeLine: Color,
    val locationBlue: Color,
    val locationHalo: Color,
    val courseBadge: Color,
)

fun currentCampusMapColors(): CampusMapColors = if (IsDark) {
    CampusMapColors(
        outerBg = Color(0xFF0E1117),
        campusGround = Color(0xFF171E26),
        campusBorder = Color(0xFF2D3A4A),
        roadCasing = Color(0xFF1E2630),
        roadFill = Color(0xFF2B3543),
        shadow = Color(0x55000000),
        labelText = Color(0xF2F2F5FA),
        labelHalo = Color(0xCC0D1117),
        selectedStroke = Color(0xFF6BB1FF),
        routeLine = Color(0xFF5CA8FF),
        locationBlue = Color(0xFF3B8BFF),
        locationHalo = Color(0x403B8BFF),
        courseBadge = Color(0xFFFF7A59),
    )
} else {
    CampusMapColors(
        outerBg = Color(0xFFEBEFF3),
        campusGround = Color(0xFFF3F7F1),
        campusBorder = Color(0xFFC5D5C4),
        roadCasing = Color(0xFFD5DCE3),
        roadFill = Color(0xFFFFFFFF),
        shadow = Color(0x221A2634),
        labelText = Color(0xFF1D2430),
        labelHalo = Color(0xE8FFFFFF),
        selectedStroke = Color(0xFF174B8E),
        routeLine = Color(0xFF174B8E),
        locationBlue = Color(0xFF1976F3),
        locationHalo = Color(0x331976F3),
        courseBadge = Color(0xFFE55336),
    )
}

/** 各类建筑/区域在地图上的填充色与描边色。 */
fun categoryFillColor(category: CampusCategory, dark: Boolean = IsDark): Color = if (dark) {
    when (category) {
        CampusCategory.Teaching -> Color(0xFF263B59)
        CampusCategory.Dorm -> Color(0xFF3A2F4F)
        CampusCategory.Dining -> Color(0xFF4A3520)
        CampusCategory.Sports -> Color(0xFF1D4432)
        CampusCategory.Service -> Color(0xFF224249)
        CampusCategory.Water -> Color(0xFF163B5C)
        CampusCategory.Gate -> Color(0xFF4D2B27)
        CampusCategory.Parking -> Color(0xFF24303E)
        CampusCategory.Green -> Color(0xFF1E4229)
        else -> Color(0xFF26303D)
    }
} else {
    when (category) {
        CampusCategory.Teaching -> Color(0xFFCFE2FA)
        CampusCategory.Dorm -> Color(0xFFE4DAF8)
        CampusCategory.Dining -> Color(0xFFFDE2C2)
        CampusCategory.Sports -> Color(0xFFC7EBD4)
        CampusCategory.Service -> Color(0xFFCAEBE9)
        CampusCategory.Water -> Color(0xFFACD8F8)
        CampusCategory.Gate -> Color(0xFFF8D0C6)
        CampusCategory.Parking -> Color(0xFFD2DBE5)
        CampusCategory.Green -> Color(0xFFBCE3A8)
        else -> Color(0xFFE1E6EC)
    }
}

fun categoryStrokeColor(category: CampusCategory, dark: Boolean = IsDark): Color = if (dark) {
    when (category) {
        CampusCategory.Teaching -> Color(0xFF5D92DB)
        CampusCategory.Dorm -> Color(0xFF9F84D6)
        CampusCategory.Dining -> Color(0xFFD99A4E)
        CampusCategory.Sports -> Color(0xFF4FBF86)
        CampusCategory.Service -> Color(0xFF58B8C7)
        CampusCategory.Water -> Color(0xFF3E84BD)
        CampusCategory.Gate -> Color(0xFFE57B6B)
        CampusCategory.Parking -> Color(0xFF6B8FB8)
        CampusCategory.Green -> Color(0xFF56B870)
        else -> Color(0xFF4C596B)
    }
} else {
    when (category) {
        CampusCategory.Teaching -> Color(0xFF4A7EC4)
        CampusCategory.Dorm -> Color(0xFF7D5CC2)
        CampusCategory.Dining -> Color(0xFFD17D24)
        CampusCategory.Sports -> Color(0xFF369B66)
        CampusCategory.Service -> Color(0xFF2E9199)
        CampusCategory.Water -> Color(0xFF59A3DC)
        CampusCategory.Gate -> Color(0xFFC9503B)
        CampusCategory.Parking -> Color(0xFF52769E)
        CampusCategory.Green -> Color(0xFF4E944F)
        else -> Color(0xFF98A4B3)
    }
}

/** 外部地图 App 枚举（跳转前自动把 WGS-84 转为对应国内坐标系）。 */
enum class ExternalMapApp(
    val packageName: String,
    val label: String,
) {
    Amap("com.autonavi.minimap", "高德地图"),
    Baidu("com.baidu.BaiduMap", "百度地图"),
    Tencent("com.tencent.map", "腾讯地图"),
}

object CampusExternalNavigator {

    fun installedApps(context: Context): List<ExternalMapApp> {
        val pm = context.packageManager
        return ExternalMapApp.entries.filter { app ->
            runCatching {
                pm.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES)
                true
            }.getOrDefault(false)
        }
    }

    /** 拉起指定外部地图步行导航；若失败则回退系统通用 geo: URI。 */
    fun openNavigation(context: Context, feature: CampusFeature, preferred: ExternalMapApp? = null): Boolean {
        val encodedName = Uri.encode("新余学院 ${feature.name}")
        val gcj = CampusGeoMath.wgs84ToGcj02(feature.centerGeo)
        val bd = CampusGeoMath.wgs84ToBd09(feature.centerGeo)

        val targets = preferred?.let { listOf(it) } ?: installedApps(context)
        for (app in targets) {
            val uri = when (app) {
                ExternalMapApp.Amap -> Uri.parse(
                    "amapuri://route/plan/?dlat=${gcj.lat}&dlon=${gcj.lng}&dname=$encodedName&dev=0&t=2"
                )
                ExternalMapApp.Baidu -> Uri.parse(
                    "baidumap://map/direction?destination=name:$encodedName|latlng:${bd.lat},${bd.lng}&coord_type=bd09ll&mode=walking&src=com.fengkao.timetable"
                )
                ExternalMapApp.Tencent -> Uri.parse(
                    "qqmap://map/routeplan?type=walk&to=$encodedName&tocoord=${gcj.lat},${gcj.lng}&referer=yuyu"
                )
            }
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(app.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }

        // 通用地理 URI 兜底
        val fallbackUri = Uri.parse("geo:${gcj.lat},${gcj.lng}?q=${gcj.lat},${gcj.lng}($encodedName)")
        val fallback = Intent(Intent.ACTION_VIEW, fallbackUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(fallback); true }.getOrDefault(false)
    }
}
