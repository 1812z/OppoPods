package moe.chenxy.oppopods.pods

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureProtocolTest {
    @Test
    fun `assignments keep left and right separate and call controls write to both`() {
        val row = GestureRow(17, 1, 2, listOf(5, 6), shared = false, isCall = false)
        val payload = byteArrayOf(0, 3, 1, 1, 2, 5, 2, 1, 2, 6, 4, 6, 2, 28)
        val report = GestureProtocol.parse(OppoPackets.buildPacket(0x8108, payload = payload))
            as GestureProtocol.Report.Functions
        assertEquals(5, report.assignments.functionFor(row, 1))
        assertEquals(6, report.assignments.functionFor(row, 2))
        assertArrayEquals(
            byteArrayOf(1, 2, 1, 2, 5),
            CalibrationProtocol.payloadOf(GestureProtocol.setFunction(row, 2, 5)),
        )
        val call = row.copy(button = 6, shared = true, isCall = true)
        assertEquals(28, report.assignments.functionFor(call, 2))
        assertArrayEquals(
            byteArrayOf(1, 4, 6, 2, 28),
            CalibrationProtocol.payloadOf(GestureProtocol.setFunction(call, 1, 28)),
        )
        assertNull(GestureProtocol.parse(OppoPackets.buildPacket(0x8108, payload = payload.copyOf(4))))
    }

    @Test
    fun `noise cycles use the ear type and little endian mode bits`() {
        val capability = GestureCapability(
            noiseModes = listOf(0, 1, 2, 11).map { GestureNoiseMode(it, 1) },
        )
        val mask = 0x0803
        assertTrue(capability.supportsCycle(1))
        assertTrue(capability.supportsCycle(mask))
        assertFalse(capability.supportsCycle(0))
        assertFalse(capability.supportsCycle(0x0807))
        assertFalse(capability.supportsCycle(0x10))
        val type = capability.cycleType(2)
        assertArrayEquals(
            byteArrayOf(2, 4),
            CalibrationProtocol.payloadOf(GestureProtocol.queryCycle(type)),
        )
        assertArrayEquals(
            byteArrayOf(2, 4, 3, 8),
            CalibrationProtocol.payloadOf(GestureProtocol.setCycle(type, mask)),
        )
        assertEquals(
            GestureProtocol.Report.Cycle(4, mask),
            GestureProtocol.parse(OppoPackets.buildPacket(0x810C, payload = byteArrayOf(0, 2, 4, 3, 8))),
        )
        assertNull(GestureProtocol.parse(OppoPackets.buildPacket(0x810C, payload = byteArrayOf(0, 1, 1, 2))))
    }
}
