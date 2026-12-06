package moe.chenxy.oppopods.pods

import android.annotation.SuppressLint
import android.app.StatusBarManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.media.RouteDiscoveryPreference
import android.os.SystemClock
import moe.chenxy.oppopods.hook.Log
import moe.chenxy.oppopods.debug.ModuleLog
import moe.chenxy.oppopods.gesture.GestureCaptureSession
import moe.chenxy.oppopods.gesture.GestureDispatcher
import moe.chenxy.oppopods.gesture.GestureSide
import moe.chenxy.oppopods.gesture.GestureState
import moe.chenxy.oppopods.gesture.GestureStore
import moe.chenxy.oppopods.gesture.GestureType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import moe.chenxy.oppopods.BuildConfig
import moe.chenxy.oppopods.artwork.PodArtworkDownload
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.config.ConnectionPopupPreferences
import moe.chenxy.oppopods.utils.MediaControl
import moe.chenxy.oppopods.utils.SystemApisUtils
import moe.chenxy.oppopods.utils.SystemApisUtils.setIconVisibility
import moe.chenxy.oppopods.utils.miuiStrongToast.MiuiStrongToastUtil
import moe.chenxy.oppopods.utils.miuiStrongToast.MiuiStrongToastUtil.cancelPodsNotificationByMiuiBt
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction
import moe.chenxy.oppopods.utils.miuiStrongToast.data.PodParams
import java.io.IOException
import java.io.InputStream
import android.content.SharedPreferences
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

@SuppressLint("MissingPermission", "StaticFieldLeak")
object RfcommController {
    private const val TAG = "OppoPods-RfcommController"
    private const val AUTO_RECONNECT_DELAY_MS = 120_000L
    private const val APP_UI_ACTIVE_TIMEOUT_MS = 75_000L
    /** How long after a Hi-Res write its bare 0x8403 ACK is still attributed to it. */
    private const val HI_RES_WRITE_WINDOW_MS = 2_000L
    /** Minimum spacing between two single-feature Hi-Res queries. */
    private const val HI_RES_QUERY_MIN_INTERVAL_MS = 300L
    // 通话状态采样间隔（手势模块）：亮屏 2s / 通话中 5s / 灭屏非通话 30s。
    private const val CALL_STATE_POLL_SCREEN_ON_MS = 2_000L
    private const val CALL_STATE_POLL_IN_CALL_MS = 5_000L
    private const val CALL_STATE_POLL_SCREEN_OFF_MS = 30_000L
    private const val SPATIAL_HANDSHAKE_WAIT_MS = 750L

    private class SpatialAudioSession(val socket: BluetoothSocket) {
        val supportsSpatialType = MutableStateFlow<Boolean?>(null)
    }

    // Basic Objects
    @Volatile
    private var socket: BluetoothSocket? = null
    @Volatile
    private var spatialAudioSession: SpatialAudioSession? = null
    @Volatile
    private var socketWithBattery: BluetoothSocket? = null
    @Volatile
    private var calibrationEngine: CalibrationEngine? = null
    @Volatile
    private var findEarbudsController: FindEarbudsController? = null
    private val writeLock = Any()
    private var mContext: Context? = null
    lateinit var mDevice: BluetoothDevice
    private lateinit var mPrefs: SharedPreferences

    private var scanToken: MediaRouter2.ScanToken? = null
    var routes: List<MediaRoute2Info> = listOf()
    private lateinit var mediaRouter: MediaRouter2
    // Accessed on the Bluetooth process's main thread.
    private var wearAudioRestoreRoute: MediaRoute2Info? = null

    // Status
    private var mShowedConnectedToast = false
    private var isConnected = false
    private var lastTempBatt = 0
    lateinit var currentBatteryParams: BatteryParams
    private var currentAnc: Int = 1
    /** -1 = unknown / not in smart mode; otherwise a [NoiseControlMode].ordinal of the
     *  level smart mode is currently auto-applying (light/medium/deep). */
    private var currentSmartAncLevel: Int = -1
    private var currentGameMode: Boolean = false
    private var currentTransparencyVocalEnhancement: Boolean = false
    @Volatile
    private var currentSpatialAudioMode: Int = SpatialAudioMode.OFF
    /** -1 = unknown; otherwise the device protocol index of the selected preset. */
    private var currentEqPreset: Int = -1
    private var currentDeviceEqPresets: List<EqDevicePreset> = emptyList()
    private var currentDualDeviceConnection: Boolean = false
    @Volatile
    private var currentHiRes: Boolean = false
    /** True once the bud itself reported a Hi-Res state for this connection. */
    @Volatile
    private var hiResStateKnown: Boolean = false
    /** Throttle for the single-feature 0x010D Hi-Res query. */
    @Volatile
    private var lastHiResQueryMs: Long = 0L
    /** When the last Hi-Res write left; the bare 0x8403 ACK is matched against this window. */
    @Volatile
    private var lastHiResWriteMs: Long = 0L
    private var autoGameModeEnabled: Boolean = false
    private var gameModeFeatureId: Int = GameModeFeature.MAIN
    private var lastGameModeStatusUpdateMs: Long = 0L
    private var autoGameModeJob: kotlinx.coroutines.Job? = null
    private var lastKnownCaseBattery: Int = 0
    private var lastKnownCaseCharging: Boolean = false
    private var cachedDeviceName: String = ""
    @Volatile
    private var currentProductId: String? = null
    @Volatile
    private var artworkColor: Int? = null
    @Volatile
    private var artworkConnectedAt = 0L
    private var receiverRegistered = false
    private var routeScanStarted = false
    private var appUiActive = false
    private var appUiActiveUntilMs = 0L
    @Volatile
    private var connectionPopupUpdatesUntilMs = 0L

    // ===== 手势模块（从 2.2.90 迁移）=====
    /** GestureStore 镜像到独立的 "oppopods_gestures" remote prefs，不能用 mPrefs 读。 */
    private var mGesturePrefs: SharedPreferences? = null
    private fun gesturePrefs(): SharedPreferences = mGesturePrefs ?: mPrefs

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var gestureEditHeartbeat: kotlinx.coroutines.Job? = null
    private var callStateJob: kotlinx.coroutines.Job? = null

    /** 抓包期间让路：暂停自动重连，把唯一的 RFCOMM 通道留给欢律。 */
    @Volatile
    private var captureYieldActive = false
    @Volatile
    private var melodyYieldUntil = 0L
    private fun melodyYieldActive(): Boolean = SystemClock.elapsedRealtime() < melodyYieldUntil
    private fun yieldActive(): Boolean = captureYieldActive || melodyYieldActive()

    /** 最近一次从耳机读到的原生按键表（0x8108），供手势设置页显示。 */
    @Volatile
    var nativeKeyBindings: List<NativeKeyBinding> = emptyList()

    data class StatusSnapshot(
        val battery: BatteryParams?,
        val anc: Int,
        val transparencyVocalEnhancement: Boolean,
        val address: String?,
        val deviceName: String?,
        val productId: String?,
        val connected: Boolean,
        val connecting: Boolean,
        val reconnectPending: Boolean,
    )

    // RFCOMM jobs
    private var connectionJob: kotlinx.coroutines.Job? = null
    private var reconnectJob: kotlinx.coroutines.Job? = null
    private var readerJob: kotlinx.coroutines.Job? = null
    private val reconnectAttempts = AtomicInteger(0)
    private var reconnectPending = false
    private val OPPO_RFCOMM_UUID: UUID = UUID.fromString("0000079A-D102-11E1-9B23-00025B00A5A5")

