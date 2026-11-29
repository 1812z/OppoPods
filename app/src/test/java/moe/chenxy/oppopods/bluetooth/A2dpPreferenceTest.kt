package moe.chenxy.oppopods.bluetooth

import moe.chenxy.oppopods.config.A2dpPreference
import moe.chenxy.oppopods.config.A2dpPreferences
import moe.chenxy.oppopods.config.A2dpPreferences.BITS_16
import moe.chenxy.oppopods.config.A2dpPreferences.BITS_24
import moe.chenxy.oppopods.config.A2dpPreferences.BITS_32
import moe.chenxy.oppopods.config.A2dpPreferences.RATE_48_KHZ
import moe.chenxy.oppopods.config.A2dpPreferences.RATE_192_KHZ
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class A2dpPreferenceTest {
    private val target = "00:11:22:33:44:AA"
    private val other = "00:11:22:33:44:BB"

    @Test
    fun `requests require the saved device to be the sole active A2DP output`() {
        assertTrue(canApplyA2dpPreference(target, target, listOf(target), sharing = false))
        assertFalse(canApplyA2dpPreference(target, other, listOf(other), sharing = false))
        assertFalse(canApplyA2dpPreference(target, target, listOf(target, other), sharing = false))
        assertFalse(canApplyA2dpPreference(target, other, listOf(target, other), sharing = false))
        assertFalse(canApplyA2dpPreference(target, target, listOf(target), sharing = true))
        assertFalse(canApplyA2dpPreference(target, null, emptyList(), sharing = false))
    }

    @Test
    fun `profiles keep separate preferences and ignore malformed entries`() {
        val data = """{"$target":{"rate":8,"revision":2},"$other":{"rate":1},"other":{"rate":8},
            "00:11:22:33:44:CC":{"rate":3},"00:00:00:00:00:00":{"rate":8}}"""
        assertEquals(mapOf(target to A2dpPreference(8, 2), other to A2dpPreference(1)), A2dpPreferences.decode(data))
        assertEquals(target, A2dpPreferences.addressKey("00:11:22:33:44:aa"))
        assertNull(A2dpPreferences.addressKey("00:00:00:00:00:00"))
        assertTrue(A2dpPreferences.decode(null).isEmpty())
    }

    @Test
    fun `a bit depth only profile does not pin the sample rate`() {
        val data = """{"$target":{"rate":32,"bits":2},"$other":{"bits":1},
            "00:11:22:33:44:CC":{"bits":4},"00:11:22:33:44:DD":{}}"""
        val profiles = A2dpPreferences.decode(data)
        assertEquals(
            mapOf(
                target to A2dpPreference(rate = RATE_192_KHZ, bits = BITS_24),
                other to A2dpPreference(bits = BITS_16),
                "00:11:22:33:44:CC" to A2dpPreference(bits = BITS_32),
            ),
            profiles,
        )
        val bitDepthOnly = profiles.getValue(other)
        assertTrue(bitDepthOnly.matches(RATE_48_KHZ, BITS_16))
        assertTrue(bitDepthOnly.matches(RATE_192_KHZ, BITS_16))
        assertFalse(bitDepthOnly.matches(RATE_48_KHZ, BITS_24))
    }

    @Test
    fun `both parameters must be supported by the same capability`() {
        val capabilities = listOf(
            A2dpFormatCapability(rates = RATE_48_KHZ, bits = BITS_16),
            A2dpFormatCapability(rates = RATE_192_KHZ, bits = BITS_24),
        )
        assertTrue(capabilities.any { it.supports(RATE_192_KHZ, BITS_24) })
        assertTrue(capabilities.any { it.supports(RATE_192_KHZ, 0) })
        assertTrue(capabilities.any { it.supports(0, BITS_16) })
        assertFalse(capabilities.any { it.supports(RATE_192_KHZ, BITS_16) })
    }

    @Test
    fun `44 and 48 kHz capabilities cannot activate a 96 kHz request`() {
        val capabilities = 1 or 2
        assertTrue(supportsA2dpSampleRate(capabilities, 1))
        assertTrue(supportsA2dpSampleRate(capabilities, 2))
        assertFalse(supportsA2dpSampleRate(capabilities, 8))
        assertFalse(supportsA2dpSampleRate(capabilities, RATE_192_KHZ))
        assertFalse(supportsA2dpSampleRate(capabilities, 3))
        assertFalse(supportsA2dpSampleRate(capabilities, 0))
    }

    @Test
    fun explicitA2dpCodecAndChannelAreRequiredForConfirmation() {
        val preference = A2dpPreference(codecId = "legacy:1", channel = 2)
        assertFalse(preference.followsSystem)
        assertFalse(preference.matches(2, 1, "legacy:0", 2))
        assertFalse(preference.matches(2, 1, "legacy:1", 1))
        assertTrue(preference.matches(2, 1, "legacy:1", 2))
    }

    @Test
    fun lc3RequiresOneCompatibleFormatIncludingFrameSizeAndDuration() {
        val low = LeAudioCapability(LeAudioFormat(rate = 16, channels = 1, frameDuration = 2), 30, 60)
        val high = LeAudioCapability(LeAudioFormat(rate = 128, channels = 2, frameDuration = 1), 80, 120)
        val choices = listOf(low, high)
        val requested = LeAudioFormat(rate = 128, channels = 2, frameDuration = 1, octets = 100)
        assertTrue(choices.any { it.supports(requested) })
        assertFalse(choices.any { it.supports(requested.copy(octets = 50)) })
        assertFalse(choices.any { it.supports(requested.copy(frameDuration = 2)) })
        assertFalse(choices.any { it.supports(requested.copy(rate = 128 or 16)) })
        assertTrue(requested.copy(octets = 0).matches(requested))
        assertFalse(requested.matches(requested.copy(octets = 90)))
    }

    @Test
    fun lhdcQualityUsesVersionSpecificAbrAndPeerLimits() {
        val format = A2dpFormatCapability(RATE_48_KHZ, BITS_24, lhdcMaxQuality = 7)

        assertTrue(format.supportsLhdcQuality(7, abr = 9))
        assertFalse(format.supportsLhdcQuality(8, abr = 9))
        assertTrue(format.supportsLhdcQuality(8, abr = 8))
        assertTrue(format.supportsLhdcQuality(9, abr = 9))
        assertFalse(format.supportsLhdcQuality(7, abr = null))
        assertFalse(format.copy(lhdcMaxQuality = null).supportsLhdcQuality(7, abr = 9))
        assertEquals(32773L, lhdcQualityBits(9))
        assertEquals(9, lhdcQualityIndex(32773L))
        assertNull(lhdcQualityIndex(0L))

        val preference = A2dpPreference(codecId = "legacy:19", lhdcQuality = 7)
        assertFalse(preference.matches(RATE_48_KHZ, BITS_24, "legacy:19", 2, 9))
        assertTrue(preference.matches(RATE_48_KHZ, BITS_24, "legacy:19", 2, 7))
    }

    @Test
    fun lc3OctetOnlyChangeKeepsTheNegotiatedRateAndFrameDuration() {
        val current = LeAudioFormat(rate = 128, frameDuration = 2, octets = 100)
        val request = LeAudioFormat(octets = 120).withBitrateContext(current)
        val fixedCapability = LeAudioCapability(current.copy(octets = 120), 0, 0)

        assertEquals(current.copy(octets = 120), request)
        assertTrue(fixedCapability.supports(request))
        assertFalse(fixedCapability.supports(request.copy(frameDuration = 1)))
        assertFalse(fixedCapability.supports(request.copy(octets = 110)))
        assertEquals(96.0, requireNotNull(request.bitrateKbps()), 0.001)
        assertEquals(95.06, requireNotNull(LeAudioFormat(rate = 64, frameDuration = 1, octets = 97).bitrateKbps()), 0.01)
        assertNull(LeAudioFormat(octets = 120).bitrateKbps())
    }

    @Test
    fun mediaRouteSelectsOnlyOneEditorEvenWhenBothProfilesReportActive() {
        val bothProfilesActive = A2dpStatus(
            state = A2dpLockState.SYSTEM,
            active = true,
            leAudio = LeAudioStatus(connected = true, active = true),
        )
        assertEquals(
            MediaTransport.LE_AUDIO,
            bothProfilesActive.copy(hasMediaRoute = true, routedTransport = MediaTransport.LE_AUDIO)
                .activeMediaTransport(),
        )
        assertEquals(
            MediaTransport.A2DP,
            bothProfilesActive.copy(hasMediaRoute = true, routedTransport = MediaTransport.A2DP)
                .activeMediaTransport(),
        )
        assertNull(bothProfilesActive.activeMediaTransport())
        assertNull(bothProfilesActive.copy(hasMediaRoute = true).activeMediaTransport())
        assertEquals(MediaTransport.LE_AUDIO, bothProfilesActive.copy(active = false).activeMediaTransport())
    }
}
