package moe.chenxy.oppopods.hook

import android.annotation.SuppressLint
import android.app.Application
import android.app.StatusBarManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import java.util.Collections
import moe.chenxy.oppopods.bluetooth.earphoneProfiles
import moe.chenxy.oppopods.bluetooth.isOppoEarphoneName
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.utils.SystemApisUtils.setIconVisibility
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction

/**
 * 强制状态栏耳机图标显示：吞掉系统对 `wireless_headset` 图标的隐藏。
 *
 * 新版 HyperOS 把管理该图标的 HeadsetIconShowManager（由 MiuiNearbyServiceV2 托管，混淆名
 * `com.android.bluetooth.ble.app.i`）挪进了 `com.xiaomi.bluetooth` 进程。设备连上后若不被识别
 * 为小米生态设备（OPPO 即如此），它会在约 500ms 后调用
 * `StatusBarManager.setIconVisibility("wireless_headset", false)`，把模块点亮的图标关掉，
 * 表现为"图标闪一下就消失"。该调用不经过 `com.android.bluetooth`，原来的连接回调拦不到。
 *
 * 本 Hook 同时装进 `com.android.bluetooth` 与 `com.xiaomi.bluetooth` 两个进程，对同一个框架稳定
 * 点 `StatusBarManager.setIconVisibility(String, boolean)` 做拦截：OPPO 耳机已连接且用户开启了
 * "强制状态栏图标显示"时，跳过隐藏调用（`result = null`），让图标保持常驻。
 *
 * 连接状态采用双信号判定：HEADSET/A2DP/LE_AUDIO 连接广播跟踪（不依赖 profile proxy）+
 * `BluetoothManager.getConnectedDevices` 实时查询（覆盖模块在已连接之后才生效的场景）。
 */
object ForceStatusBarHeadsetIconGuard : HookContext() {
    private const val TAG = "OppoPods-HeadsetIcon"
    private const val HEADSET_ICON_SLOT = "wireless_headset"
    private const val ACTION_HEADSET_STATE = "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED"
    private const val ACTION_A2DP_STATE = "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"
    private const val ACTION_LE_AUDIO_STATE = "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED"

    @Volatile
    private var appContext: Context? = null

    // 广播跟踪到的已连接 OPPO 耳机地址，作为实时查询之外的兜底信号。
    private val connectedOppoAddresses = Collections.synchronizedSet(mutableSetOf<String>())
    private var stateReceiver: BroadcastReceiver? = null

    // 模块自身（断开连接）主动隐藏图标时置一个短窗口，避免自己的隐藏被自己吞掉导致图标残留。
    @Volatile
    private var allowModuleHideUntilMs = 0L

    /** 由模块内部在断开连接时调用：放行接下来这段时间内的 wireless_headset 隐藏。 */
    fun allowModuleHide(durationMs: Long = 1500L) {
        allowModuleHideUntilMs = SystemClock.uptimeMillis() + durationMs
    }

    override fun onHook() {
        hookContext()
        hookIconVisibility()
    }

    private fun hookContext() {
        // Application.onCreate 声明于 android.app.Application（框架稳定 API），进程启动早期
        // 必然执行；热重载后不会再次触发，由 currentApplication() 反射兜底。
        runCatching {
            hookAfter(findMethod("android.app.Application", "onCreate")) {
                val app = instance as? Application ?: return@hookAfter
                onContextAvailable(app)
            }
        }.onFailure { Log.w(TAG, "hook Application.onCreate failed package=$packageName", it) }

        // 进程可能早已起来（模块后置激活），先主动取一次上下文。
        runCatching {
            currentApplication()?.let(::onContextAvailable)
        }
    }

