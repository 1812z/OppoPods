package moe.chenxy.oppopods.hook

import android.annotation.SuppressLint
import android.app.BroadcastOptions
import android.app.StatusBarManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import java.util.Optional
import moe.chenxy.oppopods.BuildConfig
import moe.chenxy.oppopods.bluetooth.EarphoneAddresses
import moe.chenxy.oppopods.bluetooth.earphoneProfiles
import moe.chenxy.oppopods.bluetooth.isLeAudioOnly
import moe.chenxy.oppopods.bluetooth.isOppoEarphoneName
import moe.chenxy.oppopods.bluetooth.queryConnectedEarphones
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.hook.leaudio.LeAudioAddressLookup
import moe.chenxy.oppopods.hook.leaudio.LeAudioVolumeLogic
import moe.chenxy.oppopods.pods.RfcommController
import moe.chenxy.oppopods.utils.SystemApisUtils.setIconVisibility
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction

@SuppressLint("MissingPermission", "StaticFieldLeak")
object HeadsetStateDispatcher : HookContext() {
    private const val TAG = "OppoPods"
    private const val LE_RFCOMM_SETTLE_DELAY_MS = 1800L
    private const val ADAPTER_SERVICE = "com.android.bluetooth.btservice.AdapterService"
    private const val A2DP_SERVICE = "com.android.bluetooth.a2dp.A2dpService"
    private const val LE_AUDIO_SERVICE = "com.android.bluetooth.le_audio.LeAudioService"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var adapterService: Context? = null
    private val addressLookup by lazy {
        runCatching { LeAudioAddressLookup(findClass(ADAPTER_SERVICE)) }.getOrNull()
    }
    private val getAdapterService by lazy {
        runCatching { findMethod(ADAPTER_SERVICE, "getAdapterService") }.getOrNull()
    }
    private val getProfileAdapterService by lazy {
        runCatching { findMethod("com.android.bluetooth.profile.ProfileService", "getAdapterService") }.getOrNull()
    }

    /** 手势配置镜像在独立的 "oppopods_gestures" remote prefs 里，与主配置分开。 */
    private fun gesturePrefs(): android.content.SharedPreferences =
        module.getRemotePreferences(moe.chenxy.oppopods.gesture.GestureStore.PREFS_NAME)

    private fun activeAdapterService(): Context? =
        runCatching { getAdapterService?.invoke(null) as? Context }.getOrNull() ?: adapterService

    private var appRequestReceiverRegistered = false
    private var checkedExistingConnection = false
    private var hasAppConnectionRequest = false
    private var pendingLeConnectRunnable: Runnable? = null

    override fun onHook() {
        runCatching {
            hookAfter(findMethod(ADAPTER_SERVICE, "onCreate")) {
                adapterService = instance as? Context
                registerAppRequestReceiver(adapterService)
            }
        }.onFailure {
            Log.w(TAG, "AdapterService.onCreate hook skipped", it)
        }

        hookAfter(findMethodByParamCount(A2DP_SERVICE, "handleConnectionStateChanged", 3)) {
            val currState = args[2] as Int
            val fromState = args[1] as Int
            val device = args[0] as BluetoothDevice?
            val handler = (runCatching { getObjectField(instance, "mHandler") as? Handler }.getOrNull()) ?: mainHandler
            if (device == null || currState == fromState) {
                return@hookAfter
            }
            captureAdapterFromProfile(instance)
            handler.post {
                val context = (instance as? ContextWrapper) ?: activeAdapterService() ?: return@post
                if (adapterService == null) {
                    adapterService = runCatching { getProfileAdapterService?.invoke(context) as? Context }.getOrNull()
                }
                registerAppRequestReceiver(context)
                val oppoPod = isOppoPod(device, context)
                Log.d(TAG, "A2DP Connection State: $currState, isOppoPod $oppoPod")
                if (!oppoPod || isAudioOnly(device)) return@post

                val brDevice = resolveClassicPodDevice(device, context)
                if (currState == BluetoothHeadset.STATE_CONNECTED) {
                    cancelPendingLeConnect()
                    showHeadsetIconIfConfigured(context)
                    connectRfcommIfNeeded(context, brDevice)
                } else if (currState == BluetoothHeadset.STATE_DISCONNECTING || currState == BluetoothHeadset.STATE_DISCONNECTED) {
                    if (isPodConnectedOnAnyAudioProfile(device, context)) {
                        Log.d(TAG, "A2DP state=$currState on ${device.address}, keeping pod session alive (LE Audio active)")
                        showHeadsetIconIfConfigured(context)
                        return@post
                    }
                    handlePodFullyDisconnected(context, brDevice)
                }
            }
        }

        runCatching {
            hookAfter(findMethod(LE_AUDIO_SERVICE, "deviceConnected", BluetoothDevice::class.java)) {
                val device = args[0] as? BluetoothDevice ?: return@hookAfter
                captureAdapterFromProfile(instance)
                mainHandler.post {
                    val context = (instance as? Context) ?: activeAdapterService() ?: return@post
                    registerAppRequestReceiver(context)
                    if (!isOppoPod(device, context)) return@post

                    showHeadsetIconIfConfigured(context)
                    publishAddressMappings(context, readAddressMappings(context))
                    scheduleSettledLeRfcommConnect(context, device)
                }
            }
            hookAfter(
                findMethod(
                    LE_AUDIO_SERVICE,
                    "deviceDisconnected",
                    BluetoothDevice::class.java,
                    Boolean::class.javaPrimitiveType!!,
                )
            ) {
                val device = args[0] as? BluetoothDevice ?: return@hookAfter
                captureAdapterFromProfile(instance)
                mainHandler.post {
                    val context = (instance as? Context) ?: activeAdapterService() ?: return@post
                    if (!isOppoPod(device, context)) return@post

                    if (isPodConnectedOnAnyAudioProfile(device, context)) {
                        Log.d(TAG, "LE Audio member ${device.address} disconnected, sibling audio still active")
                        return@post
                    }
                    val brDevice = resolveClassicPodDevice(device, context)
                    handlePodFullyDisconnected(context, brDevice)
                }
            }
            Log.i(TAG, "Installed LE Audio HeadsetStateDispatcher hooks")
        }.onFailure {
            Log.w(TAG, "LE Audio HeadsetStateDispatcher hooks unavailable", it)
        }
    }

