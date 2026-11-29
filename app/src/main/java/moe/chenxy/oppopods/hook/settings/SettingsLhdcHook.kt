package moe.chenxy.oppopods.hook.settings

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import moe.chenxy.oppopods.bluetooth.isOppoEarphoneName
import moe.chenxy.oppopods.hook.HookContext
import moe.chenxy.oppopods.hook.Log
import moe.chenxy.oppopods.hook.callMethod
import moe.chenxy.oppopods.hook.getObjectField

/**
 * 让系统设置（含 MIUI 定制版）的蓝牙设备详情页对 OPPO 耳机显示「高清音频 / LHDC」开关。
 *
 * 隐藏原因：`DeviceProfilesSettings` 用
 * `CachedBluetoothDevice.isSupportedCodec(mac, "LHDC V5"/"LHDC_V3"/"LHDC_V2"/"LHDC_V1")`
 * 判断是否创建该条目，而这个方法只是读 `bluetooth_codec_suport_property` 这份**按机型缓存的
 * 白名单**（JSON：{mac:true}）。OPPO 耳机不在 MIUI 白名单里，所以四个判断全为 false，
 * LHDC 条目根本不会被加进 `ldac_container`。
 *
 * 处理方式：只对「OPPO/Enco 音频类设备」把这四个判断强行置真，其余设备（含 OPPO 手机等
 * 非音频设备）一律原样返回，不动任何白名单、不改系统属性。
 *
 * 开关真正生效仍走系统原生链路：点击后 `writeBluetoothA2dpConfiguration` 会按 LHDC 版本查
 * `BluetoothA2dp.getCodecStatus()` 里可选的 codec 再下发。若机型支持的 LHDC 版本与首选版本
 * 不同，第二条 Hook 会把请求纠正到设备真实上报的 LHDC codecType，避免出现「开关能点但没反应」。
 */
@SuppressLint("MissingPermission")
object SettingsLhdcHook : HookContext() {
    private const val TAG = "OppoPods-Lhdc"
    private const val CACHED_DEVICE = "com.android.settingslib.bluetooth.CachedBluetoothDevice"
    private const val DETAILS_FRAGMENT = "com.android.settings.bluetooth.DeviceProfilesSettings"

    /** 想只对某一副耳机生效时填地址（大写，如 "AA:BB:CC:DD:EE:FF"），留空表示所有 OPPO/Enco 音频设备。 */
    private val TARGET_ADDRESS: String? = null

    /**
     * MIUI 的 LHDC 版本名 → 协议 codecType。
     * 与 `DeviceProfilesSettings.writeBluetoothA2dpConfiguration` 里的取值保持一致。
     */
    private val LHDC_CODEC_TYPES = mapOf(
        "LHDC V5" to 19,
        "LHDC_V3" to 13,
        "LHDC_V2" to 12,
        "LHDC_V1" to 14,
    )

    override fun onHook() {
        hookSupportedCodec()
        hookCodecSelectionFallback()
    }

    /** 第一层：让详情页把 LHDC 条目建出来。 */
    private fun hookSupportedCodec() {
        runCatching {
            val method = findMethod(
                CACHED_DEVICE, "isSupportedCodec",
                String::class.java, String::class.java,
            )
            hookBefore(method) {
                val codec = args.getOrNull(1) as? String ?: return@hookBefore
                if (codec !in LHDC_CODEC_TYPES) return@hookBefore
                val device = deviceOf(instance) ?: return@hookBefore
                if (!isTarget(device)) return@hookBefore
                result = true
                Log.i(TAG, "unhide LHDC codec=$codec device=${device.address}")
            }
            Log.d(TAG, "hooked isSupportedCodec for OPPO LHDC")
        }.onFailure { Log.w(TAG, "hook isSupportedCodec skipped", it) }
    }

    /**
     * 第二层：开关下发时如果首选版本的 codec 不在设备可选列表里（例如机型只支持 LHDC_V3，
     * 而界面按 LHDC V5 发起），用设备真实上报的 LHDC codecType 重查一次，避免空点。
     */
    private fun hookCodecSelectionFallback() {
        runCatching {
            val method = findClass(DETAILS_FRAGMENT).getDeclaredMethod(
                "getCodecConfig",
                BluetoothA2dp::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            ).apply { isAccessible = true }
            hookAfter(method) {
                if (result != null) return@hookAfter
                val requested = args.getOrNull(1) as? Int ?: return@hookAfter
                if (requested !in LHDC_CODEC_TYPES.values) return@hookAfter
                val fragment = instance ?: return@hookAfter
                val a2dp = args.getOrNull(0) ?: return@hookAfter
                val device = runCatching {
                    deviceOf(getObjectField(fragment, "mCachedDevice"))
                }.getOrNull() ?: return@hookAfter
                if (!isTarget(device)) return@hookAfter
                val status = runCatching { callMethod(a2dp, "getCodecStatus", device) }.getOrNull()
                    ?: return@hookAfter
                // 不同版本返回 List 或数组，两种都接受。
                val raw = runCatching { callMethod(status, "getCodecsSelectableCapabilities") }.getOrNull()
                val configs: List<Any> = when (raw) {
                    is Array<*> -> raw.filterIsInstance<Any>()
                    is Iterable<*> -> raw.filterIsInstance<Any>()
                    else -> emptyList()
                }
                val actual = configs.firstNotNullOfOrNull { config ->
                    runCatching { callMethod(config, "getCodecType") as? Int }.getOrNull()
                        ?.takeIf { it in LHDC_CODEC_TYPES.values }
                } ?: return@hookAfter
                if (actual == requested) return@hookAfter
                // 递归进入本 Hook 时 result 已非空，会直接返回，不会无限循环。
                result = runCatching {
                    callMethod(fragment, "getCodecConfig", a2dp, actual, args.getOrNull(2))
                }.getOrNull()
                Log.i(TAG, "retried LHDC codec $requested -> $actual device=${device.address}")
            }
            Log.d(TAG, "hooked getCodecConfig fallback for OPPO LHDC")
        }.onFailure { Log.w(TAG, "hook getCodecConfig skipped", it) }
    }

    /**
     * 只认「OPPO/Enco 命名的音频类设备」：手机上同名会命中品牌词，所以再用 BluetoothClass
     * 大类挡一次，手机（PHONE）等非音频设备不生效。
     */
    private fun isTarget(device: BluetoothDevice): Boolean = runCatching {
        TARGET_ADDRESS?.let { return@runCatching device.address.equals(it, ignoreCase = true) }
        val name = device.name ?: device.alias
        if (!isOppoEarphoneName(name)) return@runCatching false
        val major = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
        major == null || major == BluetoothClass.Device.Major.AUDIO_VIDEO
    }.getOrDefault(false)

    private fun deviceOf(cachedDevice: Any?): BluetoothDevice? =
        runCatching { callMethod(cachedDevice, "getDevice") as? BluetoothDevice }.getOrNull()
}
