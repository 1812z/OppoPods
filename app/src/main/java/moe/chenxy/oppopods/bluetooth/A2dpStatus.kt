package moe.chenxy.oppopods.bluetooth

import kotlinx.serialization.Serializable
import moe.chenxy.oppopods.config.A2dpPreferences

internal const val ACTION_QUERY_A2DP_STATUS = "chen.action.oppopods.query_a2dp_status"
internal const val ACTION_A2DP_STATUS = "chen.action.oppopods.a2dp_status"
internal const val EXTRA_A2DP_ADDRESS = "address"
internal const val EXTRA_A2DP_STATUS = "status"

@Serializable
internal enum class A2dpLockState {
    DISCONNECTED, WAITING, INACTIVE, SHARED, SYSTEM, LOCKED,
    UNSUPPORTED, UNSUPPORTED_RATE, UNSUPPORTED_BITS, UNSUPPORTED_COMBINATION,
    APPLYING, FAILED, UNAVAILABLE,
}

@Serializable
internal data class A2dpStatus(
    val state: A2dpLockState,
    val codec: String? = null,
    val rate: Int = 0,
    val bits: Int = 0,
    val channel: Int = 0,
    val supportedRates: Int = 0,
    val requestedRate: Int = 0,
    val supportedBits: Int = 0,
    val requestedBits: Int = 0,
)

internal data class A2dpFormatCapability(val rates: Int, val bits: Int) {
    fun supports(rate: Int, depth: Int): Boolean =
        (rate == 0 || supportsA2dpSampleRate(rates, rate)) &&
            (depth == 0 || (bits and depth) != 0)
}

internal fun canApplyA2dpPreference(
    address: String,
    activeAddress: String?,
    connectedAddresses: List<String>,
    sharing: Boolean,
) = !sharing && activeAddress == address && connectedAddresses.singleOrNull() == address

internal fun supportsA2dpSampleRate(capabilities: Int, rate: Int) =
    rate in A2dpPreferences.rates && (capabilities and rate) != 0
