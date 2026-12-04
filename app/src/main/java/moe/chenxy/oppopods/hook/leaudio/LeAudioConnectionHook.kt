package moe.chenxy.oppopods.hook.leaudio

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.content.Context
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.lang.reflect.Method
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.hook.HookContext
import moe.chenxy.oppopods.hook.HookParam
import moe.chenxy.oppopods.hook.Log
import moe.chenxy.oppopods.hook.getObjectField
import moe.chenxy.oppopods.hook.setObjectField

/**
 * Port of OPPOLeaConnect's event-driven connection/stability path, extended with
 * CSIP + VolumeControlService (VCP/VOCS) dual-ear policy, connection, and volume synchronization.
 * HFP must remain usable for the vendor handshake; never globally force dual mode.
 * A profile CONNECTED callback does not prove both LE ACLs, both CIS streams, or both VCP clients are ready.
 */
@SuppressLint("MissingPermission")
internal class LeAudioConnectionHook : HookContext() {
    private val tag = "OppoPods-LEAudio"
    private val main = Handler(Looper.getMainLooper())
    private val cfg get() = ConfigManager.current().leAudio
    private var adapter: Any? = null
    private val addressLookup by lazy { LeAudioAddressLookup(findClass(AS)) }
    private val buds = ConcurrentHashMap.newKeySet<String>()
    private var classicAddress: String? = null
    private val userOff = ConcurrentHashMap.newKeySet<String>()
    private val paused = ConcurrentHashMap.newKeySet<String>()
    private val poked = ConcurrentHashMap.newKeySet<String>()
    private val starved = ConcurrentHashMap.newKeySet<String>()
    private val startup = ConcurrentHashMap.newKeySet<String>()
    private val completed = ConcurrentHashMap.newKeySet<String>()
    private val vcRetried = ConcurrentHashMap.newKeySet<String>()
    private val established = ConcurrentHashMap.newKeySet<String>()
    private val discoveryRetried = ConcurrentHashMap.newKeySet<String>()
    private val acl = ConcurrentHashMap.newKeySet<String>()
    private val held = ConcurrentHashMap<String, BluetoothGatt>()
    private val contexts = ConcurrentHashMap<Int, Int>()
    private val knownGroups = ConcurrentHashMap<String, Set<String>>()
    private val moduleCall = ThreadLocal<Boolean>()
    private val capUuid = ParcelUuid.fromString("00001853-0000-1000-8000-00805F9B34FB")
    private var gameForced = false

    private val lea get() = service("getLeAudioService") ?: staticService(LEA, "getLeAudioService")
    private val vc
        get() = service("getVolumeControlService")
            ?: invokeQuiet(lea, "getVolumeControlService")
            ?: staticService(VC, "getVolumeControlService")
    private val csip
        get() = service("getCsipSetCoordinatorService")
            ?: field(lea, "mCsipSetCoordinatorService")
            ?: staticService(CSIP, "getCsipSetCoordinatorService")

    private fun service(name: String): Any? = invokeQuiet(adapter, name).let {
        if (it is Optional<*>) it.orElse(null) else it
    }

    private fun staticService(className: String, getter: String): Any? = runCatching {
        findClass(className).getDeclaredMethod(getter).apply { isAccessible = true }.invoke(null)
    }.getOrNull()

