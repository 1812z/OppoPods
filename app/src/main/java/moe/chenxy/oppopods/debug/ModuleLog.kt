package moe.chenxy.oppopods.debug

import android.content.Context
import android.content.Intent
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import moe.chenxy.oppopods.BuildConfig
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction

/**
 * Persistent in-memory log buffer shared by the module UI and every hooked process.
 *
 * Xposed hooks run inside `com.android.bluetooth`, `com.xiaomi.bluetooth` and `com.milink.service`,
 * so entries cannot be pulled out of `logcat` reliably after the fact. The ring buffer captures the
 * lines the user actually needs for debugging (LE Audio link, AT channel, gesture capture) and
 * mirrors them to the module app over a foreground broadcast so the export can happen from the UI.
 *
 * The buffer is intentionally independent from the Xposed `Log` object: `Log` is gated by the
 * configurable log level and only writes to the Xposed/LSPosed log, while debugging output must be
 * available even when the log level is set to "off" (the capture session runs on a debug firmware
 * image where the log level is often left at its default).
 */
object ModuleLog {
    const val MAX_ENTRIES = 3000
    private const val TAG = "OppoPods-Log"

    /** Tags whose lines are always buffered; other tags follow the configured log level. */
    private val ALWAYS_CAPTURED_PREFIXES = listOf("OppoPods-LEAudio", "OppoPods-AT", "OppoPods-Gesture")

    private val buffer = ArrayDeque<Entry>(MAX_ENTRIES)
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val fileFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

    private var nextId = 1L

    @Volatile
    private var dropped = 0

    data class Entry(
        val id: Long,
        val timeMillis: Long,
        val time: String,
        val level: String,
        val tag: String,
        val message: String,
    ) {
        fun format(): String = "$time $level/$tag: $message"
    }

    /** Absolute timestamp of the first entry still held by the buffer, or null when empty. */
    @Synchronized
    fun firstTimestamp(): Long? = buffer.firstOrNull()?.timeMillis

    @Synchronized
    fun lastTimestamp(): Long? = buffer.lastOrNull()?.timeMillis

    @Synchronized
    fun size(): Int = buffer.size

    @Synchronized
    fun droppedCount(): Int = dropped

    fun namePrefix(context: Context): String = fileFormat.format(Date())

    fun isAlwaysCaptured(tag: String): Boolean = ALWAYS_CAPTURED_PREFIXES.any { tag.startsWith(it) }

    /**
     * Record a line. [context] is only used to mirror the entry to the module app; hooks that run in
     * a remote process without a usable context still keep the entry in the local buffer.
     *
     * Entries recorded by the app process itself must pass `broadcast = false`: the app already
     * owns this buffer, and broadcasting would make [ModuleLogBridge] merge the line a second time
     * (the symptom is every `OppoPods-Log` line appearing twice in the export).
     */
    fun record(
        context: Context?,
        level: String,
        tag: String,
        message: String,
        broadcast: Boolean = true,
    ): Entry {
        val now = System.currentTimeMillis()
        val entry = synchronized(this) {
            val e = Entry(nextId++, now, timeFormat.format(Date(now)), level, tag, message)
            buffer.addLast(e)
            while (buffer.size > MAX_ENTRIES) {
                buffer.removeFirst()
                dropped++
            }
            e
        }

        if (broadcast && context != null && isRemoteProducer(context)) {
            runCatching { context.sendLogBroadcast(entry) }
        }
        return entry
    }

    /**
     * True when the caller is a hooked process rather than the module app.
     *
     * Hooked processes get the module prefs injected, but their package name is never the module's,
     * so comparing against [BuildConfig.APPLICATION_ID] is enough and avoids threading an extra
     * "origin" flag through every hook call site.
     */
    private fun isRemoteProducer(context: Context): Boolean =
        context.packageName != BuildConfig.APPLICATION_ID

    fun d(context: Context?, tag: String, message: String) = record(context, "D", tag, message)

    fun i(context: Context?, tag: String, message: String) = record(context, "I", tag, message)

    fun w(context: Context?, tag: String, message: String) = record(context, "W", tag, message)

    fun e(context: Context?, tag: String, message: String) = record(context, "E", tag, message)

    /** Snapshot used by the exporter; never holds the lock while formatting. */
    @Synchronized
    fun snapshot(): List<Entry> = buffer.toList()

    @Synchronized
    fun since(id: Long): List<Entry> = buffer.filter { it.id > id }

    /**
     * Clear the buffer. The clearing itself is logged afterwards ("日志已清理 by user") so an export
     * taken right after a clear still shows that the previous content was removed by the user.
     */
    @Synchronized
    fun clear(context: Context?, by: String = "user") {
        val removed = buffer.size
        buffer.clear()
        dropped = 0
        record(context, "I", TAG, "日志已清理 by $by（移除 $removed 条，清理前时间范围见上一次导出）")
    }

    /**
     * Mirror one entry to the module app.
     *
     * The target must be [BuildConfig.APPLICATION_ID], **not** [Context.getPackageName]: hooks run
     * inside `com.android.bluetooth` / `com.milink.service` / `com.xiaomi.bluetooth`, so the context
     * package name is the host package and the broadcast would be delivered to the host itself —
     * the app would never see a single hooked line.
     */
    private fun Context.sendLogBroadcast(entry: Entry) {
        Intent(OppoPodsAction.ACTION_MODULE_LOG).apply {
            setPackage(BuildConfig.APPLICATION_ID)
            putExtra("id", entry.id)
            putExtra("time", entry.time)
            putExtra("timeMillis", entry.timeMillis)
            putExtra("level", entry.level)
            putExtra("tag", entry.tag)
            putExtra("message", entry.message)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            sendBroadcast(this)
        }
    }

}
