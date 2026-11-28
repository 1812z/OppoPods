package moe.chenxy.oppopods.pods

/** Extracts OPOv1 frames from RFCOMM reads and reassembles numbered fragments. */
internal class OppoPacketFramer {
    private var pending = ByteArray(0)
    private var message = ByteArray(0)
    private var nextFragment: Int? = null

    fun append(bytes: ByteArray, length: Int): List<ByteArray> {
        pending += bytes.copyOf(length)
        val packets = mutableListOf<ByteArray>()
        var offset = 0
        while (offset < pending.size) {
            if (pending[offset] != HEADER) {
                offset++
                continue
            }
            if (pending.size - offset < 2) break
            val first = pending[offset + 1].toInt() and 0xFF
            val lengthBytes = if (first < 0x80) 1 else 2
            if (pending.size - offset < 1 + lengthBytes) break
            val second = if (lengthBytes == 2) pending[offset + 2].toInt() and 0xFF else 0
            val bodyLength = (first and 0x7F) or (second shl 7)
            val body = offset + 1 + lengthBytes
            val end = body + bodyLength
            if (second >= 0x80 || bodyLength < 3 || end - offset > MAX_FRAME_SIZE) {
                offset++
                continue
            }
            if (end > pending.size) break
            decode(body, end)?.let(packets::add)
            offset = end
        }
        pending = pending.copyOfRange(offset, pending.size)
        return packets
    }

    private fun decode(body: Int, end: Int): ByteArray? {
        val control = pending[body].toInt() and 0x03
        if (control == 0) {
            clearFragments()
            return completePacket(pending.copyOfRange(body + 2, end))
        }
        val fragment = pending[body + 2].toInt() and 0xFF
        if (control == 1) clearFragments()
        val expected = if (control == 1) 0 else nextFragment
        if (fragment != expected || message.size + end - (body + 3) > MAX_MESSAGE_SIZE) {
            clearFragments()
            return null
        }
        message += pending.copyOfRange(body + 3, end)
        nextFragment = (fragment + 1) and 0xFF
        if (control != 3) return null
        val packet = completePacket(message)
        clearFragments()
        return packet
    }

    private fun clearFragments() {
        nextFragment = null
        message = ByteArray(0)
    }

    private fun completePacket(inner: ByteArray): ByteArray? {
        if (inner.size < 5) return null
        val payloadLength = (inner[3].toInt() and 0xFF) or ((inner[4].toInt() and 0xFF) shl 8)
        if (inner.size != 5 + payloadLength) return null
        val command = (inner[0].toInt() and 0xFF) or ((inner[1].toInt() and 0xFF) shl 8)
        return OppoPackets.buildPacket(command, inner[2].toInt() and 0xFF, inner.copyOfRange(5, inner.size))
    }

    companion object {
        private val HEADER = 0xAA.toByte()
        private const val MAX_FRAME_SIZE = 12_388
        private const val MAX_MESSAGE_SIZE = 16_383 - 2
    }
}