    override fun onHook() {
        Log.i(tag, "Installing connection/stability/VCP hooks: $cfg")
        after(AS, "onCreate") { captureAdapter(instance) }
        before(AS, "connectAllEnabledProfiles", BluetoothDevice::class.java) {
            captureAdapter(instance)
            val device = args[0] as? BluetoothDevice ?: return@before
            if (!cfg.enabled || !isTarget(device)) return@before
            if (explicitRequest()) resume(device)
            else if (isPaused(device)) { result = 0; return@before }
            repairClassic(device, "full connection")
            repairLeGroupPolicies(device, "full connection")
        }
        before(AS, "disconnectAllEnabledProfiles", BluetoothDevice::class.java, Int::class.javaPrimitiveType!!) {
            val device = args[0] as? BluetoothDevice ?: return@before
            if (cfg.enabled && isTarget(device) && explicitRequest()) {
                val members = group(device)
                paused.addAll(members.mapNotNull { LeAudioVolumeLogic.normalizeAddress(it.address) })
                main.post { if (isPaused(device)) stopGroup(members) }
                Log.i(tag, "User disconnect: pause group ${members.map { it.address }}")
            }
        }
        // Preserve user policy writes across classic, LE Audio, VolumeControl, and CSIP.
        // Internal FORBIDDEN writes are not a user request even when a Settings Binder uid survives on stack.
        listOf(
            A2DP to LeAudioVolumeLogic.PROFILE_A2DP,
            HFP to LeAudioVolumeLogic.PROFILE_HFP,
            LEA to LeAudioVolumeLogic.PROFILE_LE_AUDIO,
            VC to LeAudioVolumeLogic.PROFILE_VOLUME_CONTROL,
            CSIP to LeAudioVolumeLogic.PROFILE_CSIP,
        ).forEach { (className, profile) ->
            before(className, "setConnectionPolicy", BluetoothDevice::class.java, Int::class.javaPrimitiveType!!) {
                val device = args[0] as? BluetoothDevice ?: return@before
                if (!cfg.enabled || !isTarget(device)) return@before
                val policy = args[1] as Int
                val normAddr = LeAudioVolumeLogic.normalizeAddress(device.address) ?: return@before
                val fromLePolicy = profile != LeAudioVolumeLogic.PROFILE_LE_AUDIO && Throwable().stackTrace.any {
                    it.className == LEA && it.methodName == "setConnectionPolicy"
                }
                val isExplicit = explicitRequest()
                val members = group(device)
                val memberAddrs = members.mapNotNull { LeAudioVolumeLogic.normalizeAddress(it.address) }
                if (isExplicit && !fromLePolicy) {
                    if (profile == LeAudioVolumeLogic.PROFILE_LE_AUDIO) {
                        memberAddrs.forEach { addr ->
                            if (policy == 0) {
                                userOff.add("$addr/${LeAudioVolumeLogic.PROFILE_LE_AUDIO}")
                            } else if (policy == 100) {
                                userOff.remove("$addr/${LeAudioVolumeLogic.PROFILE_LE_AUDIO}")
                                userOff.remove("$addr/${LeAudioVolumeLogic.PROFILE_VOLUME_CONTROL}")
                                userOff.remove("$addr/${LeAudioVolumeLogic.PROFILE_CSIP}")
                            }
                        }
                        if (policy == 0) members.forEach { release(it.address) }
                        if (policy == 100) {
                            resume(device)
                            main.post {
                                repairLeGroupPolicies(device, "user enabled LE Audio")
                                ensureLeSubProfiles(device, "user enabled LE Audio")
                            }
                        }
                    } else {
                        val key = "$normAddr/$profile"
                        if (policy == 0) userOff.add(key) else if (policy == 100) userOff.remove(key)
                        if (policy == 100) resume(device)
                    }
                } else if (policy == 0 && LeAudioVolumeLogic.shouldBlockInternalForbidden(
                        profile = profile,
                        fixPolicy = cfg.fixPolicy,
                        isPaused = isPaused(device),
                        explicitUserAction = isExplicit,
                        fromLePolicy = fromLePolicy,
                        userOffKeys = userOff,
                        deviceAddress = normAddr,
                        groupAddresses = memberAddrs,
                        groupWantsLe = groupWantsLe(device),
                    )
                ) {
                    result = true
                    Log.i(tag, "Blocked internal FORBIDDEN: profile=$profile ${device.address}")
                }
            }
        }
        before(A2DP, "okToConnect", BluetoothDevice::class.java, Boolean::class.javaPrimitiveType!!) { gate(this, false) }
        before(HFP, "okToAcceptConnection", BluetoothDevice::class.java, Boolean::class.javaPrimitiveType!!) { gate(this, true) }
        before(LEA, "connect", BluetoothDevice::class.java) {
            val device = args[0] as? BluetoothDevice ?: return@before
            if (!cfg.enabled || !isTarget(device)) return@before
            if (explicitRequest()) resume(device)
            if (isPaused(device)) result = false
        }
        // HyperOS may inherit okToConnect from ConnectableProfile; scope each hook to its own service class.
        listOf(LEA, VC, CSIP).forEach { serviceClass ->
            before(serviceClass, "okToConnect", BluetoothDevice::class.java) {
                if (instance?.javaClass?.name != serviceClass) return@before
                val device = args[0] as? BluetoothDevice ?: return@before
                if (cfg.enabled && isPaused(device)) result = false
            }
        }
        listOf(VC, CSIP).forEach { serviceClass ->
            before(serviceClass, "connect", BluetoothDevice::class.java) {
                if (instance?.javaClass?.name != serviceClass) return@before
                val device = args[0] as? BluetoothDevice ?: return@before
                if (cfg.enabled && isPaused(device)) result = false
            }
        }
        before(NI, "connectLeAudio", BluetoothDevice::class.java) {
            val device = args[0] as? BluetoothDevice ?: return@before
            if (cfg.enabled && isPaused(device)) result = false
        }
        before(VC_NI, "connectVolumeControl", BluetoothDevice::class.java) {
            val device = args[0] as? BluetoothDevice ?: return@before
            if (cfg.enabled && isPaused(device)) result = false
        }
        before(CSIP_NI, "connect", BluetoothDevice::class.java) {
            val device = args[0] as? BluetoothDevice ?: return@before
            if (cfg.enabled && isPaused(device)) result = false
        }
        before(NI, "setEnableState", BluetoothDevice::class.java, Boolean::class.javaPrimitiveType!!) {
            val device = args[0] as? BluetoothDevice ?: return@before
            if (cfg.enabled && args[1] == true && isPaused(device)) result = false
        }
        after(LEA, "deviceConnected", BluetoothDevice::class.java) {
            val device = args[0] as? BluetoothDevice ?: return@after
            if (!cfg.enabled || !isTarget(device)) return@after
            established.add(device.address)
            group(device)
            endRound(device)
            val gid = groupId(device)
            Log.i(tag, "LE Audio connected: ${device.address}, group=$gid")
            if (isPaused(device)) { main.post { stopGroup(group(device)) }; return@after }
            hold(device)
            ensureLeSubProfiles(device, "LE Audio connected")
            complete(device)
            applyGame()
            if (contexts.containsKey(gid)) adopt(gid, allowFallback = false)
            activate(gid, allowFallback = false)
            syncGroupVolume(gid, device)
            main.postDelayed({
                if (cfg.enabled && !isPaused(device)) {
                    val settledGroup = resolveGroupId(device)
                    adopt(settledGroup, allowFallback = true)
                    ensureLeSubProfiles(device, "post-connect settle")
                    activate(settledGroup, allowFallback = true)
                    syncGroupVolume(settledGroup, device)
                }
            }, 1500L)
        }
        after(LEA, "deviceDisconnected", BluetoothDevice::class.java, Boolean::class.javaPrimitiveType!!) {
            val device = args[0] as? BluetoothDevice ?: return@after
            if (isTarget(device)) endRound(device)
        }
        runCatching {
            after(LEA, "messageFromNative", findClass("com.android.bluetooth.le_audio.LeAudioStackEvent")) {
                if (!cfg.enabled) return@after
                val event = args[0] ?: return@after
                val type = field(event, "type") as? Int ?: return@after
                val device = field(event, "device") as? BluetoothDevice
                val id = field(event, if (type == 4) "valueInt2" else "valueInt1") as? Int ?: -1
                if (type == 4 && targetGroup(id)) {
                    val mask = field(event, "valueInt5") as? Int ?: 0
                    if (mask != 0) contexts[id] = mask
                    Log.i(tag, "LE audio configuration: group=$id available=0x${mask.toString(16)}")
                    adopt(id, allowFallback = false)
                    if (cfg.adoptContexts && mask != 0) activate(id, allowFallback = false)
                    syncGroupVolume(id, device)
                } else if (type == 3 && field(event, "valueInt2") == 1 && device != null && isTarget(device)) {
                    group(device)
                    ensureLeSubProfiles(device, "group node added")
                    activate(id, allowFallback = false)
                    syncGroupVolume(id, device)
                } else if (type == 2 && targetGroup(id) && field(event, "valueInt2") == 1) {
                    activate(id, allowFallback = true)
                    applyGame()
                    syncGroupVolume(id, device)
                } else if (type == 1 && device != null && isTarget(device)) {
                    val state = field(event, "valueInt1") as? Int ?: -1
                    Log.i(tag, "LE native state=$state ${device.address}")
                    if (state == 2) {
                        established.add(device.address)
                        group(device)
                    }
                    if (state == 0) {
                        endRound(device)
                        if (device.address !in acl) release(device.address) else retryDiscovery(device)
                        main.post { complete(device) }
                    }
                }
            }
        }.onFailure { Log.w(tag, "LE stack event hook unavailable", it) }
        installVolumeControlHooks()
        before("com.android.bluetooth.btservice.RemoteDevices", "aclStateChangeCallback",
            Int::class.javaPrimitiveType!!, ByteArray::class.java, Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!) {
            if (!cfg.enabled || args[0] != 0 || args[3] != 2) return@before
            val device = invoke(instance, "getDevice", args[1]) as? BluetoothDevice ?: return@before
            if (!isTarget(device)) return@before
            if (args[4] == 0) {
                acl.add(device.address)
                Log.i(tag, "LE ACL established: ${device.address}")
                main.post {
                    if (!isPaused(device)) {
                        hold(device)
                        ensureLeSubProfiles(device, "LE ACL established")
                    }
                }
            } else {
                acl.remove(device.address)
                vcRetried.remove(device.address)
                release(device.address)
            }
        }
        after("com.android.bluetooth.btservice.PhonePolicy", "autoConnect") { main.post { startupConnect() } }
        before("com.android.bluetooth.btservice.PhonePolicy", "autoConnectLeAudio", BluetoothDevice::class.java) {
            val device = args[0] as? BluetoothDevice ?: return@before
            if (cfg.enabled && isTarget(device)) {
                if (isPaused(device)) result = null else startupConnect()
            }
        }
        runCatching {
            hookAfter(findMethodByParamCount(AS, "onProfileServiceStateChanged", 2)) {
                if (args[1] == 12) main.post { startupConnect() }
            }
            Log.i(tag, "Installed profile startup hook")
        }.onFailure { Log.w(tag, "Profile startup hook unavailable", it) }
    }

