package moe.chenxy.oppopods.ui.pages

import android.content.Context
import android.content.Intent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.gesture.GestureCaptureSession
import moe.chenxy.oppopods.gesture.GestureConfig
import moe.chenxy.oppopods.gesture.GestureFunction
import moe.chenxy.oppopods.gesture.GestureSignalTracker
import moe.chenxy.oppopods.gesture.GestureSide
import moe.chenxy.oppopods.gesture.GestureState
import moe.chenxy.oppopods.gesture.GestureType
import moe.chenxy.oppopods.pods.RfcommController
import moe.chenxy.oppopods.ui.dialogs.GestureFunctionPickerDialog
import moe.chenxy.oppopods.ui.dialogs.GestureRecordingDialog
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * HeyMelody-style gesture page.
 *
 * Layout mirrors the official app: a left/right segmented control on top, a preview warning card,
 * then the "超长按" switch and two status sections ("非通话状态" / "通话状态"). Every section is a card
 * with one row per gesture whose bound action is shown on the right; tapping a row opens the action
 * picker. Since the super-long-press switch was removed, every row stays editable.
 */
@Composable
fun GesturePage(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    config: GestureConfig,
    captureEventCount: Int,
    onConfigChange: (GestureConfig) -> Unit,
) {
    var side by remember { mutableStateOf(GestureSide.RIGHT) }
    var pickerTarget by remember { mutableStateOf<PickerTarget?>(null) }
    var recordingTarget by remember { mutableStateOf<PickerTarget?>(null) }
    val context = LocalContext.current
    val gesturePrefs = remember {
        context.getSharedPreferences(
            moe.chenxy.oppopods.gesture.GestureStore.PREFS_NAME,
            android.content.Context.MODE_PRIVATE,
        )
    }
    // Recording mode is opt-in: with it off, picking a function just saves the binding (normal
    // operation); with it on, confirming the picker also opens the capture window so the physical
    // press gets tagged for protocol work. (开关已移至「日志调试」页)
    var recordingMode by remember {
        mutableStateOf(gesturePrefs.getBoolean(KEY_RECORDING_MODE, false))
    }

    // While this page is visible, ask the Bluetooth process to keep the link hot (like 欢律):
    // reconnect immediately if down + 10s heartbeat. Restore normal communication on exit.
    androidx.compose.runtime.DisposableEffect(Unit) {
        fun broadcastToBt(intent: android.content.Intent) {
            listOf("com.android.bluetooth", "com.xiaomi.bluetooth").forEach { pkg ->
                runCatching {
                    context.sendBroadcast(
                        intent.setPackage(pkg).addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND),
                    )
                }
            }
        }
        broadcastToBt(
            android.content.Intent(moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction.ACTION_GESTURE_EDIT_ACTIVE)
                .putExtra("active", true),
        )
        onDispose {
            broadcastToBt(
                android.content.Intent(moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction.ACTION_GESTURE_EDIT_ACTIVE)
                    .putExtra("active", false),
            )
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 12.dp,
            start = 12.dp,
            end = 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TabRowWithContour(
                tabs = listOf(
                    stringResource(R.string.gesture_side_left),
                    stringResource(R.string.gesture_side_right),
                ),
                selectedTabIndex = side.ordinal,
                onTabSelected = { side = if (it == 0) GestureSide.LEFT else GestureSide.RIGHT },
            )
        }

        item(key = "native-title") {
            SmallTitle(text = "耳机原生手势（写入耳机固件）")
        }
        item(key = "native-card") {
            NativeGestureCard(side)
        }

        item {
            Card {
                // 2026-12-05 移除"超长按"开关：超长按功能由耳机固件本地执行（0x0401 按键表），
                // 与该开关无关；且 02/06 触控帧已改为不执行（见 Packets.kt），开关失去实际作用。
                // 2.2.90 的「录入模式」原本挂在其「日志调试」页；原作者工程没有该页，
                // 这里把开关放回手势页，否则录制/抓包功能不可达。
                SwitchPreference(
                    title = stringResource(R.string.gesture_recording_mode_title),
                    summary = stringResource(R.string.gesture_recording_mode_summary),
                    checked = recordingMode,
                    onCheckedChange = {
                        recordingMode = it
                        gesturePrefs.edit().putBoolean(KEY_RECORDING_MODE, it).apply()
                        if (it) GestureSignalTracker.start(context) else GestureSignalTracker.stop(context)
                    },
                )
            }
        }

        GestureState.entries.forEach { state ->
            item(key = "${side.value}-${state.value}-title") {
                SmallTitle(
                    text = stringResource(
                        if (state == GestureState.MEDIA) R.string.gesture_state_media else R.string.gesture_state_call
                    )
                )
            }
            item(key = "${side.value}-${state.value}-card") {
                Card {
                    GestureType.displayOrder.forEach { gesture ->
                        val function = config.functionOf(side, state, gesture)
                        BasicComponent(
                            title = gesture.label(),
                            summary = gesture.summary(),
                            onClick = { pickerTarget = PickerTarget(side, state, gesture) },
                            endActions = {
                                Text(
                                    text = function.label(),
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            },
                        )
                    }
                }
            }
            item(key = "${side.value}-${state.value}-hint") {
                Text(
                    text = stringResource(
                        if (state == GestureState.MEDIA) {
                            R.string.gesture_state_media_summary
                        } else {
                            R.string.gesture_state_call_summary
                        }
                    ),
                    modifier = Modifier.padding(horizontal = 8.dp),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }

        item {
            Card {
                BasicComponent(
                    title = stringResource(R.string.gesture_reset),
                    summary = stringResource(R.string.gesture_summary),
                    onClick = { onConfigChange(config.resetToDefault()) },
                )
            }
        }
    }

    pickerTarget?.let { target ->
        GestureFunctionPickerDialog(
            show = true,
            side = target.side,
            state = target.state,
            gesture = target.gesture,
            selected = config.functionOf(target.side, target.state, target.gesture),
            onDismissRequest = { pickerTarget = null },
            onSelect = { function ->
                onConfigChange(config.withFunction(target.side, target.state, target.gesture, function))
                pickerTarget = null
                if (!recordingMode) return@GestureFunctionPickerDialog
                // Recording mode: right after a binding is chosen, offer to record the physical
                // gesture. The label is fixed here, before any press, which is what makes the
                // exported log conclusive instead of a timestamp puzzle. The capture runs in the
                // Bluetooth process, so the window is forwarded to it as well.
                GestureCaptureSession.begin(context, target.gesture, target.side, target.state)
                context.sendBroadcast(
                    Intent(OppoPodsAction.ACTION_GESTURE_CAPTURE_CHANGED)
                        .setPackage(context.packageName)
                        .putExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_GESTURE, target.gesture.value)
                        .putExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_SIDE, target.side.value)
                        .putExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_STATE, target.state.value)
                        .putExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_OPEN, true),
                )
                recordingTarget = target
            },
        )
    }

    recordingTarget?.let { target ->
        GestureRecordingDialog(
            show = true,
            gesture = target.gesture,
            side = target.side,
            onFinish = {
                GestureCaptureSession.finish(context)
                context.sendBroadcast(
                    Intent(OppoPodsAction.ACTION_GESTURE_CAPTURE_CHANGED)
                        .setPackage(context.packageName)
                        .putExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_OPEN, false),
                )
                recordingTarget = null
            },
            onCancel = {
                GestureCaptureSession.cancel(context)
                context.sendBroadcast(
                    Intent(OppoPodsAction.ACTION_GESTURE_CAPTURE_CHANGED)
                        .setPackage(context.packageName)
                        .putExtra(OppoPodsAction.EXTRA_GESTURE_CAPTURE_OPEN, false),
                )
                recordingTarget = null
            },
        )
    }
}

