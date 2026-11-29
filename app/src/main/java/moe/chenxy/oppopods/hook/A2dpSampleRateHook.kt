package moe.chenxy.oppopods.hook

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.lang.reflect.Method
import java.util.Optional
import kotlinx.serialization.json.Json
import moe.chenxy.oppopods.BuildConfig
import moe.chenxy.oppopods.bluetooth.ACTION_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.ACTION_AUDIO_PARAMETER_RESULT
import moe.chenxy.oppopods.bluetooth.ACTION_CHANGE_AUDIO_PARAMETERS
import moe.chenxy.oppopods.bluetooth.ACTION_QUERY_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.A2dpCodecOption
import moe.chenxy.oppopods.bluetooth.lhdcQualityBits
import moe.chenxy.oppopods.bluetooth.lhdcQualityIndex
import moe.chenxy.oppopods.bluetooth.supportsLhdcQuality
import moe.chenxy.oppopods.bluetooth.A2dpFormatCapability
import moe.chenxy.oppopods.bluetooth.A2dpLockState
import moe.chenxy.oppopods.bluetooth.A2dpStatus
import moe.chenxy.oppopods.bluetooth.AudioParameterCommand
import moe.chenxy.oppopods.bluetooth.AudioParameterReply
import moe.chenxy.oppopods.bluetooth.AudioParameterResult
import moe.chenxy.oppopods.bluetooth.EXTRA_AUDIO_PARAMETER_COMMAND
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_ADDRESS
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.MediaTransport
import moe.chenxy.oppopods.bluetooth.canApplyA2dpPreference
import moe.chenxy.oppopods.bluetooth.supportsA2dpSampleRate
import moe.chenxy.oppopods.config.A2dpPreference
import moe.chenxy.oppopods.config.A2dpPreferences
import moe.chenxy.oppopods.hook.leaudio.LeAudioAddressLookup
import moe.chenxy.oppopods.hook.leaudio.LeAudioParameters

internal class A2dpSampleRateHook(private val audioPrefs: SharedPreferences) : HookContext() {
    private class Session {
        var attempts = 0
        var readinessChecks = 0
        var nextAttemptAt = 0L
        var pending: Runnable? = null
        var scheduledAt = Long.MAX_VALUE
    }

    private data class Route(
        val connected: List<BluetoothDevice>,
        val active: BluetoothDevice?,
        val sharing: Boolean,
    ) {
        fun allows(address: String) =
            canApplyA2dpPreference(address, active?.address, connected.map { it.address }, sharing)
    }

    private data class SelectableCodec(
        val id: String,
        val name: String?,
        val config: Any,
        val format: A2dpFormatCapability,
        val lhdcAbr: Int?,
    )

    private data class Codec(
        val current: Any,
        val id: String,
        val name: String?,
        val rate: Int,
        val bits: Int,
        val channel: Int,
        val selectable: List<SelectableCodec>,
        val hasVendorScanMode: Boolean,
        val lhdcQuality: Int?,
        val lhdcLowLatency: Boolean,
    ) {
        fun options(target: String): List<SelectableCodec> = selectable.filter { it.id == target }

        val formats = options(id).map { it.format }.filter { channel == 0 || (it.channels and channel) != 0 }
        val supportedRates = formats.fold(0) { mask, format -> mask or format.rates }
        val supportedBits = formats.fold(0) { mask, format -> mask or format.bits }
    }

    private lateinit var worker: Handler
    private lateinit var setPreference: Method
    private lateinit var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener
    private var receiverRegistered = false

    // Bluetooth callbacks hand off to this worker before accessing service state or preferences.
    private var service: Any? = null
    private var adapter: Any? = null
    private val adapterGetter by lazy {
        listOf("deprecatedGetAdapterService", "getAdapterService").firstNotNullOfOrNull { name ->
            runCatching { findMethod(ADAPTER_SERVICE, name) }.getOrNull()
        }
    }
    private val leAudio by lazy {
        val addressLookup = runCatching { LeAudioAddressLookup(findClass(ADAPTER_SERVICE)) }.getOrNull()
        val builder = runCatching {
            findClass("android.bluetooth.BluetoothLeAudioCodecConfig" + '$' + "Builder").getDeclaredConstructor()
        }.getOrNull()
        val dualMode = runCatching { findMethod("com.android.bluetooth.Utils", "isDualModeAudioEnabled") }.getOrNull()
        LeAudioParameters(::adapterService, addressLookup, builder?.let { { it.newInstance() } }) {
            dualMode?.invoke(null) == true
        }
    }
    private var profiles = emptyMap<String, A2dpPreference>()
    private val sessions = mutableMapOf<String, Session>()

