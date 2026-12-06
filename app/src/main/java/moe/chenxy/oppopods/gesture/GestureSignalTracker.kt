package moe.chenxy.oppopods.gesture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import moe.chenxy.oppopods.debug.ModuleLog
import moe.chenxy.oppopods.pods.GestureEventParser
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction

/**
 * Records touch frames so one press can be lined up with the packets it produced.
 *
 * The protocol is known now (see [GestureEventParser]): every touch arrives as a 0x0204 frame whose
 * payload starts with 0xF1, and the class/code/side bytes identify the gesture. This tracker reuses
 * that parser instead of the earlier "candidate command code" table, so the capture list shows real
 * gesture names and cannot display a guessed label as if it were confirmed.
 *
 * Frames the parser cannot classify are still stored as raw entries — that is how single tap and
 * triple tap will be identified once they are pressed during a capture run.
 */
object GestureSignalTracker {
    const val TAG = "OppoPods-Gesture"

    data class CaptureEvent(
        val time: String,
        val side: String,
        val command: Int,
        val label: String,
        val raw: String,
    )

    private val events = ArrayDeque<CaptureEvent>(MAX_EVENTS)

    private const val MAX_EVENTS = 200

    @Volatile
    private var registered = false

    @Volatile
    private var active = false

    // The yield flag has to survive app restarts: the tester's workflow is "open HeyMelody first,
    // then come back to the app". Without persistence, returning to the app re-runs UI Init which
    // immediately reconnects and steals the line from HeyMelody before capture was even started.
    private const val PREFS_NAME = "oppopods_capture_yield"
    private const val KEY_ENABLED = "capture_yield_enabled"

    private fun prefs(context: Context?) =
        contextOf(context)?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun persistEnabled(context: Context?, enabled: Boolean) {
        prefs(context)?.edit()?.putBoolean(KEY_ENABLED, enabled)?.apply()
    }

    /** Whether the user left capture mode on (yield active) in a previous session. */
    fun isPersisted(context: Context?): Boolean = prefs(context)?.getBoolean(KEY_ENABLED, false) ?: false

    /** Re-arms the yield on app start if it was left on; safe to call repeatedly. */
    fun restoreIfEnabled(context: Context) {
        if (registered || !isPersisted(context)) return
        start(context)
    }

    /**
     * Re-sends the yield-active broadcast while capture is on. The hooked Bluetooth process can be
     * killed and restarted independently of the app; without this periodic re-assert its fresh
     * RfcommController would know nothing about the yield and grab the line back.
     */
    fun rebroadcastYield(context: Context) {
        if (!active) return
        contextOf(context)?.let { sendYield(it, active = true) }
    }

    private fun contextOf(context: Context?) = context?.applicationContext

    /** Start mirroring RFCOMM lines into the capture list. Safe to call repeatedly. */
    fun start(context: Context) {
        if (registered) return
        val app = contextOf(context) ?: return
        app.registerReceiver(receiver, IntentFilter(OppoPodsAction.ACTION_MODULE_LOG), Context.RECEIVER_EXPORTED)
        registered = true
        active = true
        persistEnabled(app, true)
        // RfcommLog is off by default and only the RFCOMM debug page used to turn it on. Without this
        // broadcast the hooked process never mirrors protocol frames, so a capture run would sit on
        // an empty list no matter how many times the bud is tapped.
        enableRfcommMirror(app)
        // The bud accepts exactly one RFCOMM client; if the module keeps auto-reconnecting it will
        // eventually steal the line from HeyMelody (2.2.15 proved this live). Tell the hooked
        // process to hold off for the whole capture run.
        sendYield(app, active = true)
        ModuleLog.i(app, TAG, "抓包模式已开启（让路中，重启应用也会保持；回欢律操作即可）")
    }

    fun stop(context: Context) {
        if (!registered) return
        runCatching { contextOf(context)?.unregisterReceiver(receiver) }
        registered = false
        active = false
        persistEnabled(context, false)
        // Keep the mirror running so frames produced right before "stop" still reach the buffer;
        // it is cheap (ring buffer of 200) and the debug page re-enables idempotently.
        contextOf(context)?.let { sendYield(it, active = false) }
    }

    fun isActive(): Boolean = active

    fun clear() {
        synchronized(events) { events.clear() }
    }

