package moe.chenxy.oppopods.hook.milink

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Parcel
import android.os.ResultReceiver
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.BuildConfig
import moe.chenxy.oppopods.bluetooth.EarphoneAddresses
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.hook.HookContext
import moe.chenxy.oppopods.hook.Log
import moe.chenxy.oppopods.hook.callMethod
import moe.chenxy.oppopods.hook.getObjectField
import moe.chenxy.oppopods.hook.setObjectField
import moe.chenxy.oppopods.pods.DeviceModelRegistry
import moe.chenxy.oppopods.pods.FindEarbudsState
import moe.chenxy.oppopods.pods.detectDeviceCapabilities
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction
import moe.chenxy.oppopods.utils.miuiStrongToast.data.PodParams
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@SuppressLint("MissingPermission")
object MiLinkServiceHook : HookContext() {
    internal const val TAG = "OppoPods-MiLink"
    private const val PREFS_NAME = "oppopods_milink_state"
    private const val FIND_RING_IDLE = 0
    private const val FIND_RING_START = 1
    private const val FIND_RING_CONFIRMED_START = 11
    private const val FIND_RING_SUCCESS = 100
    private const val FIND_RING_ACTIVE = 103
    private const val FIND_RING_FAILURE = 201
    private const val FIND_RING_CONFIRMATION_REQUIRED = 231
    private val knownOppoAddresses = linkedSetOf<String>()
    internal var context: Context? = null
    private var currentProductId: String? = null
    private var receiverRegistered = false
    internal var currentAddress: String? = null
    private var currentName: String? = null
    private var currentBattery: BatteryParams = BatteryParams()
    private var currentAnc = 1
    private var currentGameMode = false
    @Volatile private var earphoneAddresses = EarphoneAddresses()
    @Volatile private var ringingEarbudsAddress: String? = null
    internal var lastAncBatteryController: Any? = null
    internal var lastProfileContext: Any? = null
    private var gameModeIcon: Drawable? = null
    private val headsetDetailDetaching = ThreadLocal<Boolean>()
    private val spatialAudioState = MiLinkSpatialAudioState()
    private val spatialAudioHook = MiLinkSpatialAudioHook(this)

    override fun onHook() {
        hookContextEntry()
        hookMxBluetoothRuntime()
        hookHeadsetRuntimeDisplay()
        val detailClass = listOf(
            "com.miui.circulateplus.world.headset.HeadSetsDetail",
            "com.miui.circulate.world.headset.HeadSetsDetail",
            "com.miui.circulate.world.detail.HeadSetsDetail",
        ).firstNotNullOfOrNull { runCatching { findClass(it) }.getOrNull() }
        detailClass?.let {
            spatialAudioHook.hookCardVisibility(it)
            hookFindRingCard(it)
        }
        hookGameModeCard()
    }

    private fun hookContextEntry() {
        listOf(
            "com.xiaomi.mxbluetoothsdk.service.MxBluetoothService",
            "com.xiaomi.mxbluetoothsdk.manager.MxBluetoothManager"
        ).forEach { className ->
            runCatching {
                hookBefore(findMethod(className, "getInstanceForIsMiTWS", Context::class.java)) {
                    registerStatusReceiver(args[0] as? Context)
                }
            }.onFailure { Log.w(TAG, "hook $className.getInstanceForIsMiTWS skipped", it) }
        }
    }

    private fun hookMxBluetoothRuntime() {
        val classes = listOf(
            "com.xiaomi.mxbluetoothsdk.manager.MxBluetoothManager",
            "com.xiaomi.mxbluetoothsdk.service.MxBluetoothService"
        )
        classes.forEach { className ->
            hookBluetoothDeviceResult(className, "checkIsMiTWS") { 1 }
            hookBluetoothDeviceResult(className, "getDeviceId") { fakeDeviceId() }
            hookBluetoothDeviceResult(className, "getBatteryLevel") { 1 }
            hookBluetoothDeviceResult(className, "getAncState") { miLinkAncState() }
            hookBluetoothDeviceResult(className, "getDeviceRunInfo") { 0 }
            hookBluetoothDeviceResult(className, "getWearStatus") { "0,0" }
            hookBluetoothDeviceResult(className, "isLeAudio") { false }
            hookAncCommand(className, "openAnc", 2, 1)
            hookAncCommand(className, "closeAnc", 1, 0)
            hookAncCommand(className, "openTransparent", 3, 2)
        }
        classes.forEach { className ->
            hookStringAddressResult(className, "isMiTWS") { true }
            hookStringAddressResult(className, "getRingFindState") { false }
        }
        spatialAudioHook.hookMxBluetoothRuntime(classes)
    }

