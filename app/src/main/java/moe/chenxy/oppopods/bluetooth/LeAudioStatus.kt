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
    fun supports(request: LeAudioFormat): Boolean =
        supportsFlag(format.rate, request.rate) &&
            supportsFlag(format.bits, request.bits) &&
            supportsFlag(format.channels, request.channels) &&
            supportsFlag(format.frameDuration, request.frameDuration) &&
            (request.octets == 0 || (minOctets > 0 && request.octets in minOctets..maxOctets))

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
