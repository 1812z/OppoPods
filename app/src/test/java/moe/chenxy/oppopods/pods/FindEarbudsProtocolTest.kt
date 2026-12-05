package moe.chenxy.oppopods.pods

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FindEarbudsProtocolTest {
    @Test
    fun `start and stop use the fixed OPPO set sequence and one byte payload`() {
        val header = byteArrayOf(0xAA.toByte(), 0x08, 0, 0, 0, 0x04, 0xF0.toByte(), 1, 0)
        assertArrayEquals(header + 1.toByte(), OppoPackets.buildFindEarbuds(true))
        assertArrayEquals(header + 0.toByte(), OppoPackets.buildFindEarbuds(false))
    }

    @Test
    fun `find earbuds acknowledgement preserves rejection and ignores unrelated replies`() {
        val success = OppoPackets.buildPacket(0x8400, payload = byteArrayOf(0))
        val rejected = OppoPackets.buildPacket(0x8400, payload = byteArrayOf(0x10))
        val empty = OppoPackets.buildPacket(0x8400)
        val unrelated = OppoPackets.buildPacket(0x8403, payload = byteArrayOf(0))
        assertEquals(0, CalibrationProtocol.parseSetAck(success, Cmd.FIND_EARBUDS))
        assertEquals(0x10, CalibrationProtocol.parseSetAck(rejected, Cmd.FIND_EARBUDS))
        assertNull(CalibrationProtocol.parseSetAck(empty, Cmd.FIND_EARBUDS))
        assertNull(CalibrationProtocol.parseSetAck(unrelated, Cmd.FIND_EARBUDS))
    }
}