    private fun hookHeadsetRuntimeDisplay() {
        hookBluetoothDeviceResult("com.miui.headset.runtime.ProfileContext", "getDeviceId") { fakeDeviceId() }
        hookBluetoothDeviceResult("com.miui.headset.runtime.ProfileContext", "getBatteryLevel") { miLinkBatteryLevels() }
        hookBluetoothDeviceResult("com.miui.headset.runtime.AncBatteryController", "getDeviceId") { fakeDeviceId() }
        hookBluetoothDeviceResult("com.miui.headset.runtime.AncBatteryController", "getAncState") { miLinkAncState() }
        hookBluetoothDeviceResult("com.miui.headset.runtime.AncBatteryController", "getBatteryLevelCache") { miLinkBatteryLevels() }
        hookBluetoothDeviceResult("com.miui.headset.runtime.AncBatteryController", "getHeadsetPropertyBlock") { batteryPercentForMiLink() }
        hookBluetoothDeviceResult("com.miui.headset.runtime.AncBatteryController", "getFindRingState") { miLinkFindRingState(it.address) }
        hookAncStateBlock()
        spatialAudioHook.hookHeadsetRuntimeDisplay()
        hookHeadsetInfoNoArg("getDeviceId") { fakeDeviceId() }
        hookHeadsetInfoNoArg("component3") { fakeDeviceId() }
        hookHeadsetInfoNoArg("getPowers") { miLinkBatteryLevels() }
        hookHeadsetInfoNoArg("component4") { miLinkBatteryLevels() }
        hookHeadsetInfoNoArg("getMode") { miLinkAncState() }
        hookHeadsetInfoNoArg("component5") { miLinkAncState() }
        hookHeadsetInfoNoArg("getFindRingState", ::miLinkFindRingState)
        hookHeadsetInfoNoArg("component11", ::miLinkFindRingState)
    }

    internal fun hookBluetoothDeviceResult(className: String, methodName: String, result: (BluetoothDevice) -> Any) {
        runCatching {
            hookAfter(findMethod(className, methodName, BluetoothDevice::class.java)) {
                val device = args[0] as? BluetoothDevice ?: return@hookAfter
                if (!isOppoPod(device)) return@hookAfter
                cacheRuntimeOwner(className, instance)
                captureRuntimeContext(instance)
                this.result = result(device)
                if (className == "com.miui.headset.runtime.AncBatteryController" && methodName == "getHeadsetPropertyBlock") {
                    notifyHeadsetPropertyChanged(instance, device, 4)
                }
            }
        }.onFailure { Log.w(TAG, "hook $className.$methodName(BluetoothDevice) skipped", it) }
    }

    internal fun hookStringAddressResult(className: String, methodName: String, result: () -> Any) {
        runCatching {
            hookAfter(findMethod(className, methodName, String::class.java)) {
                val address = args[0] as? String ?: return@hookAfter
                if (!isOppoAddress(address)) return@hookAfter
                this.result = result()
            }
        }.onFailure { Log.w(TAG, "hook $className.$methodName(String) skipped", it) }
    }

    private fun hookAncCommand(className: String, methodName: String, oppoAnc: Int, result: Int) {
        runCatching {
            hookBefore(findMethod(className, methodName, BluetoothDevice::class.java)) {
                val device = args[0] as? BluetoothDevice ?: return@hookBefore
                if (!isOppoPod(device)) return@hookBefore
                cacheRuntimeOwner(className, instance)
                captureRuntimeContext(instance)
                currentAnc = oppoAnc
                sendOppoAnc(oppoAnc)
                sendAncChanged(oppoAnc)
                this.result = result
            }
        }.onFailure { Log.w(TAG, "hook $className.$methodName command skipped", it) }
    }

    private fun hookAncStateBlock() {
        runCatching {
            hookBefore(findMethod("com.miui.headset.runtime.AncBatteryController", "setAncStateBlock", BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)) {
                val device = args[0] as? BluetoothDevice ?: return@hookBefore
                if (!isOppoPod(device)) return@hookBefore
                lastAncBatteryController = instance
                captureRuntimeContext(instance)
                val miLinkMode = args[1] as? Int ?: return@hookBefore
                val oppoAnc = oppoAncFromMiLink(miLinkMode)
                val instanceContext = runCatching { getObjectField(instance, "context") as? Context }.getOrNull()
                if (instanceContext != null) {
                    context = instanceContext.applicationContext ?: instanceContext
                }
                currentAnc = oppoAnc
                sendOppoAnc(oppoAnc, instanceContext)
                sendAncChanged(oppoAnc, instanceContext)
                notifyHeadsetPropertyChanged(instance, device, 8)
                notifyHeadsetPropertyChanged(instance, device, 4)
                this.result = miLinkAncState()
            }
        }.onFailure { Log.w(TAG, "hook AncBatteryController.setAncStateBlock skipped", it) }
    }

    internal fun hookHeadsetInfoNoArg(methodName: String, result: (String) -> Any) {
        runCatching {
            hookAfter(findMethodByParamCount("com.miui.headset.api.HeadsetInfo", methodName, 0)) {
                val address = targetHeadsetInfoAddress(instance) ?: return@hookAfter
                this.result = result(address)
            }
        }.onFailure { Log.w(TAG, "hook HeadsetInfo.$methodName skipped", it) }
    }

