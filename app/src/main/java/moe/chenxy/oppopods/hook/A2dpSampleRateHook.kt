package moe.chenxy.oppopods.hook

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.lang.reflect.Method
import kotlinx.serialization.json.Json
import moe.chenxy.oppopods.BuildConfig
import moe.chenxy.oppopods.bluetooth.ACTION_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.ACTION_QUERY_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.A2dpFormatCapability
import moe.chenxy.oppopods.bluetooth.A2dpLockState
import moe.chenxy.oppopods.bluetooth.A2dpStatus
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_ADDRESS
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.canApplyA2dpPreference
import moe.chenxy.oppopods.bluetooth.supportsA2dpSampleRate
import moe.chenxy.oppopods.config.A2dpPreference
import moe.chenxy.oppopods.config.A2dpPreferences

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

    private data class Codec(
        val current: Any,
        val name: String?,
        val rate: Int,
        val bits: Int,
        val channel: Int,
        val formats: List<A2dpFormatCapability>,
        val hasVendorScanMode: Boolean,
    ) {
        val supportedRates = formats.fold(0) { mask, format -> mask or format.rates }
        val supportedBits = formats.fold(0) { mask, format -> mask or format.bits }
    }

    private lateinit var worker: Handler
    private lateinit var setPreference: Method
    private lateinit var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener
    private var receiverRegistered = false

    // Bluetooth callbacks hand off to this worker before accessing service state or preferences.
    private var service: Any? = null
    private var profiles = emptyMap<String, A2dpPreference>()
    private val sessions = mutableMapOf<String, Session>()

    override fun onHook() {
        val a2dp = runCatching { findClass(SERVICE) }.getOrElse {
            Log.w(TAG, "A2DP service unavailable", it)
            return
        }
        val codecClass = runCatching { findClass("android.bluetooth.BluetoothCodecConfig") }.getOrElse {
            Log.w(TAG, "Bluetooth codec config unavailable", it)
            return
        }
        val preferenceMethod = a2dp.declaredMethods.firstOrNull {
            it.name == "setCodecConfigPreference" && it.parameterCount == 2 &&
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
            hookAfter(findMethod("com.android.bluetooth.btservice.AdapterService", "onCreate")) {
                val context = (instance as? Context)?.applicationContext ?: return@hookAfter
                worker.post { registerStatusReceiver(context) }
            }
        }.onFailure { Log.w(TAG, "A2DP status receiver hook unavailable", it) }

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
        val source = service ?: return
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

    private fun activeAddress() = (callMethod(service, "getActiveDevice") as? BluetoothDevice)?.address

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
        val bits = int(current, "getBitsPerSample")
        val channel = int(current, "getChannelMode")
        val formats = capabilities.filterNotNull().mapNotNull { candidate ->
            if (!sameCodec(candidate, current)) return@mapNotNull null
            if (channel != 0 && (int(candidate, "getChannelMode") and channel) == 0) return@mapNotNull null
            A2dpFormatCapability(int(candidate, "getSampleRate"), int(candidate, "getBitsPerSample"))
        }
        // HyperOS routes these aptX Adaptive requests to its shared Bluetooth scan controller.
        val hasVendorScanMode = int(current, "getCodecType") == 7 &&
            (callMethod(current, "getCodecSpecific4") as Long) > 0
        return Codec(current, codecName(current), int(current, "getSampleRate"), bits, channel, formats, hasVendorScanMode)
    }

    private fun Codec?.preferenceState(profile: A2dpPreference): A2dpLockState = when {
        this == null -> A2dpLockState.WAITING
        profile.matches(rate, bits) -> A2dpLockState.LOCKED
        hasVendorScanMode -> A2dpLockState.UNSUPPORTED
        formats.isEmpty() -> A2dpLockState.WAITING
        profile.rate != 0 && !supportsA2dpSampleRate(supportedRates, profile.rate) -> A2dpLockState.UNSUPPORTED_RATE
        profile.bits != 0 && (supportedBits and profile.bits) == 0 -> A2dpLockState.UNSUPPORTED_BITS
        formats.none { it.supports(profile.rate, profile.bits) } -> A2dpLockState.UNSUPPORTED_COMBINATION
        else -> A2dpLockState.APPLYING
    }

    private fun sameCodec(first: Any, second: Any): Boolean {
        val firstType = extendedType(first)
        val secondType = extendedType(second)
        return if (firstType != null || secondType != null) firstType == secondType
        else int(first, "getCodecType") == int(second, "getCodecType")
    }

    private fun extendedType(codec: Any) = runCatching { callMethod(codec, "getExtendedCodecType") }.getOrNull()

    private fun codecName(codec: Any): String? = runCatching {
        (callMethod(extendedType(codec), "getCodecName") as? String)
            ?: (codec.javaClass.getMethod("getCodecName", Int::class.javaPrimitiveType)
                .invoke(null, int(codec, "getCodecType")) as? String)
    }.getOrNull()

    private fun int(codec: Any, getter: String) = callMethod(codec, getter) as Int

    private fun buildPreference(codec: Codec, profile: A2dpPreference): Any {
        val current = codec.current
        val builderClass = findClass("android.bluetooth.BluetoothCodecConfig\$Builder")
        val builder = builderClass.getDeclaredConstructor().newInstance()
        val type = extendedType(current)
        if (type != null) {
            callMethod(builder, "setExtendedCodecType", type)
        } else {
            callMethod(builder, "setCodecType", int(current, "getCodecType"))
        }
        callMethod(builder, "setCodecPriority", int(current, "getCodecPriority"))
        // An unset field lets the Bluetooth stack choose that part of the audio format.
        callMethod(builder, "setSampleRate", profile.rate)
        callMethod(builder, "setBitsPerSample", profile.bits)
        callMethod(builder, "setChannelMode", codec.channel)
        for (index in 1..4) {
            callMethod(builder, "setCodecSpecific$index", callMethod(current, "getCodecSpecific$index"))
        }
        val request = requireNotNull(callMethod(builder, "build"))
        val encoderFormat = runCatching { callMethod(current, "getEncoderFormat") as? Int }.getOrNull()
        if (encoderFormat != null) callMethod(request, "setEncoderFormat", encoderFormat)
        return request
    }

    private fun status(address: String): A2dpStatus {
        val profile = profiles[address] ?: A2dpPreference()
        val disconnected = A2dpStatus(A2dpLockState.DISCONNECTED, requestedRate = profile.rate, requestedBits = profile.bits)
        val source = service ?: return disconnected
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
        )
    }

    private fun registerStatusReceiver(context: Context) {
        if (receiverRegistered) return
        runCatching {
            context.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val address = intent.getStringExtra(EXTRA_A2DP_ADDRESS)?.let(A2dpPreferences::addressKey) ?: return
                    val snapshot = runCatching { status(address) }.getOrElse {
                        Log.w(TAG, "A2DP status read failed", it)
                        val profile = profiles[address]
                        A2dpStatus(
                            A2dpLockState.UNAVAILABLE,
                            requestedRate = profile?.rate ?: 0,
                            requestedBits = profile?.bits ?: 0,
                        )
                    }
                    context.sendBroadcast(Intent(ACTION_A2DP_STATUS).apply {
                        setPackage(BuildConfig.APPLICATION_ID)
                        putExtra(EXTRA_A2DP_ADDRESS, address)
                        putExtra(EXTRA_A2DP_STATUS, Json.encodeToString(snapshot))
                    })
                }
            }, IntentFilter(ACTION_QUERY_A2DP_STATUS), Manifest.permission.BLUETOOTH_CONNECT, worker, Context.RECEIVER_EXPORTED)
            receiverRegistered = true
        }.onFailure { Log.w(TAG, "A2DP status receiver unavailable", it) }
    }

    private companion object {
        const val TAG = "OppoPods-A2dp"
        const val SERVICE = "com.android.bluetooth.a2dp.A2dpService"
        const val MAX_ATTEMPTS = 5
        const val VERIFY_DELAY = 1_600L
    }
}
