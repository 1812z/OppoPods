package moe.chenxy.oppopods.bluetooth

import java.util.UUID
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.artwork.PodImagePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EarphoneAddressesTest {
    private val classic = "00:11:22:33:44:AB"
    private val le = "00:11:22:33:44:BB"
    private val otherClassic = "00:11:22:33:44:CC"

    @Test
    fun linkedAddressesUseOneStableIdentity() {
        val addresses = EarphoneAddresses.decode(listOf("${le.lowercase()}=$classic"))
        assertEquals(classic, addresses.canonical(le))
        assertTrue(addresses.same(le, classic))
        assertEquals(listOf(otherClassic, classic), addresses.controlDevices(listOf(le, otherClassic, classic)) { it })
        assertTrue(addresses.controlDevices(listOf(le)) { it }.isEmpty())
        assertEquals(classic, addresses.controlAddress(le))
    }

    @Test
    fun historyCombinesConfirmedAliasesAndPreservesArtwork() {
        val history = listOf(
            EarphonePref(le, "OPPO Enco X3 LC3", boxImagePath = "custom.png", customBoxImage = true, lastConnectedAt = 2),
            EarphonePref(classic, "OPPO Enco X3", leftImagePath = "left.png", lastConnectedAt = 1),
            EarphonePref(otherClassic, "OPPO Enco X3", lastConnectedAt = 0),
        )
        val visible = PodImagePrefs.visibleEarphones(history, EarphoneAddresses.decode(listOf("$le=$classic")))

        assertEquals(listOf(classic, otherClassic), visible.map { it.address })
        assertEquals("OPPO Enco X3", visible.first().name)
        assertEquals("custom.png", visible.first().boxImagePath)
        assertTrue(visible.first().customBoxImage)
        assertEquals("left.png", visible.first().leftImagePath)
        assertEquals(2L, visible.first().lastConnectedAt)
    }

    @Test
    fun unmappedAudioOnlyAddressIsHiddenFromBothListsAndCannotBeControlled() {
        val addresses = EarphoneAddresses.decode(listOf(le))
        val history = listOf(EarphonePref(le, "OPPO Enco X3"), EarphonePref(classic, "OPPO Enco X3"))

        assertEquals(listOf(classic), addresses.controlDevices(listOf(le, classic)) { it })
        assertEquals(listOf(classic), PodImagePrefs.visibleEarphones(history, addresses).map { it.address })
        assertEquals(null, addresses.controlAddress(le))
        assertTrue(EarphoneAddresses.decode(addresses.encode()).isAudioOnly(le))
    }

    @Test
    fun audioOnlyEvidenceInvalidatesAnOlderMappingThatTreatedItAsClassic() {
        val stale = EarphoneAddresses.decode(listOf("$classic=$le"))
        val addresses = stale.update(EarphoneAddresses.decode(listOf(le)))

        assertEquals(classic, addresses.controlAddress(classic))
        assertEquals(null, addresses.controlAddress(le))
        assertEquals(listOf(classic), addresses.controlDevices(listOf(le, classic)) { it })
    }

    @Test
    fun confirmedClassicProfileOverridesAnOutdatedAudioOnlyRole() {
        val addresses = EarphoneAddresses.decode(listOf(classic)).confirmControlAddress(classic)
        assertEquals(classic, addresses.controlAddress(classic))
    }

    @Test
    fun classifiesAnLeTransportWithoutCachedUuidsAndKeepsDualModeControl() {
        assertTrue(isLeAudioOnly(emptyList(), leOnlyTransport = true, platformLeOnly = false))
        assertTrue(isLeAudioOnly(emptyList(), leOnlyTransport = false, platformLeOnly = true))
        assertFalse(isLeAudioOnly(emptyList(), leOnlyTransport = false, platformLeOnly = false))

        val leAudio = UUID.fromString("0000184e-0000-1000-8000-00805f9b34fb")
        val audioSink = UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb")
        val handsfree = UUID.fromString("0000111e-0000-1000-8000-00805f9b34fb")
        assertTrue(isLeAudioOnly(listOf(leAudio), leOnlyTransport = false, platformLeOnly = false))
        assertFalse(isLeAudioOnly(listOf(leAudio, audioSink), leOnlyTransport = false, platformLeOnly = false))
        assertFalse(isLeAudioOnly(listOf(leAudio, handsfree), leOnlyTransport = false, platformLeOnly = false))
    }

    @Test
    fun rejectsAmbiguousAndInvalidMappings() {
        val addresses = EarphoneAddresses.decode(listOf("$le=$classic", "$le=$otherClassic", "invalid=$classic"))
        assertFalse(addresses.same(le, classic))
        assertFalse(addresses.same(le, otherClassic))
        assertTrue(addresses.encode().isEmpty())
    }

    @Test
    fun cachedMappingsSurviveEmptySnapshotsAndAcceptNewConfirmation() {
        val saved = EarphoneAddresses.decode(listOf("$le=$classic"))
        assertEquals(saved, EarphoneAddresses.decode(saved.encode()).update(EarphoneAddresses()))

        val updated = saved.update(EarphoneAddresses.decode(listOf("$le=$otherClassic")))
        assertFalse(updated.same(le, classic))
        assertTrue(updated.same(le, otherClassic))
    }
}
