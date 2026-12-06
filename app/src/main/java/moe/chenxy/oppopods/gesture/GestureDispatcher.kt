package moe.chenxy.oppopods.gesture

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.SystemClock
import moe.chenxy.oppopods.debug.ModuleLog
import moe.chenxy.oppopods.pods.GestureEventParser
import moe.chenxy.oppopods.utils.MediaControl
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction

/**
 * Turns a parsed touch report into the action the user bound to it.
 *
 * 单击/双击由耳机固件本地识别执行（固件按键表里是 0x0101/0x0102 两个不同的值），模块对点击
 * 触控帧只认领不执行。模块只处理三击、长按、超长按等固件无法本地表达的动作；绑定读自
 * [GestureStore]。无法识别的帧只记日志并丢弃，绝不会吞掉耳机本可自行处理的手势。
 *
 * ### Why media keys and not a "duplicate guard"
 * The bud keeps its HeyMelody action *and* reports the touch. For 播放暂停 that is harmless: sending
 * KEYCODE_MEDIA_PLAY_PAUSE is idempotent with the AVRCP toggle the bud itself sent, so one press
 * yields one toggle. 上一首/下一首 are not idempotent, so those are skipped when the bud already did
 * them locally — see [LocalActionGuard].
 */
object GestureDispatcher {
    const val TAG = "OppoPods-Gesture"

