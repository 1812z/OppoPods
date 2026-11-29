package moe.chenxy.oppopods.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import java.util.UUID

private val audioStreamControl = UUID.fromString("0000184e-0000-1000-8000-00805f9b34fb")
private val classicAudioSink = UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb")
private val classicHandsfree = UUID.fromString("0000111e-0000-1000-8000-00805f9b34fb")

internal fun isLeAudioOnly(
    services: Collection<UUID>,
    leOnlyTransport: Boolean,
    platformLeOnly: Boolean,
): Boolean =
    classicAudioSink !in services && classicHandsfree !in services &&
        (audioStreamControl in services || platformLeOnly || leOnlyTransport)

@SuppressLint("MissingPermission")
internal fun BluetoothDevice.isLeAudioOnly(
    knownEarphone: Boolean = false,
    platformLeOnly: Boolean = false,
): Boolean = runCatching {
    val leOnlyTransport = type == BluetoothDevice.DEVICE_TYPE_LE &&
        (knownEarphone || isOppoEarphoneName(name))
    isLeAudioOnly(uuids.orEmpty().map { it.uuid }, leOnlyTransport, platformLeOnly)
}.getOrDefault(platformLeOnly)
