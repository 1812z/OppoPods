package moe.chenxy.oppopods.hook.milink

import android.bluetooth.BluetoothDevice
import android.view.View
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.hook.Log
import moe.chenxy.oppopods.hook.callMethod
import moe.chenxy.oppopods.hook.getObjectField
import moe.chenxy.oppopods.hook.setObjectField
import java.lang.reflect.Method
import java.lang.ref.WeakReference

internal class MiLinkSpatialAudioHook(private val hook: MiLinkServiceHook) {
    private var openDetail: WeakReference<View>? = null
    private var detailRefresh: Method? = null

    fun hookMxBluetoothRuntime(classes: List<String>) {
        classes.forEach { className ->
            hook.hookBluetoothDeviceResult(className, "getSpatialMode") { hook.miLinkSpatialMode(it.address) }
            hookSpatialCommand(className, "setSpatialMode")
        }
    }

    fun hookHeadsetRuntimeDisplay() {
        hook.hookBluetoothDeviceResult("com.miui.headset.runtime.AncBatteryController", "getMiAudioEffect") {
            hook.miLinkSpatialMode(it.address)
        }
        hookSpatialStateBlock()
        hookDeviceSpatialTypeModel()
        hookSpatialCallbacks()
        hookProfileSpatialEffect()
        hookProfileAudioEffectState()
        hook.hookHeadsetInfoNoArg("getAudioEffectState") { hook.miLinkAudioEffectState(it) }
        hook.hookHeadsetInfoNoArg("component10") { hook.miLinkAudioEffectState(it) }
    }

