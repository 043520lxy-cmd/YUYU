package com.fengkao.timetable.data.campus

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class RawGpsFix(
    val point: GeoPoint,
    val accuracyMeters: Float,
    val timestampMs: Long,
)

/**
 * 纯 Android 系统定位与指南针朝向流（不依赖 Google Play Services / 商业定位 SDK）。
 * 同时监听 GPS 与网络定位，并优先采用精度更高的坐标。
 */
object CampusLocationTracker {

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun locationFlow(context: Context): Flow<RawGpsFix> = callbackFlow {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (manager == null || !hasLocationPermission(context)) {
            close()
            return@callbackFlow
        }

        var bestLocation: Location? = null

        fun emitIfBetter(location: Location) {
            val prev = bestLocation
            val isNewer = prev == null || (location.time - prev.time) > 15_000L
            val isMoreAccurate = prev == null || location.accuracy <= prev.accuracy + 15f
            if (isNewer || isMoreAccurate) {
                bestLocation = location
                trySend(
                    RawGpsFix(
                        point = GeoPoint(lat = location.latitude, lng = location.longitude),
                        accuracyMeters = location.accuracy.coerceAtLeast(3f),
                        timestampMs = location.time,
                    )
                )
            }
        }

        // 先尝试取最近一次缓存定位，避免冷启动等星期间界面空白
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )
        providers.mapNotNull { provider ->
            runCatching {
                if (manager.isProviderEnabled(provider)) manager.getLastKnownLocation(provider) else null
            }.getOrNull()
        }.maxByOrNull { it.time }?.let(::emitIfBetter)

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                emitIfBetter(location)
            }

            @Deprecated("Deprecated in Android API")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }

        val activeProviders = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        for (provider in activeProviders) {
            runCatching {
                if (manager.isProviderEnabled(provider)) {
                    manager.requestLocationUpdates(
                        provider,
                        2_000L,
                        1.5f,
                        listener,
                        Looper.getMainLooper(),
                    )
                }
            }
        }

        awaitClose {
            runCatching { manager.removeUpdates(listener) }
        }
    }

    /** 手机指南针方位角（度，0° = 正北，90° = 正东），用于绘制定位蓝点朝向光束。 */
    fun headingFlow(context: Context): Flow<Float> = callbackFlow {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        if (sensorManager == null) {
            close()
            return@callbackFlow
        }
        val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rotationSensor == null) {
            close()
            return@callbackFlow
        }

        val rotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var smoothed: Float? = null

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientation)
                val rawDeg = ((Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0).toFloat()
                val prev = smoothed
                val next = if (prev == null) {
                    rawDeg
                } else {
                    // 角度最短路径低通滤波，防止 359° <-> 1° 跳变抖动
                    var diff = rawDeg - prev
                    if (diff > 180f) diff -= 360f
                    if (diff < -180f) diff += 360f
                    (prev + diff * 0.18f + 360f) % 360f
                }
                smoothed = next
                trySend(next)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose {
            sensorManager.unregisterListener(listener)
        }
    }
}