    private fun scheduleSettledLeRfcommConnect(context: Context, triggerDevice: BluetoothDevice) {
        cancelPendingLeConnect()
        val runnable = Runnable {
            pendingLeConnectRunnable = null
            if (!isPodConnectedOnAnyAudioProfile(triggerDevice, context)) return@Runnable
            val brDevice = controlDevice(context, triggerDevice, fromLeAudioProfile = true)
                ?: resolveClassicPodDevice(triggerDevice, context)
            if (isAudioOnly(brDevice)) {
                Log.w(TAG, "Skip RFCOMM connect for audio-only LE address ${brDevice.address}")
                return@Runnable
            }
            connectRfcommIfNeeded(context, brDevice)
        }
        pendingLeConnectRunnable = runnable
        // Wait until both earbuds finish BLE GATT/VCP/CSIP setup (+1500ms settle) before paging BR/EDR RFCOMM.
        mainHandler.postDelayed(runnable, LE_RFCOMM_SETTLE_DELAY_MS)
    }

    private fun cancelPendingLeConnect() {
        pendingLeConnectRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingLeConnectRunnable = null
    }

    private fun connectRfcommIfNeeded(context: Context, brDevice: BluetoothDevice) {
        if (RfcommController.isTrackingPod(brDevice)) return
        val snapshot = RfcommController.currentStatusSnapshot()
        if (snapshot.address?.equals(brDevice.address, ignoreCase = true) == true &&
            (snapshot.connected || snapshot.connecting)
        ) {
            return
        }
        RfcommController.connectPod(context, brDevice, prefs, gesturePrefs = gesturePrefs())
    }

    private fun handlePodFullyDisconnected(context: Context, brDevice: BluetoothDevice) {
        cancelPendingLeConnect()
        if (!hasAnyConnectedOppoAudioDevice(context)) {
            val statusBarManager = context.getSystemService("statusbar") as? StatusBarManager
            if (statusBarManager != null) {
                // 断开时是模块自己隐藏图标，需绕过 ForceStatusBarHeadsetIconGuard 的拦截，避免图标残留。
                ForceStatusBarHeadsetIconGuard.allowModuleHide()
                statusBarManager.setIconVisibility("wireless_headset", false)
            }
        }
        if (RfcommController.isTrackingPod(brDevice)) {
            RfcommController.disconnectedPod(context, brDevice)
        } else {
            val snapshot = RfcommController.currentStatusSnapshot()
            if ((snapshot.connected || snapshot.connecting || snapshot.reconnectPending) &&
                snapshot.address?.equals(brDevice.address, ignoreCase = true) == true
            ) {
                RfcommController.disconnectedPod(context, brDevice)
            }
        }
    }

    private fun showHeadsetIconIfConfigured(context: Context) {
        if (!ConfigManager.forceHeadsetIcon()) return
        val statusBarManager = context.getSystemService("statusbar") as? StatusBarManager ?: return
        statusBarManager.setIconVisibility("wireless_headset", true)
    }