    private fun hookIconVisibility() {
        // 拦截所有首参为 String 的 setIconVisibility 重载，避免不同版本签名差异导致按参数个数
        // 查找时绑到错误重载，再按 slot 名过滤。
        runCatching {
            val overloads = findClass("android.app.StatusBarManager").declaredMethods
                .filter {
                    it.name == "setIconVisibility" &&
                        it.parameterTypes.firstOrNull() == String::class.java
                }
            overloads.forEach { method ->
                method.isAccessible = true
                hookBefore(method) {
                    val slot = args.getOrNull(0) as? String ?: return@hookBefore
                    if (slot != HEADSET_ICON_SLOT) return@hookBefore
                    val visible = args.getOrNull(1) as? Boolean ?: return@hookBefore
                    if (visible) return@hookBefore
                    if (shouldSuppressHide()) {
                        // 吞掉隐藏调用：跳过原方法，让已点亮的图标保持常驻。
                        result = null
                    }
                }
            }
            if (overloads.isEmpty()) {
                Log.w(TAG, "no setIconVisibility(String,*) overload found package=$packageName")
            } else {
                Log.d(TAG, "hooked ${overloads.size} setIconVisibility(String,*) overload(s) package=$packageName")
            }
        }.onFailure { Log.w(TAG, "hook wireless_headset icon guard skipped package=$packageName", it) }

        // 模块在耳机已连接之后才生效时，系统早已把图标隐藏，这里主动补一次点亮。
        runCatching {
            if (shouldSuppressHide()) {
                showHeadsetIcon()
            }
        }.onFailure { Log.w(TAG, "initial headset icon restore skipped package=$packageName", it) }
    }

    private fun shouldSuppressHide(): Boolean {
        if (SystemClock.uptimeMillis() < allowModuleHideUntilMs) {
            Log.d(TAG, "module-initiated hide allowed package=$packageName")
            return false
        }
        val enabled = ConfigManager.forceHeadsetIcon()
        if (!enabled) {
            Log.d(TAG, "force headset icon disabled package=$packageName, hide passes through")
            return false
        }
        val connected = isOppoPodConnected()
        if (!connected) {
            Log.d(TAG, "no OPPO earbuds connected package=$packageName, hide passes through")
            return false
        }
        Log.i(TAG, "suppressed wireless_headset hide package=$packageName")
        return true
    }

    private fun showHeadsetIcon() = applyHeadsetIcon(true)

    private fun applyHeadsetIcon(visible: Boolean) {
        val context = ensureContext() ?: return
        val statusBarManager = runCatching { context.getSystemService(StatusBarManager::class.java) }
            .getOrNull()
            ?: runCatching { context.getSystemService("statusbar") as? StatusBarManager }.getOrNull()
            ?: run {
                Log.d(TAG, "statusbar service unavailable package=$packageName")
                return
            }
        runCatching {
            statusBarManager.setIconVisibility(HEADSET_ICON_SLOT, visible)
            Log.i(TAG, "set wireless_headset visible=$visible package=$packageName")
        }.onFailure { Log.w(TAG, "set wireless_headset icon failed package=$packageName", it) }
    }

    private fun ensureContext(): Context? {
        appContext?.let { return it }
        val context = currentApplication() ?: return null
        onContextAvailable(context)
        return appContext
    }

    private fun onContextAvailable(context: Context) {
        val firstTime = appContext == null
        if (firstTime) {
            appContext = context.applicationContext ?: context
        }
        registerStateReceiver(context)
        // 模块在耳机已连接之后才生效时，系统可能早已把图标隐藏，这里补一次点亮。
        if (firstTime) {
            runCatching {
                if (shouldSuppressHide()) showHeadsetIcon()
            }.onFailure { Log.w(TAG, "headset icon restore on context failed package=$packageName", it) }
        }
    }