    private val broadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(p0: Context?, p1: Intent?) {
            handleUIEvent(p1!!)
        }
    }

    private fun changeUIAncStatus(status: Int) {
        if (status < 1 || status > 8) return
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_ANC_CHANGED) {
            if (::mDevice.isInitialized) this.putExtra("address", mDevice.address)
            this.putExtra("status", status)
        }
        sendExternalPodsStatusBroadcast(OppoPodsAction.ACTION_PODS_ANC_CHANGED) {
            putExtra("status", status)
        }
    }

    private fun changeUIBatteryStatus(status: BatteryParams) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_BATTERY_CHANGED, forConnectionPopup = true) {
            if (::mDevice.isInitialized) this.putExtra("address", mDevice.address)
            this.putExtra("status", status)
            putBatteryExtras(status)
        }
        sendExternalPodsStatusBroadcast(OppoPodsAction.ACTION_PODS_BATTERY_CHANGED) {
            putExtra("status", status)
            putBatteryExtras(status)
        }
    }

    private var currentWearStatus = WearStatus()

    private fun changeUIWearStatus(status: WearStatus) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_WEAR_STATUS_CHANGED) {
            if (::mDevice.isInitialized) this.putExtra("address", mDevice.address)
            putWearStatusExtras(status)
        }
        sendExternalPodsStatusBroadcast(OppoPodsAction.ACTION_PODS_WEAR_STATUS_CHANGED) {
            putWearStatusExtras(status)
        }
    }

    private fun changeUIGameModeStatus(enabled: Boolean) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_GAME_MODE_CHANGED) {
            if (::mDevice.isInitialized) putExtra("address", mDevice.address)
            this.putExtra("enabled", enabled)
        }
        sendExternalPodsStatusBroadcast(OppoPodsAction.ACTION_PODS_GAME_MODE_CHANGED) {
            putExtra("enabled", enabled)
        }
    }

    private fun changeUITransparencyVocalEnhancementStatus(enabled: Boolean) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_TRANSPARENCY_VOCAL_ENHANCEMENT_CHANGED) {
            this.putExtra("enabled", enabled)
        }
        sendExternalPodsStatusBroadcast(OppoPodsAction.ACTION_PODS_TRANSPARENCY_VOCAL_ENHANCEMENT_CHANGED) {
            putExtra("enabled", enabled)
        }
    }

    private fun changeUISpatialAudioStatus(mode: Int) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CHANGED, forConnectionPopup = true) {
            putExtra("mode", mode)
        }
        sendMiLinkStatus(OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CHANGED) {
            putExtra("mode", mode)
        }
    }

    private fun broadcastSpatialAudioCapability() {
        if (!::mDevice.isInitialized) return
        val ctx = mContext ?: return
        val productId = currentProductId
        val model = DeviceModelRegistry.byProductId(ctx, productId)
            ?: DeviceModelRegistry.byDeviceName(ctx, mDevice.name ?: cachedDeviceName)
            ?: return
        sendMiLinkStatus(OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CAPABILITY_CHANGED) {
            putExtra(OppoPodsAction.EXTRA_SUPPORTS_SPATIAL_AUDIO, model.spatialAudioSupported)
            putExtra("product_id", productId)
        }
    }

    private fun sendMiLinkStatus(action: String, fill: Intent.() -> Unit = {}) =
        sendExternalPodsStatusBroadcast(action, listOf("com.milink.service"), fill)

    private fun changeUIEqPreset(presetId: Int) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_EQ_PRESET_CHANGED) {
            this.putExtra("preset", presetId)
            putExtra("preset_ids", currentCapabilities().eqPresets.map { it.id }.toIntArray())
            putExtra("preset_names", currentCapabilities().eqPresets.map { it.name }.toTypedArray())
            putExtra(
                OppoPodsAction.EXTRA_EQ_ENTRIES_JSON,
                Json.encodeToString(ListSerializer(EqDevicePreset.serializer()), currentDeviceEqPresets),
            )
        }
    }

    private fun changeUISmartAncLevel(ordinal: Int) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_SMART_ANC_LEVEL_CHANGED) {
            this.putExtra("ordinal", ordinal)
        }
    }

    private fun changeUIDualDeviceConnectionStatus(enabled: Boolean) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_DUAL_DEVICE_CONNECTION_CHANGED) {
            this.putExtra("enabled", enabled)
        }
    }

    private fun changeUIHiResStatus(enabled: Boolean) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_HI_RES_CHANGED) {
            if (::mDevice.isInitialized) putExtra("address", mDevice.address)
            this.putExtra("enabled", enabled)
        }
    }

    fun handleUIEvent(intent: Intent) {
        when (intent.action) {
            OppoPodsAction.ACTION_PODS_UI_INIT -> {
                markAppUiActive()
                Log.i(TAG, "UI Init")
                changeUIConnectionState(currentConnectionState())
                if (::currentBatteryParams.isInitialized)
                    changeUIBatteryStatus(currentBatteryParams)
                changeUIWearStatus(currentWearStatus)
                changeUIAncStatus(currentAnc)
                changeUISmartAncLevel(currentSmartAncLevel)
                changeUIGameModeStatus(currentGameMode)
                changeUITransparencyVocalEnhancementStatus(currentTransparencyVocalEnhancement)
                changeUISpatialAudioStatus(currentSpatialAudioMode)
                broadcastSpatialAudioCapability()
                changeUIEqPreset(currentEqPreset)
                changeUIDualDeviceConnectionStatus(currentDualDeviceConnection)
                changeUIHiResStatus(currentHiRes)
                if (::mDevice.isInitialized) {
                    broadcastFindEarbudsState(mDevice.address, findEarbudsController?.state ?: FindEarbudsState.IDLE)
                }
                calibrationEngine?.let { broadcastCalibrationState(it.state.value) }
                if (::mDevice.isInitialized && currentConnectionState() == "connected") {
                    sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_CONNECTED) {
                        this.putExtra("address", mDevice.address)
                        this.putExtra("device_name", mDevice.name ?: cachedDeviceName)
                        this.putExtra("product_id", currentProductId)
                        this.putExtra("artwork_color", artworkColor ?: -1)
                    }
                    sendExternalPodsStatusBroadcast(OppoPodsAction.ACTION_PODS_CONNECTED) {
                        putExtra("device_name", mDevice.name ?: cachedDeviceName)
                    }
                }
            }
            OppoPodsAction.ACTION_PODS_UI_CLOSED -> {
                appUiActive = false
                appUiActiveUntilMs = 0L
                Log.i(TAG, "UI Closed")
            }
            OppoPodsAction.ACTION_CALIBRATION_COMMAND -> handleCalibrationCommand(intent)
            OppoPodsAction.ACTION_ANC_SELECT -> {
                val status = intent.getIntExtra("status", 0)
                setANCMode(status)
            }
            OppoPodsAction.ACTION_REFRESH_STATUS -> {
                broadcastSpatialAudioCapability()
                sendMiLinkStatus(OppoPodsAction.ACTION_PODS_SPATIAL_AUDIO_CHANGED) {
                    putExtra("mode", currentSpatialAudioMode)
                }
                queryStatus(immediateReconnect = true)
            }
            OppoPodsAction.ACTION_GAME_MODE_SET -> {
                val enabled = intent.getBooleanExtra("enabled", false)
                setGameMode(enabled)
            }
            OppoPodsAction.ACTION_AUTO_GAME_MODE_CHANGED -> {
                autoGameModeEnabled = intent.getBooleanExtra("enabled", autoGameModeEnabled)
                Log.d(TAG, "Auto game mode synced: $autoGameModeEnabled")
                if (autoGameModeEnabled) scheduleAutoGameModeOnConnect(waitForProductId = currentProductId == null)
                else autoGameModeJob?.cancel()
            }
            OppoPodsAction.ACTION_TRANSPARENCY_VOCAL_ENHANCEMENT_SET -> {
                val enabled = intent.getBooleanExtra("enabled", false)
                setTransparencyVocalEnhancement(enabled)
            }
            OppoPodsAction.ACTION_SPATIAL_AUDIO_SET -> {
                val address = intent.getStringExtra("address")
                if (address != null &&
                    (!::mDevice.isInitialized || !mDevice.address.equals(address, ignoreCase = true))
                ) return
                val mode = intent.getIntExtra("mode", SpatialAudioMode.OFF)
                setSpatialAudioMode(mode)
            }
            OppoPodsAction.ACTION_EQ_PRESET_SET -> {
                val preset = intent.getIntExtra("preset", -1)
                if (preset >= 0) setEqPreset(preset)
            }
            OppoPodsAction.ACTION_EQ_PRESET_SAVE -> {
                saveEqPreset(
                    id = intent.getIntExtra("id", 0),
                    name = intent.getStringExtra("name").orEmpty(),
                    frequencies = intent.getIntegerArrayListExtra("frequencies")?.toList().orEmpty(),
                    gains = intent.getIntegerArrayListExtra("gains")?.toList().orEmpty(),
                    minValue = intent.getIntExtra("min_value", -6),
                    maxValue = intent.getIntExtra("max_value", 6),
                )
            }
            OppoPodsAction.ACTION_EQ_PRESET_DELETE -> {
                val entries = runCatching {
                    Json.decodeFromString(
                        ListSerializer(EqDevicePreset.serializer()),
                        intent.getStringExtra(OppoPodsAction.EXTRA_EQ_ENTRIES_JSON).orEmpty(),
                    )
                }.getOrDefault(emptyList())
                entries.firstOrNull()?.let(::deleteEqPreset)
            }
            OppoPodsAction.ACTION_FIND_EARBUDS_SET -> {
                val address = intent.getStringExtra("address")
                if (::mDevice.isInitialized && mDevice.address.equals(address, ignoreCase = true) &&
                    currentConnectionState() == "connected" && currentCapabilities().findEarbudsSupported
                ) {
                    findEarbudsController?.setRinging(intent.getBooleanExtra("ring", false))
                }
            }
            OppoPodsAction.ACTION_DUAL_DEVICE_CONNECTION_SET -> {
                val enabled = intent.getBooleanExtra("enabled", false)
                setDualDeviceConnection(enabled)
            }
            OppoPodsAction.ACTION_HI_RES_SET -> {
                val enabled = intent.getBooleanExtra("enabled", false)
                setHiRes(enabled)
            }
            OppoPodsAction.ACTION_CYCLE_ANC -> {
                cycleAnc()
            }
            // ===== 手势模块事件（从 2.2.90 迁移）=====
            OppoPodsAction.ACTION_KEY_BINDING_SET -> {
                val side = intent.getIntExtra("side", -1)
                val key = intent.getIntExtra("key", -1)
                val value = intent.getIntExtra("value", -1)
                if (side in 1..2 && key > 0 && value in 0..0xFF) {
                    setKeyBinding(side, key, value)
                } else {
                    ModuleLog.e(mContext, TAG, "按键写入广播参数非法 side=$side key=$key value=$value")
                }
            }
            // 手势页进入时立即向耳机查询按键表（0x0108 → 0x8108）。socket 在本进程，
            // 必须由本进程代发；UI 进程直接调用 queryKeyConfig() 无 socket、静默失效。
            OppoPodsAction.ACTION_KEY_CONFIG_QUERY -> {
                queryKeyConfig()
            }
            OppoPodsAction.ACTION_GESTURE_EDIT_ACTIVE -> {
                // 用户在手势页时像欢律一样保持链路热连接：断开则立刻重连，并每 10s 探活。
                val active = intent.getBooleanExtra("active", false)
                gestureEditHeartbeat?.cancel()
                if (active) {
                    if (socket == null) scheduleReconnect("gesture edit active", immediate = true)
                    gestureEditHeartbeat = scope.launch {
                        while (isActive) {
                            delay(10_000)
                            if (socket != null) sendPacketSafe(Enums.QUERY_STATUS, "gesture edit heartbeat")
                        }
                    }
                }
                ModuleLog.i(mContext, TAG, "手势编辑模式: ${if (active) "开启（链路保活）" else "关闭（恢复正常通讯）"}")
            }
            OppoPodsAction.ACTION_GESTURE_CONFIG_CHANGED -> {
                // 优先用广播携带的 JSON：本进程读不到 App 私有 prefs，远端 prefs 也曾不可靠。
                val json = intent.getStringExtra(GestureStore.EXTRA_CONFIG_JSON)
                val decoded = json?.let { GestureStore.decode(it) }
                if (decoded != null) {
                    GestureDispatcher.reset()
                    ModuleLog.i(
                        mContext, GestureStore.TAG,
                        "手势配置已更新(载荷)：超长按=${decoded.superLongPressEnabled} 共 ${decoded.bindings.size} 条绑定",
                    )
                } else {
                    reloadGestureConfig("手势配置已更新")
                    logGestureStoreState()
                }
            }
            OppoPodsAction.ACTION_GESTURE_CALL_STATE_CHANGED -> {
                GestureDispatcher.setCallActive(intent.getBooleanExtra("active", false))
            }
            OppoPodsAction.ACTION_MELODY_YIELD -> {
                val seconds = intent.getIntExtra("seconds", 30).coerceIn(1, 300)
                melodyYieldUntil = SystemClock.elapsedRealtime() + seconds * 1000L
                if (socket != null) {
                    closeSocketOnly()
                    ModuleLog.i(mContext, TAG, "欢律活动，模块让路 ${seconds}s")
                }
            }
            OppoPodsAction.ACTION_GESTURE_CAPTURE_YIELD -> {
                captureYieldActive = intent.getBooleanExtra(
                    OppoPodsAction.EXTRA_GESTURE_CAPTURE_YIELD_ACTIVE, false,
                )
                ModuleLog.i(
                    mContext, TAG,
                    if (captureYieldActive) "抓包让路已开启：暂停自动重连，把 RFCOMM 通道留给欢律"
                    else "抓包让路已结束：恢复自动重连",
                )
                if (!captureYieldActive && socket == null && connectionJob?.isActive != true) {
                    scheduleReconnect("capture yield ended")
                }
            }
            OppoPodsAction.ACTION_GESTURE_CAPTURE_CHANGED -> {
                // 录入窗口在 UI 进程开，但触控帧在这里解析，标签必须跨进程同步。
                if (intent.getBooleanExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_OPEN, false)) {
                    val gesture = GestureType.fromValue(intent.getStringExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_GESTURE))
                    val side = GestureSide.fromValue(intent.getStringExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_SIDE))
                    val state = GestureState.fromValue(intent.getStringExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_STATE))
                    if (gesture != null) {
                        GestureCaptureSession.begin(mContext, gesture, side, state)
                    } else {
                        ModuleLog.w(mContext, GestureCaptureSession.TAG, "录入开始指令缺少手势参数，已忽略")
                    }
                } else {
                    val session = GestureCaptureSession.finish(mContext)
                    if (session != null) {
                        sendAppStatusBroadcast(OppoPodsAction.ACTION_GESTURE_CAPTURE_REPORT) {
                            putExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_REPORT_TEXT, GestureCaptureSession.render())
                        }
                    }
                }
            }
            OppoPodsAction.ACTION_MODULE_LOG_CLEAR -> {
                ModuleLog.clear(mContext, "remote")
            }
            OppoPodsAction.ACTION_CONFIG_CHANGED -> {
                ConfigManager.refreshFromPrefs(mPrefs)
                if (!ConfigManager.current().autoSwitchAudioOutput) {
                    wearAudioRestoreRoute = null
                }
                Log.d(TAG, "Config synced")
                if (!currentCapabilities().adaptiveSupported && currentAnc == 4) {
                    setANCMode(2)
                }
            }
            OppoPodsAction.ACTION_RFCOMM_LOG_CONNECT -> {
                if (!RfcommLog.isEnabled()) {
                    RfcommLog.setEnabled(true, mContext)
                }
            }
            OppoPodsAction.ACTION_RFCOMM_LOG_DISCONNECT -> {
                RfcommLog.setEnabled(false)
            }
            OppoPodsAction.ACTION_RFCOMM_LOG_CLEAR -> {
                RfcommLog.clear()
            }
            OppoPodsAction.ACTION_RFCOMM_DEBUG_SEND -> {
                val hex = intent.getStringExtra("hex").orEmpty()
                sendDebugHex(hex)
            }
        }
    }

    // ===== 手势模块辅助（从 2.2.90 迁移）=====
    /** 重读 App 写入的手势表；读取失败必须保持现有映射，绝不静默回退出厂绑定。 */
    private fun reloadGestureConfig(reason: String) {
        val loaded = GestureStore.load(gesturePrefs())
        if (loaded == null) {
            GestureStore.current().let { kept ->
                ModuleLog.w(
                    mContext, GestureStore.TAG,
                    "$reason：读取失败，保持现有配置（超长按=${kept.superLongPressEnabled} 共 ${kept.bindings.size} 条绑定）",
                )
            }
            return
        }
        GestureDispatcher.reset()
        ModuleLog.i(
            mContext, GestureStore.TAG,
            "$reason：超长按=${loaded.superLongPressEnabled} 共 ${loaded.bindings.size} 条绑定",
        )
    }

    private fun logGestureStoreState() {
        val loaded = GestureStore.load(gesturePrefs())
        if (loaded == null) {
            ModuleLog.w(mContext, GestureStore.TAG, "蓝牙进程读到的手势配置：无（读取失败/未配置），生效的仍是 dispatcher 内现有表")
            return
        }
        ModuleLog.i(
            mContext, GestureStore.TAG,
            "蓝牙进程读到的手势配置：超长按=${loaded.superLongPressEnabled} 共 ${loaded.bindings.size} 条绑定",
        )
    }

    /**
     * 通话状态采样：把 [android.media.AudioManager.mode] 同步给 [GestureDispatcher]，
     * 亮屏 2s / 通话中 5s / 灭屏非通话 30s，避免旧版全天 43,200 次无谓 IPC。
     */
    private fun startCallStateWatcher() {
        if (callStateJob?.isActive == true) return
        val ctx = mContext ?: return
        val audioManager = ctx.getSystemService(android.media.AudioManager::class.java) ?: return
        val powerManager = ctx.getSystemService(android.os.PowerManager::class.java)
        callStateJob = scope.launch {
            while (isActive) {
                val inCall = runCatching {
                    audioManager.mode == android.media.AudioManager.MODE_IN_CALL ||
                        audioManager.mode == android.media.AudioManager.MODE_IN_COMMUNICATION
                }.getOrDefault(false)
                GestureDispatcher.setCallActive(inCall)
                val interactive = runCatching { powerManager?.isInteractive == true }.getOrDefault(true)
                val interval = when {
                    inCall -> CALL_STATE_POLL_IN_CALL_MS
                    interactive -> CALL_STATE_POLL_SCREEN_ON_MS
                    else -> CALL_STATE_POLL_SCREEN_OFF_MS
                }
                delay(interval)
            }
        }
    }

    private fun stopCallStateWatcher() {
        callStateJob?.cancel()
        callStateJob = null
        GestureDispatcher.setCallActive(false)
    }

    /** 向耳机读取当前原生按键表（0x0108 → 0x8108）。 */
    fun queryKeyConfig() {
        scope.launch { sendPacketSafe(Enums.QUERY_KEY_CONFIG, "key config query") }
    }

    /** 写入单个原生按键绑定到耳机固件（0x0401），带 3 次重试。 */
    fun setKeyBinding(side: Int, key: Int, value: Int) {
        scope.launch {
            var sent = false
            for (attempt in 1..3) {
                var waited = 0
                while (socket == null && waited < 5000) {
                    delay(250)
                    waited += 250
                }
                if (socket == null) {
                    ModuleLog.w(mContext, TAG, "写入尝试 $attempt/3：socket 未就绪，重试")
                    continue
                }
                ModuleLog.i(
                    mContext, TAG,
                    "写入按键绑定(尝试 $attempt/3) side=$side key=0x%04X value=0x%02X".format(key, value),
                )
                try {
                    val s = socket ?: continue
                    s.outputStream.write(Enums.buildSetKeyConfig(side, key, value))
                    s.outputStream.flush()
                    sent = true
                    break
                } catch (e: IOException) {
                    ModuleLog.w(mContext, TAG, "写入尝试 $attempt/3 失败: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
            if (!sent) ModuleLog.e(mContext, TAG, "按键绑定写入失败（3 次均未发送）")
            // 写完后主动回读，UI 靠 0x8108 广播刷新「写入中…」标记。
            if (sent) delay(200)
            queryKeyConfig()
        }
    }

    /** 解码 0x8108 按键表并推给 UI；返回 true 表示该包已被认领。 */
    private fun handleKeyConfigResponse(packet: ByteArray): Boolean {
        val cmd = if (packet.size >= 6) {
            (packet[4].toInt() and 0xFF) or ((packet[5].toInt() and 0xFF) shl 8)
        } else -1
        if (cmd != Cmd.KEY_CONFIG_RESPONSE || packet.size < 9) return false
        val payLen = (packet[7].toInt() and 0xFF) or ((packet[8].toInt() and 0xFF) shl 8)
        val payload = packet.copyOfRange(9, minOf(9 + payLen, packet.size))
        ModuleLog.i(mContext, TAG, "按键配置表(0x8108) payLen=$payLen size=${payload.size}")
        if (payload.size >= 2) {
            val count = payload[1].toInt() and 0xFF
            var off = 2
            val decoded = mutableListOf<NativeKeyBinding>()
            repeat(count) {
                if (off + 4 > payload.size) return@repeat
                val sideByte = payload[off].toInt() and 0xFF
                val key = ((payload[off + 1].toInt() and 0xFF) shl 8) or (payload[off + 2].toInt() and 0xFF)
                val value = payload[off + 3].toInt() and 0xFF
                decoded.add(NativeKeyBinding(sideByte, key, value))
                off += 4
            }
            nativeKeyBindings = decoded
            val records = decoded.joinToString(";") { "${it.side},${it.key},${it.value}" }
            runCatching { mPrefs.edit().putString("native_key_bindings", records).commit() }
            // Ungated 广播：sendAppStatusBroadcast 的 75s 前台窗口会丢掉按键表更新。
            runCatching {
                mContext?.sendBroadcast(
                    Intent(OppoPodsAction.ACTION_NATIVE_KEY_CONFIG)
                        .setPackage(BuildConfig.APPLICATION_ID)
                        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                        .putExtra("records", records),
                )
            }.onFailure { ModuleLog.e(mContext, TAG, "按键表广播失败: ${it.javaClass.simpleName}: ${it.message}") }
            ModuleLog.i(mContext, TAG, "nativeKeyBindings 已更新 size=${decoded.size}")
        }
        return true
    }

    fun currentStatusSnapshot(): StatusSnapshot {
        return StatusSnapshot(
            battery = if (::currentBatteryParams.isInitialized) currentBatteryParams else null,
            anc = currentAnc,
            transparencyVocalEnhancement = currentTransparencyVocalEnhancement,
            address = if (::mDevice.isInitialized) mDevice.address else null,
            deviceName = if (::mDevice.isInitialized) mDevice.name ?: cachedDeviceName else cachedDeviceName.takeIf { it.isNotEmpty() },
            productId = currentProductId,
            connected = isConnected && socket != null,
            connecting = connectionJob?.isActive == true,
            reconnectPending = reconnectPending,
        )
    }

    private fun currentConnectionState(): String = when {
        isConnected && socket != null && socket === socketWithBattery -> "connected"
        connectionJob?.isActive == true || reconnectPending -> "connecting"
        isConnected && socket != null -> "connecting"
        else -> "disconnected"
    }

    private fun changeUIConnectionState(state: String) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_CONNECTION_STATE_CHANGED) {
            if (::mDevice.isInitialized) {
                putExtra("address", mDevice.address)
                putExtra("device_name", mDevice.name ?: cachedDeviceName)
            }
            putExtra("state", state)
        }
    }

    private fun sendAppStatusBroadcast(
        action: String,
        forConnectionPopup: Boolean = false,
        fill: Intent.() -> Unit = {},
    ) {
        val ctx = mContext ?: return
        val popupNeedsUpdates = forConnectionPopup && SystemClock.elapsedRealtime() < connectionPopupUpdatesUntilMs
        if (!isAppUiActive() && !popupNeedsUpdates) return
        Intent(action).apply {
            fill()
            this.`package` = BuildConfig.APPLICATION_ID
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            ctx.sendBroadcast(this)
        }
    }

    private fun isAppUiActive(): Boolean {
        if (!appUiActive) return false
        if (SystemClock.elapsedRealtime() <= appUiActiveUntilMs) return true
        appUiActive = false
        appUiActiveUntilMs = 0L
        Log.d(TAG, "app UI active timeout, stop app status broadcasts")
        return false
    }

    private fun markAppUiActive() {
        appUiActive = true
        appUiActiveUntilMs = SystemClock.elapsedRealtime() + APP_UI_ACTIVE_TIMEOUT_MS
    }


    fun miuiRefreshPayload(battery: BatteryParams?, anc: Int, transparencyVocalEnhancement: Boolean = false): String {
        val values = MutableList(16) { "" }
        values[0] = miuiBatteryValue(battery?.left)
        values[1] = miuiBatteryValue(battery?.right)
        values[2] = miuiBatteryValue(battery?.case)
        values[7] = miuiAncLevel(anc, transparencyVocalEnhancement)
        values[8] = "true"
        values[11] = "00"
        values[13] = "00"
        values[14] = "00"
        return values.joinToString(",")
    }

    private fun miuiBatteryValue(params: PodParams?): String {
        if (params?.isConnected != true) return "255"
        val value = params.battery.coerceIn(0, 100)
        return (if (params.isCharging) value or 128 else value).toString()
    }

    private fun miuiAncLevel(anc: Int, transparencyVocalEnhancement: Boolean): String {
        // MIUI level codes are not ordered like OPPO payloads:
        // 0103=Smart, 0101=Light, 0100=Medium, 0102=Deep, 0201=Transparency vocal enhancement.
        return when (anc) {
            5 -> "0103"
            6 -> "0101"
            7 -> "0100"
            8 -> "0102"
            3 -> if (transparencyVocalEnhancement) "0201" else "0200"
            else -> "0000"
        }
    }

    @OptIn(ExperimentalStdlibApi::class)
    fun handleBatteryChanged(result: BatteryParser.BatteryResult) {
        val left = PodParams(
            result.left?.level ?: 0,
            result.left?.isCharging == true,
            result.left != null,
            0
        )
        val right = PodParams(
            result.right?.level ?: 0,
            result.right?.isCharging == true,
            result.right != null,
            0
        )
        // 真机核实：耳机出盒时固件仍上报盒字段但电量为 0，而非省略该字段。
        // 只有电量>0 或在充电才视为有效盒数据；0 值不覆盖记忆。
        val validCase = result.case?.takeIf { it.level > 0 || it.isCharging }
        val case = if (validCase != null) {
            lastKnownCaseBattery = validCase.level
            lastKnownCaseCharging = validCase.isCharging
            // 盒电量只能经入盒耳机上报。按需求：出盒后记住出盒瞬间的盒电量并一直显示，
            // 不考虑盒子待机消耗。注意 prefs 是 LSPosed remote prefs（实测仅可靠支持
            // String/Boolean），因此盒电量以 String 存储；失败打日志而非静默吞掉。
            runCatching {
                mPrefs.edit()
                    .putString("last_case_battery", validCase.level.toString())
                    .putBoolean("last_case_charging", validCase.isCharging)
                    .apply()
            }.onFailure { Log.w(TAG, "persist last case battery failed", it) }
            PodParams(
                validCase.level,
                validCase.isCharging,
                true,
                0
            )
        } else {
            // 耳机出盒后：回退到记忆值并标记为可显示，无任何记忆（值<=0）时 UI 显示 "-"。
            PodParams(
                lastKnownCaseBattery,
                lastKnownCaseCharging,
                lastKnownCaseBattery > 0,
                0
            )
        }

        Log.v(TAG, "batt left ${left.battery} right ${right.battery} case ${case.battery}")

        val shouldShowToast = !mShowedConnectedToast
        if (shouldShowToast) {
            // Wait until at least one connected ear has valid battery data
            val hasValidData = (left.isConnected && left.battery > 0) ||
                    (right.isConnected && right.battery > 0)
            if (!hasValidData) return
        }

        val batteryParams = BatteryParams(left, right, case)
        currentBatteryParams = batteryParams

        val activeSocket = socket
        if (activeSocket != null && socketWithBattery !== activeSocket) {
            socketWithBattery = activeSocket
            changeUIConnectionState("connected")
            sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_CONNECTED) {
                putExtra("address", mDevice.address)
                putExtra("device_name", mDevice.name ?: cachedDeviceName)
                putExtra("product_id", currentProductId)
                putExtra("artwork_color", artworkColor ?: -1)
            }
        }
        if (shouldShowToast) {
            sendExternalPodsStatusBroadcast(OppoPodsAction.ACTION_PODS_CONNECTED) {
                putExtra("device_name", mDevice.name ?: cachedDeviceName)
                putExtra("product_id", currentProductId)
            }
            showConnectionPopup(batteryParams)
            if (shouldShowIsland(ConfigManager.ISLAND_SHOW_TIMING_CONNECTED)) {
                MiuiStrongToastUtil.showPodsBatteryToastByMiuiBt(mContext!!, batteryParams, mDevice)
            }
            mShowedConnectedToast = true
        }
        MiuiStrongToastUtil.showPodsNotificationByMiuiBt(mContext!!, batteryParams, mDevice)
        changeUIBatteryStatus(batteryParams)

        lastTempBatt = if (left.isConnected && right.isConnected)
            minOf(left.battery, right.battery)
        else if (left.isConnected)
            left.battery
        else if (right.isConnected)
            right.battery
        else SystemApisUtils.BATTERY_LEVEL_UNKNOWN

        setRegularBatteryLevel(lastTempBatt)
    }

    private val routeCallback = object : MediaRouter2.RouteCallback() {
        override fun onRoutesUpdated(routes: List<MediaRoute2Info>) {
            Log.v(TAG, "routes updated: $routes")
            this@RfcommController.routes = routes
        }
    }

    private fun startRoutesScan() {
        if (routeScanStarted) return
        val executor = Executor { p0 ->
            CoroutineScope(Dispatchers.IO).launch { p0?.run() }
        }
        val preferredFeature = listOf(MediaRoute2Info.FEATURE_LIVE_AUDIO, MediaRoute2Info.FEATURE_LIVE_VIDEO)
        mediaRouter.registerRouteCallback(executor, routeCallback, RouteDiscoveryPreference.Builder(preferredFeature, true).build())
        scanToken = mediaRouter.requestScan(MediaRouter2.ScanRequest.Builder().build())
        routeScanStarted = true
    }

    private fun stopRoutesScan() {
        scanToken?.let { mediaRouter.cancelScanRequest(it) }
        if (routeScanStarted) {
            mediaRouter.unregisterRouteCallback(routeCallback)
            routeScanStarted = false
        }
    }

    private fun updateWearAudioOutput(previous: WearStatus, current: WearStatus) {
        if (!ConfigManager.current().autoSwitchAudioOutput) return
        val wearing = current.left == WearState.WEARING || current.right == WearState.WEARING
        val previouslyWearing = previous.left == WearState.WEARING || previous.right == WearState.WEARING
        val bothOut = current.left != null && current.right != null && !wearing
        val previouslyBothOut = previous.left != null && previous.right != null && !previouslyWearing
        if (!(wearing && !previouslyWearing) && !(bothOut && !previouslyBothOut)) return

        val context = mContext ?: return
        val activeSocket = socket ?: return
        context.mainExecutor.execute {
            if (socket !== activeSocket || !ConfigManager.current().autoSwitchAudioOutput) return@execute
            runCatching {
                val controller = mediaRouter.systemController
                val selected = controller.selectedRoutes.singleOrNull() ?: return@execute
                val systemRoutes = (controller.transferableRoutes + mediaRouter.routes)
                    .filter { it.isSystemRoute }
                    .distinctBy { it.id }
                if (wearing) {
                    val original = wearAudioRestoreRoute ?: return@execute
                    // Respect manual transfers to another output while the earbuds are out.
                    if (selected.type == MediaRoute2Info.TYPE_BUILTIN_SPEAKER || selected.id == original.id) {
                        val headset = systemRoutes.firstOrNull { it.id == original.id }
                            ?: findWearHeadsetRoute(systemRoutes)
                            ?: return@execute
                        mediaRouter.transferTo(headset)
                    }
                    wearAudioRestoreRoute = null
                } else {
                    val headset = findWearHeadsetRoute(systemRoutes + selected) ?: return@execute
                    if (selected.id != headset.id) return@execute
                    val speaker = systemRoutes.firstOrNull { it.type == MediaRoute2Info.TYPE_BUILTIN_SPEAKER }
                        ?: return@execute
                    mediaRouter.transferTo(speaker)
                    wearAudioRestoreRoute = headset
                }
            }.onFailure { Log.w(TAG, "Unable to switch media output for wear status: ${it.message}") }
        }
    }

    private fun findWearHeadsetRoute(routes: List<MediaRoute2Info>): MediaRoute2Info? {
        val headsetRoutes = routes.filter {
            it.isSystemRoute && it.type in setOf(
                MediaRoute2Info.TYPE_BLUETOOTH_A2DP,
                MediaRoute2Info.TYPE_BLE_HEADSET,
                MediaRoute2Info.TYPE_HEARING_AID,
            )
        }.distinctBy { it.id }
        val byAddress = headsetRoutes.firstOrNull { route ->
            val address = runCatching { callMethod(route, "getAddress") as? String }.getOrNull()
            address.equals(mDevice.address, ignoreCase = true)
        }
        if (byAddress != null) return byAddress
        // A grouped LE Audio route can use a different address than the RFCOMM device.
        val names = listOfNotNull(mDevice.alias, mDevice.name).filter { it.isNotBlank() }
        return headsetRoutes.singleOrNull { it.name.toString() in names }
    }

    private fun createRfcommSocket(device: BluetoothDevice): BluetoothSocket {
        return device.createRfcommSocketToServiceRecord(OPPO_RFCOMM_UUID)
    }

    fun isTrackingPod(device: BluetoothDevice? = null): Boolean =
        isConnected && (device == null || (::mDevice.isInitialized && mDevice.address == device.address))

    fun connectPod(
        context: Context,
        device: BluetoothDevice,
        prefs: SharedPreferences,
        appRequested: Boolean = false,
        gesturePrefs: SharedPreferences? = null,
    ) {
        connectionJob?.cancel()
        reconnectJob?.cancel()
        readerJob?.cancel()
        closeSocketOnly()
        if (!::mDevice.isInitialized || mDevice.address != device.address) {
            currentSpatialAudioMode = SpatialAudioMode.OFF
        }
        mContext = context
        mDevice = device
        mPrefs = prefs
        wearAudioRestoreRoute = null
        currentWearStatus = WearStatus()
        cachedDeviceName = device.name ?: ""
        mShowedConnectedToast = false
        currentBatteryParams = BatteryParams()
        // 盒电量记忆跨连接保留：优先用内存值（断连不清零），仅当 prefs 里有有效记录(>0)
        // 才覆盖——防止 remote prefs 读取失败时用 0 抹掉内存中的正确记忆。
        runCatching {
            val saved = prefs.getString("last_case_battery", null)?.toIntOrNull() ?: 0
            if (saved > 0) {
                lastKnownCaseBattery = saved
                lastKnownCaseCharging = prefs.getBoolean("last_case_charging", false)
            }
        }.onFailure { Log.w(TAG, "restore last case battery failed", it) }
        currentProductId = null
        artworkColor = null
        artworkConnectedAt = System.currentTimeMillis()
        gameModeFeatureId = currentCapabilities().gameModeFeatureId
        if (appRequested) {
            markAppUiActive()
        }
        mGesturePrefs = gesturePrefs
        ConfigManager.refreshFromPrefs(mPrefs)
        reloadGestureConfig("连接建立")
        startCallStateWatcher()
        autoGameModeEnabled = ConfigManager.autoGameMode()
        Log.d(TAG, "Adaptive support initial: ${currentCapabilities().adaptiveSupported}")
        Log.d(TAG, "Auto game mode initial: $autoGameModeEnabled")
        Log.d(TAG, "RFCOMM UUID initial: $OPPO_RFCOMM_UUID")

        if (!receiverRegistered) {
            context.registerReceiver(broadcastReceiver, IntentFilter().apply {
                this.addAction(OppoPodsAction.ACTION_ANC_SELECT)
                this.addAction(OppoPodsAction.ACTION_CALIBRATION_COMMAND)
                this.addAction(OppoPodsAction.ACTION_PODS_UI_INIT)
                this.addAction(OppoPodsAction.ACTION_PODS_UI_CLOSED)
                this.addAction(OppoPodsAction.ACTION_REFRESH_STATUS)
                this.addAction(OppoPodsAction.ACTION_GAME_MODE_SET)
                this.addAction(OppoPodsAction.ACTION_AUTO_GAME_MODE_CHANGED)
                this.addAction(OppoPodsAction.ACTION_TRANSPARENCY_VOCAL_ENHANCEMENT_SET)
                this.addAction(OppoPodsAction.ACTION_SPATIAL_AUDIO_SET)
                this.addAction(OppoPodsAction.ACTION_EQ_PRESET_SET)
                this.addAction(OppoPodsAction.ACTION_EQ_PRESET_SAVE)
                this.addAction(OppoPodsAction.ACTION_EQ_PRESET_DELETE)
                this.addAction(OppoPodsAction.ACTION_DUAL_DEVICE_CONNECTION_SET)
                this.addAction(OppoPodsAction.ACTION_FIND_EARBUDS_SET)
                this.addAction(OppoPodsAction.ACTION_HI_RES_SET)
                this.addAction(OppoPodsAction.ACTION_CYCLE_ANC)
                this.addAction(OppoPodsAction.ACTION_KEY_BINDING_SET)
                this.addAction(OppoPodsAction.ACTION_KEY_CONFIG_QUERY)
                this.addAction(OppoPodsAction.ACTION_GESTURE_EDIT_ACTIVE)
                this.addAction(OppoPodsAction.ACTION_GESTURE_CONFIG_CHANGED)
                this.addAction(OppoPodsAction.ACTION_GESTURE_CALL_STATE_CHANGED)
                this.addAction(OppoPodsAction.ACTION_GESTURE_CAPTURE_CHANGED)
                this.addAction(OppoPodsAction.ACTION_GESTURE_CAPTURE_YIELD)
                this.addAction(OppoPodsAction.ACTION_MELODY_YIELD)
                this.addAction(OppoPodsAction.ACTION_MODULE_LOG_CLEAR)
                this.addAction(OppoPodsAction.ACTION_CONFIG_CHANGED)
                this.addAction(OppoPodsAction.ACTION_RFCOMM_LOG_CONNECT)
                this.addAction(OppoPodsAction.ACTION_RFCOMM_LOG_DISCONNECT)
                this.addAction(OppoPodsAction.ACTION_RFCOMM_LOG_CLEAR)
                this.addAction(OppoPodsAction.ACTION_RFCOMM_DEBUG_SEND)
            }, Context.RECEIVER_EXPORTED)
            receiverRegistered = true
        }

        MediaControl.mContext = mContext
        mediaRouter = MediaRouter2.getInstance(mContext!!)
        startRoutesScan()

        isConnected = true
        broadcastSpatialAudioCapability()
        changeUIConnectionState("connecting")

        connectRfcomm(initialDelayMs = 500L)

    }

    private fun showConnectionPopup(battery: BatteryParams) {
        val context = mContext ?: return
        if (!ConnectionPopupPreferences.shouldShow(mPrefs, context.resources.configuration)) return
        val eventTime = SystemClock.elapsedRealtime()
        connectionPopupUpdatesUntilMs = eventTime + 12_000L
        val request = Intent(OppoPodsAction.ACTION_PODS_CONNECTION_POPUP).apply {
            putExtra(OppoPodsAction.EXTRA_CONNECTION_POPUP_EVENT_TIME, eventTime)
            putExtra("address", mDevice.address)
            putExtra("device_name", mDevice.name ?: cachedDeviceName)
            putExtra("product_id", currentProductId)
            putExtra("artwork_color", artworkColor ?: -1)
            putExtra("status", battery)
        }
        runCatching {
            context.startActivity(Intent(request).apply {
                setClassName(BuildConfig.APPLICATION_ID, "moe.chenxy.oppopods.ui.popup.ConnectionPopupActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure { Log.w(TAG, "Could not launch connection popup from Bluetooth", it) }
        // Some ROMs silently block the background Activity launch. The receiver can use the app's own overlay grant.
        runCatching {
            context.sendBroadcast(Intent(request).apply {
                setClassName(BuildConfig.APPLICATION_ID, "moe.chenxy.oppopods.ui.popup.ConnectionPopupReceiver")
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            })
        }.onFailure { Log.w(TAG, "Could not deliver connection popup request", it) }
    }

    private fun sendExternalPodsStatusBroadcast(
        action: String,
        targetPackages: List<String> = listOf("com.milink.service", "com.xiaomi.bluetooth", "com.android.settings"),
        fill: Intent.() -> Unit = {},
    ) {
        val ctx = mContext ?: return
        targetPackages.forEach { targetPackage ->
            Intent(action).apply {
                if (::mDevice.isInitialized) {
                    putExtra("address", mDevice.address)
                    putExtra("device_name", mDevice.name ?: cachedDeviceName)
                }
                fill()
                setPackage(targetPackage)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                ctx.sendBroadcast(this)
            }
        }
    }

    private fun Intent.putBatteryExtras(status: BatteryParams) {
        putExtra("left_battery", status.left?.battery ?: 0)
        putExtra("left_charging", status.left?.isCharging == true)
        putExtra("left_connected", status.left?.isConnected == true)
        putExtra("right_battery", status.right?.battery ?: 0)
        putExtra("right_charging", status.right?.isCharging == true)
        putExtra("right_connected", status.right?.isConnected == true)
        putExtra("case_battery", status.case?.battery ?: 0)
        putExtra("case_charging", status.case?.isCharging == true)
        putExtra("case_connected", status.case?.isConnected == true)
    }

    private fun Intent.putWearStatusExtras(status: WearStatus) {
        putExtra("left_wear_status", status.left?.value ?: -1)
        putExtra("right_wear_status", status.right?.value ?: -1)
        putExtra("case_wear_status", status.case?.value ?: -1)
    }

    private fun mergeWearStatus(current: WearStatus, update: WearStatus): WearStatus {
        return WearStatus(
            left = update.left ?: current.left,
            right = update.right ?: current.right,
            case = update.case ?: current.case
        )
    }

    private fun showIslandForWearStatusChange(previous: WearStatus, current: WearStatus) {
        if (!::currentBatteryParams.isInitialized) return
        val changedTimings = setOfNotNull(
            islandShowTimingForChange(previous.left, current.left),
            islandShowTimingForChange(previous.right, current.right),
            islandShowTimingForChange(previous.case, current.case),
        )
        if (changedTimings.any { shouldShowIsland(it) }) {
            MiuiStrongToastUtil.showPodsBatteryToastByMiuiBt(mContext ?: return, currentBatteryParams)
        }
    }

    private fun shouldShowIsland(timing: Int): Boolean {
        return when (ConfigManager.islandMode()) {
            ConfigManager.ISLAND_MODE_OFFICIAL -> timing == ConfigManager.ISLAND_SHOW_TIMING_CONNECTED
            ConfigManager.ISLAND_MODE_MODULE -> timing in ConfigManager.islandShowTimings()
            else -> false
        }
    }

    private fun islandShowTimingForChange(previous: WearState?, current: WearState?): Int? {
        if (previous == current) return null
        return when (current) {
            WearState.WEARING -> ConfigManager.ISLAND_SHOW_TIMING_WEARING
            WearState.REMOVED -> ConfigManager.ISLAND_SHOW_TIMING_REMOVED
            WearState.IN_CASE -> ConfigManager.ISLAND_SHOW_TIMING_IN_CASE
            else -> null
        }
    }

    private fun connectRfcomm(initialDelayMs: Long = 0L) {
        connectionJob?.cancel()
        connectionJob = CoroutineScope(Dispatchers.IO).launch {
            if (initialDelayMs > 0) delay(initialDelayMs)
            if (!isConnected || !::mDevice.isInitialized) return@launch
            closeSocketOnly()
            try {
                val device = mDevice
                val newSocket = createRfcommSocket(device)
                try {
                    newSocket.connect()
                    ensureActive()
                } catch (failure: Exception) {
                    runCatching { newSocket.close() }
                    throw failure
                }
                val session = SpatialAudioSession(newSocket)
                spatialAudioSession = session
                socket = newSocket
                val address = device.address
                val connectedAt = artworkConnectedAt
                val engine = CalibrationEngine(
                    sender = { packet -> sendCalibrationPacket(newSocket, packet) },
                    capabilityProvider = { currentCapabilities().calibration },
                    onStateChanged = { state ->
                        if (socket === newSocket) broadcastCalibrationState(state, address)
                    },
                )
                val finder = FindEarbudsController(
                    send = { packet -> writePacket(newSocket, packet) },
                    onStateChanged = { state, failed ->
                        if (socket === newSocket) broadcastFindEarbudsState(address, state, failed)
                    },
                )
                findEarbudsController = finder
                calibrationEngine = engine
                broadcastCalibrationState(engine.state.value, address)
                reconnectAttempts.set(0)
                reconnectPending = false
                Log.d(TAG, "RFCOMM connected! uuid=$OPPO_RFCOMM_UUID")
                RfcommLog.i(mContext, TAG, "connected uuid=$OPPO_RFCOMM_UUID")
                changeUIConnectionState("connecting")

                startPacketReader(session, engine, finder)

                delay(300)
                sendPacketSafe(OppoPackets.buildHandshake(), expectedSocket = newSocket)
                delay(50)
                sendPacketSafe(OppoPackets.buildQueryProductId(), "product id query")
                delay(50)
                sendPacketSafe(OppoPackets.buildQueryArtworkColor())
                delay(50)
                // Ask the bud which notifications it can push; we subscribe to the
                // advertised list (minus 0xFx debug channels) in handleOppoPacket.
                sendPacketSafe(Enums.QUERY_NOTIFICATION_SUPPORT)
                delay(50)
                queryKeyConfig()
                sendStatusQueryPackets(immediateReconnect = false)

                scheduleAutoGameModeOnConnect(waitForProductId = true)
                delay(1_200)
                val context = mContext
                if (socket === newSocket && context != null) {
                    PodArtworkDownload.onEarbudsConnected(
                        context = context,
                        address = address,
                        name = cachedDeviceName,
                        reportedProductId = currentProductId,
                        color = artworkColor,
                        connectedAt = connectedAt,
                    )
                }
            } catch (e: IOException) {
                Log.e(TAG, "RFCOMM connect failed", e)
                changeUIConnectionState("error")
                scheduleReconnect("connect failed")
            }
        }
    }

    private fun scheduleReconnect(reason: String, immediate: Boolean = false) {
        if (!isConnected || !::mDevice.isInitialized || mContext == null) return
        RfcommLog.w(mContext, TAG, "schedule reconnect reason=$reason immediate=$immediate")
        closeSocketOnly()
        reconnectPending = true
        if (immediate) {
            if (connectionJob?.isActive == true) {
                Log.d(TAG, "immediate RFCOMM reconnect skipped: connecting reason=$reason")
                return
            }
            Log.d(TAG, "immediate RFCOMM reconnect reason=$reason")
            reconnectJob?.cancel()
            reconnectJob = null
            reconnectPending = false
            connectRfcomm()
            return
        }
        if (reconnectJob?.isActive == true) {
            Log.d(TAG, "RFCOMM reconnect already scheduled reason=$reason")
            return
        }
        val attempt = reconnectAttempts.incrementAndGet()
        Log.d(TAG, "schedule RFCOMM reconnect reason=$reason attempt=$attempt delay=${AUTO_RECONNECT_DELAY_MS}ms")
        reconnectJob = CoroutineScope(Dispatchers.IO).launch {
            delay(AUTO_RECONNECT_DELAY_MS)
            reconnectJob = null
            reconnectPending = false
            if (yieldActive()) {
                reconnectPending = true
                ModuleLog.w(mContext, TAG, "重连延迟到点但让路中（抓包/欢律），暂缓连接")
                return@launch
            }
            connectRfcomm()
        }
    }

    private fun reconnectNowForRequest(reason: String) {
        if (socket != null && !reconnectPending) return
        scheduleReconnect(reason, immediate = true)
    }

    private fun closeSocketOnly() {
        readerJob?.cancel()
        readerJob = null
        val previousSocket = socket
        socket = null
        spatialAudioSession = null
        socketWithBattery = null
        findEarbudsController?.close()
        findEarbudsController = null
        calibrationEngine?.let { engine ->
            calibrationEngine = null
            engine.dispose()
            broadcastCalibrationState(null)
        }
        try {
            previousSocket?.close()
        } catch (_: IOException) {}
    }

    private fun startPacketReader(
        session: SpatialAudioSession,
        engine: CalibrationEngine,
        finder: FindEarbudsController,
    ) {
        val activeSocket = session.socket
        readerJob?.cancel()
        readerJob = CoroutineScope(Dispatchers.IO).launch {
            val buffer = ByteArray(1024)
            val framer = OppoPacketFramer()
            try {
                val inputStream = activeSocket.inputStream
                while (isConnected && socket === activeSocket) {
                    val bytesRead = inputStream.read(buffer)
                    if (bytesRead > 0) {
                        for (packet in framer.append(buffer, bytesRead)) {
                            if (socket !== activeSocket) break
                            RfcommLog.d(mContext, "RFCOMM/RX", packet.toHexString(HexFormat.UpperCase))
                            ModuleLog.d(mContext, "OppoPods-AT", "RX ${packet.size}B ${packet.toHexString(HexFormat.UpperCase)}")
                            finder.onPacket(packet)
                            engine.onPacket(packet)
                            if (CalibrationProtocol.isCalibrationEvent(packet)) continue
                            // The existing parsers read the command and payload at fixed offsets.
                            val legacyPacket = if (packet[1].toInt() and 0x80 == 0) packet
                                else byteArrayOf(packet[0], 0) + packet.copyOfRange(3, packet.size)
                            handleOppoPacket(legacyPacket, session, finder)
                        }
                    } else if (bytesRead == -1) {
                        Log.d(TAG, "RFCOMM stream ended")
                        RfcommLog.w(mContext, TAG, "stream ended")
                        if (socket === activeSocket) scheduleReconnect("stream ended")
                        break
                    }
                }
            } catch (e: IOException) {
                if (isConnected && socket === activeSocket) {
                    Log.e(TAG, "RFCOMM read error", e)
                    RfcommLog.e(mContext, TAG, "read error: ${e.message.orEmpty()}")
                    scheduleReconnect("read error")
                }
            }
        }
    }

    @OptIn(ExperimentalStdlibApi::class)
    private fun handleOppoPacket(packet: ByteArray, session: SpatialAudioSession, finder: FindEarbudsController) {
        Log.v(TAG, "Received: ${packet.toHexString(HexFormat.UpperCase)}")

        // 触控帧复用 0x0204 + 0xF1 标记，必须在 SmartAncLevelParser 之前认领。
        if (GestureDispatcher.handle(mContext, gesturePrefs(), packet)) return
        // 原生按键表回读（0x8108）
        if (handleKeyConfigResponse(packet)) return
        RemoteCapabilityParser.supportsHeadsetSpatialType(packet)?.let { supported ->
            session.supportsSpatialType.value = supported
            Log.d(TAG, "Remote spatial type protocol supported=$supported")
            if (supported) {
                sendPacketSafe(OppoPackets.buildQueryHeadsetSpatialType(), expectedSocket = session.socket)
            }
            return
        }

        ProductIdParser.parse(packet)?.let { productId ->
            currentProductId = productId
            broadcastSpatialAudioCapability()
            val model = mContext?.let { DeviceModelRegistry.byProductId(it, productId) }
            gameModeFeatureId = currentCapabilities().gameModeFeatureId
            Log.d(TAG, "Product id received: $productId, model=${model?.modelName ?: "unknown"}")
            scheduleAutoGameModeOnConnect(waitForProductId = false)
            // The connect-time status query may have gone out before the product id was known
            // (and so skipped the Hi-Res query); fetch it once now that we know the model.
            if (currentCapabilities().hiResSupported && !hiResStateKnown) {
                CoroutineScope(Dispatchers.IO).launch {
                    delay(400)
                    queryHiRes(force = false)
                }
            }
            if (::mDevice.isInitialized && isConnected) {
                sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_CONNECTED, forConnectionPopup = true) {
                    putExtra("address", mDevice.address)
                    putExtra("device_name", mDevice.name ?: cachedDeviceName)
                    putExtra("product_id", productId)
                    putExtra("artwork_color", artworkColor ?: -1)
                }
                sendExternalPodsStatusBroadcast(OppoPodsAction.ACTION_PODS_CONNECTED) {
                    putExtra("device_name", mDevice.name ?: cachedDeviceName)
                    putExtra("product_id", productId)
                }
            }
            return
        }

        ArtworkColorParser.parse(packet)?.let { color ->
            val changed = artworkColor != color
            artworkColor = color
            if (::mDevice.isInitialized) {
                val address = mDevice.address
                sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_ARTWORK_COLOR, forConnectionPopup = true) {
                    putExtra("address", address)
                    putExtra("artwork_color", color)
                }
                val productId = currentProductId
                if (changed && isConnected && productId != null) {
                    mContext?.let { context ->
                        PodArtworkDownload.onEarbudsConnected(
                            context, address, cachedDeviceName, productId, color, artworkConnectedAt,
                        )
                    }
                }
            }
            return
        }

        // Subscribe handshake: the bud replies to QUERY_NOTIFICATION_SUPPORT with the
        // notification IDs it can push. Subscribe to all of them except the 0xFx debug
        // channels (f1/f2/f3 push high-rate diagnostic frames that only add latency);
        // id 0x03 in this list carries the smart-mode current-strength notify.
        NotificationSupportParser.parse(packet)?.let { ids ->
            val wanted = ids.filter { (it.toInt() and 0xFF) < 0xF0 }.toByteArray()
            Log.d(TAG, "Notification ids advertised=${ids.toHexString(HexFormat.UpperCase)} subscribing=${wanted.toHexString(HexFormat.UpperCase)}")
            CoroutineScope(Dispatchers.IO).launch {
                sendPacketSafe(Enums.registerMultiNotification(wanted))
            }
            return
        }

        // Smart-mode current noise-reduction level (cmd 0x0204 type 03 key 04).
        val smartLevel = SmartAncLevelParser.parse(packet)
        if (smartLevel != null) {
            Log.d(TAG, "Smart ANC current level: $smartLevel")
            val ord = smartLevel.ordinal
            if (ord != currentSmartAncLevel) {
                currentSmartAncLevel = ord
                changeUISmartAncLevel(ord)
            }
            return
        }

        // Try parse as battery response (query response, Cmd=0x8106)
        val batteryResult = BatteryParser.parse(packet)
        if (batteryResult != null) {
            handleBatteryChanged(batteryResult)
            return
        }

        // Try parse as active battery report (unsolicited, Cmd=0x0204, type=0x01)
        val activeResult = BatteryParser.parseActiveReport(packet)
        if (activeResult != null) {
            handleBatteryChanged(activeResult)
            return
        }

        val wearResult = WearStatusParser.parse(packet)
        if (wearResult != null) {
            Log.d(TAG, "Wear status received: $wearResult")
            val previousWearStatus = currentWearStatus
            currentWearStatus = mergeWearStatus(currentWearStatus, wearResult)
            finder.onWearStatus(currentWearStatus)
            updateWearAudioOutput(previousWearStatus, currentWearStatus)
            changeUIWearStatus(currentWearStatus)
            showIslandForWearStatusChange(previousWearStatus, currentWearStatus)
            return
        }

        val spatialAudioResult = SpatialAudioParser.parseMode(packet)
        if (spatialAudioResult != null) {
            Log.i(TAG, "Spatial audio mode received: $spatialAudioResult")
            currentSpatialAudioMode = spatialAudioResult
            changeUISpatialAudioStatus(spatialAudioResult)
            return
        }

        val spatialAudioSetStatus = SpatialAudioParser.parseSetResponseStatus(packet)
        if (spatialAudioSetStatus != null) {
            Log.i(TAG, "Spatial audio set response: packet=${packet.toHexString(HexFormat.UpperCase)}, status=$spatialAudioSetStatus")
            if (session.supportsSpatialType.value == true) {
                sendPacketSafe(OppoPackets.buildQueryHeadsetSpatialType(), expectedSocket = session.socket)
            }
            return
        }

        val spatialSoundSwitchEnabled = SpatialAudioParser.parseSpatialSoundSwitchSetResponse(packet)
        if (spatialSoundSwitchEnabled != null) {
            Log.i(TAG, "Spatial sound switch response: packet=${packet.toHexString(HexFormat.UpperCase)}, enabled=$spatialSoundSwitchEnabled")
            applyLegacySpatialSound(session, spatialSoundSwitchEnabled)
            return
        }

        // EQ preset (handles both 0x0504 push notify and 0x810F query response)
        val eqPresetResult = EqPresetParser.parse(packet)
        if (eqPresetResult != null) {
            Log.d(TAG, "EQ preset received: $eqPresetResult")
            currentEqPreset = eqPresetResult
            changeUIEqPreset(eqPresetResult)
            return
        }

        EqDetailsParser.parseAll(packet)?.let { entries ->
            currentDeviceEqPresets = entries
            entries.firstOrNull { it.selected }?.let { currentEqPreset = it.id }
            changeUIEqPreset(currentEqPreset)
            return
        }

        // Try parse as ANC mode response
        val ancResult = AncModeParser.parse(packet, currentCapabilities().ancImplementation)
        if (ancResult != null) {
            Log.d(TAG, "ANC mode received: $ancResult")
            currentAnc = when (ancResult) {
                NoiseControlMode.OFF -> 1
                NoiseControlMode.NOISE_CANCELLATION -> 2
                NoiseControlMode.NOISE_CANCELLATION_SMART -> 5
                NoiseControlMode.NOISE_CANCELLATION_LIGHT -> 6
                NoiseControlMode.NOISE_CANCELLATION_MEDIUM -> 7
                NoiseControlMode.NOISE_CANCELLATION_DEEP -> 8
                NoiseControlMode.TRANSPARENCY -> 3
                NoiseControlMode.ADAPTIVE -> 4
            }
            changeUIAncStatus(currentAnc)

            val transparencyVocalEnhancementResult = TransparencyVocalEnhancementParser.parse(packet)
            if (transparencyVocalEnhancementResult != null) {
                Log.d(TAG, "Transparency vocal enhancement received: $transparencyVocalEnhancementResult")
                currentTransparencyVocalEnhancement = transparencyVocalEnhancementResult
                changeUITransparencyVocalEnhancementStatus(transparencyVocalEnhancementResult)
            }
            return
        }

        val transparencyVocalEnhancementResult = TransparencyVocalEnhancementParser.parse(packet)
        if (transparencyVocalEnhancementResult != null) {
            Log.d(TAG, "Transparency vocal enhancement received: $transparencyVocalEnhancementResult")
            currentTransparencyVocalEnhancement = transparencyVocalEnhancementResult
            changeUITransparencyVocalEnhancementStatus(transparencyVocalEnhancementResult)
            return
        }

        // Bud-initiated feature-switch push (cmd 0x0503): keeps Hi-Res (and the other modelled
        // switches) in sync when the state changes on the earbud side.
        SwitchFeatureNotifyParser.parse(packet)?.let { pushed ->
            val raw = packet.copyOfRange(9, packet.size).toHexString(HexFormat.UpperCase)
            Log.i(TAG, "Feature switch push: payload=$raw, parsed=$pushed")
            RfcommLog.i(mContext, TAG, "feature switch push payload=$raw parsed=$pushed")
            pushed[GameModeFeature.HI_RES]?.let { applyHiResState(it, "push") }
            pushed[GameModeFeature.FREE4_SPATIAL_SOUND]?.let { applyLegacySpatialSound(session, it) }
            pushed[GameModeFeature.DUAL_DEVICE_CONNECTION]?.let { enabled ->
                currentDualDeviceConnection = enabled
                changeUIDualDeviceConnectionStatus(enabled)
            }
            pushed[gameModeFeatureId]?.let { enabled ->
                lastGameModeStatusUpdateMs = SystemClock.elapsedRealtime()
                currentGameMode = enabled
                changeUIGameModeStatus(enabled)
            }
            return
        }

        // Try parse as batch query response for switch features (Cmd=0x810D).
        val switchFeatureStatus = GameModeParser.parseStatus(packet)
        if (switchFeatureStatus != null) {
            switchFeatureStatus.spatialSoundEnabled?.let { applyLegacySpatialSound(session, it) }
            val preferredGameMode = if (gameModeFeatureId == GameModeFeature.MAIN) {
                switchFeatureStatus.mainEnabled
            } else {
                switchFeatureStatus.lowLatencyEnabled
            }
            val gameModeResult = if (currentProductId != null) {
                preferredGameMode
            } else {
                preferredGameMode
                    ?: switchFeatureStatus.mainEnabled
                    ?: switchFeatureStatus.lowLatencyEnabled
            }
            if (gameModeResult != null) {
                if (currentProductId == null) {
                    if (switchFeatureStatus.mainEnabled == null && switchFeatureStatus.lowLatencyEnabled != null) {
                        gameModeFeatureId = GameModeFeature.LOW_LATENCY
                    } else if (switchFeatureStatus.lowLatencyEnabled == null && switchFeatureStatus.mainEnabled != null) {
                        gameModeFeatureId = GameModeFeature.MAIN
                    }
                }
                Log.d(TAG, "Game mode received: $gameModeResult")
                lastGameModeStatusUpdateMs = SystemClock.elapsedRealtime()
                currentGameMode = gameModeResult
                changeUIGameModeStatus(gameModeResult)
            }
            val dualDeviceConnectionResult = switchFeatureStatus.dualDeviceConnectionEnabled
            if (dualDeviceConnectionResult != null) {
                Log.d(TAG, "Dual-device connection received: $dualDeviceConnectionResult")
                currentDualDeviceConnection = dualDeviceConnectionResult
                changeUIDualDeviceConnectionStatus(dualDeviceConnectionResult)
            }
            val hiResResult = switchFeatureStatus.hiResEnabled
            if (hiResResult != null) {
                applyHiResState(hiResResult, "query")
            } else {
                RfcommLog.d(mContext, TAG, "0x810D carried no 0x18 entry: ${packet.toHexString(HexFormat.UpperCase)}")
            }
            return
        }

        val setFeatureResult = SwitchFeatureSetParser.parse(packet)
        if (setFeatureResult != null) {
            Log.d(TAG, "Switch feature response: status=${setFeatureResult.status}, value=${setFeatureResult.value}")
            // 0x8403 is shared by game mode / dual-device / spatial-sound / Hi-Res writes. Hi-Res
            // writes carry SEQ 0x18 and the ACK echoes it, so a bare `[status]` ACK can still be
            // attributed as long as a Hi-Res write is in flight.
            val ackSeq = packet[6].toInt() and 0xFF
            val hiResWriteInFlight = SystemClock.elapsedRealtime() - lastHiResWriteMs <= HI_RES_WRITE_WINDOW_MS
            val isHiResAck = setFeatureResult.featureId == GameModeFeature.HI_RES ||
                (setFeatureResult.featureId == null && hiResWriteInFlight && ackSeq == Enums.HI_RES_SEQ)
            if (isHiResAck) {
                RfcommLog.i(
                    mContext, TAG,
                    "Hi-Res write ack: status=${setFeatureResult.status}, value=${setFeatureResult.value}",
                )
                if (setFeatureResult.status != 0) {
                    // Bud refused the write (A2DP codec not Hi-Res capable, spatial audio on, …).
                    // Re-read so the UI falls back to the real state instead of the optimistic one.
                    Log.w(TAG, "Hi-Res write rejected by bud: status=${setFeatureResult.status}")
                    RfcommLog.w(mContext, TAG, "Hi-Res write rejected: status=${setFeatureResult.status}")
                    CoroutineScope(Dispatchers.IO).launch {
                        delay(150)
                        queryHiRes(force = true)
                    }
                } else if (setFeatureResult.featureId == GameModeFeature.HI_RES && setFeatureResult.value != null) {
                    applyHiResState(setFeatureResult.value == 0x01, "ack")
                }
                return
            }
            if (setFeatureResult.featureId == GameModeFeature.FREE4_SPATIAL_SOUND) {
                if (setFeatureResult.status == 0 && setFeatureResult.value != null) {
                    applyLegacySpatialSound(session, setFeatureResult.value == 0x01)
                }
            } else if (setFeatureResult.featureId == gameModeFeatureId && setFeatureResult.value != null) {
                currentGameMode = setFeatureResult.value == 0x01
                lastGameModeStatusUpdateMs = SystemClock.elapsedRealtime()
                changeUIGameModeStatus(currentGameMode)
            } else if (setFeatureResult.featureId == GameModeFeature.DUAL_DEVICE_CONNECTION && setFeatureResult.value != null) {
                currentDualDeviceConnection = setFeatureResult.value == 0x01
                changeUIDualDeviceConnectionStatus(currentDualDeviceConnection)
            }
            return
        }

        // Unknown packet - log in debug
        Log.d(TAG, "Unknown OPPO packet: ${packet.toHexString(HexFormat.UpperCase)}")
    }

    fun disconnectedPod(context: Context, device: BluetoothDevice) {
        isConnected = false
        wearAudioRestoreRoute = null
        connectionJob?.cancel()
        reconnectJob?.cancel()
        readerJob?.cancel()
        autoGameModeJob?.cancel()
        autoGameModeJob = null
        reconnectAttempts.set(0)
        reconnectPending = false

        closeSocketOnly()
        stopCallStateWatcher()
        GestureDispatcher.reset()

        mContext?.let {
            stopRoutesScan()
            cancelPodsNotificationByMiuiBt(context, device)
            sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_DISCONNECTED, forConnectionPopup = true) {
                putExtra("address", device.address)
            }
            sendMiLinkStatus(OppoPodsAction.ACTION_PODS_DISCONNECTED)
            connectionPopupUpdatesUntilMs = 0L
            if (receiverRegistered) {
                it.unregisterReceiver(broadcastReceiver)
                receiverRegistered = false
            }
        }

        mShowedConnectedToast = false
        currentWearStatus = WearStatus()
        currentAnc = 1
        currentSmartAncLevel = -1
        currentGameMode = false
        currentTransparencyVocalEnhancement = false
        currentSpatialAudioMode = SpatialAudioMode.OFF
        currentEqPreset = -1
        currentDeviceEqPresets = emptyList()
        currentDualDeviceConnection = false
        currentHiRes = false
        hiResStateKnown = false
        lastHiResWriteMs = 0L
        currentProductId = null
        artworkColor = null
        // 断连不清除盒电量记忆：耳机出盒/断连后 UI 继续显示出盒前记录的盒电量
        changeUIConnectionState("disconnected")
        cachedDeviceName = ""
        mContext = null
        MediaControl.mContext = null
    }

    private fun broadcastFindEarbudsState(address: String, state: FindEarbudsState, failed: Boolean = false) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_FIND_EARBUDS_STATE) {
            putExtra("address", address)
            putExtra("state", state.name)
            putExtra("failed", failed)
        }
    }

    private fun broadcastCalibrationState(state: CalibrationState?, address: String = mDevice.address) {
        sendAppStatusBroadcast(OppoPodsAction.ACTION_PODS_CALIBRATION_STATE) {
            putExtra("address", address)
            putExtra(OppoPodsAction.EXTRA_CALIBRATION_JSON, state?.let {
                Json.encodeToString(CalibrationState.serializer(), it)
            })
        }
    }

    private fun handleCalibrationCommand(intent: Intent) {
        if (!::mDevice.isInitialized ||
            !mDevice.address.equals(intent.getStringExtra("address"), ignoreCase = true)
        ) return
        val engine = calibrationEngine ?: return
        val capability = currentCapabilities().calibration
        if (!capability.canCalibrate) return
        with(OppoPodsAction) {
            when (intent.getStringExtra(EXTRA_CALIBRATION_COMMAND)) {
                CalibrationCommand.START_FIT -> if (capability.fitDetection) engine.startFit() else Unit
                CalibrationCommand.CANCEL -> engine.cancel()
                else -> if (capability.hearingEnhancement) dispatchHearingCommand(intent, engine)
            }
        }
    }

    private fun dispatchHearingCommand(intent: Intent, engine: CalibrationEngine) = with(OppoPodsAction) {
        when (intent.getStringExtra(EXTRA_CALIBRATION_COMMAND)) {
            CalibrationCommand.START_HEARING -> engine.startHearing()
            CalibrationCommand.ANSWER -> engine.answer(intent.getBooleanExtra(EXTRA_CALIBRATION_HEARD, false))
            CalibrationCommand.SET_LEVEL -> engine.setLevel(
                intent.getIntExtra(EXTRA_CALIBRATION_LEVEL, CalibrationState.V2_DEFAULT_LEVEL),
                intent.getBooleanExtra(EXTRA_CALIBRATION_RELEASED, true),
            )
            CalibrationCommand.NEXT -> engine.next()
            CalibrationCommand.PREVIOUS -> engine.previous()
            CalibrationCommand.SAVE -> engine.save(intent.getStringExtra(EXTRA_CALIBRATION_NAME).orEmpty())
            CalibrationCommand.SET_ENABLED -> engine.setHearingEnabled(intent.getBooleanExtra(EXTRA_CALIBRATION_ENABLED, false))
            CalibrationCommand.PREVIEW -> engine.setPreview(
                intent.getBooleanExtra(EXTRA_CALIBRATION_PREVIEW, false),
                decodeHearingProfile(intent),
            )
            CalibrationCommand.REFRESH -> engine.refresh()
            CalibrationCommand.APPLY_PROFILE -> decodeHearingProfile(intent)?.let(engine::applyProfile)
            else -> Unit
        }
    }

    private fun decodeHearingProfile(intent: Intent): HearingProfile? =
        intent.getStringExtra(OppoPodsAction.EXTRA_CALIBRATION_PROFILE)?.let { json ->
            runCatching { Json.decodeFromString(HearingProfile.serializer(), json) }.getOrNull()
        }

    private fun sendCalibrationPacket(activeSocket: BluetoothSocket, packet: ByteArray) {
        try {
            writePacket(activeSocket, packet)
        } catch (error: IOException) {
            if (socket === activeSocket) scheduleReconnect("calibration send failed")
        }
    }

    private fun writePacket(activeSocket: BluetoothSocket, packet: ByteArray) = synchronized(writeLock) {
        if (socket !== activeSocket) return@synchronized
        RfcommLog.d(mContext, "RFCOMM/TX", packet.toHexString(HexFormat.UpperCase))
        activeSocket.outputStream.write(packet)
        activeSocket.outputStream.flush()
    }

    private fun sendPacketSafe(
        packet: ByteArray,
        requestReason: String? = null,
        expectedSocket: BluetoothSocket? = null,
    ) {
        if (expectedSocket != null && socket !== expectedSocket) return
        if (requestReason != null) reconnectNowForRequest(requestReason)
        try {
            val currentSocket = expectedSocket ?: socket ?: run {
                RfcommLog.w(mContext, "RFCOMM/TX", "socket null: ${packet.toHexString(HexFormat.UpperCase)}")
                scheduleReconnect("socket null before send", immediate = requestReason != null)
                return
            }
            writePacket(currentSocket, packet)
        } catch (e: IOException) {
            if (expectedSocket != null && socket !== expectedSocket) return
            Log.e(TAG, "Send packet failed", e)
            RfcommLog.e(mContext, TAG, "send failed: ${e.message.orEmpty()}")
            scheduleReconnect("send error", immediate = requestReason != null)
        }
    }

    @OptIn(ExperimentalStdlibApi::class)
    fun sendDebugHex(hex: String) {
        val normalized = hex.filterNot { it.isWhitespace() || it == ':' || it == '-' }
        if (normalized.isEmpty() || normalized.length % 2 != 0 || !normalized.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            RfcommLog.e(mContext, "RFCOMM/DEBUG", "invalid HEX: $hex")
            return
        }
        val packet = normalized.hexToByteArray()
        RfcommLog.i(mContext, "RFCOMM/DEBUG", "send ${packet.size} bytes")
        sendPacketSafe(packet, "rfcomm debug send")
    }

    fun setGameMode(enabled: Boolean) {
        Log.d(TAG, "setGameMode: $enabled")
        currentGameMode = enabled
        changeUIGameModeStatus(enabled)
        CoroutineScope(Dispatchers.IO).launch {
            sendGameModePackets(enabled, "game mode control")
        }
    }

    private suspend fun enableGameModeOnConnect() {
        repeat(3) { attempt ->
            if (!isConnected || mContext == null) return

            val attemptStartedMs = SystemClock.elapsedRealtime()
            Log.d(TAG, "Auto game mode: enabling after connect, attempt=${attempt + 1}, feature=$gameModeFeatureId")
            currentGameMode = true
            changeUIGameModeStatus(true)
            sendGameModePackets(true, "auto game mode")

            delay(300)
            if (!isConnected) return
            sendPacketSafe(Enums.QUERY_STATUS)

            delay(if (attempt == 0) 700 else 1_500)
            if (lastGameModeStatusUpdateMs >= attemptStartedMs && currentGameMode) {
                return
            }
            Log.d(TAG, "Auto game mode: attempt ${attempt + 1} did not verify, retrying")
        }
    }

    private suspend fun sendGameModePackets(enabled: Boolean, requestReason: String? = null) {
        sendPacketSafe(Enums.gameModePacket(enabled, gameModeFeatureId), requestReason)
    }

    fun setTransparencyVocalEnhancement(enabled: Boolean) {
        Log.d(TAG, "setTransparencyVocalEnhancement: $enabled")
        currentTransparencyVocalEnhancement = enabled
        changeUITransparencyVocalEnhancementStatus(enabled)
        val packet = if (enabled) {
            Enums.TRANSPARENCY_VOCAL_ENHANCEMENT_ON
        } else {
            Enums.TRANSPARENCY_VOCAL_ENHANCEMENT_OFF
        }
        CoroutineScope(Dispatchers.IO).launch {
            sendPacketSafe(packet, "transparency vocal enhancement control")
            delay(350)
            sendStatusQueryPackets(immediateReconnect = false)
        }
    }

    fun setSpatialAudioMode(mode: Int) {
        val normalizedMode = mode.coerceIn(SpatialAudioMode.OFF, SpatialAudioMode.HEAD_TRACKING)
        val session = spatialAudioSession ?: run {
            reconnectNowForRequest("spatial audio control")
            changeUISpatialAudioStatus(currentSpatialAudioMode)
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            val supportsSpatialType = withTimeoutOrNull(SPATIAL_HANDSHAKE_WAIT_MS) {
                session.supportsSpatialType.filterNotNull().first()
            } == true
            if (socket !== session.socket) return@launch
            val capabilities = currentCapabilities()
            val effectiveMode = SpatialAudioMode.forControl(
                normalizedMode, supportsSpatialType, capabilities.spatialAudioSupported,
            )
            val packet = if (supportsSpatialType) {
                Enums.spatialAudioPacket(effectiveMode)
            } else {
                Enums.spatialSoundSwitchPacket(effectiveMode != SpatialAudioMode.OFF)
            }
            Log.i(TAG, "setSpatialAudioMode: requested=$normalizedMode effective=$effectiveMode")
            currentSpatialAudioMode = effectiveMode
            changeUISpatialAudioStatus(effectiveMode)
            // Models with the spatial/Hi-Res mutex drop Hi-Res when spatial audio is enabled.
            val dropHiRes = effectiveMode != SpatialAudioMode.OFF && capabilities.spatialHiResMutex && currentHiRes
            if (dropHiRes) {
                currentHiRes = false
                changeUIHiResStatus(false)
            }
            sendPacketSafe(packet, expectedSocket = session.socket)
            if (dropHiRes) {
                delay(150)
                if (socket === session.socket && currentSpatialAudioMode != SpatialAudioMode.OFF) {
                    writeHiRes(false, session.socket)
                    delay(350)
                }
                if (socket === session.socket) queryHiRes(force = true, expectedSocket = session.socket)
            }
        }
    }

    private fun applyLegacySpatialSound(session: SpatialAudioSession, enabled: Boolean) {
        if (session.supportsSpatialType.value == true || socket !== session.socket) return
        currentSpatialAudioMode = if (enabled) SpatialAudioMode.FIXED else SpatialAudioMode.OFF
        changeUISpatialAudioStatus(currentSpatialAudioMode)
    }

    fun setEqPreset(presetId: Int) {
        if (presetId < 0) {
            Log.w(TAG, "setEqPreset ignored: invalid preset $presetId")
            return
        }
        val packet = Enums.eqPresetPacket(presetId)
        Log.i(TAG, "setEqPreset: $presetId, packet=${packet.toHexString(HexFormat.UpperCase)}")
        currentEqPreset = presetId
        changeUIEqPreset(presetId)
        CoroutineScope(Dispatchers.IO).launch {
            sendPacketSafe(packet, "eq preset control")
        }
    }

    private fun scheduleAutoGameModeOnConnect(waitForProductId: Boolean) {
        if (!autoGameModeEnabled || !isConnected) return
        autoGameModeJob?.cancel()
        autoGameModeJob = CoroutineScope(Dispatchers.IO).launch {
            if (waitForProductId && currentProductId == null) delay(1_200)
            if (!isConnected || !autoGameModeEnabled) return@launch
            gameModeFeatureId = currentCapabilities().gameModeFeatureId
            enableGameModeOnConnect()
        }
    }

    private fun saveEqPreset(
        id: Int,
        name: String,
        frequencies: List<Int>,
        gains: List<Int>,
        minValue: Int,
        maxValue: Int,
    ) {
        val capabilities = currentCapabilities()
        if (!capabilities.customEqSupported || name.isBlank()) return
        CoroutineScope(Dispatchers.IO).launch {
            sendPacketSafe(
                OppoPackets.buildSaveEqualizer(
                    id,
                    name.trim(),
                    frequencies.ifEmpty { capabilities.customEqFrequencies.ifEmpty { EqDefaults.FREQUENCIES } },
                    gains,
                    minValue,
                    maxValue,
                ),
                "save EQ preset",
            )
            delay(450)
            sendPacketSafe(OppoPackets.buildQueryAllEqualizers(), "query all EQ presets")
        }
    }

    private fun deleteEqPreset(entry: EqDevicePreset) {
        if (!currentCapabilities().customEqSupported || entry.id <= 0) return
        CoroutineScope(Dispatchers.IO).launch {
            sendPacketSafe(OppoPackets.buildDeleteEqualizer(entry), "delete EQ preset")
            delay(450)
            sendPacketSafe(OppoPackets.buildQueryAllEqualizers(), "query all EQ presets")
        }
    }

    fun setDualDeviceConnection(enabled: Boolean) {
        if (!currentCapabilities().dualDeviceSupported) return
        val packet = Enums.dualDeviceConnectionPacket(enabled)
        Log.i(TAG, "setDualDeviceConnection: $enabled, packet=${packet.toHexString(HexFormat.UpperCase)}")
        currentDualDeviceConnection = enabled
        changeUIDualDeviceConnectionStatus(enabled)
        CoroutineScope(Dispatchers.IO).launch {
            sendPacketSafe(packet, "dual-device connection control")
        }
    }

    fun setHiRes(enabled: Boolean) {
        val capabilities = currentCapabilities()
        if (!capabilities.hiResSupported) {
            Log.w(TAG, "setHiRes ignored: device does not advertise Hi-Res support")
            RfcommLog.w(mContext, TAG, "setHiRes ignored: model has no Hi-Res capability")
            changeUIHiResStatus(currentHiRes)
            return
        }
        if (enabled && capabilities.spatialHiResMutex &&
            currentSpatialAudioMode != SpatialAudioMode.OFF
        ) {
            Log.w(TAG, "setHiRes ignored: spatial audio is on and the model marks it mutually exclusive")
            RfcommLog.w(mContext, TAG, "setHiRes ignored: spatial audio on (mutex)")
            changeUIHiResStatus(currentHiRes)
            return
        }
        Log.i(TAG, "setHiRes: $enabled, packet=${Enums.hiResPacket(enabled).toHexString(HexFormat.UpperCase)}")
        RfcommLog.i(mContext, TAG, "setHiRes: $enabled")
        currentHiRes = enabled
        changeUIHiResStatus(enabled)
        CoroutineScope(Dispatchers.IO).launch {
            writeHiRes(enabled)
            // Verify against the bud's own state: corrects the optimistic UI when the write
            // was refused or the bud flipped something else (e.g. spatial audio).
            delay(350)
            queryHiRes(force = true)
        }
    }

    private fun writeHiRes(enabled: Boolean, expectedSocket: BluetoothSocket? = null) {
        lastHiResWriteMs = SystemClock.elapsedRealtime()
        sendPacketSafe(Enums.hiResPacket(enabled), "hi-res audio control", expectedSocket)
    }

    /** Single-feature 0x010D query for Hi-Res; only sent for models that advertise it. */
    private suspend fun queryHiRes(force: Boolean, expectedSocket: BluetoothSocket? = null) {
        if (!currentCapabilities().hiResSupported) return
        val now = SystemClock.elapsedRealtime()
        if (!force && hiResStateKnown) return
        if (now - lastHiResQueryMs < HI_RES_QUERY_MIN_INTERVAL_MS) return
        lastHiResQueryMs = now
        sendPacketSafe(Enums.hiResQueryPacket(), expectedSocket = expectedSocket)
    }

    private fun applyHiResState(enabled: Boolean, source: String) {
        hiResStateKnown = true
        if (currentHiRes != enabled) {
            Log.i(TAG, "Hi-Res state: $enabled (from $source)")
            RfcommLog.i(mContext, TAG, "Hi-Res state=$enabled (from $source)")
        }
        currentHiRes = enabled
        changeUIHiResStatus(enabled)
    }

    fun cycleAnc() {
        val cycle = if (currentCapabilities().adaptiveSupported) {
            listOf(2, 4, 3, 1)
        } else {
            listOf(2, 3, 1)
        }
        val currentIndex = cycle.indexOf(if (currentAnc in 5..8) 2 else currentAnc)
        val next = cycle[(currentIndex + 1).floorMod(cycle.size)]
        setANCMode(next)
    }

    private fun currentCapabilities(): DeviceCapabilities {
        return detectDeviceCapabilities(
            context = mContext,
            deviceName = if (::mDevice.isInitialized) mDevice.name ?: cachedDeviceName else cachedDeviceName,
            productId = currentProductId,
        )
    }

    private fun Int.floorMod(divisor: Int): Int = ((this % divisor) + divisor) % divisor

    fun setANCMode(mode: Int) {
        Log.d(TAG, "setANCMode: $mode")
        currentAnc = mode
        var packet = when (mode) {
            1 -> Enums.ANC_OFF
            2 -> Enums.ANC_NOISE_CANCEL
            3 -> Enums.ANC_TRANSPARENCY
            4 -> Enums.ANC_ADAPTIVE
            5 -> Enums.ANC_NOISE_CANCEL_SMART
            6 -> Enums.ANC_NOISE_CANCEL_LIGHT
            7 -> Enums.ANC_NOISE_CANCEL_MEDIUM
            8 -> Enums.ANC_NOISE_CANCEL_DEEP
            else -> return
        }
        if (currentCapabilities().ancImplementation == AncImplementation.COMPATIBLE) {
            packet = when (mode) {
                1 -> Enums.ANC_NOISE_CANCEL
                2 -> Enums.ANC_OFF
                else -> packet
            }
        }
        changeUIAncStatus(mode)
        CoroutineScope(Dispatchers.IO).launch {
            sendPacketSafe(packet, "anc control")
            delay(350)
            sendStatusQueryPackets(immediateReconnect = false)
        }
    }

    fun queryBattery() {
        CoroutineScope(Dispatchers.IO).launch {
            sendPacketSafe(Enums.QUERY_BATTERY, "battery query")
        }
    }

    /**
     * Combo query strategy: send batch query (wake + game mode), then battery, then ANC.
     */
    fun queryStatus(immediateReconnect: Boolean = true) {
        CoroutineScope(Dispatchers.IO).launch {
            sendStatusQueryPackets(immediateReconnect)
        }
    }

    private suspend fun sendStatusQueryPackets(immediateReconnect: Boolean = true) {
        val reason = if (immediateReconnect) "status query" else null
        sendPacketSafe(Enums.QUERY_STATUS, reason)
        spatialAudioSession?.takeIf { it.supportsSpatialType.value == true }?.let { session ->
            delay(50)
            sendPacketSafe(OppoPackets.buildQueryHeadsetSpatialType(), expectedSocket = session.socket)
        }
        delay(50)
        sendPacketSafe(Enums.QUERY_BATTERY, reason)
        delay(50)
        sendPacketSafe(Enums.QUERY_ANC, reason)
        delay(50)
        sendPacketSafe(Enums.QUERY_EQ, reason)
        // Key/gesture binding table (0x0108 → 0x8108)。与 v2.2.90 保持一致：
        // 每次状态刷新顺带刷新原生按键表，手势页不必依赖连接瞬间的唯一一次查询。
        delay(50)
        sendPacketSafe(Enums.QUERY_KEY_CONFIG, reason)
        if (currentCapabilities().customEqSupported) {
            delay(50)
            sendPacketSafe(OppoPackets.buildQueryAllEqualizers(), reason)
        }
        // Hi-Res gets its own single-feature query: the batch blob is a fixed wake-up frame and
        // not every firmware answers 0x18 inside it. No-op for models without Hi-Res.
        delay(50)
        queryHiRes(force = true)
    }

    fun disconnectAudio(context: Context, device: BluetoothDevice?) {
        val bluetoothAdapter = context.getSystemService(BluetoothManager::class.java).adapter

        MediaControl.sendPause()

        bluetoothAdapter?.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile == BluetoothProfile.HEADSET) {
                    try {
                        val method = proxy.javaClass.getMethod("disconnect", BluetoothDevice::class.java)
                        method.invoke(proxy, device)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    } finally {
                        bluetoothAdapter.closeProfileProxy(BluetoothProfile.HEADSET, proxy)
                    }
                }
            }
            override fun onServiceDisconnected(profile: Int) { }
        }, BluetoothProfile.HEADSET)

        CoroutineScope(Dispatchers.Default).launch {
            delay(500)
            for (route in routes) {
                if (route.type == MediaRoute2Info.TYPE_BUILTIN_SPEAKER) {
                    Log.d(TAG, "found speaker route $route")
                    mediaRouter.transferTo(route)
                }
            }
        }

        setRegularBatteryLevel(lastTempBatt)
    }

    fun connectAudio(context: Context, device: BluetoothDevice?) {
        val bluetoothAdapter = context.getSystemService(BluetoothManager::class.java).adapter

        bluetoothAdapter?.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile == BluetoothProfile.HEADSET) {
                    try {
                        val method = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java)
                        method.invoke(proxy, device)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    } finally {
                        bluetoothAdapter.closeProfileProxy(BluetoothProfile.HEADSET, proxy)
                    }
                }
            }
            override fun onServiceDisconnected(profile: Int) { }
        }, BluetoothProfile.HEADSET)

        for (route in routes) {
            if ((route.type == MediaRoute2Info.TYPE_BLUETOOTH_A2DP || route.type == MediaRoute2Info.TYPE_BLE_HEADSET) && route.name == device!!.name) {
                Log.d(TAG, "found bt route $route")
                mediaRouter.transferTo(route)
            }
        }

        val statusBarManager = context.getSystemService("statusbar") as StatusBarManager
        statusBarManager.setIconVisibility("wireless_headset", true)
        setRegularBatteryLevel(lastTempBatt)
    }

    fun setRegularBatteryLevel(level: Int) {
        if (!::mDevice.isInitialized) return
        runCatching {
            callMethod(mDevice, "setBatteryLevel", level)
        }.recoverCatching {
            val service = listOf("mAdapterService", "mService")
                .firstNotNullOfOrNull { field -> runCatching { getObjectField(mContext, field) }.getOrNull() }
                ?: throw it
            callMethod(service, "setBatteryLevel", mDevice, level, false)
        }.onFailure {
            Log.w(TAG, "setRegularBatteryLevel unsupported on this Bluetooth stack: ${it.message}")
        }
    }

    private fun getObjectField(instance: Any?, fieldName: String): Any? {
        if (instance == null) return null
        var cls: Class<*>? = instance.javaClass
        while (cls != null) {
            runCatching {
                return cls.getDeclaredField(fieldName).apply { isAccessible = true }.get(instance)
            }
            cls = cls.superclass
        }
        throw NoSuchFieldException(fieldName)
    }

    private fun callMethod(instance: Any?, methodName: String, vararg args: Any?): Any? {
        if (instance == null) return null
        var cls: Class<*>? = instance.javaClass
        while (cls != null) {
            cls.declaredMethods.firstOrNull { it.name == methodName && it.parameterTypes.size == args.size }?.let {
                it.isAccessible = true
                return it.invoke(instance, *args)
            }
            cls = cls.superclass
        }
        throw NoSuchMethodException(methodName)
    }
}

/** 原生按键表的一行：side=1左/2右，key=0x0101..0x0106，value=功能码。 */
data class NativeKeyBinding(val side: Int, val key: Int, val value: Int)
