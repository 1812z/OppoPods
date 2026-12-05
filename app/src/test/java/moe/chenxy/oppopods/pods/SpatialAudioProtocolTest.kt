package moe.chenxy.oppopods.pods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpatialAudioProtocolTest {
    @Test
    fun handshakeReadsSpatialTypeCapabilityFromBit47() {
        val bitmap = ByteArray(6).apply { this[5] = 0x80.toByte() }
        val supported = packet(Cmd.HANDSHAKE_RESPONSE, byteArrayOf(0) + bitmap)
        val unsupported = packet(Cmd.HANDSHAKE_RESPONSE, byteArrayOf(0, 0, 0, 0, 0, 0, 0x40))
        val failure = packet(Cmd.HANDSHAKE_RESPONSE, byteArrayOf(1) + bitmap)

        assertEquals(true, RemoteCapabilityParser.supportsHeadsetSpatialType(supported))
        assertEquals(false, RemoteCapabilityParser.supportsHeadsetSpatialType(unsupported))
        assertEquals(false, RemoteCapabilityParser.supportsHeadsetSpatialType(failure))
        assertEquals(false, RemoteCapabilityParser.supportsHeadsetSpatialType(supported.copyOf(supported.size - 1)))
        assertNull(RemoteCapabilityParser.supportsHeadsetSpatialType(packet(Cmd.QUERY_STATUS)))
    }

    @Test
    fun spatialTypeReadbackAndPushUseDifferentPayloads() {
        assertEquals(2, SpatialAudioParser.parseMode(packet(Cmd.HEADSET_SPATIAL_TYPE_RESPONSE, byteArrayOf(0, 2))))
        assertEquals(1, SpatialAudioParser.parseMode(packet(Cmd.SPATIAL_AUDIO_NOTIFY, byteArrayOf(1))))
        assertNull(SpatialAudioParser.parseMode(packet(Cmd.HEADSET_SPATIAL_TYPE_RESPONSE, byteArrayOf(1, 2))))
        assertNull(SpatialAudioParser.parseMode(packet(Cmd.HEADSET_SPATIAL_TYPE_RESPONSE, byteArrayOf(0))))
        assertNull(SpatialAudioParser.parseMode(packet(Cmd.SPATIAL_AUDIO_NOTIFY, byteArrayOf(3))))
    }

    @Test
    fun aTwoStateModelCanUseTheModeProtocolButCannotRequestHeadTracking() {
        assertEquals(1, SpatialAudioMode.forControl(2, supportsSpatialType = true, supportsHeadTracking = false))
        assertEquals(1, SpatialAudioMode.forControl(2, supportsSpatialType = false, supportsHeadTracking = true))
        assertEquals(2, SpatialAudioMode.forControl(2, supportsSpatialType = true, supportsHeadTracking = true))

        assertPacket(OppoPackets.buildHandshake(), 0x0100)
        assertPacket(OppoPackets.buildQueryHeadsetSpatialType(), 0x012A)
        assertPacket(Enums.spatialAudioPacket(SpatialAudioMode.FIXED), 0x0422, 1)
        assertPacket(Enums.spatialSoundSwitchPacket(true), 0x0403, 0x1B, 1)
        assertPacket(Enums.spatialSoundSwitchPacket(false), 0x0403, 0x1B, 0)
    }

    @Test
    fun legacySpatialStatusCoexistsWithHiResInBatchResponse() {
        val status = GameModeParser.parseStatus(
            packet(Cmd.QUERY_STATUS_RESPONSE, byteArrayOf(0, 2, 0x18, 0, 0x1B, 1))
        )
        assertEquals(false, status?.hiResEnabled)
        assertEquals(true, status?.spatialSoundEnabled)
    }

    private fun packet(command: Int, payload: ByteArray = byteArrayOf()): ByteArray =
        OppoPackets.buildPacket(command, payload = payload)

    private fun assertPacket(packet: ByteArray, command: Int, vararg payload: Int) {
        assertEquals(command, CalibrationProtocol.commandOf(packet))
        assertEquals(payload.toList(), CalibrationProtocol.payloadOf(packet)?.map { it.toInt() and 0xFF })
    }
}
