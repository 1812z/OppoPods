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
    val codecId: String? = null,
    val codecs: List<A2dpCodecOption> = emptyList(),
    val active: Boolean = false,
    val canApply: Boolean = false,
    val requestedCodecId: String? = null,
    val requestedChannel: Int = 0,
    val leAudio: LeAudioStatus? = null,
    val routedTransport: MediaTransport? = null,
    val hasMediaRoute: Boolean = false,
    val lhdcQuality: Int? = null,
    val requestedLhdcQuality: Int? = null,
)

internal fun A2dpStatus.activeMediaTransport(): MediaTransport? = when {
    routedTransport != null -> routedTransport
    hasMediaRoute -> null
    active && leAudio?.active != true -> MediaTransport.A2DP
    !active && leAudio?.active == true -> MediaTransport.LE_AUDIO
    else -> null
}

@Serializable
internal data class A2dpCodecOption(
    val id: String,
    val name: String?,
    val formats: List<A2dpFormatCapability>,
    val lhdcAbr: Int? = null,
)

@Serializable
internal data class A2dpFormatCapability(val rates: Int, val bits: Int, val channels: Int = 0, val lhdcMaxQuality: Int? = null) {
    fun supports(rate: Int, depth: Int, channel: Int = 0): Boolean =
        (rate == 0 || supportsA2dpSampleRate(rates, rate)) &&
            (depth == 0 || (bits and depth) != 0) &&
            (channel == 0 || (channels and channel) != 0)
}

internal fun A2dpFormatCapability.supportsLhdcQuality(quality: Int?, abr: Int?): Boolean =
    quality == null || (abr != null && (quality == abr ||
        (lhdcMaxQuality != null && quality in 4 until abr && quality <= lhdcMaxQuality)))

internal fun lhdcQualityIndex(codecSpecific1: Long): Int? =
    (codecSpecific1 - 0x8000).takeIf { it in 0L..5L }?.toInt()?.plus(4)

internal fun lhdcQualityBits(index: Int): Long = 0x8000L + index - 4

internal fun canApplyA2dpPreference(
    address: String,
    activeAddress: String?,
    connectedAddresses: List<String>,
    sharing: Boolean,
) = !sharing && activeAddress == address && connectedAddresses.singleOrNull() == address

internal fun supportsA2dpSampleRate(capabilities: Int, rate: Int) =
    rate in A2dpPreferences.rates && (capabilities and rate) != 0