    fun hookCardVisibility() {
        val detailClass = listOf(
            "com.miui.circulateplus.world.headset.HeadSetsDetail",
            "com.miui.circulate.world.headset.HeadSetsDetail",
            "com.miui.circulate.world.detail.HeadSetsDetail",
        ).firstNotNullOfOrNull { runCatching { hook.findClass(it) }.getOrNull() } ?: return

        detailRefresh = findVoidMethod(detailClass, "a0")
        detailRefresh?.let { refresh ->
            runCatching {
                hook.hookAfter(refresh) {
                    val detail = instance as? View ?: return@hookAfter
                    if (detail.isAttachedToWindow) openDetail = WeakReference(detail)
                    updateCardVisibility(detail)
                }
            }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook spatial card render skipped", it) }
        }

        runCatching {
            hook.hookAfter(hook.findMethod(detailClass.name, "onAttachedToWindow")) {
                val detail = instance as? View ?: return@hookAfter
                openDetail = WeakReference(detail)
                hook.registerStatusReceiver(detail.context)
                updateCardVisibility(detail)
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook spatial card attach skipped", it) }

        // This callback can hide the card again after a head-tracking state update.
        findVoidMethod(detailClass, "U", Int::class.javaPrimitiveType!!)?.let { update ->
            runCatching {
                hook.hookAfter(update) {
                    val detail = instance as? View ?: return@hookAfter
                    if (detail.isAttachedToWindow) updateCardVisibility(detail)
                }
            }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook spatial card status skipped", it) }
        }
    }

    fun refreshCardVisibility(address: String? = null) {
        val detail = openDetail?.get() ?: return
        detail.post {
            if (!detail.isAttachedToWindow) return@post
            val panelAddress = detailAddress(detail, deviceInfo(detail)) ?: return@post
            if (address != null && !address.equals(panelAddress, ignoreCase = true)) return@post
            // Re-run the native renderer when the profile or module setting changes.
            runCatching { detailRefresh?.invoke(detail) }
                .onFailure { Log.w(MiLinkServiceHook.TAG, "refresh spatial card failed", it) }
            updateCardVisibility(detail)
        }
    }

    private fun updateCardVisibility(detail: View) {
        val info = deviceInfo(detail)
        val address = detailAddress(detail, info) ?: return
        val name = runCatching { getObjectField(info, "name") as? String }.getOrNull()
        val visible = hook.spatialAudioPanelEnabled(address, name, detail.context)
        val nativeVisible = runCatching { callMethod(detail, "getAudioEffectVisible") as? Boolean }.getOrNull()
        val type = runCatching { getObjectField(info, "type") as? Int }.getOrNull()
        // MiLink renders this section for native headset types 5 and 6.
        if (visible && type != 5 && type != 6) return

        val section = runCatching { getObjectField(detail, "mAudioEffectSection") }.getOrNull()
        val card = findSpatialView(detail, "audio_effect_card")
        val control = findSpatialView(detail, "audio_effect_view")
        val targetVisibility = if (visible) View.VISIBLE else View.GONE
        if (nativeVisible == visible && (card?.visibility ?: targetVisibility) == targetVisibility &&
            (control?.visibility ?: targetVisibility) == targetVisibility
        ) return

        val sectionUpdated = section?.let {
            runCatching {
                val method = findVoidMethod(it.javaClass, "l", Boolean::class.javaPrimitiveType!!) ?: return@runCatching false
                method.invoke(it, visible)
                true
            }.getOrDefault(false)
        } == true
        if (!sectionUpdated) {
            card?.visibility = targetVisibility
            control?.visibility = targetVisibility
        }
        runCatching { callMethod(detail, "setAudioEffectVisible", visible) }
            .recoverCatching { setObjectField(detail, "audioEffectVisible", visible) }
        detail.post {
            if (!detail.isAttachedToWindow) return@post
            val heightUpdated = runCatching {
                val method = findVoidMethod(detail.javaClass, "W") ?: return@runCatching false
                method.invoke(detail)
                true
            }.getOrDefault(false)
            if (!heightUpdated) detail.requestLayout()
        }
    }

    private fun deviceInfo(detail: View): Any? =
        runCatching { callMethod(detail, "getHeadsetDeviceInfo") }.getOrNull()
            ?: runCatching { getObjectField(detail, "headsetDeviceInfo") }.getOrNull()

    private fun detailAddress(detail: View, info: Any?): String? {
        val name = runCatching { getObjectField(info, "name") as? String }.getOrNull()
        val address = listOf("mac", "address", "bluetoothAddress", "deviceId").firstNotNullOfOrNull { member ->
            (runCatching { getObjectField(info, member) as? String }.getOrNull())?.takeIf(BLUETOOTH_ADDRESS::matches)
        } ?: runCatching {
            val serviceInfo = callMethod(detail, "getHeadsetInfo")
            (getObjectField(serviceInfo, "deviceId") as? String)?.takeIf(BLUETOOTH_ADDRESS::matches)
        }.getOrNull()
        return address?.takeIf {
            hook.isOppoAddress(it) || name?.contains("oppo", ignoreCase = true) == true
        }
    }

    private fun findSpatialView(detail: View, name: String): View? {
        val id = detail.resources.getIdentifier(name, "id", detail.context.packageName)
        return if (id != 0) detail.findViewById<View>(id) else null
    }

    private fun findVoidMethod(type: Class<*>, name: String, vararg parameters: Class<*>): Method? =
        type.declaredMethods.firstOrNull { method ->
            method.returnType == Void.TYPE && method.parameterTypes.contentEquals(parameters) &&
                (method.name == name || method.name.matches(Regex("m[0-9]+$name")))
        }?.apply { isAccessible = true }

    private companion object {
        val BLUETOOTH_ADDRESS = Regex("(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
    }

    private fun sendSpatialCommand(device: BluetoothDevice, mode: Int) {
        if (hook.spatialAudioPanelEnabled(device.address)) {
            hook.sendOppoSpatialAudio(device, mode)
        }
    }

    private fun hookSpatialCommand(className: String, methodName: String) {
        runCatching {
            hook.hookBefore(hook.findMethod(className, methodName, BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)) {
                val device = args[0] as? BluetoothDevice ?: return@hookBefore
                if (!hook.isOppoPod(device)) return@hookBefore
                hook.cacheRuntimeOwner(className, instance)
                hook.captureRuntimeContext(instance)
                val miLinkMode = args[1] as? Int ?: return@hookBefore
                val enabled = hook.spatialAudioPanelEnabled(device.address)
                if (enabled) hook.sendOppoSpatialAudio(device, hook.oppoSpatialFromMiLink(miLinkMode))
                this.result = if (enabled) 1 else 0
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook $className.$methodName spatial command skipped", it) }
    }

    private fun hookSpatialStateBlock() {
        runCatching {
            hook.hookBefore(hook.findMethod("com.miui.headset.runtime.AncBatteryController", "setMiAudioEffect", BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)) {
                val device = args[0] as? BluetoothDevice ?: return@hookBefore
                if (!hook.isOppoPod(device)) return@hookBefore
                hook.lastAncBatteryController = instance
                hook.captureRuntimeContext(instance)
                val mode = hook.oppoSpatialFromMiLink(args[1] as? Int ?: return@hookBefore)
                sendSpatialCommand(device, mode)
                this.result = null
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook AncBatteryController.setMiAudioEffect skipped", it) }

        runCatching {
            hook.hookBefore(hook.findMethod("com.miui.headset.runtime.AncBatteryController", "setHeadTracking", BluetoothDevice::class.java)) {
                val device = args[0] as? BluetoothDevice ?: return@hookBefore
                if (!hook.isOppoPod(device)) return@hookBefore
                hook.lastAncBatteryController = instance
                hook.captureRuntimeContext(instance)
                val enabled = hook.spatialAudioPanelEnabled(device.address)
                if (enabled) hook.sendOppoSpatialAudio(device, ConfigManager.SPATIAL_AUDIO_HEAD_TRACKING)
                this.result = if (enabled) 100 else 201
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook AncBatteryController.setHeadTracking skipped", it) }
    }

    private fun hookDeviceSpatialTypeModel() {
        runCatching {
            hook.hookAfter(hook.findMethodByParamCount("com.miui.headset.runtime.AncBatteryModel", "getDeviceSpatialType", 0)) {
                val device = hook.targetAncBatteryDevice(instance) ?: return@hookAfter
                this.result = hook.miLinkDeviceSpatialType(device.address)
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook AncBatteryModel.getDeviceSpatialType skipped", it) }

        runCatching {
            hook.hookAfter(hook.findMethod("com.miui.headset.runtime.AncBatteryModel", "setDeviceSpatialType", Int::class.javaPrimitiveType!!)) {
                val device = hook.targetAncBatteryDevice(instance) ?: return@hookAfter
                setObjectField(instance, "deviceSpatialType", hook.miLinkDeviceSpatialType(device.address))
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook AncBatteryModel.setDeviceSpatialType skipped", it) }
    }

    private fun hookSpatialCallbacks() {
        runCatching {
            hook.hookBefore(hook.findMethod("com.miui.headset.runtime.AncBatteryController\$mmaCallback\$1", "onDeviceSpatialType", BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)) {
                val device = args[0] as? BluetoothDevice ?: return@hookBefore
                if (!hook.isOppoPod(device)) return@hookBefore
                hook.notifySpatialUiChanged(instance, device)
                this.result = null
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook mmaCallback.onDeviceSpatialType skipped", it) }

        runCatching {
            hook.hookBefore(hook.findMethod("com.miui.headset.runtime.AncBatteryController\$mmaCallback\$1", "onReportSpatialState", BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)) {
                val device = args[0] as? BluetoothDevice ?: return@hookBefore
                if (!hook.isOppoPod(device)) return@hookBefore
                hook.notifySpatialUiChanged(instance, device)
                this.result = null
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook mmaCallback.onReportSpatialState skipped", it) }
    }

    private fun hookProfileSpatialEffect() {
        runCatching {
            hook.hookAfter(hook.findMethod("com.miui.headset.runtime.ProfileContext", "getAudioSpatialEffectState", BluetoothDevice::class.java)) {
                val device = args[0] as? BluetoothDevice ?: return@hookAfter
                if (!hook.isOppoPod(device)) return@hookAfter
                hook.lastProfileContext = instance
                hook.captureRuntimeContext(instance)
                this.result = hook.miLinkSpatialMode(device.address)
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook ProfileContext.getAudioSpatialEffectState skipped", it) }
    }

    private fun hookProfileAudioEffectState() {
        runCatching {
            hook.hookBefore(hook.findMethod("com.miui.headset.runtime.ProfileContext", "setAudioEffectState", BluetoothDevice::class.java, String::class.java, Int::class.javaPrimitiveType!!)) {
                val device = args[0] as? BluetoothDevice ?: return@hookBefore
                if (!hook.isOppoPod(device)) return@hookBefore
                hook.lastProfileContext = instance
                hook.captureRuntimeContext(instance)
                val state = args[2] as? Int ?: return@hookBefore
                val mode = state.coerceIn(ConfigManager.SPATIAL_AUDIO_OFF, ConfigManager.SPATIAL_AUDIO_HEAD_TRACKING)
                sendSpatialCommand(device, mode)
                this.result = null
            }
        }.onFailure { Log.w(MiLinkServiceHook.TAG, "hook ProfileContext.setAudioEffectState skipped", it) }
    }
}
