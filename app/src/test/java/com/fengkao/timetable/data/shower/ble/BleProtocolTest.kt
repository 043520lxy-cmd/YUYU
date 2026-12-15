package com.fengkao.timetable.data.shower.ble

import org.junit.Assert.*
import org.junit.Test

class BleProtocolTest {
    @Test fun deviceCommandsMatchSdkAsciiHexVectors() {
        val vectors = mapOf(
            0x23 to "#60000480230000A316\n",
            0x22 to "#60000480220000A216\n",
            0x85 to "#600004808500000516\n"
        )
        for ((cmd, expected) in vectors) {
            val data = if (cmd == 0x23) DeviceQueryParser.requestData() else byteArrayOf(0)
            val wire = BleFrame.cmdToWire(cmd, data)
            assertEquals(expected, String(wire, Charsets.US_ASCII))
            assertEquals(cmd, BleFrame.cmdOf(BleFrame.parseWire(wire)!!))
            wire[wire.lastIndex - 2] = '0'.code.toByte()
            assertNull(BleFrame.parseWire(wire))
        }
    }

    @Test fun rateSignatureUsesDeviceRandomInLowercase() {
        assertEquals("4533c63501198c2b8f32885350b29a7a",
            BleSignBuilder.signRateOrder("session", "13800138000", "123", "0", "A1B2C3D4"))
        assertEquals("2001", BleSignBuilder.macType(0x20, 0x01))
    }

    @Test fun wireFrameHelpersHandleRawFramesAndCrLf() {
        val wire = BleFrame.cmdToWire(BleController.CMD_COLLECT, byteArrayOf(0))
        assertTrue(BleFrame.isWireFrame(wire))
        assertEquals("#600004808500000516", BleFrame.wireFrameText(wire))
        assertEquals("#600004808500000516".lowercase(), BleFrame.frameTextForPayload(BleController.CMD_COLLECT, byteArrayOf(0)))

        val crlfWithPrefix = "noise#600004808500000516\r\n".toByteArray(Charsets.US_ASCII)
        assertEquals("#600004808500000516", BleFrame.wireFrameText(crlfWithPrefix))
        assertNotNull(BleFrame.parseWire(crlfWithPrefix))
        assertFalse(BleFrame.isWireFrame(byteArrayOf(0x01, 0x02, 0x03)))
    }
}
