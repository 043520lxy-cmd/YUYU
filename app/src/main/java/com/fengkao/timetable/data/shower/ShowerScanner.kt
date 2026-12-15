package com.fengkao.timetable.data.shower

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

data class NearbyShower(
    val name: String,
    val mac: String,
    val rssi: Int,
    val resolvedName: String? = null,
    val resolving: Boolean = false,
    val device: ShowerDevice? = null,
) {
    val displayName: String get() = resolvedName?.takeIf { it.isNotBlank() } ?: name
}

/** Finds nearby water meters for binding; valve control uses a separate GATT connection. */
class ShowerScanner(private val context: Context) {
    fun scan() = callbackFlow {
        val permissions = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        check(permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) { "请允许蓝牙扫描权限" }
        if (Build.VERSION.SDK_INT < 31) {
            val location = context.getSystemService(LocationManager::class.java)
            check(location.isLocationEnabled) { "扫描附近设备需要开启系统定位，设备绑定不会记录位置" }
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        check(adapter != null) { "此设备不支持蓝牙，可扫码或手动绑定" }
        check(adapter.isEnabled) { "请先开启蓝牙，再扫描附近设备" }
        val scanner = adapter.bluetoothLeScanner ?: error("蓝牙扫描暂不可用")
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                try {
                    val name = result.scanRecord?.deviceName ?: result.device.name ?: return
                    if (isShowerBroadcast(name)) trySend(NearbyShower(name, result.device.address, result.rssi))
                } catch (e: SecurityException) { close(e) }
            }
            override fun onBatchScanResults(results: MutableList<ScanResult>) { results.forEach { onScanResult(0, it) } }
            override fun onScanFailed(errorCode: Int) { close(IllegalStateException("蓝牙扫描失败（$errorCode），请稍后重试")) }
        }
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }
}

internal fun isShowerBroadcast(name: String) = name.contains("KLCXKJ-Water", ignoreCase = true)

internal fun normalizeShowerMacKey(mac: String): String =
    mac.replace(":", "").replace("-", "").uppercase()

/**
 * 合并新扫到的蓝牙广播记录：
 * - 按归一化 MAC 去重，保留已经查到的设备真实名称与解析中状态；
 * - 若本地已绑定设备中已有该 MAC，立即回填设备名称；
 * - 按信号强度（RSSI）降序排列。
 */
internal fun mergeNearbyShower(
    current: List<NearbyShower>,
    scanned: NearbyShower,
    knownDevice: ShowerDevice? = null,
    willResolve: Boolean = false,
): List<NearbyShower> {
    val targetKey = normalizeShowerMacKey(scanned.mac)
    val existing = current.firstOrNull { normalizeShowerMacKey(it.mac) == targetKey }
    val resolvedDevice = existing?.device ?: knownDevice
    val resolvedName = existing?.resolvedName?.takeIf { it.isNotBlank() }
        ?: resolvedDevice?.name?.takeIf { it.isNotBlank() }
    val resolving = when {
        resolvedName != null -> false
        existing != null -> existing.resolving || willResolve
        else -> willResolve
    }
    val merged = NearbyShower(
        name = scanned.name,
        mac = scanned.mac,
        rssi = scanned.rssi,
        resolvedName = resolvedName,
        resolving = resolving,
        device = resolvedDevice,
    )
    return (current.filterNot { normalizeShowerMacKey(it.mac) == targetKey } + merged)
        .sortedWith(compareByDescending<NearbyShower> { it.rssi }.thenBy { normalizeShowerMacKey(it.mac) })
}

/** 回填 `/device/info/mac` 接口返回的真实设备名称（失败时仅结束加载态，保留广播名兜底）。 */
internal fun applyResolvedNearbyShower(
    current: List<NearbyShower>,
    mac: String,
    device: ShowerDevice?,
): List<NearbyShower> {
    val targetKey = normalizeShowerMacKey(mac)
    return current.map { item ->
        if (normalizeShowerMacKey(item.mac) != targetKey) item
        else item.copy(
            resolvedName = device?.name?.takeIf { it.isNotBlank() } ?: item.resolvedName,
            resolving = false,
            device = device ?: item.device,
        )
    }
}