    private fun installVolumeControlHooks() {
        after(
            VC,
            "connectionStateChanged",
            BluetoothDevice::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        ) {
            if (!cfg.enabled) return@after
            val device = args[0] as? BluetoothDevice ?: return@after
            val toState = args[2] as? Int ?: return@after
            if (!isTarget(device) || isPaused(device)) return@after
            if (toState == LeAudioVolumeLogic.STATE_CONNECTED) {
                vcRetried.remove(device.address)
                group(device)
                val gid = resolveGroupId(device)
                Log.i(tag, "VCP connected: ${device.address}, group=$gid")
                resetNonZeroVocsOffsets(device)
                syncGroupVolume(gid, device)
                if (gid >= 0) activate(gid, allowFallback = false)
            } else if (toState == LeAudioVolumeLogic.STATE_DISCONNECTED &&
                groupWantsLe(device) &&
                (device.address in acl || state(device) == LeAudioVolumeLogic.STATE_CONNECTED) &&
                vcRetried.add(device.address)
            ) {
                main.post {
                    if (cfg.enabled && !isPaused(device) && groupWantsLe(device) &&
                        (device.address in acl || state(device) == LeAudioVolumeLogic.STATE_CONNECTED)
                    ) {
                        ensureLeSubProfiles(device, "VCP disconnected while LE active", forceNative = true)
                    }
                }
            }
        }
        after(
            VC,
            "handleVolumeControlChanged",
            BluetoothDevice::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
        ) {
            if (!cfg.enabled) return@after
            val device = args[0] as? BluetoothDevice
            val groupIdArg = args[1] as? Int ?: -1
            val isAutonomous = args[5] as? Boolean ?: false
            if (!isAutonomous) return@after
            if ((device != null && isTarget(device) && !isPaused(device)) || targetGroup(groupIdArg)) {
                main.post {
                    if (cfg.enabled && (device == null || !isPaused(device))) {
                        val gid = if (groupIdArg >= 0) groupIdArg else resolveGroupId(device)
                        syncGroupVolume(gid, device)
                    }
                }
            }
        }
        after(VC, "setGroupVolume", Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!) {
            if (!cfg.enabled) return@after
            val gid = args[0] as? Int ?: return@after
            val volume = args[1] as? Int ?: return@after
            if (targetGroup(gid)) {
                syncGroupVolume(gid, null, explicitVolume = volume)
            }
        }
        after(VC, "muteGroup", Int::class.javaPrimitiveType!!) {
            if (!cfg.enabled) return@after
            val gid = args[0] as? Int ?: return@after
            if (targetGroup(gid)) syncGroupMute(gid, true)
        }
        after(VC, "unmuteGroup", Int::class.javaPrimitiveType!!) {
            if (!cfg.enabled) return@after
            val gid = args[0] as? Int ?: return@after
            if (targetGroup(gid)) syncGroupMute(gid, false)
        }
        after(
            VC,
            "handleDeviceExtAudioOffsetChanged",
            BluetoothDevice::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        ) {
            if (!cfg.enabled) return@after
            val device = args[0] as? BluetoothDevice ?: return@after
            val offsetValue = args[2] as? Int ?: return@after
            if (offsetValue != 0 && isTarget(device) && !isPaused(device)) {
                resetNonZeroVocsOffsets(device)
            }
        }
    }

    private fun captureAdapter(value: Any?) {
        if (value == null || adapter === value) return
        adapter = value
        val context = value as? Context ?: return
        val saved = context.getSharedPreferences("oppopods_le_audio_buds", Context.MODE_PRIVATE)
        buds.clear()
        buds.addAll(saved.getStringSet("all", emptySet()).orEmpty())
        classicAddress = saved.getString("classic", null)
        knownGroups.clear()
        knownGroups.putAll(LeAudioVolumeLogic.deserializeGroups(saved.getStringSet("groups", emptySet())))
        paused.clear()
        startup.clear()
        completed.clear()
        vcRetried.clear()
        established.clear()
        discoveryRetried.clear()
        contexts.clear()
        acl.clear()
        poked.clear()
        starved.clear()
        held.keys.toList().forEach { release(it) }
        Log.i(tag, "Adapter ready, remembered buds=${buds.size}, groups=${knownGroups.size}, classic=$classicAddress")
    }

    fun isTarget(device: BluetoothDevice): Boolean {
        val selected = cfg.deviceAddresses
        if (selected.isEmpty()) return false
        val normAddr = LeAudioVolumeLogic.normalizeAddress(device.address) ?: return false
        if (LeAudioVolumeLogic.isTargetAddress(normAddr, selected, knownGroups)) return true
        val liveMembers = resolveGroupDevices(device).map { it.address }
        val mappedLe = selected.flatMap { address ->
            addressLookup.leDevices(adapter, address).map { it.address }
        }
        val matched = LeAudioVolumeLogic.isTargetAddress(normAddr, selected, knownGroups, liveMembers, mappedLe)
        if (matched) rememberGroupAddresses(liveMembers + normAddr)
        return matched
    }

    fun rememberClassic(device: BluetoothDevice) {
        val norm = LeAudioVolumeLogic.normalizeAddress(device.address) ?: return
        if (classicAddress == norm) return
        classicAddress = norm
        buds.add(norm)
        saveBuds()
        Log.i(tag, "HFP classic address: $norm")
    }