    private fun registerAppRequestReceiver(context: Context?) {
        if (context == null || appRequestReceiverRegistered) return
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (context == null) return
                when (intent?.action) {
                    OppoPodsAction.ACTION_PODS_UI_INIT,
                    OppoPodsAction.ACTION_REFRESH_STATUS -> {
                        publishAddressMappings(context, readAddressMappings(context))
                        if (!checkedExistingConnection) discoverExistingConnection(context)
                    }
                    OppoPodsAction.ACTION_CONNECT_POD_REQUEST -> {
                        val incoming = intent.getParcelableExtra("device", BluetoothDevice::class.java) ?: return
                        val device = controlDevice(context, incoming)
                            ?: resolveClassicPodDevice(incoming, context).takeUnless { isAudioOnly(it) }
                        if (device == null) {
                            publishAddressMappings(context, EarphoneAddresses.decode(listOf(incoming.address)))
                            context.sendBroadcast(Intent(OppoPodsAction.ACTION_PODS_CONNECTION_STATE_CHANGED).apply {
                                setPackage(BuildConfig.APPLICATION_ID)
                                putExtra("state", "error")
                                putExtra("address", incoming.address)
                            })
                            return
                        }
                        if (device.address != incoming.address) {
                            val resolved = EarphoneAddresses.decode(listOf("${incoming.address}=${device.address}"))
                            publishAddressMappings(context, resolved)
                        }
                        hasAppConnectionRequest = true
                        checkedExistingConnection = true
                        Log.d(TAG, "connect request from app device=${device.name}/${device.address}")
                        RfcommController.connectPod(context, device, prefs, appRequested = true, gesturePrefs = gesturePrefs())
                    }
                    OppoPodsAction.ACTION_DISCONNECT_POD_REQUEST -> {
                        val incoming = intent.getParcelableExtra("device", BluetoothDevice::class.java) ?: return
                        val device = if (RfcommController.isTrackingPod(incoming)) {
                            incoming
                        } else {
                            controlDevice(context, incoming)
                                ?: resolveClassicPodDevice(incoming, context).takeUnless { isAudioOnly(it) }
                                ?: return
                        }
                        hasAppConnectionRequest = true
                        checkedExistingConnection = true
                        Log.d(TAG, "disconnect request from app device=${device.name}/${device.address}")
                        if (RfcommController.isTrackingPod(device)) {
                            RfcommController.disconnectedPod(context, device)
                        }
                    }
                }
            }
        }, IntentFilter().apply {
            addAction(OppoPodsAction.ACTION_PODS_UI_INIT)
            addAction(OppoPodsAction.ACTION_REFRESH_STATUS)
            addAction(OppoPodsAction.ACTION_CONNECT_POD_REQUEST)
            addAction(OppoPodsAction.ACTION_DISCONNECT_POD_REQUEST)
        }, Context.RECEIVER_EXPORTED)
        appRequestReceiverRegistered = true
    }

    private fun discoverExistingConnection(context: Context) {
        val requestedProfiles = earphoneProfiles.map { profile ->
            queryConnectedEarphones(context, profile) { devices ->
                if (!hasAppConnectionRequest && !RfcommController.isTrackingPod()) {
                    devices.asSequence().mapNotNull { candidate ->
                        controlDevice(context, candidate, fromLeAudioProfile = profile == BluetoothProfile.LE_AUDIO)
                            ?: resolveClassicPodDevice(candidate, context).takeUnless { isAudioOnly(it) }
                    }.firstOrNull { isOppoPod(it, context) }?.let { device ->
                        RfcommController.connectPod(context, device, prefs, appRequested = true, gesturePrefs = gesturePrefs())
                    }
                }
            }
        }
        checkedExistingConnection = requestedProfiles.any { it }
    }

    private fun publishAddressMappings(context: Context, addresses: EarphoneAddresses) {
        val response = Intent(OppoPodsAction.ACTION_MODULE_BLUETOOTH_SERVICE_ALIVE).apply {
            setPackage(BuildConfig.APPLICATION_ID)
            putStringArrayListExtra(OppoPodsAction.EXTRA_LE_AUDIO_ADDRESSES, ArrayList(addresses.encode()))
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
        context.sendBroadcast(response, null, options.toBundle())
    }

    private fun readAddressMappings(context: Context): EarphoneAddresses {
        val service = activeAdapterService()
        val lookup = addressLookup
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val bonded = runCatching { adapter?.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        val audioOnly = bonded.filter(::isAudioOnly).mapTo(mutableSetOf()) { it.address }
        val direct = bonded.mapNotNull { device ->
            val classic = lookup?.classicDevice(service, device.address) ?: return@mapNotNull null
            if (classic.address == device.address || isAudioOnly(classic)) null else device.address to classic.address
        }.toMap()
        val classicAddresses = direct.values + bonded.filter {
            it.address !in direct && it.address !in audioOnly &&
                (it.type == BluetoothDevice.DEVICE_TYPE_CLASSIC || it.type == BluetoothDevice.DEVICE_TYPE_DUAL)
        }.map { it.address }
        val (persistedGroups, _) = loadPersistedLeGroups(context)
        val bondedByNorm = bonded.associateBy { LeAudioVolumeLogic.normalizeAddress(it.address) }
        val entries = buildList {
            addAll(audioOnly)
            direct.forEach { (le, classic) -> add("$le=$classic") }
            for (address in classicAddresses.distinct()) {
                lookup?.leDevices(service, address).orEmpty().forEach { le ->
                    if (le.address !in direct) add("${le.address}=$address")
                }
                val normClassic = LeAudioVolumeLogic.normalizeAddress(address)
                persistedGroups[normClassic].orEmpty().forEach { siblingAddr ->
                    val siblingDev = bondedByNorm[siblingAddr]
                    if (siblingAddr != normClassic && (siblingDev == null || isAudioOnly(siblingDev))) {
                        add("$siblingAddr=$address")
                    }
                }
            }
        }
        return EarphoneAddresses.decode(entries)
    }

    private fun isAudioOnly(device: BluetoothDevice, fromLeAudioProfile: Boolean = false): Boolean =
        addressLookup?.isAudioOnly(device, fromLeAudioProfile) ?: device.isLeAudioOnly(fromLeAudioProfile)

    private fun controlDevice(
        context: Context,
        device: BluetoothDevice,
        fromLeAudioProfile: Boolean = false,
    ): BluetoothDevice? {
        val direct = addressLookup?.classicDevice(activeAdapterService(), device.address)
        if (direct != null && direct.address != device.address && !isAudioOnly(direct)) return direct

        val address = readAddressMappings(context).controlAddress(device.address) ?: return null
        if (address == device.address) return device.takeUnless { isAudioOnly(it, fromLeAudioProfile) }
        val main = context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address)
        return main?.takeUnless { isAudioOnly(it) }
    }

    private fun captureAdapterFromProfile(profileInstance: Any?) {
        if (adapterService != null || profileInstance == null) return
        adapterService = (runCatching { getObjectField(profileInstance, "mAdapterService") as? Context }.getOrNull())
            ?: (runCatching { getProfileAdapterService?.invoke(profileInstance) as? Context }.getOrNull())
    }

    private fun a2dpService(): Any? = serviceFromAdapter("getA2dpService")
        ?: staticService(A2DP_SERVICE, "getA2dpService")

    private fun leAudioService(): Any? = serviceFromAdapter("getLeAudioService")
        ?: staticService(LE_AUDIO_SERVICE, "getLeAudioService")

    private fun serviceFromAdapter(getter: String): Any? =
        invokeQuiet(activeAdapterService(), getter).let { if (it is Optional<*>) it.orElse(null) else it }

    private fun staticService(className: String, getter: String): Any? = runCatching {
        findClass(className).getDeclaredMethod(getter).apply { isAccessible = true }.invoke(null)
    }.getOrNull()

    private fun invokeQuiet(target: Any?, methodName: String, vararg args: Any?): Any? {
        if (target == null) return null
        return runCatching {
            var current: Class<*>? = target.javaClass
            while (current != null) {
                val match = current.declaredMethods.firstOrNull { method ->
                    method.name == methodName && method.parameterTypes.size == args.size &&
                        method.parameterTypes.indices.all { idx ->
                            val expected = method.parameterTypes[idx]
                            val actual = args[idx]
                            if (actual == null) !expected.isPrimitive
                            else expected.isInstance(actual) ||
                                (expected == Int::class.javaPrimitiveType && actual is Int) ||
                                (expected == Boolean::class.javaPrimitiveType && actual is Boolean)
                        }
                }
                if (match != null) {
                    match.isAccessible = true
                    return@runCatching match.invoke(target, *args)
                }
                current = current.superclass
            }
            null
        }.getOrNull()
    }

    private fun loadPersistedLeGroups(context: Context?): Pair<Map<String, Set<String>>, String?> {
        val sp = context?.getSharedPreferences("oppopods_le_audio_buds", Context.MODE_PRIVATE)
            ?: return emptyMap<String, Set<String>>() to null
        val groups = LeAudioVolumeLogic.deserializeGroups(sp.getStringSet("groups", emptySet()))
        val classic = LeAudioVolumeLogic.normalizeAddress(sp.getString("classic", null))
        return groups to classic
    }

    private fun asDeviceList(raw: Any?): List<BluetoothDevice> = when (raw) {
        is Array<*> -> raw.filterIsInstance<BluetoothDevice>()
        is Collection<*> -> raw.filterIsInstance<BluetoothDevice>()
        else -> emptyList()
    }

    private fun resolvePodSiblings(device: BluetoothDevice, context: Context?): List<BluetoothDevice> {
        val adapter = activeAdapterService()
        val lea = leAudioService()
        val br = addressLookup?.classicDevice(adapter, device.address)
        val mappedLe = addressLookup?.leDevices(adapter, (br ?: device).address).orEmpty()
        val gid = invokeQuiet(lea, "getGroupId", device) as? Int ?: -1
        val leaMembers = if (gid >= 0) {
            asDeviceList(invokeQuiet(lea, "getGroupDevices", gid))
        } else {
            emptyList()
        }
        val (knownGroups, _) = loadPersistedLeGroups(context)
        val normAddr = LeAudioVolumeLogic.normalizeAddress(device.address)
        val persistedMembers = knownGroups[normAddr].orEmpty().mapNotNull { addr ->
            invokeQuiet(adapter, "getRemoteDevice", addr) as? BluetoothDevice
        }
        return (listOfNotNull(br, device) + leaMembers + mappedLe + persistedMembers)
            .distinctBy { LeAudioVolumeLogic.normalizeAddress(it.address) ?: it.address }
    }

    private fun resolveClassicPodDevice(device: BluetoothDevice, context: Context?): BluetoothDevice {
        val siblings = resolvePodSiblings(device, context)
        val (_, savedClassic) = loadPersistedLeGroups(context)
        val selected = ConfigManager.current().leAudio.deviceAddresses
            .mapNotNull(LeAudioVolumeLogic::normalizeAddress)
            .toSet()

        siblings.firstOrNull { sibling ->
            !isAudioOnly(sibling) &&
                LeAudioVolumeLogic.normalizeAddress(sibling.address).let { it != null && (it == savedClassic || it in selected) }
        }?.let { return it }

        siblings.firstOrNull { !isAudioOnly(it) }?.let { return it }

        if (savedClassic != null) {
            val bonded = asDeviceList(invokeQuiet(activeAdapterService(), "getBondedDevices"))
            bonded.firstOrNull {
                !isAudioOnly(it) && LeAudioVolumeLogic.normalizeAddress(it.address) == savedClassic
            }?.let { return it }
        }
        return device
    }

    private fun isPodConnectedOnAnyAudioProfile(device: BluetoothDevice, context: Context?): Boolean {
        val siblings = resolvePodSiblings(device, context)
        val a2dp = a2dpService()
        val lea = leAudioService()
        val a2dpConnected = siblings.any {
            invokeQuiet(a2dp, "getConnectionState", it) == BluetoothProfile.STATE_CONNECTED
        }
        if (a2dpConnected) return true
        return siblings.any { sibling ->
            val state = invokeQuiet(lea, "getConnectionState", sibling) as? Int ?: 0
            state == BluetoothProfile.STATE_CONNECTED || state == BluetoothProfile.STATE_CONNECTING
        }
    }

    private fun hasAnyConnectedOppoAudioDevice(context: Context?): Boolean {
        if (asDeviceList(invokeQuiet(a2dpService(), "getConnectedDevices")).any { isOppoPod(it, context) }) {
            return true
        }
        return asDeviceList(invokeQuiet(leAudioService(), "getConnectedDevices")).any { isOppoPod(it, context) }
    }

    fun isOppoPod(device: BluetoothDevice): Boolean = isOppoPod(device, null)

    fun isOppoPod(device: BluetoothDevice, context: Context?): Boolean {
        if (hasOppoName(device)) return true
        val siblings = resolvePodSiblings(device, context)
        if (siblings.any(::hasOppoName)) return true
        val selected = ConfigManager.current().leAudio.deviceAddresses
        if (selected.isNotEmpty()) {
            val (knownGroups, _) = loadPersistedLeGroups(context)
            val siblingAddrs = siblings.map { it.address }
            if (LeAudioVolumeLogic.isTargetAddress(device.address, selected, knownGroups, siblingAddrs)) {
                return true
            }
        }
        return false
    }

    private fun hasOppoName(device: BluetoothDevice): Boolean {
        val name = runCatching { device.name ?: device.alias }.getOrNull() ?: return false
        return isOppoEarphoneName(name)
    }
}
