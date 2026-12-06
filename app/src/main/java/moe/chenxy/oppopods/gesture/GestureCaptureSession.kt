package moe.chenxy.oppopods.gesture

import android.content.Context
import android.os.SystemClock
import moe.chenxy.oppopods.debug.ModuleLog
import moe.chenxy.oppopods.pods.GestureEventParser
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A guided recording session: one gesture is chosen in the UI, the user presses the earbud as many
 * times as they like, then confirms. Every touch frame that arrives in between is tagged with that
 * gesture, so the exported log can be read without guessing which press belonged to which row.
 *
 * This replaces the earlier "press each gesture three times and hope the timestamps line up"
 * workflow: with an explicit window per gesture, the label is authoritative and a single press is
 * enough to identify a frame.
 *
 * The session list lives in memory only; the report is appended to the exported log file, which is
 * the artefact the user hands back.
 */
object GestureCaptureSession {
    const val TAG = "OppoPods-Gesture"

    /** One recorded frame, tagged with the gesture that was being recorded. */
    @Serializable
    data class Sample(
        val gesture: String,
        val side: String,
        val startMs: Long,
        val label: String,
        val raw: String,
        val offsetMs: Long,
    )

    /** Result of one recording window: which gesture, and how many frames it produced. */
    data class Session(
        val gesture: GestureType,
        val side: GestureSide,
        val state: GestureState,
        val startedAt: String,
        val samples: List<Sample>,
    ) {
        val frames: Int get() = samples.size
    }

    private val sessions = mutableListOf<Session>()

    /** Frames of the window currently open; null when idle. */
    private var openGesture: GestureType? = null
    private var openSide: GestureSide = GestureSide.LEFT
    private var openState: GestureState = GestureState.MEDIA
    private var openStartedAt: String = ""
    private var openStartedElapsed: Long = 0L
    private var openSamples = mutableListOf<Sample>()

    @Volatile
    private var active = false

    /**
     * Monotonic clock in milliseconds. `SystemClock.elapsedRealtime()` is a stub in plain JVM unit
     * tests, so it is reached through this indirection and swapped there.
     */
    internal var clock: () -> Long = { SystemClock.elapsedRealtime() }

    fun isRecording(): Boolean = active

    fun currentGesture(): GestureType? = openGesture

    /** Start a window for [gesture]. Anything recorded before is kept. */
    fun begin(context: Context?, gesture: GestureType, side: GestureSide, state: GestureState) {
        openGesture = gesture
        openSide = side
        openState = state
        openStartedAt = timestamp()
        openStartedElapsed = clock()
        openSamples = mutableListOf()
        active = true
        ModuleLog.i(
            context,
            TAG,
            "录入开始：${side.cn()} · ${gesture.cn()}（${state.cn()}）——请在耳机上操作，完成后点“完成录入”",
        )
    }

    /** Close the open window and store it. Returns the finished session, or null when idle. */
    fun finish(context: Context?): Session? {
        val gesture = openGesture ?: return null
        active = false
        openGesture = null
        val session = Session(
            gesture = gesture,
            side = openSide,
            state = openState,
            startedAt = openStartedAt,
            samples = openSamples.toList(),
        )
        sessions += session
        openSamples = mutableListOf()
        ModuleLog.i(
            context,
            TAG,
            "录入结束：${session.side.cn()} · ${session.gesture.cn()} 捕获 ${session.frames} 帧",
        )
        return session
    }

    fun cancel(context: Context?) {
        if (openGesture != null) {
            ModuleLog.w(context, TAG, "录入已取消：${openGesture?.cn()}（未保存）")
        }
        openGesture = null
        active = false
        openSamples = mutableListOf()
    }

    fun clear() {
        sessions.clear()
        openSamples = mutableListOf()
        remoteReport = ""
    }

    fun snapshot(): List<Session> = sessions.toList()

    /** Frames captured in the open window, for the live list in the recording dialog. */
    fun currentSamples(): List<Sample> = openSamples.toList()

    fun currentSampleCount(): Int = openSamples.size

    /** True when a touch frame was accepted into the open window. */
    fun record(sample: Sample): Boolean {
        if (!active) return false
        openSamples += sample
        return true
    }

    fun offsetFromStart(): Long = clock() - openStartedElapsed