    private fun rememberGroupAddresses(addresses: Collection<String>) {
        val merged = LeAudioVolumeLogic.mergeGroupAddresses(knownGroups, addresses)
        if (merged != knownGroups) {
            knownGroups.clear()
            knownGroups.putAll(merged)
        }
        val normalized = addresses.mapNotNull(LeAudioVolumeLogic::normalizeAddress)
        buds.addAll(normalized)
        if (normalized.any { it in paused }) paused.addAll(normalized)
        saveBuds()
    }

    private fun saveBuds() {
        (adapter as? Context)?.getSharedPreferences("oppopods_le_audio_buds", Context.MODE_PRIVATE)?.edit()
            ?.putStringSet("all", java.util.HashSet(buds))
            ?.putStringSet("groups", LeAudioVolumeLogic.serializeGroups(knownGroups))
            ?.putString("classic", classicAddress)
            ?.apply()
    }

    fun isPaused(device: BluetoothDevice): Boolean {
        val norm = LeAudioVolumeLogic.normalizeAddress(device.address) ?: return false
        return norm in paused && isTarget(device)
    }

    private fun groupId(device: BluetoothDevice) = invokeQuiet(lea, "getGroupId", device) as? Int ?: -1

    private fun csipGroupId(device: BluetoothDevice): Int {
        val csipSvc = csip ?: return -1
        val capId = invokeQuiet(csipSvc, "getGroupId", device, capUuid) as? Int ?: -1
        if (capId >= 0) return capId
        val map = invokeQuiet(csipSvc, "getGroupUuidMapByDevice", device) as? Map<*, *>
        return map?.keys?.filterIsInstance<Int>()?.firstOrNull { it >= 0 } ?: -1
    }

    private fun resolveGroupId(device: BluetoothDevice?): Int {
        if (device == null) return -1
        groupId(device).takeIf { it >= 0 }?.let { return it }
        csipGroupId(device).takeIf { it >= 0 }?.let { return it }
        return resolveGroupDevices(device).firstNotNullOfOrNull { member ->
            groupId(member).takeIf { it >= 0 } ?: csipGroupId(member).takeIf { it >= 0 }
        } ?: -1
    }

    private fun asDeviceList(raw: Any?): List<BluetoothDevice> = when (raw) {
        is Array<*> -> raw.filterIsInstance<BluetoothDevice>()
        is Collection<*> -> raw.filterIsInstance<BluetoothDevice>()
        else -> emptyList()
    }

    private fun groupDevicesById(id: Int): List<BluetoothDevice> {
        if (id < 0) return emptyList()
        val leaMembers = asDeviceList(invokeQuiet(lea, "getGroupDevices", id))
        val csipMembers = asDeviceList(invokeQuiet(csip, "getGroupDevicesOrdered", id))
        return (leaMembers + csipMembers).distinctBy {
            LeAudioVolumeLogic.normalizeAddress(it.address) ?: it.address
        }
    }

    /** Side-effect-free group discovery across LeAudioService, CSIP, Adapter mappings, and persisted groups. */
    private fun resolveGroupDevices(device: BluetoothDevice): List<BluetoothDevice> {
        val leaId = groupId(device)
        val csipId = csipGroupId(device)
        val leaMembers = if (leaId >= 0) groupDevicesById(leaId) else emptyList()
        val csipMembers = if (csipId >= 0 && csipId != leaId) groupDevicesById(csipId) else emptyList()
        val classic = addressLookup.classicDevice(adapter, device.address)
        val mappedLe = addressLookup.leDevices(adapter, (classic ?: device).address)
        val normAddr = LeAudioVolumeLogic.normalizeAddress(device.address)
        val previous = knownGroups[normAddr].orEmpty().mapNotNull {
            invokeQuiet(adapter, "getRemoteDevice", it) as? BluetoothDevice
        }
        return (leaMembers + csipMembers + mappedLe + previous + listOfNotNull(device, classic))
            .distinctBy { LeAudioVolumeLogic.normalizeAddress(it.address) ?: it.address }
    }

    private fun group(device: BluetoothDevice): List<BluetoothDevice> {
        val all = resolveGroupDevices(device)
        val selected = cfg.deviceAddresses
        val addresses = all.mapNotNull { LeAudioVolumeLogic.normalizeAddress(it.address) }
        if (selected.isNotEmpty() && addresses.any { LeAudioVolumeLogic.isTargetAddress(it, selected, knownGroups) }) {
            rememberGroupAddresses(addresses)
        }
        return all
    }

    private fun targetGroup(id: Int): Boolean =
        id >= 0 && groupDevicesById(id).any { isTarget(it) }

    private fun state(device: BluetoothDevice) = invokeQuiet(lea, "getConnectionState", device) as? Int ?: 0
    private fun vcState(device: BluetoothDevice) = invokeQuiet(vc, "getConnectionState", device) as? Int ?: 0
    private fun csipState(device: BluetoothDevice) = invokeQuiet(csip, "getConnectionState", device) as? Int ?: 0

    private fun wantsLe(device: BluetoothDevice): Boolean {
        val norm = LeAudioVolumeLogic.normalizeAddress(device.address) ?: return false
        return "$norm/${LeAudioVolumeLogic.PROFILE_LE_AUDIO}" !in userOff &&
            lea != null &&
            invokeQuiet(lea, "getConnectionPolicy", device) != 0 &&
            device.bondState == BluetoothDevice.BOND_BONDED
    }

    fun groupWantsLe(device: BluetoothDevice): Boolean {
        val members = resolveGroupDevices(device)
        if (members.any {
                val norm = LeAudioVolumeLogic.normalizeAddress(it.address)
                norm != null && "$norm/${LeAudioVolumeLogic.PROFILE_LE_AUDIO}" in userOff
            }
        ) {
            return false
        }
        return members.any { wantsLe(it) }
    }

    private fun explicitRequest(): Boolean {
        if (moduleCall.get() == true || Binder.getCallingUid() == 1002) return false
        return Throwable().stackTrace.none {
            it.className.endsWith("PhonePolicy") ||
                (it.className.startsWith("com.android.bluetooth.") && it.className.endsWith("Service") && it.methodName == "connect")
        }
    }

