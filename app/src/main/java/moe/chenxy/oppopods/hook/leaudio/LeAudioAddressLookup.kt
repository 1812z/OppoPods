package moe.chenxy.oppopods.hook.leaudio

import android.bluetooth.BluetoothDevice
import java.lang.reflect.Method
import moe.chenxy.oppopods.bluetooth.isLeAudioOnly

/** HyperOS exposes these relationships on AdapterService. Other stacks may omit them. */
internal class LeAudioAddressLookup(adapterType: Class<*>) {
    private val findClassic = adapterType.addressMethod("findBrDevice")
    private val findLe = adapterType.addressMethod("findLeAudioDevices")
    private val platformIsLeOnly = runCatching {
        BluetoothDevice::class.java.getDeclaredMethod("isLeOnlyDevice").apply { isAccessible = true }
    }.getOrNull()

    fun isAudioOnly(device: BluetoothDevice, fromLeAudioProfile: Boolean = false): Boolean =
        device.isLeAudioOnly(fromLeAudioProfile, platformLeOnly = runCatching {
            platformIsLeOnly?.invoke(device) == true
        }.getOrDefault(false))

    fun classicDevice(adapter: Any?, address: String): BluetoothDevice? =
        findClassic.call(adapter, address) as? BluetoothDevice

    fun leDevices(adapter: Any?, address: String): List<BluetoothDevice> =
        when (val raw = findLe.call(adapter, address)) {
            is Array<*> -> raw.filterIsInstance<BluetoothDevice>()
            is Collection<*> -> raw.filterIsInstance<BluetoothDevice>()
            else -> emptyList()
        }

    private fun Method?.call(adapter: Any?, address: String): Any? =
        if (this == null || adapter == null) null else runCatching { invoke(adapter, address) }.getOrNull()

    private fun Class<*>.addressMethod(name: String): Method? =
        generateSequence(this) { it.superclass }.firstNotNullOfOrNull { type ->
            runCatching { type.getDeclaredMethod(name, String::class.java).apply { isAccessible = true } }.getOrNull()
        }
}