private data class PickerTarget(
    val side: GestureSide,
    val state: GestureState,
    val gesture: GestureType,
)

@Composable
internal fun GestureType.label(): String = when (this) {
    GestureType.SINGLE_TAP -> stringResource(R.string.gesture_single_tap)
    GestureType.DOUBLE_TAP -> stringResource(R.string.gesture_double_tap)
    GestureType.TRIPLE_TAP -> stringResource(R.string.gesture_triple_tap)
    GestureType.LONG_PRESS -> stringResource(R.string.gesture_long_press)
    GestureType.SUPER_LONG_PRESS -> stringResource(R.string.gesture_super_long_press)
}

@Composable
internal fun GestureType.summary(): String = when (this) {
    GestureType.SINGLE_TAP -> stringResource(R.string.gesture_single_tap_desc)
    GestureType.DOUBLE_TAP -> stringResource(R.string.gesture_double_tap_desc)
    GestureType.TRIPLE_TAP -> stringResource(R.string.gesture_triple_tap_desc)
    GestureType.LONG_PRESS -> stringResource(R.string.gesture_long_press_desc)
    GestureType.SUPER_LONG_PRESS -> stringResource(R.string.gesture_super_long_press_desc)
}

@Composable
internal fun GestureFunction.label(): String = when (this) {
    GestureFunction.NONE -> stringResource(R.string.gesture_fn_none)
    GestureFunction.PLAY_PAUSE -> stringResource(R.string.gesture_fn_play_pause)
    GestureFunction.PREVIOUS_TRACK -> stringResource(R.string.gesture_fn_previous_track)
    GestureFunction.NEXT_TRACK -> stringResource(R.string.gesture_fn_next_track)
    GestureFunction.ANC_TOGGLE -> stringResource(R.string.gesture_fn_anc_toggle)
    GestureFunction.VOLUME_UP -> stringResource(R.string.gesture_fn_volume_up)
    GestureFunction.VOLUME_DOWN -> stringResource(R.string.gesture_fn_volume_down)
    GestureFunction.VOICE_ASSISTANT -> stringResource(R.string.gesture_fn_voice_assistant)
    GestureFunction.GAME_MODE -> stringResource(R.string.gesture_fn_game_mode)
    GestureFunction.PHOTO_ASSIST -> stringResource(R.string.gesture_fn_photo_assist)
    GestureFunction.ANSWER_CALL -> stringResource(R.string.gesture_fn_answer_call)
    GestureFunction.HANG_UP_CALL -> stringResource(R.string.gesture_fn_hang_up_call)
    GestureFunction.REJECT_CALL -> stringResource(R.string.gesture_fn_reject_call)
}

