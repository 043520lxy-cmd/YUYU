package com.fengkao.timetable.widget

import android.content.Context
import com.fengkao.timetable.R
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Widget 天气：与课程信息解耦的辅助模块（新余学院主校区坐标，15 分钟缓存）；
 * 按 WMO weather_code 映射晴/多云/雨/雪多态图标，拉取失败静默隐藏，绝不阻塞主渲染。
 */
object WidgetWeather {

    enum class Kind { SUN, CLOUD, RAIN, SNOW }

    data class Info(
        /** Open-Meteo WMO weather_code */
        val code: Int,
        val temp: Int,
    )

    // 新余学院主校区（江西省新余市高新区阳光大道 2666 号，与 xinyu_campus.geojson 对齐）
    private const val CAMPUS_LAT = 27.863
    private const val CAMPUS_LNG = 114.991

    private const val PREFS = "widget_weather_cache"
    private const val KEY_JSON = "json"
    private const val KEY_TS = "ts"
    private const val FRESH_MS = 15 * 60 * 1000L

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    }

    fun kindForCode(code: Int): Kind = when (code) {
        0, 1 -> Kind.SUN
        2, 3, 45, 48 -> Kind.CLOUD
        71, 73, 75, 77, 85, 86 -> Kind.SNOW
        in 51..67, in 80..82, in 95..99 -> Kind.RAIN
        else -> Kind.CLOUD
    }

    fun iconRes(code: Int): Int = when (kindForCode(code)) {
        Kind.SUN -> R.drawable.i_weather_sun
        Kind.CLOUD -> R.drawable.i_weather_cloud
        Kind.RAIN -> R.drawable.i_rain
        Kind.SNOW -> R.drawable.i_weather_snow
    }

    fun cached(context: Context): Info? {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_JSON, null) ?: return null
        return runCatching { fromJson(JSONObject(raw)) }.getOrNull()
    }

    fun isFresh(context: Context): Boolean {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return System.currentTimeMillis() - sp.getLong(KEY_TS, 0L) < FRESH_MS
    }

    private fun store(context: Context, info: Info) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_JSON, toJson(info).toString())
                .putLong(KEY_TS, System.currentTimeMillis())
                .apply()
        }
    }

    /** 后台线程拉取最新天气，回调带回新值（失败回调 null，不影响现有显示） */
    fun refreshAsync(context: Context, onDone: (Info?) -> Unit) {
        val app = context.applicationContext
        Thread {
            val fresh = fetch()
            if (fresh != null) store(app, fresh)
            runCatching { onDone(fresh) }
        }.start()
    }

    private fun toJson(i: Info) = JSONObject().put("c", i.code).put("t", i.temp)

    private fun fromJson(o: JSONObject) =
        Info(o.optInt("c", 3), o.optInt("t", 0))

    private fun fetch(): Info? = runCatching {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$CAMPUS_LAT&longitude=$CAMPUS_LNG" +
            "&current=temperature_2m,weather_code" +
            "&timezone=Asia%2FShanghai"
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            val body = resp.body?.string() ?: return null
            val root = JSONObject(body)
            val cur = root.optJSONObject("current") ?: return null
            val temp = cur.optDouble("temperature_2m", Double.NaN)
            if (temp.isNaN()) return null
            Info(cur.optInt("weather_code", 3), kotlin.math.round(temp).toInt())
        }
    }.getOrNull()
}
