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
import moe.chenxy.oppopods.BuildConfig
import moe.chenxy.oppopods.bluetooth.EarphoneAddresses
import moe.chenxy.oppopods.bluetooth.earphoneProfiles
import moe.chenxy.oppopods.bluetooth.isLeAudioOnly
import moe.chenxy.oppopods.bluetooth.isOppoEarphoneName
import moe.chenxy.oppopods.bluetooth.queryConnectedEarphones
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.hook.leaudio.LeAudioAddressLookup
import moe.chenxy.oppopods.pods.RfcommController
import moe.chenxy.oppopods.utils.SystemApisUtils.setIconVisibility
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction

object HeadsetStateDispatcher : HookContext() {
    private const val ADAPTER_SERVICE = "com.android.bluetooth.btservice.AdapterService"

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

    private fun activeAdapterService(): Context? =
        runCatching { getAdapterService?.invoke(null) as? Context }.getOrNull() ?: adapterService

    private var appRequestReceiverRegistered = false
    private var checkedExistingConnection = false
    private var hasAppConnectionRequest = false

    override fun onHook() {
        runCatching {
            hookAfter(findMethod(ADAPTER_SERVICE, "onCreate")) {
                adapterService = instance as? Context
                registerAppRequestReceiver(adapterService)
            }
        }.onFailure {
            Log.w("OppoPods", "AdapterService.onCreate hook skipped", it)
        }

        hookAfter(findMethodByParamCount("com.android.bluetooth.a2dp.A2dpService", "handleConnectionStateChanged", 3)) {
            val currState = args[2] as Int
            val fromState = args[1] as Int
            val device = args[0] as BluetoothDevice?
            val handler = getObjectField(instance, "mHandler") as Handler
            if (device == null || currState == fromState) {
                return@hookAfter
            }
            handler.post {
                Log.d("OppoPods", "A2DP Connection State: $currState, isOppoPod ${isOppoPod(device)}")
                val context = instance as ContextWrapper
                if (adapterService == null) {
                    adapterService = runCatching { getProfileAdapterService?.invoke(context) as? Context }.getOrNull()
                }
                registerAppRequestReceiver(context)
                if (!isOppoPod(device) || isAudioOnly(device)) return@post

                val statusBarManager = context.getSystemService("statusbar") as StatusBarManager
                if (currState == BluetoothHeadset.STATE_CONNECTED) {
                    // 关闭"强制状态栏图标显示"时完全不碰图标，保留系统默认行为。
                    if (ConfigManager.forceHeadsetIcon()) {
                        statusBarManager.setIconVisibility("wireless_headset", true)
                    }
                    if (!RfcommController.isTrackingPod(device)) {
                        RfcommController.connectPod(context, device, prefs)
                    }
                } else if (currState == BluetoothHeadset.STATE_DISCONNECTING || currState == BluetoothHeadset.STATE_DISCONNECTED) {
                    // 断开时是模块自己隐藏图标，需绕过 ForceStatusBarHeadsetIconGuard 的拦截，
                    // 否则可能出现"耳机已断开但图标残留"。
                    ForceStatusBarHeadsetIconGuard.allowModuleHide()
                    statusBarManager.setIconVisibility("wireless_headset", false)
                    if (RfcommController.isTrackingPod(device)) {
                        RfcommController.disconnectedPod(context, device)
                    }
                }
            }
        }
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
                        Log.d("OppoPods", "connect request from app device=${device.name}/${device.address}")
                        RfcommController.connectPod(context, device, prefs, appRequested = true)
                    }
                    OppoPodsAction.ACTION_DISCONNECT_POD_REQUEST -> {
                        val incoming = intent.getParcelableExtra("device", BluetoothDevice::class.java) ?: return
                        val device = if (RfcommController.isTrackingPod(incoming)) {
                            incoming
                        } else {
                            controlDevice(context, incoming) ?: return
                        }
                        hasAppConnectionRequest = true
                        checkedExistingConnection = true
                        Log.d("OppoPods", "disconnect request from app device=${device.name}/${device.address}")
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

    @SuppressLint("MissingPermission")
    private fun discoverExistingConnection(context: Context) {
        val requestedProfiles = earphoneProfiles.map { profile ->
            queryConnectedEarphones(context, profile) { devices ->
                if (!hasAppConnectionRequest && !RfcommController.isTrackingPod()) {
                    devices.asSequence().mapNotNull { candidate ->
                        controlDevice(context, candidate, fromLeAudioProfile = profile == BluetoothProfile.LE_AUDIO)
                    }.firstOrNull(::isOppoPod)?.let { device ->
                        RfcommController.connectPod(context, device, prefs, appRequested = true)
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

    @SuppressLint("MissingPermission")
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
        val entries = buildList {
            addAll(audioOnly)
            direct.forEach { (le, classic) -> add("$le=$classic") }
            for (address in classicAddresses.distinct()) {
                lookup?.leDevices(service, address).orEmpty().forEach { le ->
                    if (le.address !in direct) add("${le.address}=$address")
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

    @SuppressLint("MissingPermission")
    fun isOppoPod(device: BluetoothDevice): Boolean = isOppoEarphoneName(device.name)
}