    /**
     * 动作执行专用单线程。RFCOMM 读线程只负责认领帧与去抖判定，真正的 execute()
     * （媒体键、音量、InputManager 注入等）全部丢到这里异步跑——否则 injectCameraKey
     * 里的 Thread.sleep(60) 会把读线程卡住 60ms，期间到达的耳机帧全部积压。
     */
    private val gestureExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "OppoPods-GestureExec").apply { isDaemon = true }
    }

    /** Debounce for repeated reports of the same gesture (bud retries, double delivery). */
    private const val REPEAT_WINDOW_MS = 250L

    private var lastGesture: String = ""
    private var lastGestureMs: Long = 0L

    @Volatile
    private var callActive: Boolean = false

    /**
     * Called from the RFCOMM read loop. Returns true when the packet was a touch report, so the
     * caller does not hand it to the ANC parser (both share command id 0x0204).
     */
    fun handle(context: Context?, prefs: SharedPreferences, packet: ByteArray): Boolean {
        val report = GestureEventParser.report(packet) ?: return false

        // The bud told us it already acted (class 04). Never execute anything on top of that: the
        // press was handled by its own HeyMelody setting, and doing more would double-fire.
        if (report is GestureEventParser.LocalAction) {
            val label = when (report.action) {
                0x08 -> "耳机已自行切换降噪"
                else -> "耳机已自行执行本地动作 0x%02X".format(report.action)
            }
            ModuleLog.i(
                context,
                TAG,
                "${sideLabel(report.side)} $label；模块不再重复执行 " +
                    "（若希望模块接管，请在欢律里把该手势改为“无操作”）raw=[${report.raw}]",
            )
            return true
        }

        // A touch frame whose gesture identity is still unconfirmed. Logged with its raw bytes so the
        // next capture can name it, but never executed: binding an action to a guess is worse than
        // doing nothing.
        if (report is GestureEventParser.Unrecognised) {
            ModuleLog.i(
                context,
                TAG,
                "${sideLabel(report.side)} 未知触控帧 cls=%02X code=%02X，未执行任何动作 ".format(
                    report.cls,
                    report.code,
                ) + "（请随日志反馈以便补全映射）raw=[${report.raw}]",
            )
            return true
        }

        // Hold tail / volume-ramp tick: belongs to a gesture that was already handled.
        if (report is GestureEventParser.Repeat) {
            ModuleLog.d(
                context,
                TAG,
                "${sideLabel(report.side)} 手势附属帧 cls=%02X code=%02X 已忽略（不重复执行）raw=[${report.raw}]".format(
                    report.cls,
                    report.code,
                ),
            )
            return true
        }

        val gestureEvent = report as GestureEventParser.Gesture
        val side = if (gestureEvent.side == GestureEventParser.Side.LEFT) GestureSide.LEFT else GestureSide.RIGHT
        val state = if (callActive) GestureState.CALL else GestureState.MEDIA
        val config = GestureStore.current()

        // 单击/双击完全交给耳机固件本地识别与执行：固件按键表里单击=0x0101、双击=0x0102 是
        // 两个不同的写入值，由耳机自己数点击次数；暂停态双击=切歌也是固件的智能识别结果。
        // 手机端上报的 01/01 触控帧无法区分单击与双击，此前用 300ms 窗口软件数帧去干预
        // （handleTap）是误把两者当同一个值时的补救，现已废弃。这里只认领该帧以免落到 ANC
        // 解析器，模块不执行任何动作。
        if (gestureEvent.kind == GestureEventParser.Kind.TAP) {
            ModuleLog.d(
                context,
                TAG,
                "${side.cn()} 点击触控帧已忽略：单击/双击由耳机固件本地识别执行 raw=[${gestureEvent.raw}]",
            )
            return true
        }

        val gesture = gestureEvent.kind.toGestureType() ?: return true

        // key 必须带 state：通话态与媒体态的手势去抖相互独立——否则通话中挂断后立刻
        // 再长按（如切 ANC）会撞上 250ms 去抖窗口被当成重复上报吞掉。
        val key = "${side.value}/${state.value}/${gesture.value}"
        val now = SystemClock.elapsedRealtime()
        if (key == lastGesture && now - lastGestureMs < REPEAT_WINDOW_MS) {
            ModuleLog.d(context, TAG, "重复上报已忽略: $key raw=[${gestureEvent.raw}]")
            return true
        }
        lastGesture = key
        lastGestureMs = now

        if (gesture == GestureType.SUPER_LONG_PRESS && !config.superLongPressEnabled) {
            ModuleLog.i(context, TAG, "手势 $key 已上报，但“超长按”开关未开启，执行耳机本地默认动作")
            return true
        }

        val function = config.functionOf(side, state, gesture)
        ModuleLog.i(
            context,
            TAG,
            "手势 ${side.cn()} · ${gesture.cn()} · ${state.cn()} → ${function.cn()} raw=[${gestureEvent.raw}]",
        )
        if (function == GestureFunction.NONE) return true

        if (LocalActionGuard.wasHandledLocally(function)) {
            ModuleLog.i(context, TAG, "跳过 ${function.cn()}：耳机已在本地执行（AVRCP 上报），避免重复切歌")
            return true
        }

        executeAsync(context, function)
        return true
    }

    /** Fresh state for a new connection: no stale debounce or call flag from the previous session. */
    fun reset() {
        lastGesture = ""
        lastGestureMs = 0L
        LocalActionGuard.reset()
    }

    /** Track call state so the same physical gesture reads the 通话状态 column while on a call. */
    fun setCallActive(active: Boolean) {
        callActive = active
    }

    fun isCallActive(): Boolean = callActive

    private fun GestureEventParser.Kind.toGestureType(): GestureType? = when (this) {
        GestureEventParser.Kind.TAP -> null // 点击帧已在 handle() 忽略，单击/双击交给固件
        GestureEventParser.Kind.TRIPLE_TAP -> GestureType.TRIPLE_TAP
        GestureEventParser.Kind.LONG_PRESS -> GestureType.LONG_PRESS
        GestureEventParser.Kind.SUPER_LONG_PRESS -> GestureType.SUPER_LONG_PRESS
        GestureEventParser.Kind.RAMP -> null
    }

    private fun GestureEventParser.Kind.cn(): String = when (this) {
        GestureEventParser.Kind.TAP -> "点击（单/双击由固件区分）"
        GestureEventParser.Kind.TRIPLE_TAP -> "三击"
        GestureEventParser.Kind.LONG_PRESS -> "长按"
        GestureEventParser.Kind.SUPER_LONG_PRESS -> "超长按"
        GestureEventParser.Kind.RAMP -> "超长按音量递进"
    }

    private fun dispatch(
        context: Context?,
        config: GestureConfig,
        side: GestureSide,
        state: GestureState,
        gesture: GestureType,
        raw: String,
    ) {
        // 同上：state 进 key，通话/媒体两态去抖互不影响。
        val key = "${side.value}/${state.value}/${gesture.value}"
        val now = SystemClock.elapsedRealtime()
        if (key == lastGesture && now - lastGestureMs < REPEAT_WINDOW_MS) {
            ModuleLog.d(context, TAG, "重复上报已忽略: $key raw=[$raw]")
            return
        }
        lastGesture = key
        lastGestureMs = now

        val function = config.functionOf(side, state, gesture)
        ModuleLog.i(
            context,
            TAG,
            "手势 ${side.cn()} · ${gesture.cn()} · ${state.cn()} → ${function.cn()} raw=[$raw]",
        )
        if (function == GestureFunction.NONE) return

        if (LocalActionGuard.wasHandledLocally(function)) {
            ModuleLog.i(context, TAG, "跳过 ${function.cn()}：耳机已在本地执行（AVRCP 上报），避免重复切歌")
            return
        }

        executeAsync(context, function)
    }

    /**
     * 把动作丢到 [gestureExecutor] 异步执行，读线程立即返回。
     * 去抖判定在提交前同步完成（见上方各调用点），不会被执行耗时影响。
     */
    private fun executeAsync(context: Context?, function: GestureFunction) {
        if (function == GestureFunction.NONE) return
        gestureExecutor.execute {
            try {
                if (!execute(context, function)) {
                    ModuleLog.w(context, TAG, "动作 ${function.cn()} 未能执行（缺少权限或系统接口不可用）")
                }
            } catch (t: Throwable) {
                ModuleLog.e(context, TAG, "动作 ${function.cn()} 执行异常: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
    }

    private fun sideLabel(side: GestureEventParser.Side): String =
        if (side == GestureEventParser.Side.LEFT) "左耳" else "右耳"

    /**
     * Executes a bound function inside the hooked Bluetooth process.
     *
     * Media transport goes through [MediaControl], which the module already uses; earbud-side settings
     * reuse the existing [OppoPodsAction] broadcasts so there is one code path talking to the headset.
     */
    private fun execute(context: Context?, function: GestureFunction): Boolean = when (function) {
        GestureFunction.NONE -> true
        GestureFunction.PLAY_PAUSE -> {
            MediaControl.sendPlayPause()
            true
        }
        GestureFunction.NEXT_TRACK -> {
            MediaControl.sendNext()
            true
        }
        GestureFunction.PREVIOUS_TRACK -> {
            MediaControl.sendPrevious()
            true
        }
        GestureFunction.VOLUME_UP -> adjustVolume(context, AudioManager.ADJUST_RAISE)
        GestureFunction.VOLUME_DOWN -> adjustVolume(context, AudioManager.ADJUST_LOWER)
        GestureFunction.ANC_TOGGLE -> {
            sendToPodsProcess(context, OppoPodsAction.ACTION_CYCLE_ANC)
            true
        }
        GestureFunction.GAME_MODE -> {
            sendToApp(context, OppoPodsAction.ACTION_GESTURE_TOGGLE_GAME_MODE)
            true
        }
        // 蓝牙自拍杆是 HID 设备，快门键发送的是 Consumer Page 0x0C / Usage 0xE9，Android 侧映射为
        // KEYCODE_VOLUME_UP（相机前台时按「音量键功能」设置执行）。所以这里注入的也是
        // KEYCODE_VOLUME_UP；KEYCODE_CAMERA 作为备选键值（部分相机直接监听它）。
        GestureFunction.PHOTO_ASSIST -> injectCameraKey(context)
        // No public API is reachable for these from the Bluetooth process on HyperOS: the assistant
        // intent and the call controls are both gated to a foreground / default-dialer process.
        GestureFunction.VOICE_ASSISTANT,
        GestureFunction.ANSWER_CALL,
        GestureFunction.HANG_UP_CALL,
        GestureFunction.REJECT_CALL,
        -> {
            ModuleLog.w(context, TAG, "${function.cn()} 在当前进程不可用：HyperOS 未向蓝牙进程开放该接口")
            false
        }
    }

    /**
     * 拍照辅助：模拟蓝牙自拍杆的快门键。
     *
     * 键值取自自拍杆实测：HID Consumer Page 0x0C / Usage 0xE9 → KEYCODE_VOLUME_UP（相机前台时按
     * 「音量键功能」= 快门执行），KEYCODE_CAMERA 作为部分相机直接监听时的备选。
     */
    private fun injectCameraKey(context: Context?): Boolean {
        if (context == null) return false
        val appContext = context.applicationContext ?: context
        val injected = runCatching {
            val inputManager = android.hardware.input.InputManager::class.java
                .getMethod("getInstance")
                .invoke(null)
            val inject = android.hardware.input.InputManager::class.java.declaredMethods.firstOrNull {
                it.name == "injectInputEvent"
            }?.apply { isAccessible = true } ?: throw NoSuchMethodException("injectInputEvent")
            // 两个键值只发一组：VOLUME_UP 成功就不必再发 CAMERA，否则相机会收到两次快门。
            injectCameraKeyWith(appContext, inject, inputManager, android.view.KeyEvent.KEYCODE_VOLUME_UP) ||
                injectCameraKeyWith(appContext, inject, inputManager, android.view.KeyEvent.KEYCODE_CAMERA)
        }.getOrElse { e ->
            ModuleLog.w(
                appContext,
                TAG,
                "InputManager 注入不可用: ${e.javaClass.simpleName}: ${e.message.orEmpty()}，改走媒体键通道",
            )
            false
        }
        if (injected) {
            ModuleLog.i(appContext, TAG, "拍照键已注入（KEYCODE_VOLUME_UP）")
            return true
        }
        // 媒体键通道是公开 API，不需要 INJECT_EVENTS；同样先 VOLUME_UP，失败再试 CAMERA。
        val dispatched = dispatchCameraMediaKey(appContext, android.view.KeyEvent.KEYCODE_VOLUME_UP) ||
            dispatchCameraMediaKey(appContext, android.view.KeyEvent.KEYCODE_CAMERA)
        if (dispatched) {
            ModuleLog.i(appContext, TAG, "拍照键已通过媒体键通道分发（InputManager 注入被拒）")
        } else {
            ModuleLog.e(
                appContext,
                TAG,
                "拍照键注入失败：InputManager 与媒体键通道都不可用" +
                    "（HyperOS 可能未给蓝牙进程权限，或相机未在前台/未把音量键设为快门）",
            )
        }
        return true
    }

    private fun injectCameraKeyWith(
        context: Context,
        inject: java.lang.reflect.Method,
        inputManager: Any,
        keyCode: Int,
    ): Boolean {
        val keyEventClass = android.view.KeyEvent::class.java
        val ctor = keyEventClass.getConstructor(
            Long::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!,
        )
        val downTime = android.os.SystemClock.uptimeMillis()
        val down = ctor.newInstance(downTime, downTime, android.view.KeyEvent.ACTION_DOWN, keyCode)
        val up = ctor.newInstance(downTime, downTime + 60L, android.view.KeyEvent.ACTION_UP, keyCode)
        val first = inject.invoke(inputManager, down, 0) as? Boolean ?: false
        Thread.sleep(60)
        val second = inject.invoke(inputManager, up, 0) as? Boolean ?: false
        ModuleLog.i(context, TAG, "注入 keyCode=$keyCode 结果 down=$first up=$second")
        return first && second
    }

    /**
     * 公开 API：把按键当媒体键分发。返回「已分发」语义——dispatchMediaKeyEvent 本身
     * 不返回投递结果，这里 true 只代表调用成功发出，不保证媒体会话真的收到了；
     * 实际效果以日志中后续媒体会话行为为准。
     */
    private fun dispatchCameraMediaKey(context: Context, keyCode: Int): Boolean {
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        return runCatching {
            val downTime = SystemClock.uptimeMillis()
            val down = android.view.KeyEvent(downTime, downTime, android.view.KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = android.view.KeyEvent(downTime, downTime + 60L, android.view.KeyEvent.ACTION_UP, keyCode, 0)
            audio.dispatchMediaKeyEvent(down)
            Thread.sleep(60)
            audio.dispatchMediaKeyEvent(up)
            ModuleLog.i(context, TAG, "媒体键通道已分发 keyCode=$keyCode")
            true
        }.getOrElse { e ->
            ModuleLog.w(context, TAG, "媒体键分发失败 keyCode=$keyCode: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    private fun adjustVolume(context: Context?, direction: Int): Boolean {
        val audio = context?.getSystemService(AudioManager::class.java)
        // adjustStreamVolume needs MODIFY_AUDIO_SETTINGS, which a module cannot obtain inside the
        // Bluetooth process; try it and fall back to a media volume key, which behaves the same for
        // the user.
        val applied = runCatching {
            audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        }.getOrNull()
        if (applied != null) return true
        if (direction == AudioManager.ADJUST_RAISE) {
            MediaControl.sendVolumeUp()
        } else {
            MediaControl.sendVolumeDown()
        }
        return true
    }

    /** Earbud settings must be applied by the process that owns the RFCOMM socket. */
    private fun sendToPodsProcess(context: Context?, action: String) {
        context ?: return
        runCatching {
            context.sendBroadcast(
                android.content.Intent(action)
                    .setPackage("com.android.bluetooth")
                    .addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND)
            )
        }
    }

    /** Actions whose receiver lives in the module app (they touch app-level state). */
    private fun sendToApp(context: Context?, action: String) {
        context ?: return
        runCatching {
            context.sendBroadcast(
                android.content.Intent(action)
                    .setPackage(moe.chenxy.oppopods.BuildConfig.APPLICATION_ID)
                    .addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND)
            )
        }
    }
}

/**
 * Prevents one press from skipping two tracks.
 *
 * The bud is the AVRCP controller for its own HeyMelody action, so a double tap bound to 下一首
 * already skips once by the time the RFCOMM report arrives. The Bluetooth process sees that skip as
 * a media-session event; recording the last one lets the dispatch be dropped instead of repeating it.
 * Play/pause needs no such guard because a media key toggle is idempotent against the AVRCP toggle.
 */
internal object LocalActionGuard {
    private const val TAG = "OppoPods-Gesture"

    /** Window in which a media-session event is attributed to the earbud's own action. */
    private const val WINDOW_MS = 1200L

    private var lastTransport: String = ""
    private var lastTransportMs: Long = 0L

    /** Called from the media-session hook whenever the active session skips to another track. */
    fun noteTransport(action: String) {
        lastTransport = action
        lastTransportMs = SystemClock.elapsedRealtime()
    }

    fun wasHandledLocally(function: GestureFunction): Boolean {
        val action = when (function) {
            GestureFunction.NEXT_TRACK -> "next"
            GestureFunction.PREVIOUS_TRACK -> "previous"
            else -> return false
        }
        if (lastTransport != action) return false
        return SystemClock.elapsedRealtime() - lastTransportMs <= WINDOW_MS
    }

    fun reset() {
        lastTransport = ""
        lastTransportMs = 0L
    }
}

// Plain-text names for log lines. The UI-facing label() helpers in GesturePage.kt are @Composable
// and cannot be called from the hooked Bluetooth process, so a small non-UI map lives here.
internal fun GestureSide.cn(): String = if (this == GestureSide.LEFT) "左耳" else "右耳"

internal fun GestureState.cn(): String = if (this == GestureState.MEDIA) "非通话状态" else "通话状态"

internal fun GestureType.cn(): String = when (this) {
    GestureType.SINGLE_TAP -> "单击"
    GestureType.DOUBLE_TAP -> "双击"
    GestureType.TRIPLE_TAP -> "三击"
    GestureType.LONG_PRESS -> "长按"
    GestureType.SUPER_LONG_PRESS -> "超长按"
}

internal fun GestureFunction.cn(): String = when (this) {
    GestureFunction.NONE -> "无操作"
    GestureFunction.PLAY_PAUSE -> "播放/暂停"
    GestureFunction.PREVIOUS_TRACK -> "上一首"
    GestureFunction.NEXT_TRACK -> "下一首"
    GestureFunction.ANC_TOGGLE -> "切换降噪"
    GestureFunction.VOLUME_UP -> "增加音量"
    GestureFunction.VOLUME_DOWN -> "音量减"
    GestureFunction.VOICE_ASSISTANT -> "语音助手"
    GestureFunction.GAME_MODE -> "游戏模式"
    GestureFunction.PHOTO_ASSIST -> "拍照辅助"
    GestureFunction.ANSWER_CALL -> "接听电话"
    GestureFunction.HANG_UP_CALL -> "挂断电话"
    GestureFunction.REJECT_CALL -> "拒接电话"
}