    private fun resume(device: BluetoothDevice) {
        val members = group(device)
        val memberNorms = members.mapNotNull { LeAudioVolumeLogic.normalizeAddress(it.address) }.toSet()
        val changed = paused.removeAll(memberNorms)
        members.forEach {
            completed.remove(it.address)
            vcRetried.remove(it.address)
            discoveryRetried.remove(it.address)
        }
        repairLeGroupPolicies(device, "resume")
        if (changed) {
            members.filter { wantsLe(it) }.forEach {
                invokeQuiet(field(lea, "mNativeInterface"), "setEnableState", it, true)
            }
        }
    }

    private fun repairClassic(device: BluetoothDevice, reason: String) {
        if (!cfg.fixPolicy || isPaused(device) || device.bondState != BluetoothDevice.BOND_BONDED) return
        val norm = LeAudioVolumeLogic.normalizeAddress(device.address) ?: return
        listOf(LeAudioVolumeLogic.PROFILE_A2DP, LeAudioVolumeLogic.PROFILE_HFP).forEach { profile ->
            if ("$norm/$profile" !in userOff && invokeQuiet(adapter, "getProfileConnectionPolicy", device, profile) == 0) {
                invoke(adapter, "setProfileConnectionPolicy", device, profile, 100)
                Log.i(tag, "Repair classic policy profile=$profile ${device.address} ($reason)")
            }
        }
    }

    private fun repairLeGroupPolicies(device: BluetoothDevice, reason: String) {
        if (!cfg.enabled || !cfg.fixPolicy || isPaused(device) || !isTarget(device)) return
        val members = group(device)
        val wantsGroupLe = groupWantsLe(device)
        if (!wantsGroupLe) return
        val groupAddresses = members.mapNotNull { LeAudioVolumeLogic.normalizeAddress(it.address) }
        members.filter { it.bondState == BluetoothDevice.BOND_BONDED && !isPaused(it) }.forEach { member ->
            val isClassicOnly = member.type == BluetoothDevice.DEVICE_TYPE_CLASSIC &&
                member.address !in acl &&
                state(member) == LeAudioVolumeLogic.STATE_DISCONNECTED
            val leaPolicy = invokeQuiet(adapter, "getProfileConnectionPolicy", member, LeAudioVolumeLogic.PROFILE_LE_AUDIO) as? Int
            val vcPolicy = invokeQuiet(adapter, "getProfileConnectionPolicy", member, LeAudioVolumeLogic.PROFILE_VOLUME_CONTROL) as? Int
            val csipPolicy = invokeQuiet(adapter, "getProfileConnectionPolicy", member, LeAudioVolumeLogic.PROFILE_CSIP) as? Int
            val repairs = LeAudioVolumeLogic.profilesToRepairForLeMember(
                isClassicOnly = isClassicOnly,
                groupWantsLe = wantsGroupLe,
                userOffKeys = userOff,
                memberAddress = member.address,
                groupAddresses = groupAddresses,
                leaPolicy = leaPolicy,
                vcPolicy = vcPolicy,
                csipPolicy = csipPolicy,
            )
            repairs.forEach { profile ->
                invoke(adapter, "setProfileConnectionPolicy", member, profile, LeAudioVolumeLogic.POLICY_ALLOWED)
                if (profile == LeAudioVolumeLogic.PROFILE_LE_AUDIO) {
                    invokeQuiet(field(lea, "mNativeInterface"), "setEnableState", member, true)
                }
                Log.i(tag, "Repair LE policy profile=$profile ${member.address} ($reason)")
            }
        }
    }

    /**
     * Ensures both CSIP and VolumeControlService (VCP) are actively connected on LE-capable group
     * members, falling back to native interfaces when remote UUID caches lag behind GATT refresh.
     */
    private fun ensureLeSubProfiles(device: BluetoothDevice, reason: String, forceNative: Boolean = false) {
        if (!cfg.enabled || !isTarget(device) || isPaused(device) || !groupWantsLe(device)) return
        repairLeGroupPolicies(device, reason)
        val members = group(device)
        members.filter { member ->
            member.bondState == BluetoothDevice.BOND_BONDED &&
                !isPaused(member) &&
                wantsLe(member) &&
                (member.type != BluetoothDevice.DEVICE_TYPE_CLASSIC || member.address in acl || state(member) != 0) &&
                (member.address in acl ||
                    state(member) == LeAudioVolumeLogic.STATE_CONNECTING ||
                    state(member) == LeAudioVolumeLogic.STATE_CONNECTED ||
                    (forceNative && member.address == device.address))
        }.forEach { member ->
            csip?.let { csipSvc ->
                val curCsip = csipState(member)
                if (curCsip == LeAudioVolumeLogic.STATE_DISCONNECTED || (curCsip == LeAudioVolumeLogic.STATE_CONNECTING && forceNative)) {
                    val ok = if (curCsip == LeAudioVolumeLogic.STATE_DISCONNECTED) {
                        internalCall { invokeQuiet(csipSvc, "connect", member) } as? Boolean
                    } else {
                        false
                    }
                    if (ok != true && (forceNative || member.address in acl || state(member) == LeAudioVolumeLogic.STATE_CONNECTED)) {
                        internalCall { invokeQuiet(field(csipSvc, "mCsipSetCoordinatorNativeInterface"), "connect", member) }
                    }
                }
            }
            vc?.let { vcSvc ->
                val curVc = vcState(member)
                if (curVc == LeAudioVolumeLogic.STATE_DISCONNECTED || (curVc == LeAudioVolumeLogic.STATE_CONNECTING && forceNative)) {
                    val ok = if (curVc == LeAudioVolumeLogic.STATE_DISCONNECTED) {
                        internalCall { invokeQuiet(vcSvc, "connect", member) } as? Boolean
                    } else {
                        false
                    }
                    if (ok != true && (forceNative || curVc == LeAudioVolumeLogic.STATE_CONNECTING || member.address in acl || state(member) == LeAudioVolumeLogic.STATE_CONNECTED)) {
                        val nativeRes = internalCall { invokeQuiet(field(vcSvc, "mNativeInterface"), "connectVolumeControl", member) }
                        Log.i(tag, "Ensure VCP native: ${member.address} ($reason) state=$curVc result=$nativeRes")
                    } else if (ok == true) {
                        Log.i(tag, "Ensure VCP: ${member.address} ($reason)")
                    }
                }
            }
        }
    }

