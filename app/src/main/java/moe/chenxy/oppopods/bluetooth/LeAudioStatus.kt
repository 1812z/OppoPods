package moe.chenxy.oppopods.bluetooth

import kotlinx.serialization.Serializable

internal const val ACTION_CHANGE_AUDIO_PARAMETERS = "chen.action.oppopods.change_audio_parameters"
internal const val ACTION_AUDIO_PARAMETER_RESULT = "chen.action.oppopods.audio_parameter_result"
internal const val EXTRA_AUDIO_PARAMETER_COMMAND = "audio_parameter_command"

@Serializable
internal enum class MediaTransport(val profile: Int) {
    A2DP(2), LE_AUDIO(22),
}

@Serializable
internal data class LeAudioFormat(
    val rate: Int = 0,
    val bits: Int = 0,
    val channels: Int = 0,
    val frameDuration: Int = 0,
    val octets: Int = 0,
) {
    // At 44.1 kHz the LC3 frames contain 360 or 480 samples.
    fun bitrateKbps(): Double? {
        if (rate.countOneBits() != 1 || octets <= 0) return null
        val hz = leAudioRatesHz.getOrNull(rate.countTrailingZeroBits()) ?: return null
        val durationMs = when (frameDuration) {
            1 -> if (hz == 44100) 360_000.0 / hz else 7.5
            2 -> if (hz == 44100) 480_000.0 / hz else 10.0
            else -> return null
        }
        return octets * 8.0 / durationMs
    }

    fun withBitrateContext(current: LeAudioFormat): LeAudioFormat =
        copy(
            rate = rate.takeIf { it != 0 } ?: current.rate,
            frameDuration = frameDuration.takeIf { it != 0 } ?: current.frameDuration,
        )

    fun matches(current: LeAudioFormat): Boolean =
        (rate == 0 || rate == current.rate) &&
            (bits == 0 || bits == current.bits) &&
            (channels == 0 || channels == current.channels) &&
            (frameDuration == 0 || frameDuration == current.frameDuration) &&
            (octets == 0 || octets == current.octets)
}

@Serializable
internal data class LeAudioCapability(
    val format: LeAudioFormat,
    val minOctets: Int,
    val maxOctets: Int,
) {
    val octetRange: IntRange?
        get() = when {
            minOctets > 0 && maxOctets >= minOctets -> minOctets..maxOctets
            format.octets > 0 -> format.octets..format.octets
            else -> null
        }

    fun supports(request: LeAudioFormat): Boolean =
        supportsFlag(format.rate, request.rate) &&
            supportsFlag(format.bits, request.bits) &&
            supportsFlag(format.channels, request.channels) &&
            supportsFlag(format.frameDuration, request.frameDuration) &&
            (request.octets == 0 || octetRange?.contains(request.octets) == true)

    private fun supportsFlag(mask: Int, value: Int): Boolean =
        value == 0 || (value > 0 && value.countOneBits() == 1 && (mask and value) != 0)
}

@Serializable
internal data class LeAudioStatus(
    val connected: Boolean,
    val active: Boolean,
    val output: LeAudioFormat? = null,
    val codecName: String? = null,
    val codecType: Int? = null,
    val selectable: List<LeAudioCapability> = emptyList(),
    val canApply: Boolean = false,
    val routedForMedia: Boolean = false,
    val preferredTransport: MediaTransport? = null,
    val canSwitchTransport: Boolean = false,
)

@Serializable
internal data class AudioParameterCommand(
    val id: Long,
    val output: LeAudioFormat? = null,
    val outputCodecType: Int? = null,
    val transport: MediaTransport? = null,
)

@Serializable
internal enum class AudioParameterResult {
    SUBMITTED, UNAVAILABLE, INACTIVE, UNSUPPORTED, FAILED,
}

@Serializable
internal data class AudioParameterReply(val id: Long, val result: AudioParameterResult)

internal val leAudioRatesHz = listOf(8000, 11025, 16000, 22050, 24000, 32000, 44100, 48000, 88200, 96000, 176400, 192000, 384000)