    private fun registerStateReceiver(context: Context) {
        if (stateReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent) {
                when (intent.action) {
                    OppoPodsAction.ACTION_CONFIG_CHANGED -> {
                        refreshConfig()
                        val enabled = ConfigManager.forceHeadsetIcon()
                        Log.d(TAG, "config changed package=$packageName forceIcon=$enabled")
                        // 开关切换后立刻反映到状态栏：打开时补回图标，关闭时立刻交还给系统。
                        if (isOppoPodConnected()) applyHeadsetIcon(enabled)
                    }
                    else -> trackConnection(intent)
                }
            }
        }
        // 这三个连接状态广播由蓝牙栈发出，EXPORTED 注册不会引入伪造风险。
        val filter = IntentFilter().apply {
            addAction(ACTION_HEADSET_STATE)
            addAction(ACTION_A2DP_STATE)
            addAction(ACTION_LE_AUDIO_STATE)
            addAction(OppoPodsAction.ACTION_CONFIG_CHANGED)
        }
        runCatching {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            stateReceiver = receiver
        }.onFailure { Log.w(TAG, "register state receiver failed package=$packageName", it) }
    }

    private fun trackConnection(intent: Intent) {
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            ?: return
        if (!isOppoPod(device)) return
        val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
        val address = runCatching { device.address }.getOrNull() ?: return
        when (state) {
            BluetoothProfile.STATE_CONNECTED -> {
                connectedOppoAddresses += address.uppercase()
                Log.d(TAG, "OPPO earbuds connected ${device.describe()} package=$packageName")
                // 系统可能在连接后约 500ms 才发起隐藏；本 Hook 会吞掉，这里只为兜住"模块刚生效"。
                if (shouldSuppressHide()) showHeadsetIcon()
            }
            BluetoothProfile.STATE_DISCONNECTING,
            BluetoothProfile.STATE_DISCONNECTED -> {
                connectedOppoAddresses -= address.uppercase()
                Log.d(TAG, "OPPO earbuds disconnected ${device.describe()} package=$packageName")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun isOppoPodConnected(): Boolean {
        if (connectedOppoAddresses.isNotEmpty()) return true
        val context = ensureContext() ?: return false
        if (queryManagerDevices(context).any(::isOppoPod)) return true
        return queryInternalProfileDevices().any(::isOppoPod)
    }

    @SuppressLint("MissingPermission")
    private fun queryManagerDevices(context: Context): List<BluetoothDevice> {
        val manager = runCatching { context.getSystemService(BluetoothManager::class.java) }.getOrNull()
            ?: return emptyList()
        return earphoneProfiles.flatMap { profile ->
            runCatching { manager.getConnectedDevices(profile) }.getOrDefault(emptyList())
        }.filterNotNull()
    }

    /**
     * `BluetoothManager.getConnectedDevices` 在部分系统只接受 GATT/GATT_SERVER；在
     * `com.android.bluetooth` 进程内时直接问实际 ProfileService 更准。其它进程下这些类不存在，
     * 反射会安静失败。
     */
    private fun queryInternalProfileDevices(): List<BluetoothDevice> {
        return listOf(
            "com.android.bluetooth.a2dp.A2dpService" to "getA2dpService",
            "com.android.bluetooth.hfp.HeadsetService" to "getHeadsetService",
            "com.android.bluetooth.le_audio.LeAudioService" to "getLeAudioService",
        ).flatMap { (className, getter) ->
            runCatching {
                val service = findMethod(className, getter).invoke(null)
                (callMethod(service, "getConnectedDevices") as? List<*>)
                    ?.filterIsInstance<BluetoothDevice>()
                    .orEmpty()
            }.getOrDefault(emptyList())
        }
    }

    /** 任意应用进程内均可通过 ActivityThread 静态方法取到当前 Application。 */
    private fun currentApplication(): Context? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getDeclaredMethod("currentApplication")
            .apply { isAccessible = true }
            .invoke(null) as? Context
    }.getOrNull()

    @SuppressLint("MissingPermission")
    private fun isOppoPod(device: BluetoothDevice): Boolean {
        val name = runCatching { device.name ?: device.alias }.getOrNull()
        return isOppoEarphoneName(name)
    }

    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.describe(): String = "BluetoothDevice(address=$address,name=$name)"
}