    @Synchronized
    internal fun registerStatusReceiver(ctx: Context?) {
        if (ctx == null || receiverRegistered) return
        context = ctx.applicationContext ?: ctx
        val filter = IntentFilter().apply {
            addAction(OppoPodsAction.ACTION_PODS_CONNECTED)
            addAction(OppoPodsAction.ACTION_PODS_DISCONNECTED)
            addAction(OppoPodsAction.ACTION_PODS_BATTERY_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_ANC_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_GAME_MODE_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_FIND_EARBUDS_STATE)
            addAction(OppoPodsAction.ACTION_MODULE_BLUETOOTH_SERVICE_ALIVE)
            addAction(OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CHANGED)
            addAction(OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CAPABILITY_CHANGED)
            addAction(OppoPodsAction.ACTION_CONFIG_CHANGED)
        }
        context?.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    OppoPodsAction.ACTION_CONFIG_CHANGED -> {
                        refreshConfig()
                        notifyHeadsetPropertyChanged(lastAncBatteryController, currentBluetoothDevice(), 10)
                        currentBluetoothDevice()?.let { notifySpatialUiChanged(lastAncBatteryController, it) }
                        spatialAudioHook.refreshOpenDetail()
                    }
                    OppoPodsAction.ACTION_PODS_CONNECTED -> {
                        val address = intent.getStringExtra("address") ?: return
                        if (!address.equals(currentAddress, ignoreCase = true)) currentProductId = null
                        currentAddress = address
                        currentName = intent.getStringExtra("device_name") ?: currentName
                        currentProductId = intent.getStringExtra("product_id") ?: currentProductId
                        currentAddress?.let { knownOppoAddresses.add(it.uppercase()) }
                    }
                    OppoPodsAction.ACTION_PODS_DISCONNECTED -> {
                        val address = intent.getStringExtra("address") ?: return
                        if (address.equals(ringingEarbudsAddress, ignoreCase = true)) ringingEarbudsAddress = null
                        spatialAudioState.remove(address)
                        if (address.equals(currentAddress, ignoreCase = true)) currentProductId = null
                        spatialAudioHook.refreshOpenDetail(address)
                    }
                    OppoPodsAction.ACTION_PODS_BATTERY_CHANGED -> {
                        currentAddress = intent.getStringExtra("address") ?: currentAddress
                        currentBattery = intent.batteryStatusFromExtras() ?: intent.parcelableStatus() ?: currentBattery
                        currentAddress?.let { knownOppoAddresses.add(it.uppercase()) }
                        saveState(context)
                    }
                    OppoPodsAction.ACTION_PODS_ANC_CHANGED -> {
                        currentAddress = intent.getStringExtra("address") ?: currentAddress
                        currentAnc = intent.getIntExtra("status", currentAnc)
                        currentAddress?.let { knownOppoAddresses.add(it.uppercase()) }
                        saveState(context)
                    }
                    OppoPodsAction.ACTION_PODS_GAME_MODE_CHANGED -> {
                        currentAddress = intent.getStringExtra("address") ?: currentAddress
                        currentGameMode = intent.getBooleanExtra("enabled", currentGameMode)
                        currentAddress?.let { knownOppoAddresses.add(it.uppercase()) }
                        saveState(context)
                        notifyHeadsetPropertyChanged(lastAncBatteryController, currentBluetoothDevice(), 10)
                    }
                    OppoPodsAction.ACTION_PODS_FIND_EARBUDS_STATE -> {
                        val address = intent.getStringExtra("address") ?: return
                        val wasRinging = ringingEarbudsAddress
                        when (intent.getStringExtra("state")) {
                            FindEarbudsState.RINGING.name, FindEarbudsState.STOPPING.name -> ringingEarbudsAddress = address
                            FindEarbudsState.IDLE.name -> {
                                if (address.equals(ringingEarbudsAddress, ignoreCase = true)) ringingEarbudsAddress = null
                            }
                            else -> return
                        }
                        if (findRingCardFeature(address) == ConfigManager.MILINK_CARD_FIND_EARBUDS) {
                            notifyHeadsetPropertyChanged(lastAncBatteryController, bluetoothDevice(address), 10)
                            if (wasRinging != ringingEarbudsAddress) spatialAudioHook.refreshOpenDetail()
                        }
                    }
                    OppoPodsAction.ACTION_MODULE_BLUETOOTH_SERVICE_ALIVE -> {
                        if (sentFromPackage != "com.android.bluetooth") return
                        val entries = intent.getStringArrayListExtra(OppoPodsAction.EXTRA_LE_AUDIO_ADDRESSES) ?: return
                        val updated = earphoneAddresses.update(EarphoneAddresses.decode(entries))
                        if (earphoneAddresses == updated) return
                        earphoneAddresses = updated
                        if (ConfigManager.MILINK_CARD_FIND_EARBUDS in ConfigManager.milinkCardFeatures()) {
                            spatialAudioHook.refreshOpenDetail()
                        }
                    }
                    OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CHANGED -> {
                        val address = intent.getStringExtra("address") ?: return
                        spatialAudioState.updateMode(address, intent.getIntExtra("mode", ConfigManager.SPATIAL_AUDIO_OFF))
                        bluetoothDevice(address)?.let { notifySpatialUiChanged(lastAncBatteryController, it) }
                    }
                    OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CAPABILITY_CHANGED -> {
                        val address = intent.getStringExtra("address") ?: return
                        if (!intent.hasExtra(OppoPodsAction.EXTRA_SUPPORTS_SPATIAL_AUDIO)) return
                        knownOppoAddresses.add(address.uppercase())
                        currentAddress = address
                        currentName = intent.getStringExtra("device_name") ?: currentName
                        currentProductId = intent.getStringExtra("product_id")
                        val supported = intent.getBooleanExtra(OppoPodsAction.EXTRA_SUPPORTS_SPATIAL_AUDIO, false)
                        spatialAudioState.updateCapability(address, supported)
                        bluetoothDevice(address)?.let { notifySpatialUiChanged(lastAncBatteryController, it) }
                        spatialAudioHook.refreshOpenDetail(address)
                    }
                }
            }
        }, filter, Context.RECEIVER_EXPORTED)
        receiverRegistered = true
        context?.sendBroadcast(Intent(OppoPodsAction.ACTION_REFRESH_STATUS).apply {
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        })
    }

    internal fun isOppoPod(device: BluetoothDevice): Boolean {
        val address = runCatching { device.address }.getOrNull()
        if (address != null && isOppoAddress(address)) return true
        val name = runCatching { device.name ?: device.alias }.getOrNull().orEmpty()
        val result = name.contains("oppo", ignoreCase = true)
        if (result && address != null) {
            knownOppoAddresses.add(address.uppercase())
            currentAddress = address
            currentName = name
        }
        return result
    }

    internal fun isOppoAddress(address: String): Boolean {
        val normalized = address.uppercase()
        return normalized == currentAddress?.uppercase() || normalized in knownOppoAddresses
    }

    private fun targetHeadsetInfoAddress(info: Any?): String? = listOf("getAddress", "component1")
        .firstNotNullOfOrNull { method ->
            (runCatching { callMethod(info, method) as? String }.getOrNull())?.takeIf(::isOppoAddress)
        }

    private fun miLinkAncState(): Int {
        loadState()
        return when (currentAnc) {
            2, 5, 6, 7, 8 -> 1
            3 -> 2
            else -> 0
        }
    }

    private fun oppoAncFromMiLink(mode: Int): Int {
        return when (mode) {
            1 -> 2
            2 -> 3
            else -> 1
        }
    }

    private fun miLinkBatteryLevels(): List<Int> {
        loadState()
        val left = batteryValue(currentBattery.left)
        val right = batteryValue(currentBattery.right)
        val box = batteryValue(currentBattery.case)
        return listOf(
            box,
            left,
            right,
            chargingValue(currentBattery.case),
            chargingValue(currentBattery.left),
            chargingValue(currentBattery.right)
        )
    }

    private fun batteryPercentForMiLink(): Int {
        loadState()
        val values = listOfNotNull(currentBattery.left, currentBattery.right)
            .filter { it.isConnected }
            .map { it.battery.coerceIn(0, 100) }
        return values.minOrNull() ?: 0
    }

    private fun batteryValue(params: moe.chenxy.oppopods.utils.miuiStrongToast.data.PodParams?): Int {
        if (params?.isConnected != true) return -1
        return params.battery.coerceIn(0, 100)
    }

    private fun chargingValue(params: moe.chenxy.oppopods.utils.miuiStrongToast.data.PodParams?): Int {
        return if (params?.isConnected == true && params.isCharging) 1 else 0
    }

    private fun sendOppoAnc(mode: Int, fallbackContext: Context? = null) {
        val ctx = fallbackContext ?: context ?: run {
            Log.w(TAG, "sendOppoAnc skipped: context is null mode=$mode")
            return
        }
        Intent(OppoPodsAction.ACTION_ANC_SELECT).apply {
            putExtra("status", mode)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            ctx.sendBroadcast(this)
        }
    }

    private fun sendAncChanged(mode: Int, fallbackContext: Context? = null) {
        val ctx = fallbackContext ?: context ?: return
        listOf(BuildConfig.APPLICATION_ID, "com.milink.service", "com.android.settings").forEach { targetPackage ->
            ctx.sendBroadcast(Intent(OppoPodsAction.ACTION_PODS_ANC_CHANGED).apply {
                putExtra("status", mode)
                setPackage(targetPackage)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            })
        }
    }

    private fun sendOppoGameMode(enabled: Boolean, fallbackContext: Context? = null) {
        val ctx = fallbackContext ?: context ?: return
        ctx.sendBroadcast(Intent(OppoPodsAction.ACTION_GAME_MODE_SET).apply {
            putExtra("enabled", enabled)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        })
    }

    internal fun sendOppoSpatialAudio(device: BluetoothDevice, mode: Int) {
        val ctx = context ?: run {
            Log.w(TAG, "sendOppoSpatialAudio skipped: context is null mode=$mode")
            return
        }
        Intent(OppoPodsAction.ACTION_SPATIAL_AUDIO_SET).apply {
            putExtra("mode", mode.coerceIn(ConfigManager.SPATIAL_AUDIO_OFF, ConfigManager.SPATIAL_AUDIO_HEAD_TRACKING))
            putExtra("address", device.address)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            ctx.sendBroadcast(this)
        }
    }

    internal fun miLinkSpatialMode(address: String): Int {
        return when (miLinkAudioEffectState(address)) {
            ConfigManager.SPATIAL_AUDIO_HEAD_TRACKING -> 11
            ConfigManager.SPATIAL_AUDIO_FIXED -> 1
            ConfigManager.SPATIAL_AUDIO_OFF -> 0
            else -> -1
        }
    }

    internal fun oppoSpatialFromMiLink(mode: Int): Int {
        return when (mode) {
            9, 11 -> ConfigManager.SPATIAL_AUDIO_HEAD_TRACKING
            1 -> ConfigManager.SPATIAL_AUDIO_FIXED
            else -> ConfigManager.SPATIAL_AUDIO_OFF
        }
    }

    internal fun miLinkAudioEffectState(address: String): Int =
        if (spatialAudioPanelEnabled(address)) spatialAudioState.mode(address) else -1

    internal fun miLinkDeviceSpatialType(address: String): Int =
        if (spatialAudioPanelEnabled(address)) 1 else 0

    internal fun spatialAudioPanelEnabled(
        address: String,
        reportedName: String? = null,
        lookupContext: Context? = context,
    ): Boolean = spatialAudioState.isEnabled(
        address, ConfigManager.MILINK_CARD_SPATIAL_AUDIO in ConfigManager.milinkCardFeatures(),
    ) {
        val ctx = lookupContext ?: return@isEnabled false
        // The panel can open before Bluetooth publishes its capability snapshot.
        val model = DeviceModelRegistry.byDeviceName(ctx, reportedName)
            ?: bluetoothDevice(address)?.let { device ->
                DeviceModelRegistry.byDeviceName(ctx, runCatching { device.name }.getOrNull())
                    ?: DeviceModelRegistry.byDeviceName(ctx, runCatching { device.alias }.getOrNull())
            }
            ?: DeviceModelRegistry.byDeviceName(
                ctx, currentName.takeIf { address.equals(currentAddress, ignoreCase = true) },
            )
        model?.spatialAudioSupported == true
    }

    private fun findRingCardFeature(address: String? = currentAddress): Int? {
        runCatching { refreshConfig() }
        val features = ConfigManager.milinkCardFeatures()
        return when {
            ConfigManager.MILINK_CARD_FIND_EARBUDS in features && address != null &&
                findEarbudsSupported(address) ->
                ConfigManager.MILINK_CARD_FIND_EARBUDS
            ConfigManager.MILINK_CARD_GAME_MODE in features && panelCapabilities().gameModeSupported ->
                ConfigManager.MILINK_CARD_GAME_MODE
            else -> null
        }
    }

    private fun findEarbudsSupported(address: String): Boolean {
        val ctx = context ?: return false
        val controlAddress = earphoneAddresses.canonical(address)
        val isCurrent = earphoneAddresses.same(controlAddress, currentAddress)
        val device = bluetoothDevice(controlAddress)
        val model = DeviceModelRegistry.byProductId(ctx, currentProductId.takeIf { isCurrent })
            ?: DeviceModelRegistry.byDeviceName(ctx, runCatching { device?.name }.getOrNull())
            ?: DeviceModelRegistry.byDeviceName(ctx, runCatching { device?.alias }.getOrNull())
            ?: DeviceModelRegistry.byDeviceName(ctx, currentName.takeIf { isCurrent })
        return model?.findEarbudsSupported == true
    }

    private fun isFindEarbudsRinging(address: String): Boolean =
        earphoneAddresses.same(address, ringingEarbudsAddress)

    private fun miLinkFindRingState(address: String): Int {
        loadState()
        val active = when (findRingCardFeature(address)) {
            ConfigManager.MILINK_CARD_FIND_EARBUDS -> isFindEarbudsRinging(address)
            ConfigManager.MILINK_CARD_GAME_MODE -> currentGameMode
            else -> return -1
        }
        return if (active) FIND_RING_ACTIVE else FIND_RING_IDLE
    }

    private fun hookGameModeCard() {
        runCatching {
            hookBefore(findMethod("com.miui.headset.runtime.AncBatteryController", "setFindRing", BluetoothDevice::class.java, Int::class.javaPrimitiveType!!)) {
                val device = args[0] as? BluetoothDevice ?: return@hookBefore
                if (!isOppoPod(device)) return@hookBefore
                val feature = findRingCardFeature(device.address)
                if (feature == ConfigManager.MILINK_CARD_FIND_EARBUDS) {
                    // Find earbuds is handled by the card controller, before the native Bluetooth request.
                    this.result = FIND_RING_FAILURE
                    return@hookBefore
                }
                if (feature != ConfigManager.MILINK_CARD_GAME_MODE) return@hookBefore
                val state = args[1] as? Int ?: return@hookBefore
                if (state == FIND_RING_IDLE && headsetDetailDetaching.get() == true) {
                    this.result = FIND_RING_SUCCESS
                    return@hookBefore
                }
                lastAncBatteryController = instance
                captureRuntimeContext(instance)
                currentGameMode = state != FIND_RING_IDLE
                sendOppoGameMode(currentGameMode)
                saveState(context)
                notifyHeadsetPropertyChanged(instance, device, 10)
                this.result = FIND_RING_SUCCESS
            }
        }.onFailure { Log.w(TAG, "hook AncBatteryController.setFindRing game mode skipped", it) }

        val synergyViewClass = listOf(
            "com.miui.circulate.world.sticker.ui.SynergyView",
            "com.miui.circulate.world.sticker.p067ui.SynergyView",
        ).firstNotNullOfOrNull { runCatching { findClass(it) }.getOrNull() } ?: return
        runCatching {
            hookBefore(synergyViewClass.getDeclaredMethod("setTitle", Int::class.javaPrimitiveType!!).apply { isAccessible = true }) {
                val view = instance as? View ?: return@hookBefore
                val resId = args[0] as? Int ?: return@hookBefore
                if (viewResourceName(view, view.id) != "mi_audio_ringing_view") return@hookBefore
                val sourceName = viewResourceName(view, resId)
                if (sourceName != "circulate_headset_control_audio_find_earphone" &&
                    sourceName != "circulate_headset_control_audio_stop_find_earphone") return@hookBefore
                val feature = findRingCardFeature()
                if (feature == ConfigManager.MILINK_CARD_FIND_EARBUDS) {
                    setSynergySubtitle(view, null)
                    return@hookBefore
                }
                if (feature != ConfigManager.MILINK_CARD_GAME_MODE) return@hookBefore
                setSynergyTitle(view, "游戏模式")
                setSynergySubtitle(view, if (currentGameMode) "已开启" else "已关闭")
                setSynergyIcon(view, loadGameModeIcon(view))
                this.result = null
            }
        }.onFailure { Log.w(TAG, "hook SynergyView.setTitle game mode skipped", it) }
    }

    private fun hookFindRingCard(detailClass: Class<*>) {
        runCatching {
            val detach = findMethod(detailClass.name, "onDetachedFromWindow")
            module.hook(detach).intercept { chain ->
                val wasDetaching = headsetDetailDetaching.get() == true
                headsetDetailDetaching.set(true)
                try {
                    chain.proceed()
                } finally {
                    if (!wasDetaching) headsetDetailDetaching.remove()
                }
            }
        }.onFailure { Log.w(TAG, "hook HeadSetsDetail.onDetachedFromWindow skipped", it) }

        val controllerClass = "com.miui.circulate.api.protocol.headset.HeadsetServiceController"
        val infoClass = runCatching { findClass("com.miui.circulate.api.service.CirculateServiceInfo") }
            .onFailure { Log.w(TAG, "hook MiLink find ring skipped", it) }.getOrNull() ?: return
        runCatching {
            hookBefore(findMethod(controllerClass, "getBluetoothDeviceFindRing", infoClass)) {
                val address = findRingServiceAddress(args[0]) ?: return@hookBefore
                if (context == null) {
                    registerStatusReceiver(runCatching { getObjectField(instance, "mContext") as? Context }.getOrNull())
                }
                if (findRingCardFeature(address) != ConfigManager.MILINK_CARD_FIND_EARBUDS) return@hookBefore
                // This getter feeds the card renderer directly, which uses 0/1 and treats -1 as hidden.
                this.result = if (isFindEarbudsRinging(address)) FIND_RING_START else FIND_RING_IDLE
            }
        }.onFailure { Log.w(TAG, "hook HeadsetServiceController.getBluetoothDeviceFindRing skipped", it) }

        runCatching {
            val setFindRing = findMethod(controllerClass, "setFindRing", infoClass, Int::class.javaPrimitiveType!!)
            check(setFindRing.returnType == CompletableFuture::class.java)
            hookBefore(setFindRing) {
                val state = args[1] as? Int ?: return@hookBefore
                val address = findRingServiceAddress(args[0]) ?: return@hookBefore
                val feature = findRingCardFeature(address)
                if (feature == ConfigManager.MILINK_CARD_FIND_EARBUDS) {
                    this.result = when (state) {
                        // MiRing shows its warning for this result, then resubmits command 11 on confirmation.
                        FIND_RING_START -> CompletableFuture.completedFuture(FIND_RING_CONFIRMATION_REQUIRED)
                        FIND_RING_CONFIRMED_START -> sendFindEarbuds(address, ring = true)
                        FIND_RING_IDLE -> sendFindEarbuds(address, ring = false)
                        else -> CompletableFuture.completedFuture(FIND_RING_FAILURE)
                    }
                } else if (isOppoAddress(address) && feature == ConfigManager.MILINK_CARD_GAME_MODE && state == FIND_RING_IDLE &&
                    headsetDetailDetaching.get() == true
                ) {
                    this.result = CompletableFuture.completedFuture(FIND_RING_SUCCESS)
                    Log.d(TAG, "Ignored find-ring stop while closing the game mode card")
                }
            }
        }.onFailure { Log.w(TAG, "hook HeadsetServiceController.setFindRing skipped", it) }
    }

    private fun findRingServiceAddress(info: Any?): String? =
        runCatching { getObjectField(info, "deviceId") as? String }.getOrNull()

    private fun sendFindEarbuds(address: String, ring: Boolean): CompletableFuture<Int> {
        val ctx = context ?: return CompletableFuture.completedFuture(FIND_RING_FAILURE)
        val controlAddress = earphoneAddresses.controlAddress(address)
            ?: return CompletableFuture.completedFuture(FIND_RING_FAILURE)
        val result = CompletableFuture<Int>()
        val reply = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                result.complete(if (resultCode == Activity.RESULT_OK) FIND_RING_SUCCESS else FIND_RING_FAILURE)
            }
        }
        // The Bluetooth process needs a platform ResultReceiver it can unmarshal without the hook's class loader.
        val parcel = Parcel.obtain()
        val remoteReply = try {
            reply.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            ResultReceiver.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
        ctx.sendBroadcast(Intent(OppoPodsAction.ACTION_FIND_EARBUDS_SET).apply {
            putExtra("address", controlAddress)
            putExtra("ring", ring)
            putExtra(OppoPodsAction.EXTRA_FIND_EARBUDS_RESULT_RECEIVER, remoteReply)
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        })
        return result.completeOnTimeout(FIND_RING_FAILURE, 10, TimeUnit.SECONDS)
    }

    private fun currentBluetoothDevice(): BluetoothDevice? {
        return currentAddress?.let(::bluetoothDevice)
    }

    private fun bluetoothDevice(address: String): BluetoothDevice? = runCatching {
        context?.getSystemService(android.bluetooth.BluetoothManager::class.java)
            ?.adapter?.getRemoteDevice(address.uppercase())
    }.getOrNull()

    private fun viewResourceName(view: View, id: Int): String? {
        if (id == View.NO_ID) return null
        return runCatching { view.resources.getResourceEntryName(id) }.getOrNull()
    }

    private fun setSynergyTitle(view: View, title: CharSequence) {
        val method = view.javaClass.methods.firstOrNull {
            it.name == "setTitle" && it.parameterTypes.contentEquals(arrayOf(CharSequence::class.java))
        }
        if (method != null) {
            runCatching { method.invoke(view, title) }
            return
        }
        findChildByName(view, "item_title")?.let { (it as? TextView)?.text = title }
    }

    private fun setSynergySubtitle(view: View, text: CharSequence?) {
        (findChildByName(view, "item_subtitle") as? TextView)?.apply {
            this.text = text
            visibility = if (text == null) View.GONE else View.VISIBLE
        }
    }

    private fun setSynergyIcon(view: View, drawable: Drawable?) {
        drawable ?: return
        (findChildByName(view, "item_icon") as? ImageView)?.setImageDrawable(drawable)
    }

    private fun findChildByName(view: View, name: String): View? {
        val packageName = runCatching { view.resources.getResourcePackageName(view.id) }
            .getOrDefault(view.context.packageName)
        val id = view.resources.getIdentifier(name, "id", packageName)
        return id.takeIf { it != 0 }?.let(view::findViewById)
    }

    private fun loadGameModeIcon(view: View): Drawable? {
        gameModeIcon?.let { return it }
        return runCatching {
            view.context.createPackageContext(BuildConfig.APPLICATION_ID, Context.CONTEXT_IGNORE_SECURITY)
                .getDrawable(R.drawable.ic_game_mode)
                ?.also { gameModeIcon = it }
        }.getOrNull()
    }

    private fun panelCapabilities() = detectDeviceCapabilities(
        context = context,
        deviceName = currentName.orEmpty(),
        productId = currentProductId,
    )

    internal fun targetAncBatteryDevice(model: Any?): BluetoothDevice? =
        (runCatching { callMethod(model, "getBluetoothDevice") as? BluetoothDevice }.getOrNull())?.takeIf(::isOppoPod)

    internal fun cacheRuntimeOwner(className: String, owner: Any?) {
        when (className) {
            "com.miui.headset.runtime.AncBatteryController" -> lastAncBatteryController = owner
            "com.miui.headset.runtime.ProfileContext" -> lastProfileContext = owner
        }
    }

    internal fun captureRuntimeContext(owner: Any?) {
        val ownerContext = runCatching { getObjectField(owner, "context") as? Context }.getOrNull()
            ?: runCatching { getObjectField(lastProfileContext, "context") as? Context }.getOrNull()
            ?: runCatching { getObjectField(lastAncBatteryController, "context") as? Context }.getOrNull()
            ?: return
        registerStatusReceiver(ownerContext)
    }

    internal fun notifySpatialUiChanged(owner: Any?, device: BluetoothDevice) {
        val spatialMode = miLinkSpatialMode(device.address)
        val audioEffectState = miLinkAudioEffectState(device.address)
        syncSpatialModel(owner, device, spatialMode)
        syncSpatialModel(lastAncBatteryController, device, spatialMode)
        listOf(owner, lastAncBatteryController, lastProfileContext).distinctBy { it?.javaClass?.name }.forEach { target ->
            notifyHeadsetPropertyChanged(target, device, 9)
            notifyHeadsetPropertyChanged(target, device, 4)
            notifyProfileAudioEffectListeners(target, audioEffectState)
        }
    }

    private fun syncSpatialModel(owner: Any?, device: BluetoothDevice, spatialMode: Int) {
        val model = runCatching { getObjectField(owner, "ancBatteryModel") }.getOrNull() ?: return
        if (targetAncBatteryDevice(model)?.address != device.address) return
        runCatching { setObjectField(model, "spatialState", spatialMode) }
            .onFailure { }
        runCatching { setObjectField(model, "deviceSpatialType", miLinkDeviceSpatialType(device.address)) }
            .onFailure { }
    }

    private fun notifyProfileAudioEffectListeners(owner: Any?, audioEffectState: Int) {
        runCatching {
            val listener = getObjectField(owner, "audioEffectListener")
            callMethod(listener, "invoke", audioEffectState)
        }.onFailure { }
    }

    private fun notifyHeadsetPropertyChanged(controller: Any?, device: BluetoothDevice?, updateType: Int) {
        if (controller == null || device == null) return
        val listener = runCatching { getObjectField(controller, "headsetPropertyChangeListener") }.getOrNull() ?: return
        runCatching {
            callMethod(listener, "invoke", device, updateType)
        }.onFailure { }
    }

    @Suppress("DEPRECATION")
    private fun Intent.parcelableStatus(): BatteryParams? {
        return runCatching { getParcelableExtra("status", BatteryParams::class.java) }.getOrNull()
            ?: runCatching { getParcelableExtra<BatteryParams>("status") }.getOrNull()
    }

    private fun Intent.batteryStatusFromExtras(): BatteryParams? {
        if (!hasExtra("left_connected") && !hasExtra("right_connected") && !hasExtra("case_connected")) return null
        return BatteryParams(
            left = PodParams(
                getIntExtra("left_battery", 0),
                getBooleanExtra("left_charging", false),
                getBooleanExtra("left_connected", false),
                0
            ),
            right = PodParams(
                getIntExtra("right_battery", 0),
                getBooleanExtra("right_charging", false),
                getBooleanExtra("right_connected", false),
                0
            ),
            case = PodParams(
                getIntExtra("case_battery", 0),
                getBooleanExtra("case_charging", false),
                getBooleanExtra("case_connected", false),
                0
            )
        )
    }

    private fun saveState(ctx: Context?) {
        val prefs = (ctx ?: context)?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
        prefs.edit()
            .putString("address", currentAddress)
            .putString("name", currentName)
            .putInt("anc", currentAnc)
            .putBoolean("game_mode", currentGameMode)
            .putInt("left_battery", currentBattery.left?.battery ?: 0)
            .putBoolean("left_charging", currentBattery.left?.isCharging == true)
            .putBoolean("left_connected", currentBattery.left?.isConnected == true)
            .putInt("right_battery", currentBattery.right?.battery ?: 0)
            .putBoolean("right_charging", currentBattery.right?.isCharging == true)
            .putBoolean("right_connected", currentBattery.right?.isConnected == true)
            .putInt("case_battery", currentBattery.case?.battery ?: 0)
            .putBoolean("case_charging", currentBattery.case?.isCharging == true)
            .putBoolean("case_connected", currentBattery.case?.isConnected == true)
            .apply()
    }

    private fun loadState() {
        val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
        currentAddress = prefs.getString("address", currentAddress)
        currentName = prefs.getString("name", currentName)
        currentAnc = prefs.getInt("anc", currentAnc)
        currentGameMode = prefs.getBoolean("game_mode", currentGameMode)
        currentAddress?.let { knownOppoAddresses.add(it.uppercase()) }
        currentBattery = BatteryParams(
            left = PodParams(
                prefs.getInt("left_battery", currentBattery.left?.battery ?: 0),
                prefs.getBoolean("left_charging", currentBattery.left?.isCharging == true),
                prefs.getBoolean("left_connected", currentBattery.left?.isConnected == true),
                0
            ),
            right = PodParams(
                prefs.getInt("right_battery", currentBattery.right?.battery ?: 0),
                prefs.getBoolean("right_charging", currentBattery.right?.isCharging == true),
                prefs.getBoolean("right_connected", currentBattery.right?.isConnected == true),
                0
            ),
            case = PodParams(
                prefs.getInt("case_battery", currentBattery.case?.battery ?: 0),
                prefs.getBoolean("case_charging", currentBattery.case?.isCharging == true),
                prefs.getBoolean("case_connected", currentBattery.case?.isConnected == true),
                0
            )
        )
    }
}
