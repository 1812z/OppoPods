package moe.chenxy.oppopods.ui.pages

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.artwork.ui.GestureEarbudPreview
import moe.chenxy.oppopods.pods.GestureAssignment
import moe.chenxy.oppopods.pods.GestureCapability
import moe.chenxy.oppopods.pods.GestureNoiseMode
import moe.chenxy.oppopods.pods.GestureProtocol
import moe.chenxy.oppopods.pods.GestureRow
import moe.chenxy.oppopods.ui.components.EarphoneFeatureLink
import moe.chenxy.oppopods.pods.functionFor
import moe.chenxy.oppopods.pods.reportedFunctionFor
import moe.chenxy.oppopods.ui.components.AppearanceCard
import moe.chenxy.oppopods.ui.components.AppearanceDropdown
import moe.chenxy.oppopods.ui.components.AppearanceMultiDropdown
import moe.chenxy.oppopods.ui.components.AppearanceTabs
import moe.chenxy.oppopods.utils.miuiStrongToast.data.OppoPodsAction
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text

private sealed interface GestureChange {
    data class Function(val row: GestureRow, val side: Int, val value: Int) : GestureChange
    data class Cycle(val type: Int, val mask: Int) : GestureChange
}

@Composable
internal fun GestureControlPage(
    address: String,
    connected: Boolean,
    capability: GestureCapability,
    earphone: EarphonePref?,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    var side by rememberSaveable(address) { mutableIntStateOf(1) }
    var leftPreviewAction by rememberSaveable(address) { mutableIntStateOf(0) }
    var rightPreviewAction by rememberSaveable(address) { mutableIntStateOf(0) }
    var assignments by remember(address, connected, capability) { mutableStateOf<List<GestureAssignment>?>(null) }
    var cycles by remember(address, connected, capability) { mutableStateOf(emptyMap<Int, Int>()) }
    var pending by remember(address, connected, capability) { mutableStateOf<GestureChange?>(null) }

    fun send(command: String, extras: Intent.() -> Unit = {}) {
        if (!connected) return
        context.sendBroadcast(Intent(OppoPodsAction.ACTION_GESTURE_COMMAND).apply {
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            putExtra("address", address)
            putExtra("command", command)
            extras()
        })
    }

    fun finish(confirmed: Boolean) {
        pending = null
        if (!confirmed) Toast.makeText(context, R.string.gesture_save_failed, Toast.LENGTH_SHORT).show()
    }

    DisposableEffect(context, address, connected, capability) {
        if (!connected || capability.rows.isEmpty()) return@DisposableEffect onDispose {}
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (!address.equals(intent?.getStringExtra("address"), ignoreCase = true)) return
                val packet = intent?.getByteArrayExtra("packet") ?: return
                when (val report = GestureProtocol.parse(packet)) {
                    is GestureProtocol.Report.Functions -> {
                        assignments = report.assignments
                        val change = pending as? GestureChange.Function
                        if (change != null &&
                            report.assignments.reportedFunctionFor(change.row, change.side) == change.value
                        ) {
                            finish(confirmed = true)
                        }
                    }
                    is GestureProtocol.Report.Cycle -> {
                        cycles = cycles + (report.type to report.mask)
                        val change = pending as? GestureChange.Cycle
                        if (change != null && change.type == report.type && change.mask == report.mask) {
                            finish(confirmed = true)
                        }
                    }
                    null -> Unit
                }
            }
        }
        context.registerReceiver(
            receiver, IntentFilter(OppoPodsAction.ACTION_PODS_GESTURE_REPORT), Context.RECEIVER_EXPORTED,
        )
        send("query")
        onDispose { context.unregisterReceiver(receiver) }
    }

    LaunchedEffect(pending) {
        if (pending != null) {
            delay(1_250)
            send("query")
            delay(2_000)
            finish(confirmed = false)
        }
    }

    var loadingTimedOut by remember(address, connected, capability) { mutableStateOf(false) }
    var loadAttempt by remember(address, connected, capability) { mutableIntStateOf(0) }
    val ready = (assignments != null || capability.rows.none { it.functions.isNotEmpty() }) &&
        (capability.noiseModes.isEmpty() || cycles.containsKey(capability.cycleType(side)))
    LaunchedEffect(connected, ready, loadAttempt) {
        loadingTimedOut = false
        if (connected && !ready) {
            if (loadAttempt > 0) send("query")
            delay(3_250)
            loadingTimedOut = true
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppearanceTabs(
            tabs = listOf(stringResource(R.string.gesture_left), stringResource(R.string.gesture_right)),
            selectedIndex = side - 1,
            onSelect = { side = it + 1 },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            inTopBar = false,
            enabled = connected,
        )
        AnimatedContent(
            targetState = side,
            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
            transitionSpec = {
                val direction = if (targetState > initialState) SlideDirection.Left else SlideDirection.Right
                val enter = slideIntoContainer(direction, tween(280)) { it / 3 } + fadeIn(tween(200))
                val exit = slideOutOfContainer(direction, tween(280)) { it / 3 } + fadeOut(tween(180))
                enter togetherWith exit
            },
            label = "Earbud gesture settings",
        ) { tabSide ->
            val active = tabSide == side
            val editable = connected && active
            val previewAction = if (tabSide == 1) leftPreviewAction else rightPreviewAction
            val previewRow = if (previewAction == 0) {
                capability.rows.firstOrNull { !it.isCall && it.wireAction == 1 }
            } else {
                capability.rows.firstOrNull { it.action == previewAction }
            }
            fun showPreview(row: GestureRow) {
                if (!editable) return
                if (tabSide == 1) leftPreviewAction = row.action else rightPreviewAction = row.action
            }
            Column(Modifier.fillMaxSize()) {
                GestureEarbudPreview(
                    earphone = earphone,
                    side = tabSide,
                    action = (previewRow?.action ?: 1).takeIf { connected },
                    wireAction = (previewRow?.wireAction ?: 16).takeIf { connected },
                    playing = editable,
                    description = stringResource(if (tabSide == 1) R.string.gesture_left else R.string.gesture_right),
                )
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!connected) item {
                        Text(
                            text = stringResource(R.string.calibration_connection_required),
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    if (connected && loadingTimedOut) item {
                        AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp)) {
                            EarphoneFeatureLink(
                                title = R.string.gesture_retry,
                                enabled = active,
                                onOpen = { loadAttempt++ },
                            )
                        }
                    }
                    for (isCall in listOf(false, true)) {
                        val rows = capability.rows.filter { it.isCall == isCall }
                        if (rows.isEmpty()) continue
                        item {
                            if (isCall) Text(
                                text = stringResource(R.string.gesture_calls),
                                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                            )
                            AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp)) {
                                for (row in rows) {
                                    val title = stringResource(row.label())
                                    val current = assignments?.functionFor(row, tabSide)
                                    if (row.functions.isNotEmpty()) key(editable) {
                                        AppearanceDropdown(
                                            title = title,
                                            items = row.functions.map { stringResource(functionLabel(it)) },
                                            selectedIndex = row.functions.indexOf(current),
                                            enabled = editable && assignments != null && pending == null,
                                            onExpandedChange = { if (it) showPreview(row) },
                                            onSelectedIndexChange = { index ->
                                                val function = row.functions[index]
                                                if (editable && pending == null && current != function) {
                                                    pending = GestureChange.Function(row, tabSide, function)
                                                    send("function") {
                                                        putExtra("side", tabSide)
                                                        putExtra("action", row.action)
                                                        putExtra("call", row.isCall)
                                                        putExtra("function", function)
                                                    }
                                                }
                                            },
                                        )
                                    }
                                    if (row.editsNoiseCycle &&
                                        (current == 8 || row.functions.isEmpty() || assignments == null)
                                    ) {
                                        val type = capability.cycleType(tabSide)
                                        val pendingCycle = (pending as? GestureChange.Cycle)?.takeIf { it.type == type }
                                        GestureCycleDropdown(
                                            title = if (row.functions.isEmpty()) title else stringResource(R.string.gesture_cycle),
                                            modes = capability.noiseModes,
                                            mask = pendingCycle?.mask ?: cycles[type],
                                            enabled = editable && (row.functions.isEmpty() || current == 8),
                                            canChange = pending == null,
                                            onOpen = { showPreview(row) },
                                            onChange = { mask ->
                                                if (editable && pending == null && capability.supportsCycle(mask)) {
                                                    pending = GestureChange.Cycle(type, mask)
                                                    send("cycle") {
                                                        putExtra("side", tabSide)
                                                        putExtra("mask", mask)
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GestureCycleDropdown(
    title: String,
    modes: List<GestureNoiseMode>,
    mask: Int?,
    enabled: Boolean,
    canChange: Boolean,
    onOpen: () -> Unit,
    onChange: (Int) -> Unit,
) {
    val allowed = modes.fold(0) { result, mode -> result or mode.bit }
    val selected = (mask ?: 0) and allowed
    val names = modes.map { stringResource(noiseModeLabel(it.modeType)) }
    AppearanceMultiDropdown(
        title = title,
        summary = names.filterIndexed { i, _ -> selected and modes[i].bit != 0 }
            .joinToString(stringResource(R.string.gesture_mode_separator))
            .ifEmpty { stringResource(R.string.gesture_cycle_hint) },
        enabled = enabled && mask != null,
        onOpen = onOpen,
        items = modes.mapIndexed { i, mode ->
            val next = selected xor mode.bit
            DropdownItem(
                text = names[i],
                selected = selected and mode.bit != 0,
                onClick = if (canChange && next.countOneBits() in 1..3) {
                    { onChange(next) }
                } else null,
            )
        },
    )
}

private fun GestureRow.label(): Int = when (action) {
    1 -> if (isCall) R.string.gesture_button_press else R.string.gesture_tap
    2, 29 -> R.string.gesture_double_tap
    3, 30 -> R.string.gesture_triple_tap
    4 -> if (isCall) R.string.gesture_button_hold else R.string.gesture_touch_hold
    5 -> R.string.gesture_slide
    6, 31 -> R.string.gesture_touch_long_hold
    11, 27 -> R.string.gesture_touch_hold
    16, 32 -> R.string.gesture_squeeze
    17, 33 -> R.string.gesture_double_squeeze
    18, 34 -> R.string.gesture_triple_squeeze
    19, 20 -> R.string.gesture_squeeze_hold
    22, 35 -> R.string.gesture_squeeze_long_hold
    25, 37 -> R.string.gesture_button_hold
    26 -> R.string.gesture_button_double
    28 -> R.string.gesture_tap
    36 -> R.string.gesture_button_press
    else -> R.string.gesture_title
}

private fun functionLabel(function: Int): Int = when (function) {
    1 -> R.string.gesture_play_pause
    3 -> R.string.gesture_voice_assistant
    5 -> R.string.gesture_previous
    6 -> R.string.gesture_next
    7 -> R.string.gesture_volume
    8 -> R.string.gesture_noise_control
    10 -> R.string.gesture_switch_track
    11 -> R.string.gesture_volume_up
    12 -> R.string.gesture_volume_down
    13 -> R.string.gesture_switch_devices
    17 -> R.string.game_mode
    18 -> R.string.gesture_zen
    22 -> R.string.gesture_favorite
    28 -> R.string.gesture_decline
    29 -> R.string.gesture_answer
    else -> R.string.gesture_none
}

private fun noiseModeLabel(mode: Int): Int = when (mode) {
    2 -> R.string.transparency_title
    3 -> R.string.gesture_weak_nc
    4 -> R.string.gesture_strong_nc
    5 -> R.string.gesture_nc
    6 -> R.string.gesture_voice
    7 -> R.string.gesture_smart_nc
    10 -> R.string.adaptive_title
    else -> R.string.off
}