    override fun onHook() {
        val a2dp = runCatching { findClass(SERVICE) }
            .onFailure { Log.w(TAG, "A2DP service unavailable", it) }.getOrNull()
        val codecClass = runCatching { findClass("android.bluetooth.BluetoothCodecConfig") }.getOrNull()
        val preferenceMethod = a2dp?.declaredMethods?.firstOrNull {
            codecClass != null && it.name == "setCodecConfigPreference" && it.parameterCount == 2 &&
                it.parameterTypes[0] == BluetoothDevice::class.java &&
                (it.parameterTypes[1] == codecClass || it.parameterTypes[1].componentType == codecClass)
        }
        if (preferenceMethod != null) setPreference = preferenceMethod.apply { isAccessible = true }

        worker = Handler(HandlerThread(TAG).apply { start() }.looper)
        prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == A2dpPreferences.KEY || key == null) worker.post { refreshProfiles() }
        }
        audioPrefs.registerOnSharedPreferenceChangeListener(prefsListener)
        worker.post { refreshProfiles() }

        runCatching {
            hookAfter(findMethod(ADAPTER_SERVICE, "onCreate")) {
                val source = instance as? Context ?: return@hookAfter
                worker.post {
                    adapter = source
                    registerStatusReceiver(source.applicationContext ?: source)
                }
            }
        }.onFailure { Log.w(TAG, "A2DP status receiver hook unavailable", it) }

        if (a2dp == null) return
        hookEvent("handleConnectionStateChanged", 3) { address, args ->
            if (args[1] != args[2]) {
                clearSession(address)
                if (args[2] == BluetoothProfile.STATE_CONNECTED) schedule(address, 800)
                if (args[2] == BluetoothProfile.STATE_DISCONNECTED) {
                    activeAddress()?.takeIf { it != address }?.let { schedule(it, 800) }
                }
            }
        }
        hookEvent("setActiveDevice", 1) { address, _ -> schedule(address, 500) }
        hookEvent("codecConfigUpdated", 3) { address, _ -> schedule(address, 350) }
        a2dp.declaredMethods.filter { it.parameterCount == 0 && it.name in setOf("cleanup", "stop") }
            .forEach { method ->
                runCatching {
                    hookBefore(method) {
                        val source = instance
                        worker.post {
                            if (source === service) {
                                clearSessions()
                                service = null
                            }
                        }
                    }
                }.onFailure { Log.w(TAG, "A2DP ${method.name} hook unavailable", it) }
            }
    }

    private fun hookEvent(name: String, paramCount: Int, event: (String, List<Any?>) -> Unit) {
        runCatching {
            val method = findClass(SERVICE).declaredMethods.first {
                it.name == name && it.parameterCount == paramCount &&
                    it.parameterTypes[0] == BluetoothDevice::class.java
            }
            hookAfter(method) {
                val source = instance ?: return@hookAfter
                val eventArgs = args.toList()
                val device = eventArgs.first() as? BluetoothDevice ?: return@hookAfter
                val address = A2dpPreferences.addressKey(device.address) ?: return@hookAfter
                worker.post {
                    if (service !== source) {
                        clearSessions()
                        service = source
                    }
                    runCatching { event(address, eventArgs) }.onFailure { Log.w(TAG, "A2DP event failed", it) }
                }
            }
        }.onFailure { Log.w(TAG, "A2DP $name hook unavailable", it) }
    }

    private fun refreshProfiles() {
        val previous = profiles
        profiles = A2dpPreferences.load(audioPrefs)
        for (address in previous.keys + profiles.keys) {
            if (previous[address] == profiles[address]) continue
            clearSession(address)
            schedule(address, 0)
        }
    }

    private fun clearSession(address: String) {
        sessions.remove(address)?.pending?.let { worker.removeCallbacks(it) }
    }

    private fun clearSessions() {
        sessions.values.forEach { it.pending?.let { task -> worker.removeCallbacks(task) } }
        sessions.clear()
    }

    private fun schedule(address: String, delay: Long) {
        if (address !in profiles || !::setPreference.isInitialized) return
        val session = sessions.getOrPut(address) { Session() }
        val whenToRun = maxOf(SystemClock.uptimeMillis() + delay, session.nextAttemptAt)
        if (session.scheduledAt <= whenToRun) return
        session.pending?.let { worker.removeCallbacks(it) }
        val task = Runnable {
            session.pending = null
            session.scheduledAt = Long.MAX_VALUE
            if (sessions[address] === session) check(address, session)
        }
        session.pending = task
        session.scheduledAt = whenToRun
        worker.postAtTime(task, whenToRun)
    }

    private fun check(address: String, session: Session) {
        val source = a2dpService() ?: return
        val profile = profiles[address] ?: return
        if (session.attempts >= MAX_ATTEMPTS) return
        runCatching {
            val route = readRoute(source)
            if (!route.allows(address)) return
            val device = route.active ?: return
            val codec = readCodec(source, device)
            val state = codec.preferenceState(profile)
            if (state == A2dpLockState.WAITING) {
                // HyperOS can report an A2DP connection before the selectable list is ready.
                if (session.readinessChecks < MAX_ATTEMPTS) {
                    session.readinessChecks++
                    schedule(address, VERIFY_DELAY)
                }
                return
            }
            session.readinessChecks = 0
            if (codec == null || state != A2dpLockState.APPLYING) return
            val request = buildPreference(codec, profile)
            if (A2dpPreferences.load(audioPrefs)[address] != profile || !readRoute(source).allows(address)) return
            session.attempts++
            val argument = if (setPreference.parameterTypes[1].isArray) {
                java.lang.reflect.Array.newInstance(request.javaClass, 1).also {
                    java.lang.reflect.Array.set(it, 0, request)
                }
            } else {
                request
            }
            setPreference.invoke(source, device, argument)
        }.onFailure {
            session.attempts = MAX_ATTEMPTS
            Log.w(TAG, "A2DP audio parameter request failed", it)
        }
        session.nextAttemptAt = SystemClock.uptimeMillis() + VERIFY_DELAY
        // Re-read even if Bluetooth does not emit a codec update after the request.
        if (session.attempts < MAX_ATTEMPTS) schedule(address, VERIFY_DELAY)
    }

    private fun adapterService(): Any? = runCatching { adapterGetter?.invoke(null) }.getOrNull() ?: adapter

    private fun a2dpService(): Any? = service ?: runCatching {
        val source = callMethod(adapterService(), "getA2dpService")
        if (source is Optional<*>) source.orElse(null) else source
    }.getOrNull()

    private fun activeAddress() = (callMethod(a2dpService(), "getActiveDevice") as? BluetoothDevice)?.address

    private fun readRoute(source: Any): Route {
        val connected = (callMethod(source, "getConnectedDevices") as List<*>).filterIsInstance<BluetoothDevice>()
        val active = callMethod(source, "getActiveDevice") as? BluetoothDevice
        val sharing = listOf("isMultiA2dpSupported", "isMultiA2dpExiting").any { name ->
            source.javaClass.methods.any { it.name == name && it.parameterCount == 0 } &&
                callMethod(source, name) == true
        }
        return Route(connected, active, sharing)
    }

    private fun readCodec(source: Any, device: BluetoothDevice): Codec? {
        val status = callMethod(source, "getCodecStatus", device) ?: return null
        val current = callMethod(status, "getCodecConfig") ?: return null
        val capabilities = (callMethod(status, "getCodecsSelectableCapabilities") as? List<*>).orEmpty()
        val selectable = capabilities.filterNotNull().map { config ->
            val lhdcAbr = lhdcAbr(config)
            SelectableCodec(
                id = codecId(config),
                name = codecName(config),
                config = config,
                format = A2dpFormatCapability(
                    int(config, "getSampleRate"), int(config, "getBitsPerSample"), int(config, "getChannelMode"),
                    lhdcAbr?.let { runCatching { int(config, "getPeerMaxQuality") }.getOrNull() },
                ),
                lhdcAbr,
            )
        }
        // HyperOS uses these aptX Adaptive values as commands to its scan controller.
        val vendorScan = int(current, "getCodecType") == 7 &&
            (callMethod(current, "getCodecSpecific4") as? Number)?.toLong()?.let { it > 0 } == true
        val lhdc = lhdcAbr(current) != null
        return Codec(
            current, codecId(current), codecName(current), int(current, "getSampleRate"),
            int(current, "getBitsPerSample"), int(current, "getChannelMode"), selectable, vendorScan,
            if (lhdc) lhdcQualityIndex(codecSpecific(current, 1)) else null,
            lhdc && (codecSpecific(current, 3) and 1L) != 0L,
        )
    }

    private fun lhdcAbr(config: Any): Int? {
        if (!codecName(config).orEmpty().contains("LHDC", ignoreCase = true) ||
            config.javaClass.methods.none { it.name == "getPeerMaxQuality" && it.parameterCount == 0 }
        ) return null
        return when (int(config, "getCodecType")) {
            12, 13 -> 8
            19 -> 9
            else -> null
        }
    }

    private fun codecSpecific(config: Any, index: Int) =
        (callMethod(config, "getCodecSpecific$index") as Number).toLong()

    private fun Codec?.preferenceState(profile: A2dpPreference): A2dpLockState {
        if (this == null) return A2dpLockState.WAITING
        if (lhdcLowLatency) return A2dpLockState.INACTIVE
        if (profile.matches(rate, bits, id, channel, lhdcQuality)) return A2dpLockState.LOCKED
        if (selectable.isEmpty()) return A2dpLockState.WAITING
        val target = profile.codecId ?: id
        if (target == id && hasVendorScanMode) return A2dpLockState.UNSUPPORTED
        val options = options(target)
        if (options.isEmpty()) return A2dpLockState.UNSUPPORTED
        val requestedChannel = profile.channel.takeIf { it != 0 } ?: if (target == id) channel else 0
        if (options.none { it.format.supports(profile.rate, 0, 0) }) return A2dpLockState.UNSUPPORTED_RATE
        if (options.none { it.format.supports(0, profile.bits, 0) }) return A2dpLockState.UNSUPPORTED_BITS
        if (options.none {
                it.format.supports(profile.rate, profile.bits, requestedChannel) &&
                    it.format.supportsLhdcQuality(profile.lhdcQuality, it.lhdcAbr)
            }
        ) {
            return A2dpLockState.UNSUPPORTED_COMBINATION
        }
        return A2dpLockState.APPLYING
    }

    private fun extendedType(codec: Any) = runCatching { callMethod(codec, "getExtendedCodecType") }.getOrNull()

    private fun codecId(codec: Any): String {
        val id = runCatching { callMethod(extendedType(codec), "getCodecId") as? Number }.getOrNull()
        return if (id != null) "extended:${id.toLong()}" else "legacy:${int(codec, "getCodecType")}"
    }

    private fun codecName(codec: Any): String? =
        runCatching { callMethod(extendedType(codec), "getCodecName") as? String }.getOrNull()
            ?: runCatching { callMethod(codec, "getCodecName") as? String }.getOrNull()
            ?: runCatching {
                codec.javaClass.getMethod("getCodecName", Int::class.javaPrimitiveType)
                    .invoke(null, int(codec, "getCodecType")) as? String
            }.getOrNull()

    private fun int(codec: Any, getter: String) = callMethod(codec, getter) as Int

    private fun buildPreference(codec: Codec, profile: A2dpPreference): Any {
        val target = profile.codecId ?: codec.id
        val sameCodec = target == codec.id
        val channel = profile.channel.takeIf { it != 0 } ?: if (sameCodec) codec.channel else 0
        val config = if (sameCodec) codec.current else codec.options(target).first {
            it.format.supports(profile.rate, profile.bits, channel)
        }.config
        val builderClass = findClass("android.bluetooth.BluetoothCodecConfig" + '$' + "Builder")
        val builder = builderClass.getDeclaredConstructor().newInstance()
        val type = extendedType(config)
        if (type != null) {
            callMethod(builder, "setExtendedCodecType", type)
        } else {
            callMethod(builder, "setCodecType", int(config, "getCodecType"))
        }
        val priority = if (profile.codecId != null) 1_000_000 else int(config, "getCodecPriority")
        callMethod(builder, "setCodecPriority", priority)
        val qualityChange = sameCodec && profile.lhdcQuality != null
        callMethod(builder, "setSampleRate", if (qualityChange && profile.rate == 0) codec.rate else profile.rate)
        callMethod(builder, "setBitsPerSample", if (qualityChange && profile.bits == 0) codec.bits else profile.bits)
        callMethod(builder, "setChannelMode", channel)
        if (sameCodec) {
            for (index in 1..4) {
                callMethod(builder, "setCodecSpecific$index", codecSpecific(config, index))
            }
            profile.lhdcQuality?.let { callMethod(builder, "setCodecSpecific1", lhdcQualityBits(it)) }
        }
        val request = requireNotNull(callMethod(builder, "build"))
        if (sameCodec) {
            val encoderFormat = runCatching { callMethod(config, "getEncoderFormat") as? Int }.getOrNull()
            if (encoderFormat != null) callMethod(request, "setEncoderFormat", encoderFormat)
        }
        return request
    }

    private fun status(address: String): A2dpStatus {
        val profile = profiles[address] ?: A2dpPreference()
        val disconnected = A2dpStatus(
            A2dpLockState.DISCONNECTED,
            requestedRate = profile.rate,
            requestedBits = profile.bits,
            requestedCodecId = profile.codecId,
            requestedChannel = profile.channel,
            requestedLhdcQuality = profile.lhdcQuality,
        )
        val source = a2dpService() ?: return disconnected
        val route = readRoute(source)
        val device = route.connected.firstOrNull { it.address == address } ?: return disconnected
        val codec = readCodec(source, device)
        val preferenceState = codec.preferenceState(profile)
        val state = when {
            profile.followsSystem -> A2dpLockState.SYSTEM
            !::setPreference.isInitialized -> A2dpLockState.UNAVAILABLE
            route.sharing || route.connected.size > 1 -> A2dpLockState.SHARED
            !route.allows(address) -> A2dpLockState.INACTIVE
            preferenceState != A2dpLockState.APPLYING -> preferenceState
            (sessions[address]?.attempts ?: 0) >= MAX_ATTEMPTS &&
                SystemClock.uptimeMillis() >= (sessions[address]?.nextAttemptAt ?: 0) -> A2dpLockState.FAILED
            else -> A2dpLockState.APPLYING
        }
        return A2dpStatus(
            state = state,
            codec = codec?.name,
            rate = codec?.rate ?: 0,
            bits = codec?.bits ?: 0,
            channel = codec?.channel ?: 0,
            supportedRates = codec?.supportedRates ?: 0,
            requestedRate = profile.rate,
            supportedBits = codec?.supportedBits ?: 0,
            requestedBits = profile.bits,
            codecId = codec?.id,
            codecs = codec?.selectable.orEmpty().groupBy { it.id }.map { (id, options) ->
                A2dpCodecOption(id, options.first().name, options.map { it.format }.distinct(), options.first().lhdcAbr)
            },
            active = route.active?.address == address,
            canApply = ::setPreference.isInitialized && route.allows(address),
            lhdcQuality = codec?.lhdcQuality,
            requestedLhdcQuality = profile.lhdcQuality,
            requestedCodecId = profile.codecId,
            requestedChannel = profile.channel,
        )
    }

    @SuppressLint("MissingPermission")
    private fun remoteDevice(context: Context, address: String): BluetoothDevice? =
        context.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address)

    private fun registerStatusReceiver(context: Context) {
        if (receiverRegistered) return
        runCatching {
            context.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val address = intent.getStringExtra(EXTRA_A2DP_ADDRESS)?.let(A2dpPreferences::addressKey) ?: return
                    when (intent.action) {
                        ACTION_QUERY_A2DP_STATUS -> sendStatus(context, address)
                        ACTION_CHANGE_AUDIO_PARAMETERS -> {
                            val appUid = runCatching { context.packageManager.getPackageUid(BuildConfig.APPLICATION_ID, 0) }
                                .getOrNull() ?: return
                            if (sentFromUid != appUid || sentFromPackage != BuildConfig.APPLICATION_ID) return
                            val payload = intent.getStringExtra(EXTRA_AUDIO_PARAMETER_COMMAND) ?: return
                            val command = runCatching { Json.decodeFromString<AudioParameterCommand>(payload) }.getOrNull()
                                ?: return
                            val result = runCatching { applyCommand(context, address, command) }.getOrElse {
                                Log.w(TAG, "Bluetooth audio request failed", it)
                                AudioParameterResult.FAILED
                            }
                            context.sendBroadcast(Intent(ACTION_AUDIO_PARAMETER_RESULT).apply {
                                setPackage(BuildConfig.APPLICATION_ID)
                                putExtra(EXTRA_A2DP_ADDRESS, address)
                                putExtra(EXTRA_AUDIO_PARAMETER_COMMAND, Json.encodeToString(AudioParameterReply(command.id, result)))
                            })
                        }
                    }
                }
            }, IntentFilter(ACTION_QUERY_A2DP_STATUS).apply {
                addAction(ACTION_CHANGE_AUDIO_PARAMETERS)
            }, Manifest.permission.BLUETOOTH_CONNECT, worker, Context.RECEIVER_EXPORTED)
            receiverRegistered = true
        }.onFailure { Log.w(TAG, "A2DP status receiver unavailable", it) }
    }

    private fun sendStatus(context: Context, address: String) {
        val snapshot = runCatching { status(address) }.getOrElse {
            Log.w(TAG, "A2DP status read failed", it)
            val profile = profiles[address]
            A2dpStatus(
                A2dpLockState.UNAVAILABLE,
                requestedRate = profile?.rate ?: 0,
                requestedBits = profile?.bits ?: 0,
                requestedCodecId = profile?.codecId,
                requestedChannel = profile?.channel ?: 0,
                requestedLhdcQuality = profile?.lhdcQuality,
            )
        }
        val outputs = runCatching {
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            context.getSystemService(AudioManager::class.java)?.getAudioDevicesForAttributes(attributes).orEmpty()
        }.getOrDefault(emptyList())
        val leOutputs = outputs.filter {
            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
        }.map { it.address }
        val leStatus = runCatching { remoteDevice(context, address)?.let { leAudio.read(it, leOutputs) } }.onFailure {
            Log.w(TAG, "LE Audio status read failed", it)
        }.getOrNull()
        val a2dpRouted = outputs.any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && it.address.equals(address, ignoreCase = true)
        }
        val leRouted = leStatus?.routedForMedia == true
        val routedTransport = when {
            a2dpRouted && !leRouted -> MediaTransport.A2DP
            leRouted && !a2dpRouted -> MediaTransport.LE_AUDIO
            else -> null
        }
        val hasMediaRoute = outputs.isNotEmpty() && outputs.none {
            it.address.isBlank() && (it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        }
        context.sendBroadcast(Intent(ACTION_A2DP_STATUS).apply {
            setPackage(BuildConfig.APPLICATION_ID)
            putExtra(EXTRA_A2DP_ADDRESS, address)
            putExtra(
                EXTRA_A2DP_STATUS,
                Json.encodeToString(snapshot.copy(
                    leAudio = leStatus,
                    routedTransport = routedTransport,
                    hasMediaRoute = hasMediaRoute,
                )),
            )
        })
    }

    private fun applyCommand(context: Context, address: String, command: AudioParameterCommand): AudioParameterResult {
        if ((command.output == null) == (command.transport == null)) return AudioParameterResult.UNSUPPORTED
        val device = remoteDevice(context, address) ?: return AudioParameterResult.UNAVAILABLE
        return if (command.output != null) {
            val codecType = command.outputCodecType ?: return AudioParameterResult.UNSUPPORTED
            leAudio.apply(device, codecType, command.output)
        } else {
            leAudio.switchTransport(device, requireNotNull(command.transport))
        }
    }

    private companion object {
        const val TAG = "OppoPods-A2dp"
        const val ADAPTER_SERVICE = "com.android.bluetooth.btservice.AdapterService"
        const val SERVICE = "com.android.bluetooth.a2dp.A2dpService"
        const val MAX_ATTEMPTS = 5
        const val VERIFY_DELAY = 1_600L
    }
}
