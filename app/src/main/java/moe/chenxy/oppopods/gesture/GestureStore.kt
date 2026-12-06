package moe.chenxy.oppopods.gesture

import android.content.Context
import android.content.SharedPreferences
import io.github.libxposed.service.XposedService
import kotlinx.serialization.json.Json
import moe.chenxy.oppopods.debug.ModuleLog

/**
 * Gesture storage, deliberately kept out of [moe.chenxy.oppopods.config.AppConfig].
 *
 * The gesture map is only consumed by the module UI for now (no hook reads it yet), so it must not
 * bump the serialized `config_json` payload every time a row changes: the Bluetooth process parses
 * that JSON on every config change and would otherwise re-log a "config changed" entry for a pure UI
 * edit. A dedicated key also lets the hook side start reading it later without a migration.
 */
object GestureStore {
    const val TAG = "OppoPods-Gesture"
    const val PREFS_NAME = "oppopods_gestures"
    const val KEY_CONFIG = "gesture_config_json"
    const val EXTRA_CONFIG_JSON = "config_json"

    /** Decode a JSON payload (e.g. shipped in a broadcast extra) into a config, updating cache. */
    fun decode(payload: String): GestureConfig? = runCatching {
        json.decodeFromString(GestureConfig.serializer(), payload).normalized()
    }.getOrNull()?.also { cached = it }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    private var cached: GestureConfig = GestureConfig()

    /**
     * 读取手势配置。
     *
     * 缺失/损坏时返回 null 而不是默认值：调用方必须保持现有配置继续生效。历史上这里静默
     * 回退到默认绑定，一次读错文件（或 remote prefs 不可靠）就等于把用户手势清空，且日志
     * 只有一行 W，用户只看到"设置保存了但不生效"。
     */
    fun load(prefs: SharedPreferences): GestureConfig? {
        val raw = prefs.getString(KEY_CONFIG, null) ?: run {
            // 首次使用（用户从未配置过）也算"无配置"：返回 null，由调用方决定是否用出厂绑定。
            ModuleLog.i(null, TAG, "gesture config key absent (prefs=${prefs.javaClass.name})，保持现有配置（首次安装属预期）")
            return null
        }
        val parsed = runCatching { json.decodeFromString(GestureConfig.serializer(), raw) }
            .getOrElse { error ->
                ModuleLog.e(null, TAG, "gesture config unreadable，保持现有配置: ${error.message}")
                return null
            }
            .normalized()
        // A mismatch between what was written and what a process reads back is the whole reason a
        // setting can appear saved yet have no effect, so surface the raw value at debug level.
        ModuleLog.d(
            null,
            TAG,
            "gesture config loaded: superLong=${parsed.superLongPressEnabled} rows=${parsed.bindings.size} " +
                "prefs=${prefs.javaClass.simpleName}",
        )
        cached = parsed
        return parsed
    }

    fun current(): GestureConfig = cached

    fun save(
        context: Context?,
        prefs: SharedPreferences,
        service: XposedService?,
        config: GestureConfig,
    ): GestureConfig {
        val normalized = config.normalized()
        cached = normalized
        val payload = json.encodeToString(GestureConfig.serializer(), normalized)
        prefs.edit().putString(KEY_CONFIG, payload).commit()
        // Mirror into the LSPosed remote preferences so the hooked Bluetooth process reads the same
        // layout. Without a service handle this silently does nothing and the bud keeps the old
        // map, so a failed mirror must be visible in the log instead of showing up later as
        // "the setting did not stick".
        val remote = service?.getRemotePreferences(PREFS_NAME)
        if (remote == null) {
            ModuleLog.w(
                context,
                TAG,
                "gesture config NOT mirrored: LSPosed service is null (service=$service); " +
                    "Bluetooth process will keep the previous map",
            )
        } else {
            val ok = remote.edit().putString(KEY_CONFIG, payload).commit()
            val readBack = remote.getString(KEY_CONFIG, null)
            if (!ok || readBack != payload) {
                ModuleLog.w(
                    context,
                    TAG,
                    "gesture config mirror failed: commit=$ok readBackMatches=${readBack == payload} " +
                        "remoteClass=${remote.javaClass.name}",
                )
            }
        }
        // Nudge the Bluetooth process that already owns an RFCOMM session: without this the new
        // binding only takes effect on the next connect, which makes testing feel broken.
        // Both packages are targeted because which one hosts RfcommController depends on the ROM;
        // sending to a single hardcoded package silently left the other process on the old map.
        context?.let { ctx ->
            listOf("com.android.bluetooth", "com.xiaomi.bluetooth").forEach { pkg ->
                runCatching {
                    ctx.sendBroadcast(
                        android.content.Intent(moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction.ACTION_GESTURE_CONFIG_CHANGED)
                            .setPackage(pkg)
                            .addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND)
                            // Carry the payload itself: the Bluetooth process cannot read the app's
                            // private prefs, and a remote-prefs read raced/failed before — shipping
                            // the JSON in the intent removes the storage dependency entirely.
                            .putExtra(EXTRA_CONFIG_JSON, payload)
                    )
                }
            }
        }
        ModuleLog.i(context, TAG, "gesture config saved: superLong=${normalized.superLongPressEnabled} rows=${normalized.bindings.size}")
        return normalized
    }

    /** Short "右耳/双击/下一首" style summary, used for log lines and QA checklists. */
    fun describe(config: GestureConfig, side: GestureSide, state: GestureState): String =
        GestureType.displayOrder.joinToString(", ") { gesture ->
            "$gesture=${config.functionOf(side, state, gesture)}"
        }
}