    private fun enableRfcommMirror(context: Context) {
        listOf("com.android.bluetooth", "com.xiaomi.bluetooth", "com.milink.service").forEach { pkg ->
            runCatching {
                context.sendBroadcast(
                    Intent(OppoPodsAction.ACTION_RFCOMM_LOG_CONNECT)
                        .setPackage(pkg)
                        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                )
            }
        }
    }

    private fun sendYield(context: Context, active: Boolean) {
        listOf("com.android.bluetooth", "com.xiaomi.bluetooth", "com.milink.service").forEach { pkg ->
            runCatching {
                context.sendBroadcast(
                    Intent(OppoPodsAction.ACTION_GESTURE_CAPTURE_YIELD)
                        .setPackage(pkg)
                        .putExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_YIELD_ACTIVE, active)
                        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                )
            }
        }
    }

    fun snapshot(): List<CaptureEvent> = synchronized(events) { events.toList() }

    /** Compact multi-line block appended to the exported log. */
    fun render(): String = buildString {
        appendLine()
        appendLine("# ===== 手势抓包（按已破译协议解析） =====")
        val list = snapshot()
        if (list.isEmpty()) {
            appendLine("# 本次未捕获到手势事件。请确认：耳机已连接、已点按“开始抓包”、并按下了耳机。")
        } else {
            list.forEach { appendLine("# ${it.time}  ${it.side}  ${it.label}  raw=[${it.raw}]") }
        }
        appendLine("# 说明：已确认 双击 / 长按 / 超长按 的帧格式；单击与三击若没有独立帧，会以“未识别触控帧”或")
        appendLine("#      “耳机本地动作”列出，带上原始字节即可继续破译。")
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != OppoPodsAction.ACTION_MODULE_LOG) return
            val tag = intent.getStringExtra("tag").orEmpty()
            if (!tag.startsWith("OppoPods-AT")) return
            val message = intent.getStringExtra("message").orEmpty()
            val time = intent.getStringExtra("time").orEmpty()
            if (!message.startsWith("RX")) return

            val bytes = parseHex(message) ?: return
            // Only touch frames are interesting here; battery/ANC/status pushes are noise in a
            // capture list and would bury the gesture the tester just performed.
            if (!GestureEventParser.looksLikeTouch(bytes)) return

            val report = GestureEventParser.report(bytes)
            val side = when (report?.side) {
                GestureEventParser.Side.LEFT -> "左耳"
                GestureEventParser.Side.RIGHT -> "右耳"
                null -> "未知"
            }
            val label = when (report) {
                is GestureEventParser.Gesture -> report.kind.cn() + "（已识别）"
                is GestureEventParser.LocalAction -> "耳机本地动作 0x%02X（已识别）".format(report.action)
                is GestureEventParser.Repeat -> "手势附属帧 cls=%02X code=%02X".format(report.cls, report.code)
                is GestureEventParser.Unrecognised ->
                    "未知触控帧 cls=%02X code=%02X".format(report.cls, report.code)
                null -> "未识别触控帧（F1 开头）"
            }
            val event = CaptureEvent(
                time = time,
                side = side,
                command = 0x0204,
                label = label,
                raw = message,
            )
            // Feed the guided recording window as well. The label comes from the gesture the user
            // selected in the UI, not from a timestamp guess, which is what makes the exported
            // report conclusive.
            if (report != null) {
                GestureCaptureSession.record(GestureCaptureSession.sampleOf(report))
            }
            synchronized(events) {
                events.addLast(event)
                while (events.size > MAX_EVENTS) events.removeFirst()
            }
        }
    }

    private fun parseHex(message: String): ByteArray? = runCatching {
        val hex = message.substringAfterLast(' ').replace(" ", "")
        if (hex.length < 18 || hex.length % 2 != 0) return null
        ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }.getOrNull()

    private fun GestureEventParser.Kind.cn(): String = when (this) {
        GestureEventParser.Kind.TAP -> "点击（单/双击由固件区分）"
        GestureEventParser.Kind.TRIPLE_TAP -> "三击"
        GestureEventParser.Kind.LONG_PRESS -> "长按"
        GestureEventParser.Kind.SUPER_LONG_PRESS -> "超长按"
        GestureEventParser.Kind.RAMP -> "超长按音量递进"
    }
}