    /**
     * Human-readable report for the export file.
     *
     * Frames are grouped by their `cls/code` signature so one glance shows whether every press in a
     * window produced the same frame (a stable mapping) or several (the gesture is being split).
     */
    fun render(): String = buildString {
        appendLine()
        appendLine("# ===== 手势录入结果 =====")
        if (sessions.isEmpty()) {
            appendLine("# 本次未录入任何手势。")
            return@buildString
        }
        sessions.forEach { session ->
            appendLine(
                "# [${session.gesture.cn()} · ${session.side.cn()} · ${session.state.cn()}] " +
                    "开始=${session.startedAt} 共 ${session.frames} 帧",
            )
            if (session.samples.isEmpty()) {
                appendLine("#   未捕获到任何帧——该手势可能不上报，请在欢律里确认它已绑定功能")
                return@forEach
            }
            session.samples.forEachIndexed { index, sample ->
                appendLine(
                    "#   ${index + 1}. +${sample.offsetMs}ms  ${sample.label}  raw=[${sample.raw}]",
                )
            }
            // Signature summary: identical cls/code across presses proves a stable mapping.
            val signatures = session.samples
                .map { it.label }
                .groupingBy { it }
                .eachCount()
            appendLine("#   小结：" + signatures.entries.joinToString("，") { "${it.key}×${it.value}" })
        }
        appendLine("# 说明：标签来自录入时界面选中的手势，不需要靠时间戳去猜。")
    }

    /** Compact JSON copy, kept for the unit tests and for future offline analysis. */
    fun renderJson(): String {
        val payload = sessions.map { session ->
            mapOf(
                "gesture" to session.gesture.value,
                "side" to session.side.value,
                "state" to session.state.value,
                "samples" to session.samples,
            )
        }
        return json.encodeToString(payload)
    }

    private val json = Json { encodeDefaults = true }

    private fun timestamp(): String =
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())

    /**
     * Report produced inside the hooked Bluetooth process, shipped to the app for the export file.
     *
     * The two processes each own a [GestureCaptureSession]: the UI opens and closes the window, the
     * Bluetooth process is the one that actually sees the frames. Only the latter has samples, so
     * its report is pushed across and replaces whatever the UI accumulated when rendering.
     */
    @Volatile
    private var remoteReport: String = ""

    fun applyRemoteReport(report: String?) {
        if (!report.isNullOrBlank()) remoteReport = report
    }

    fun hasRemoteReport(): Boolean = remoteReport.isNotBlank()

    /** Report for the export file: the hooked process is authoritative when it has one. */
    fun renderCombined(): String =
        if (remoteReport.isNotBlank()) remoteReport else render()

    /** Clear the mirrored report as well, so a second export does not repeat the first run. */
    fun clearRemoteReport() {
        remoteReport = ""
    }

    /** Build a sample from a decoded report, resolving the gesture/side labels for the log. */
    fun sampleOf(report: GestureEventParser.Report): Sample {
        val label = when (report) {
            is GestureEventParser.Gesture -> report.kind.cn() + "（已识别）"
            is GestureEventParser.LocalAction -> "耳机本地动作 0x%02X".format(report.action)
            is GestureEventParser.Repeat -> "手势附属帧 cls=%02X code=%02X".format(report.cls, report.code)
            is GestureEventParser.Unrecognised ->
                "未知 cls=%02X code=%02X".format(report.cls, report.code)
        }
        return Sample(
            gesture = openGesture?.value.orEmpty(),
            side = if (report.side == GestureEventParser.Side.LEFT) GestureSide.LEFT.value else GestureSide.RIGHT.value,
            startMs = openStartedElapsed,
            label = label,
            raw = report.raw,
            offsetMs = offsetFromStart(),
        )
    }
}

// GestureType.cn() / GestureSide.cn() / GestureState.cn() live in GestureDispatcher.kt so the
// recording UI and the runtime dispatcher describe a gesture with exactly the same words.

private fun GestureEventParser.Kind.cn(): String = when (this) {
    GestureEventParser.Kind.TAP -> "点击（单/双击由固件区分）"
    GestureEventParser.Kind.TRIPLE_TAP -> "三击"
    GestureEventParser.Kind.LONG_PRESS -> "长按"
    GestureEventParser.Kind.SUPER_LONG_PRESS -> "超长按"
    GestureEventParser.Kind.RAMP -> "超长按音量递进"
}
