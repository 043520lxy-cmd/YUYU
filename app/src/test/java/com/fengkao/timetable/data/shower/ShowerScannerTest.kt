package com.fengkao.timetable.data.shower

import org.junit.Assert.*
import org.junit.Test

class ShowerScannerTest {
    @Test fun onlyRecognizesSupportedBroadcasts() {
        assertTrue(isShowerBroadcast("KLCXKJ-Water"))
        assertTrue(isShowerBroadcast("klcxkj-water-123"))
        assertFalse(isShowerBroadcast("Headphones"))
        assertFalse(isShowerBroadcast(""))
    }

    @Test fun scannedMacCanUseExistingBindingParser() {
        assertEquals("AABBCCDDEEFF", ShowerApi.deviceCode("AA:BB:CC:DD:EE:FF"))
    }

    @Test fun mergeNearbyShowerPreservesResolvedNameAcrossRssiUpdates() {
        val initial = mergeNearbyShower(
            current = emptyList(),
            scanned = NearbyShower("KLCXKJ-Water", "AA:BB:CC:DD:EE:FF", -70),
            willResolve = true,
        )
        assertEquals(1, initial.size)
        assertTrue(initial[0].resolving)
        assertEquals("KLCXKJ-Water", initial[0].displayName)

        val serverDevice = ShowerDevice("SN101", "1栋301浴室", "AABBCCDDEEFF", true, deviceId = 101)
        val resolved = applyResolvedNearbyShower(initial, "AA:BB:CC:DD:EE:FF", serverDevice)
        assertFalse(resolved[0].resolving)
        assertEquals("1栋301浴室", resolved[0].displayName)
        assertEquals(serverDevice, resolved[0].device)

        val withSecond = mergeNearbyShower(
            current = resolved,
            scanned = NearbyShower("KLCXKJ-Water", "11:22:33:44:55:66", -55),
            willResolve = true,
        )
        assertEquals(listOf("11:22:33:44:55:66", "AA:BB:CC:DD:EE:FF"), withSecond.map { it.mac })

        // 新一轮 RSSI 广播（含大小写差异）必须保留已解析的真实名称并按新信号重排。
        val updated = mergeNearbyShower(
            current = withSecond,
            scanned = NearbyShower("KLCXKJ-Water", "aa:bb:cc:dd:ee:ff", -45),
            willResolve = false,
        )
        assertEquals(2, updated.size)
        assertEquals("1栋301浴室", updated[0].displayName)
        assertEquals(-45, updated[0].rssi)
        assertFalse(updated[0].resolving)
        assertEquals(serverDevice, updated[0].device)
    }

    @Test fun mergeNearbyShowerUsesKnownBoundDeviceNameImmediately() {
        val known = ShowerDevice("SN202", "2栋405浴室", "AABBCCDDEEFF", true, deviceId = 202)
        val list = mergeNearbyShower(
            current = emptyList(),
            scanned = NearbyShower("KLCXKJ-Water", "AA:BB:CC:DD:EE:FF", -60),
            knownDevice = known,
            willResolve = false,
        )
        assertEquals(1, list.size)
        assertEquals("2栋405浴室", list[0].displayName)
        assertFalse(list[0].resolving)
        assertEquals(known, list[0].device)
    }

    @Test fun applyResolvedNearbyShowerFallsBackToBroadcastNameOnFailure() {
        val initial = mergeNearbyShower(
            current = emptyList(),
            scanned = NearbyShower("KLCXKJ-Water", "AA:BB:CC:DD:EE:FF", -65),
            willResolve = true,
        )
        val afterFailure = applyResolvedNearbyShower(initial, "AA:BB:CC:DD:EE:FF", device = null)
        assertFalse(afterFailure[0].resolving)
        assertEquals("KLCXKJ-Water", afterFailure[0].displayName)
        assertNull(afterFailure[0].device)
    }
}
