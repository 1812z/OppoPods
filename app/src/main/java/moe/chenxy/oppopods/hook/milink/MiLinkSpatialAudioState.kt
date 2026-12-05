package moe.chenxy.oppopods.hook.milink

import moe.chenxy.oppopods.pods.SpatialAudioMode
import java.util.concurrent.ConcurrentHashMap

internal class MiLinkSpatialAudioState {
    private val capabilityByAddress = ConcurrentHashMap<String, Boolean>()
    private val modeByAddress = ConcurrentHashMap<String, Int>()

    fun updateCapability(address: String, supportsHeadTracking: Boolean) {
        capabilityByAddress[address.uppercase()] = supportsHeadTracking
    }

    fun isEnabled(
        address: String,
        optionEnabled: Boolean,
        modelSupportsHeadTracking: () -> Boolean = { false },
    ): Boolean = optionEnabled && (capabilityByAddress[address.uppercase()] ?: modelSupportsHeadTracking())

    fun mode(address: String): Int = modeByAddress[address.uppercase()] ?: SpatialAudioMode.OFF

    fun updateMode(address: String, mode: Int) {
        modeByAddress[address.uppercase()] = mode.coerceIn(SpatialAudioMode.OFF, SpatialAudioMode.HEAD_TRACKING)
    }

    fun remove(address: String) {
        capabilityByAddress.remove(address.uppercase())
        modeByAddress.remove(address.uppercase())
    }
}