    private fun gate(param: HookParam, hfp: Boolean) {
        val device = param.args[0] as? BluetoothDevice ?: return
        if (!cfg.enabled || !isTarget(device)) return
        if (isPaused(device)) { param.result = false; return }
        repairClassic(device, if (hfp) "HFP incoming" else "A2DP incoming")
        repairLeGroupPolicies(device, if (hfp) "HFP incoming" else "A2DP incoming")
        if (param.args[1] == true || !cfg.leFirst || !groupWantsLe(device) || (hfp && !cfg.gateHfp)) return
        val members = group(device)
        val anyLeConnected = members.any { state(it) == LeAudioVolumeLogic.STATE_CONNECTED }
        if (anyLeConnected) {
            if (!hfp) {
                // Keep unsolicited incoming A2DP on a BR/EDR RFCOMM link from tearing down active LE Audio.
                param.result = false
                complete(device)
                ensureLeSubProfiles(device, "incoming A2DP gated while LE connected")
                Log.i(tag, "LE active: blocked incoming A2DP ${device.address}")
            }
            return
        }
        val anyLeDisconnecting = members.any { state(it) == LeAudioVolumeLogic.STATE_DISCONNECTING }
        if (anyLeDisconnecting || device.address in starved) return
        val anyLeConnecting = members.any { state(it) == LeAudioVolumeLogic.STATE_CONNECTING }
        if (anyLeConnecting) {
            if (invokeQuiet(service("getA2dpService"), "getConnectionState", device) == 2 ||
                invokeQuiet(service("getHeadsetService"), "getConnectionState", device) == 2
            ) {
                starved.add(device.address)
            } else {
                param.result = false
            }
        } else if (device.address in poked) {
            starved.add(device.address)
        } else if (cfg.poke) {
            poked.add(device.address)
            param.result = false
            val leTargets = members.filter { wantsLe(it) && it.type != BluetoothDevice.DEVICE_TYPE_CLASSIC }
                .ifEmpty { listOf(device) }
            internalCall { leTargets.forEach { invoke(lea, "connect", it) } }
            ensureLeSubProfiles(device, "LE priority poke")
            Log.i(tag, "LE priority: one direct attempt ${leTargets.map { it.address }}; HFP gate=${cfg.gateHfp}")
        }
    }

    private fun endRound(device: BluetoothDevice) {
        resolveGroupDevices(device).forEach { member ->
            poked.remove(member.address)
            starved.remove(member.address)
        }
        vcRetried.remove(device.address)
    }

    private fun startupConnect() {
        if (!cfg.enabled || !cfg.wakeClassic || invokeQuiet(adapter, "profileServicesRunning") != true ||
            invokeQuiet(adapter, "isQuietModeEnabled") == true
        ) {
            return
        }
        val bonded = asDeviceList(invokeQuiet(adapter, "getBondedDevices"))
        val device = bonded.firstOrNull {
            LeAudioVolumeLogic.normalizeAddress(it.address) == classicAddress && isTarget(it)
        } ?: bonded.firstOrNull {
            it.type != BluetoothDevice.DEVICE_TYPE_LE && isTarget(it)
        } ?: return
        if (isPaused(device) || state(device) == 2 ||
            invokeQuiet(service("getHeadsetService"), "getConnectionState", device) == 2 ||
            invokeQuiet(service("getA2dpService"), "getConnectionState", device) == 2 || !startup.add(device.address)
        ) {
            return
        }
        repairClassic(device, "Bluetooth startup")
        repairLeGroupPolicies(device, "Bluetooth startup")
        internalCall { invoke(adapter, "connectAllEnabledProfiles", device) }
        Log.i(tag, "Startup classic connection: ${device.address}")
    }

    private fun complete(device: BluetoothDevice) {
        if (!cfg.enabled || !cfg.completeGroup || !isTarget(device) || isPaused(device)) return
        repairLeGroupPolicies(device, "complete group")
        val members = group(device)
        if (members.none { state(it) == 2 }) return
        members.filter {
            !isPaused(it) &&
                wantsLe(it) &&
                it.type != BluetoothDevice.DEVICE_TYPE_CLASSIC &&
                state(it) != 2 &&
                state(it) != 3
        }.forEach { member ->
            if (completed.add(member.address)) {
                val result = internalCall {
                    if (state(member) == 1) invoke(field(lea, "mNativeInterface"), "connectLeAudio", member)
                    else invoke(lea, "connect", member)
                }
                ensureLeSubProfiles(member, "complete group member", forceNative = true)
                Log.i(tag, "Complete missing LE group member: ${member.address} result=$result")
            }
        }
    }

