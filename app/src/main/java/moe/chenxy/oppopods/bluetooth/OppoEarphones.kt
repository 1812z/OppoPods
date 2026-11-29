package moe.chenxy.oppopods.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log

internal val earphoneProfiles = listOf(
    BluetoothProfile.A2DP,
    BluetoothProfile.LE_AUDIO,
    BluetoothProfile.HEADSET,
)

internal fun isOppoEarphoneName(name: String?): Boolean =
    name?.contains("oppo", ignoreCase = true) == true ||
        name?.startsWith("Enco ", ignoreCase = true) == true

@SuppressLint("MissingPermission")
internal fun queryConnectedEarphones(
    context: Context,
    profile: Int,
    onResult: (List<BluetoothDevice>) -> Unit,
): Boolean {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return false
    return runCatching {
        adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val devices = try {
                    proxy.connectedDevices
                } catch (error: SecurityException) {
                    Log.w("OppoPods", "Could not read connected Bluetooth devices", error)
                    emptyList()
                } finally {
                    adapter.closeProfileProxy(profile, proxy)
                }
                onResult(devices)
            }

            override fun onServiceDisconnected(profile: Int) = Unit
        }, profile)
    }.getOrDefault(false)
}