@Composable
internal fun GestureSide.label(): String = stringResource(
    if (this == GestureSide.LEFT) R.string.gesture_side_left else R.string.gesture_side_right
)

@Composable
internal fun GestureState.label(): String = stringResource(
    if (this == GestureState.MEDIA) R.string.gesture_state_media else R.string.gesture_state_call
)

/** Persisted flag: when true, picking a function also opens the gesture recording window. */
private const val KEY_RECORDING_MODE = "recording_mode_enabled"

/**
 * Native (firmware) gesture bindings read from the buds via 0x0108/0x8108 and written back
 * via 0x0401 — the same commands 欢律 uses. Tap a row to pick a new function for that gesture.
 */
@Composable
private fun NativeGestureCard(side: GestureSide) {
    val context = LocalContext.current
    val stateBindings = RfcommController.nativeKeyBindings
    // Live updates: the Bluetooth process pushes the decoded 0x8108 table via an ungated
    // broadcast (sendAppStatusBroadcast's foreground gating dropped it before).
    var pushedBindings by remember { mutableStateOf<List<moe.chenxy.oppopods.pods.NativeKeyBinding>>(emptyList()) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                val records = intent?.getStringExtra("records").orEmpty()
                pushedBindings = records.split(";").mapNotNull { part ->
                    val p = part.split(",")
                    if (p.size == 3) runCatching {
                        moe.chenxy.oppopods.pods.NativeKeyBinding(p[0].toInt(), p[1].toInt(), p[2].toInt())
                    }.getOrNull() else null
                }
                moe.chenxy.oppopods.debug.ModuleLog.i(
                    context, "OppoPods-Gesture", "原生手势: 收到按键表广播 ${pushedBindings.size} 条",
                )
            }
        }
        context.registerReceiver(
            receiver,
            android.content.IntentFilter(
                moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction.ACTION_NATIVE_KEY_CONFIG
            ),
            Context.RECEIVER_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    // 旧实现用一个 1.5s 的无限 tick 强制重组来"兜底刷新"按键表：即使数据一次都没变，
    // 这个页面也会每 1.5s 重组一次，退到后台同样不停。改为进入页面读一次快照，
    // 之后只由 0x8108 回推广播（上面的 receiver）驱动刷新。
    val prefsBindings = remember {
        runCatching {
            context.getSharedPreferences(moe.chenxy.oppopods.config.ConfigManager.PREFS_NAME, android.content.Context.MODE_PRIVATE)
                .getString("native_key_bindings", null)
                ?.split(";")
                ?.mapNotNull { part ->
                    val p = part.split(",")
                    if (p.size == 3) moe.chenxy.oppopods.pods.NativeKeyBinding(
                        p[0].toInt(), p[1].toInt(), p[2].toInt()
                    ) else null
                }
        }.getOrNull().orEmpty()
    }
    val bindings = (pushedBindings.ifEmpty { stateBindings }).ifEmpty { prefsBindings }
    var pickKey by remember { mutableStateOf<Int?>(null) }
    var writingKey by remember { mutableStateOf<Int?>(null) }
    // New table arrived → the write cycle is over, clear the "写入中…" marker.
    androidx.compose.runtime.LaunchedEffect(bindings) { writingKey = null }
    // Left/right are separate buds with separate rows — switching sides must never inherit
    // the other side's "写入中…" marker.
    androidx.compose.runtime.LaunchedEffect(side) { writingKey = null }
    // Safety net: if no table update arrives within 12s the write failed — never spin forever.
    androidx.compose.runtime.LaunchedEffect(writingKey) {
        if (writingKey != null) {
            kotlinx.coroutines.delay(12_000)
            writingKey = null
        }
    }
    // 进入手势卡即开启周期性查询，离开页面（组合销毁）由 LaunchedEffect 协程取消自动停止。
    // UI 进程内没有 RFCOMM socket，直接调 queryKeyConfig() 是静默空操作（真机抓帧证实：
    // 0x8108 只在连接瞬间发一次，手势页错过广播后永远显示「未读到按键表」）。
    // 修复：向蓝牙进程广播 ACTION_KEY_CONFIG_QUERY，由持有 socket 的进程代发 0x0108。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            listOf("com.android.bluetooth", "com.xiaomi.bluetooth").forEach { pkg ->
                runCatching {
                    context.sendBroadcast(
                        android.content.Intent(moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction.ACTION_KEY_CONFIG_QUERY)
                            .setPackage(pkg)
                            .addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND),
                    )
                }
            }
            kotlinx.coroutines.delay(5_000)
        }
    }

    val sideByte = if (side == GestureSide.LEFT) 1 else 2
    val rows = listOf(
        0x0101 to "单击",
        0x0102 to "双击",
        0x0103 to "三击",
        0x0104 to "长按",
        0x0106 to "超长按",
    )
    Card {
        if (bindings.isEmpty()) {
            BasicComponent(title = "耳机原生手势", summary = "未读到按键表（耳机连接后自动读取）", enabled = false)
        } else {
            Text(
                text = "已读取 ${bindings.size} 条绑定，点行修改并写入耳机固件",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            rows.forEach { (key, label) ->
                val current = bindings.firstOrNull { it.side == sideByte && it.key == key }
                BasicComponent(
                    title = label,
                    summary = "写入耳机固件，与欢律等效",
                    onClick = {
                        moe.chenxy.oppopods.debug.ModuleLog.i(
                            context, "OppoPods-Gesture", "原生手势: 打开功能选择器 ${label} key=0x%04X".format(key)
                        )
                        pickKey = key
                    },
                    endActions = {
                        Text(
                            text = if (writingKey == key) "写入中…" else nativeValueLabel(current?.value),
                            fontSize = 14.sp,
                            maxLines = 1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    },
                )
            }
        }
    }

    pickKey?.let { key ->
        val options = buildList {
            add(0x01 to "播放/暂停")
            add(0x03 to "语音助手")
            add(0x05 to "上一首")
            add(0x06 to "下一首")
            add(0x08 to "降噪/通透")
            // 增加音量 = 0x0B（90 版真机 0x8108 回读验证：右耳超长按 key=0x0106 → value=0x0B）。
            add(0x0B to "增加音量")
            add(0x0C to "减小音量")
            // 实测（用户 2.2.60 反馈）：0x11 写入后耳机语音播报"游戏模式" → 0x11 = 游戏模式。
            // 早期抓包注释"11=camera"有误。拍照辅助真实键值待欢律抓包（见下）。
            add(0x11 to "游戏模式")
        }
        top.yukonga.miuix.kmp.window.WindowDialog(
            show = true,
            title = "选择功能（${if (side == GestureSide.LEFT) "左耳" else "右耳"}）",
            onDismissRequest = { pickKey = null },
        ) {
            Column {
                options.forEach { (value, label) ->
                    BasicComponent(
                        title = label,
                        onClick = {
                            moe.chenxy.oppopods.debug.ModuleLog.i(
                                context, "OppoPods-Gesture",
                                "原生手势: 选中 ${label} value=0x%02X，发送写入".format(value),
                            )
                            writingKey = key
                            // The socket lives in the Bluetooth process — forward the write as a
                            // broadcast instead of calling the local (socket-less) controller.
                            listOf("com.android.bluetooth", "com.xiaomi.bluetooth").forEach { pkg ->
                                runCatching {
                                    context.sendBroadcast(
                                        android.content.Intent(moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction.ACTION_KEY_BINDING_SET)
                                            .setPackage(pkg)
                                            .addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND)
                                            .putExtra("side", sideByte)
                                            .putExtra("key", key)
                                            .putExtra("value", value),
                                    )
                                }
                            }
                            pickKey = null
                        },
                    )
                }
            }
        }
    }
    // keep context referenced for lint symmetry
    @Suppress("UNUSED_EXPRESSION") context
}

internal fun nativeValueLabel(value: Int?): String = when (value) {
    0x01 -> "播放/暂停"
    0x03 -> "语音助手"
    0x05 -> "上一首"
    0x06 -> "下一首"
    0x08 -> "降噪/通透"
    0x0B -> "增加音量"
    0x0C -> "减小音量"
    0x11 -> "游戏模式"
    null -> "未知"
    else -> "0x%02X".format(value)
}
