package moe.chenxy.oppopods.hook.milink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiLinkSpatialAudioStateTest {
    private val state = MiLinkSpatialAudioState()
    private val air5 = "02:00:00:00:00:A5"
    private val x3 = "02:00:00:00:00:A3"

    @Test
    fun onlyTheRequestedDeviceCapabilityCanEnableTheCard() {
        assertFalse(state.isEnabled(x3, optionEnabled = true))
        state.updateCapability(air5, supportsHeadTracking = false)
        state.updateCapability(x3, supportsHeadTracking = true)

        assertFalse(state.isEnabled(air5, optionEnabled = true))
        assertTrue(state.isEnabled(x3.lowercase(), optionEnabled = true))
        assertFalse(state.isEnabled(x3, optionEnabled = false))
    }

    @Test
    fun aCorrectedCapabilityOrDisconnectHidesTheCard() {
        state.updateCapability(air5, supportsHeadTracking = true)
        state.updateCapability(air5.lowercase(), supportsHeadTracking = false)
        assertFalse(state.isEnabled(air5, optionEnabled = true))

        state.updateCapability(x3, supportsHeadTracking = true)
        state.updateMode(x3, 2)
        assertEquals(2, state.mode(x3.lowercase()))
        assertEquals(0, state.mode(air5))
        state.remove(x3.lowercase())
        assertFalse(state.isEnabled(x3, optionEnabled = true))
        assertEquals(0, state.mode(x3))
    }
}
