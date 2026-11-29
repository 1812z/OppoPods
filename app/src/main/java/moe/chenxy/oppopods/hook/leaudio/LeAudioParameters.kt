package moe.chenxy.oppopods.hook.leaudio

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothStatusCodes
import android.os.Bundle
import java.util.Optional
import moe.chenxy.oppopods.bluetooth.AudioParameterResult
import moe.chenxy.oppopods.bluetooth.LeAudioCapability
import moe.chenxy.oppopods.bluetooth.LeAudioFormat
import moe.chenxy.oppopods.bluetooth.LeAudioStatus
import moe.chenxy.oppopods.bluetooth.MediaTransport
import moe.chenxy.oppopods.hook.callMethod

internal class LeAudioParameters(
    private val adapterService: () -> Any?,
    private val addresses: LeAudioAddressLookup?,
    private val newCodecBuilder: (() -> Any)?,
    private val dualModeEnabled: () -> Boolean,
) {
    private data class Group(
        val adapter: Any,
        val service: Any,
        val id: Int,
        val members: List<BluetoothDevice>,
        val main: BluetoothDevice,
        val connected: Boolean,
        val active: Boolean,
    )

    fun read(device: BluetoothDevice, mediaAddresses: List<String>): LeAudioStatus? {
        val group = resolveGroup(device) ?: return null
        val status = callMethod(group.service, "getCodecStatus", group.id)
        val output = callMethod(status, "getOutputCodecConfig")
        val input = callMethod(status, "getInputCodecConfig")
        val codecType = output?.int("getCodecType")
        val capabilities = outputCapabilities(status, output)
        val transportDevice = transportDevice(group)
        val preferred = transportDevice?.let {
            runCatching {
                val preferences = callMethod(group.adapter, "getPreferredAudioProfiles", it) as? Bundle
                MediaTransport.entries.firstOrNull { value -> value.profile == preferences?.getInt(OUTPUT_PROFILE) }
            }.getOrNull()
        }
        val canApply = group.active && group.connected && output != null && capabilities.isNotEmpty() &&
            !inCall(group) && (input == null || input.int("getCodecType") == codecType) &&
            newCodecBuilder != null && group.supportsCodecWrite()
        val routedForMedia = mediaAddresses.any { address ->
            address.isNotBlank() && (
                address.equals(group.main.address, ignoreCase = true) ||
                    group.members.any { it.address.equals(address, ignoreCase = true) } ||
                    addresses?.classicDevice(group.adapter, address)?.address.equals(group.main.address, ignoreCase = true)
            )
        }
        return LeAudioStatus(
            connected = group.connected,
            active = group.active,
            output = output?.let(::readFormat),
            codecName = output?.let { callMethod(it, "getCodecName") as? String },
            codecType = codecType,
            selectable = capabilities,
            canApply = canApply,
            routedForMedia = routedForMedia,
            preferredTransport = preferred,
            canSwitchTransport = transportDevice != null,
        )
    }

    fun apply(device: BluetoothDevice, codecType: Int, request: LeAudioFormat): AudioParameterResult {
        val group = resolveGroup(device) ?: return AudioParameterResult.UNAVAILABLE
        if (!group.active || !group.connected || inCall(group)) return AudioParameterResult.INACTIVE
        val builder = newCodecBuilder ?: return AudioParameterResult.UNAVAILABLE
        if (!group.supportsCodecWrite()) return AudioParameterResult.UNAVAILABLE
        val status = callMethod(group.service, "getCodecStatus", group.id) ?: return AudioParameterResult.UNAVAILABLE
        val output = callMethod(status, "getOutputCodecConfig") ?: return AudioParameterResult.UNAVAILABLE
        val format = if (request.octets > 0) request.withBitrateContext(readFormat(output)) else request
        if (output.int("getCodecType") != codecType || format == LeAudioFormat() ||
            outputCapabilities(status, output).none { it.supports(format) }
        ) {
            return AudioParameterResult.UNSUPPORTED
        }
        val requestedOutput = buildCodec(builder(), codecType, format)
        if (callMethod(status, "isOutputCodecConfigSelectable", requestedOutput) != true) {
            return AudioParameterResult.UNSUPPORTED
        }
        val input = callMethod(status, "getInputCodecConfig")
            ?: buildCodec(builder(), codecType, LeAudioFormat(), priority = 0)
        if (input.int("getCodecType") != codecType) return AudioParameterResult.UNSUPPORTED
        if ((callMethod(group.service, "getActiveGroupId") as? Number)?.toInt() != group.id || inCall(group)) {
            return AudioParameterResult.INACTIVE
        }
        callMethod(group.service, "setCodecConfigPreference", group.id, input, requestedOutput)
        return AudioParameterResult.SUBMITTED
    }

    fun switchTransport(device: BluetoothDevice, transport: MediaTransport): AudioParameterResult {
        val group = resolveGroup(device) ?: return AudioParameterResult.UNAVAILABLE
        if (inCall(group)) return AudioParameterResult.INACTIVE
        val candidate = transportDevice(group) ?: return AudioParameterResult.UNSUPPORTED
        val preferences = Bundle().apply { putInt(OUTPUT_PROFILE, transport.profile) }
        val result = callMethod(group.adapter, "setPreferredAudioProfiles", candidate, preferences)
        return if (result == BluetoothStatusCodes.SUCCESS) AudioParameterResult.SUBMITTED else AudioParameterResult.FAILED
    }

    private fun Group.supportsCodecWrite() =
        service.javaClass.methods.any { it.name == "setCodecConfigPreference" && it.parameterCount == 3 }

    private fun inCall(group: Group): Boolean =
        runCatching { callMethod(group.service, "getInCall") == true }.getOrDefault(false)

    private fun transportDevice(group: Group): BluetoothDevice? = runCatching {
        if (!dualModeEnabled()) return null
        if (callMethod(group.adapter, "isOutputOnlyAudioSupported", group.service, group.members) != true) return null
        (listOf(group.main) + group.members).firstOrNull {
            callMethod(group.adapter, "isDualModeAudioSinkDevice", it) == true &&
                (callMethod(group.service, "getGroupId", it) as? Number)?.toInt() == group.id
        }
    }.getOrNull()

    private fun resolveGroup(device: BluetoothDevice): Group? {
        val adapter = adapterService() ?: return null
        val rawService = callMethod(adapter, "getLeAudioService")
        val source = (if (rawService is Optional<*>) rawService.orElse(null) else rawService) ?: return null
        val linked = addresses?.leDevices(adapter, device.address).orEmpty()
        val linkedAddresses = linked.mapTo(mutableSetOf()) { it.address }
        val connected = (callMethod(source, "getConnectedDevices") as? List<*>).orEmpty()
            .filterIsInstance<BluetoothDevice>()
        val matching = connected.filter { candidate ->
            candidate.address == device.address || candidate.address in linkedAddresses ||
                addresses?.classicDevice(adapter, candidate.address)?.address == device.address
        }
        val groupId = (matching + device + linked).distinctBy { it.address }.firstNotNullOfOrNull { candidate ->
            (callMethod(source, "getGroupId", candidate) as? Number)?.toInt()?.takeIf { it >= 0 }
        } ?: return null
        val members = (callMethod(source, "getGroupDevices", groupId) as? List<*>).orEmpty()
            .filterIsInstance<BluetoothDevice>()
        val connectedAddresses = connected.mapTo(mutableSetOf()) { it.address }
        val anyConnected = members.any { it.address in connectedAddresses } ||
            matching.any { (callMethod(source, "getGroupId", it) as? Number)?.toInt() == groupId }
        val active = (callMethod(source, "getActiveGroupId") as? Number)?.toInt() == groupId
        return Group(adapter, source, groupId, members, device, anyConnected, active)
    }

    private fun outputCapabilities(status: Any?, output: Any?): List<LeAudioCapability> {
        val codecType = output?.int("getCodecType") ?: return emptyList()
        val configs = (callMethod(status, "getOutputCodecSelectableCapabilities") as? List<*>).orEmpty()
        return configs.filterNotNull().filter { it.int("getCodecType") == codecType }.map { config ->
            LeAudioCapability(readFormat(config), config.int("getMinOctetsPerFrame"), config.int("getMaxOctetsPerFrame"))
        }.distinct()
    }

    private fun readFormat(config: Any) = LeAudioFormat(
        rate = config.int("getSampleRate"),
        bits = config.int("getBitsPerSample"),
        channels = config.int("getChannelCount"),
        frameDuration = config.int("getFrameDuration"),
        octets = config.int("getOctetsPerFrame"),
    )

    private fun buildCodec(builder: Any, codecType: Int, format: LeAudioFormat, priority: Int = USER_CODEC_PRIORITY): Any {
        callMethod(builder, "setCodecType", codecType)
        callMethod(builder, "setCodecPriority", priority)
        callMethod(builder, "setSampleRate", format.rate)
        callMethod(builder, "setBitsPerSample", format.bits)
        callMethod(builder, "setChannelCount", format.channels)
        callMethod(builder, "setFrameDuration", format.frameDuration)
        callMethod(builder, "setOctetsPerFrame", format.octets)
        return requireNotNull(callMethod(builder, "build"))
    }

    private fun Any.int(getter: String): Int = (callMethod(this, getter) as Number).toInt()

    private companion object {
        const val OUTPUT_PROFILE = "audio_mode_output_only"
        const val USER_CODEC_PRIORITY = 1_000_000
    }
}
