package moe.chenxy.oppopods.pods

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OppoPacketFramerTest {
    @Test
    fun keepsSplitLengthAndSeparatesCoalescedFrames() {
        val first = OppoPackets.buildPacket(0x8116, payload = ByteArray(145) { it.toByte() })
        val second = OppoPackets.buildPacket(0x0204, payload = byteArrayOf(4, 1, 1, 2, 0))
        val framer = OppoPacketFramer()

        assertTrue(framer.append(first, 2).isEmpty())
        val tail = first.copyOfRange(2, first.size) + second
        val packets = framer.append(tail, tail.size)

        assertEquals(2, packets.size)
        assertArrayEquals(first, packets[0])
        assertArrayEquals(second, packets[1])
        assertEquals(CalibrationProtocol.FitResult(1, 0), CalibrationProtocol.parseFit(packets[1]))
    }

    @Test
    fun reconstructsEarScanAcrossFragmentsAndReads() {
        val payload = ByteArray(1400) { (it % 251).toByte() }
        val packet = OppoPackets.buildPacket(0x0204, payload = payload)
        val inner = packet.copyOfRange(5, packet.size)
        val start = fragment(1, 0, inner.copyOfRange(0, 511))
        val middle = fragment(2, 1, inner.copyOfRange(511, 1022))
        val end = fragment(3, 2, inner.copyOfRange(1022, inner.size))
        val framer = OppoPacketFramer()

        assertTrue(framer.append(start, start.size).isEmpty())
        val partial = middle + end.copyOfRange(0, 80)
        assertTrue(framer.append(partial, partial.size).isEmpty())
        val tail = end.copyOfRange(80, end.size)

        assertArrayEquals(packet, framer.append(tail, tail.size).single())
    }

    @Test
    fun recoversAfterMissingFragment() {
        val first = fragment(1, 0, byteArrayOf(1, 2, 3))
        val wrongEnd = fragment(3, 2, byteArrayOf(4, 5, 6))
        val valid = OppoPackets.buildQueryProductId()
        val combined = first + wrongEnd + valid

        assertArrayEquals(valid, OppoPacketFramer().append(combined, combined.size).single())
    }

    private fun fragment(control: Int, sequence: Int, data: ByteArray): ByteArray {
        val bodyLength = data.size + 3
        val length = if (bodyLength < 128) {
            byteArrayOf(bodyLength.toByte())
        } else {
            byteArrayOf(((bodyLength and 127) or 128).toByte(), (bodyLength shr 7).toByte())
        }
        return byteArrayOf(0xAA.toByte()) + length + byteArrayOf(control.toByte(), 0, sequence.toByte()) + data
    }
}