    private fun hold(device: BluetoothDevice) {
        if (!cfg.enabled || !cfg.holdGatt || !isTarget(device) || isPaused(device) || !groupWantsLe(device) ||
            (device.address !in acl && state(device) != 2)
        ) {
            return
        }
        val context = adapter as? Context ?: return
        synchronized(held) {
            if (held.containsKey(device.address)) return
            runCatching {
                val gatt = device.connectGatt(context, false, object : BluetoothGattCallback() {
                    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                        if (newState == 0) {
                            held.remove(gatt.device.address, gatt)
                            gatt.close()
                            Log.i(tag, "GATT holder disconnected: ${gatt.device.address} status=$status")
                        }
                    }
                }, BluetoothDevice.TRANSPORT_LE) ?: return
                held[device.address] = gatt
                Log.i(tag, "Direct GATT holder attached: ${device.address}")
            }.onFailure { Log.w(tag, "GATT holder failed ${device.address}", it) }
        }
    }

    private fun release(address: String) {
        val gatt = held.remove(address) ?: return
        runCatching { gatt.disconnect() }.onFailure { Log.w(tag, "GATT disconnect failed", it) }
        runCatching { gatt.close() }.onFailure { Log.w(tag, "GATT close failed", it) }
        Log.i(tag, "GATT holder released: $address")
    }

    private fun retryDiscovery(device: BluetoothDevice) {
        if (!cfg.enabled || !cfg.completeGroup || !isTarget(device) || isPaused(device) ||
            device.address in established || !held.containsKey(device.address) ||
            !discoveryRetried.add(device.address)
        ) {
            return
        }
        main.post {
            if (cfg.enabled && cfg.completeGroup && isTarget(device) && !isPaused(device) &&
                device.address in acl && state(device) != 2 &&
                invokeQuiet(held[device.address], "refresh") == true
            ) {
                internalCall { invoke(lea, "connect", device) }
                ensureLeSubProfiles(device, "retry service discovery", forceNative = true)
                Log.i(tag, "Retried service discovery once (LEA + VCP + CSIP): ${device.address}")
            }
        }
    }

    private fun adopt(id: Int, allowFallback: Boolean) {
        if (!cfg.adoptContexts || !targetGroup(id)) return
        val descriptor = invokeQuiet(lea, "getGroupDescriptor", id) ?: return
        if ((field(descriptor, "mAvailableContexts") as? Int ?: 0) != 0) return
        val mask = contexts[id] ?: if (allowFallback) 0x4F else return
        runCatching { setObjectField(descriptor, "mAvailableContexts", mask) }
            .onFailure { Log.w(tag, "Context repair failed group=$id", it); return }
        invoke(lea, "setGroupAllowedContextMask", id, mask, 0xFFF)
        Log.i(tag, "Repaired empty available contexts: group=$id mask=0x${mask.toString(16)} fallback=$allowFallback")
    }

    private fun activate(id: Int, allowFallback: Boolean) {
        if (!cfg.enabled || !targetGroup(id)) return
        val allLeConnected = invokeQuiet(lea, "allLeAudioDevicesConnected") == true
        val members = groupDevicesById(id)
        val connectedLeMembers = members.filter { state(it) == LeAudioVolumeLogic.STATE_CONNECTED }
        val connectedVcCount = connectedLeMembers.count { vcState(it) == LeAudioVolumeLogic.STATE_CONNECTED }
        val desiredSize = (invokeQuiet(csip, "getDesiredGroupSize", id) as? Int)?.takeIf { it > 0 } ?: members.size
        if (LeAudioVolumeLogic.shouldDeferGroupActivation(
                allLeConnected = allLeConnected,
                connectedLeCount = connectedLeMembers.size,
                desiredGroupSize = desiredSize,
                connectedVcCount = connectedVcCount,
                allowFallback = allowFallback,
            )
        ) {
            connectedLeMembers.filter { vcState(it) != LeAudioVolumeLogic.STATE_CONNECTED }.forEach {
                ensureLeSubProfiles(it, "awaiting VCP before group activate")
            }
            return
        }
        val lead = invokeQuiet(lea, "getConnectedGroupLeadDevice", id) as? BluetoothDevice ?: return
        if (!isPaused(lead)) {
            val result = invoke(lea, "setActiveDevice", lead)
            Log.i(tag, "Activate complete LE group=$id lead=${lead.address} vcReady=$connectedVcCount/${connectedLeMembers.size} result=$result")
            syncGroupVolume(id, lead)
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            main.post(block)
        }
    }

    private fun resetNonZeroVocsOffsets(device: BluetoothDevice) = runOnMain {
        if (!cfg.enabled || isPaused(device)) return@runOnMain
        val vcSvc = vc ?: return@runOnMain
        if (invokeQuiet(vcSvc, "isVolumeOffsetAvailable", device) != true) return@runOnMain
        val count = invokeQuiet(vcSvc, "getNumberOfVolumeOffsetInstances", device) as? Int ?: return@runOnMain
        if (count <= 0) return@runOnMain
        val offsetsMap = field(vcSvc, "mAudioOffsets") as? Map<*, *> ?: return@runOnMain
        val descriptor = offsetsMap[device] ?: return@runOnMain
        for (instanceId in 1..count) {
            val currentOffset = invokeQuiet(descriptor, "getValue", instanceId) as? Int ?: 0
            if (currentOffset != 0) {
                invokeQuiet(vcSvc, "setVolumeOffset", device, instanceId, 0)
                Log.i(tag, "Reset non-zero VOCS offset=$currentOffset on ${device.address} instance=$instanceId")
            }
        }
    }

    /**
     * Enforces identical absolute BLE volume and mute state across every VCP-connected earbud in
     * the coordinated set, bypassing CSIS group-list race windows in `vc.cc:SetVolume(group_id)`.
     * Always executes on MainLooper to serialize with `VolumeControlService.mHandler` HashMaps.
     */
    private fun syncGroupVolume(gid: Int, triggerDevice: BluetoothDevice?, explicitVolume: Int? = null) = runOnMain {
        if (!cfg.enabled) return@runOnMain
        val vcSvc = vc ?: return@runOnMain
        val vcNative = field(vcSvc, "mNativeInterface") ?: return@runOnMain
        val candidates = (groupDevicesById(gid) + (triggerDevice?.let(::resolveGroupDevices).orEmpty()))
            .distinctBy { LeAudioVolumeLogic.normalizeAddress(it.address) ?: it.address }
            .filter { isTarget(it) && !isPaused(it) }
        if (candidates.isEmpty()) return@runOnMain

        val connectedVcMembers = candidates.filter { vcState(it) == LeAudioVolumeLogic.STATE_CONNECTED }
        if (connectedVcMembers.isEmpty()) return@runOnMain

        val effectiveGid = if (gid >= 0) {
            gid
        } else {
            connectedVcMembers.firstNotNullOfOrNull { resolveGroupId(it).takeIf { id -> id >= 0 } } ?: -1
        }
        val activeGid = invokeQuiet(lea, "getActiveGroupId") as? Int ?: -1
        val isGroupActive = effectiveGid >= 0 && effectiveGid == activeGid
        val groupCached = if (effectiveGid >= 0) (invokeQuiet(vcSvc, "getGroupVolume", effectiveGid) as? Int ?: -1) else -1
        val streamVol = invokeQuiet(vcSvc, "getBleVolumeFromCurrentStream") as? Int ?: -1
        val memberVols = connectedVcMembers.map { invokeQuiet(vcSvc, "getDeviceVolume", it) as? Int ?: -1 }
        val targetVolume = LeAudioVolumeLogic.selectAuthoritativeBleVolume(
            explicitVolume = explicitVolume,
            isGroupActive = isGroupActive,
            groupCachedVolume = groupCached,
            streamBleVolume = streamVol,
            memberVolumes = memberVols,
        ) ?: return@runOnMain

        if (effectiveGid >= 0 && groupCached != targetVolume) {
            @Suppress("UNCHECKED_CAST")
            (field(vcSvc, "mGroupVolumeCache") as? MutableMap<Int, Int>)?.put(effectiveGid, targetVolume)
        }
        val groupMuted = if (effectiveGid >= 0) (invokeQuiet(vcSvc, "getGroupMute", effectiveGid) as? Boolean ?: false) else false

        connectedVcMembers.forEach { member ->
            resetNonZeroVocsOffsets(member)
            val currentMemberVol = invokeQuiet(vcSvc, "getDeviceVolume", member) as? Int ?: -1
            invokeQuiet(vcNative, "setVolume", member, targetVolume)
            if (currentMemberVol in LeAudioVolumeLogic.BLE_VOLUME_MIN..LeAudioVolumeLogic.BLE_VOLUME_MAX &&
                currentMemberVol != targetVolume
            ) {
                Log.i(tag, "Aligned VCP volume ${member.address}: $currentMemberVol -> $targetVolume (group=$effectiveGid)")
            }
            invokeQuiet(vcNative, if (groupMuted) "mute" else "unmute", member)
        }
    }

    private fun syncGroupMute(gid: Int, muted: Boolean) = runOnMain {
        if (!cfg.enabled) return@runOnMain
        val vcSvc = vc ?: return@runOnMain
        val vcNative = field(vcSvc, "mNativeInterface") ?: return@runOnMain
        groupDevicesById(gid)
            .filter { isTarget(it) && !isPaused(it) && vcState(it) == LeAudioVolumeLogic.STATE_CONNECTED }
            .forEach { member -> invokeQuiet(vcNative, if (muted) "mute" else "unmute", member) }
    }

    private fun applyGame() {
        if (cfg.enabled && cfg.gameContext && cfg.deviceAddresses.isNotEmpty()) {
            invokeQuiet(field(lea, "mNativeInterface"), "setInGame", true)
            gameForced = true
        } else if (gameForced) {
            invokeQuiet(field(lea, "mNativeInterface"), "setInGame", false)
            gameForced = false
        }
    }

    fun configChanged() {
        main.post {
            if (!cfg.enabled || !cfg.holdGatt) held.keys.toList().forEach { release(it) }
            held.keys.toList().forEach { address ->
                val device = invokeQuiet(adapter, "getRemoteDevice", address) as? BluetoothDevice
                if (device == null || !isTarget(device)) release(address)
            }
            if (!cfg.enabled || !cfg.leFirst) { poked.clear(); starved.clear() }
            if (!cfg.enabled) {
                paused.toList().forEach { address ->
                    val device = invokeQuiet(adapter, "getRemoteDevice", address) as? BluetoothDevice
                    if (device != null && wantsLe(device)) invokeQuiet(field(lea, "mNativeInterface"), "setEnableState", device, true)
                }
                paused.clear()
            }
            applyGame()
            if (cfg.enabled) {
                acl.forEach { address ->
                    (invokeQuiet(adapter, "getRemoteDevice", address) as? BluetoothDevice)?.takeIf { isTarget(it) }?.let {
                        if (cfg.holdGatt) hold(it)
                        ensureLeSubProfiles(it, "config changed")
                        syncGroupVolume(resolveGroupId(it), it)
                    }
                }
            }
        }
    }

    private fun stopGroup(members: List<BluetoothDevice>) = internalCall {
        members.filter { cfg.enabled && isTarget(it) }.forEach {
            val leaNative = field(lea, "mNativeInterface")
            invokeQuiet(leaNative, "setEnableState", it, false)
            invokeQuiet(leaNative, "disconnectLeAudio", it)
            invokeQuiet(lea, "disconnect", it)
            invokeQuiet(field(vc, "mNativeInterface"), "disconnectVolumeControl", it)
            invokeQuiet(vc, "disconnect", it)
            release(it.address)
            endRound(it)
            invokeQuiet(adapter, "disconnectAllEnabledProfiles", it, 0)
        }
    }

    private fun <T> internalCall(block: () -> T): T {
        val previous = moduleCall.get()
        moduleCall.set(true)
        return try { block() } finally { moduleCall.set(previous) }
    }

    private fun field(value: Any?, name: String) = runCatching { getObjectField(value, name) }.getOrNull()

    private fun resolve(type: Class<*>, name: String, vararg parameters: Class<*>): Method {
        var current: Class<*>? = type
        while (current != null) {
            val candidate = current
            runCatching { candidate.getDeclaredMethod(name, *parameters) }.getOrNull()?.let {
                it.isAccessible = true
                return it
            }
            current = current.superclass
        }
        throw NoSuchMethodException("${type.name}.$name")
    }

    private fun findCompatibleMethod(type: Class<*>, name: String, args: Array<out Any?>): Method? {
        var current: Class<*>? = type
        while (current != null) {
            val found = current.declaredMethods.firstOrNull {
                it.name == name && it.parameterTypes.size == args.size && it.parameterTypes.indices.all { index ->
                    val expected = it.parameterTypes[index]
                    val arg = args[index]
                    if (arg == null) !expected.isPrimitive else expected.isInstance(arg) ||
                        (expected == Int::class.javaPrimitiveType && arg is Int) ||
                        (expected == Boolean::class.javaPrimitiveType && arg is Boolean)
                }
            }
            if (found != null) return found.apply { isAccessible = true }
            current = current.superclass
        }
        return null
    }

    private fun invoke(value: Any?, name: String, vararg args: Any?): Any? {
        if (value == null) return null
        return runCatching {
            val selected = findCompatibleMethod(value.javaClass, name, args)
                ?: throw NoSuchMethodException("${value.javaClass.name}.$name/${args.size}")
            selected.invoke(value, *args)
        }.onFailure { Log.w(tag, "Reflection failed: ${value.javaClass.simpleName}.$name", it) }.getOrNull()
    }

    private fun invokeQuiet(value: Any?, name: String, vararg args: Any?): Any? {
        if (value == null) return null
        return runCatching {
            findCompatibleMethod(value.javaClass, name, args)?.invoke(value, *args)
        }.getOrNull()
    }

    private fun before(className: String, name: String, vararg parameters: Class<*>, block: HookParam.() -> Unit) {
        runCatching { hookBefore(resolve(findClass(className), name, *parameters)) {
            runCatching { block() }.onFailure { Log.w(tag, "$name callback failed", it) }
        } }.onSuccess { Log.i(tag, "Installed $className.$name") }
            .onFailure { Log.w(tag, "Hook unavailable: $className.$name", it) }
    }

    private fun after(className: String, name: String, vararg parameters: Class<*>, block: HookParam.() -> Unit) {
        runCatching { hookAfter(resolve(findClass(className), name, *parameters)) {
            runCatching { block() }.onFailure { Log.w(tag, "$name callback failed", it) }
        } }.onSuccess { Log.i(tag, "Installed $className.$name") }
            .onFailure { Log.w(tag, "Hook unavailable: $className.$name", it) }
    }

    companion object {
        private const val AS = "com.android.bluetooth.btservice.AdapterService"
        private const val A2DP = "com.android.bluetooth.a2dp.A2dpService"
        private const val HFP = "com.android.bluetooth.hfp.HeadsetService"
        private const val LEA = "com.android.bluetooth.le_audio.LeAudioService"
        private const val NI = "com.android.bluetooth.le_audio.LeAudioNativeInterface"
        private const val VC = "com.android.bluetooth.vc.VolumeControlService"
        private const val VC_NI = "com.android.bluetooth.vc.VolumeControlNativeInterface"
        private const val CSIP = "com.android.bluetooth.csip.CsipSetCoordinatorService"
        private const val CSIP_NI = "com.android.bluetooth.csip.CsipSetCoordinatorNativeInterface"
    }
}
