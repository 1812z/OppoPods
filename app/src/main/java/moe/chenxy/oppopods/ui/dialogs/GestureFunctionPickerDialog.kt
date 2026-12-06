package moe.chenxy.oppopods.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.gesture.GestureFunction
import moe.chenxy.oppopods.gesture.GestureSide
import moe.chenxy.oppopods.gesture.GestureState
import moe.chenxy.oppopods.gesture.GestureType
import moe.chenxy.oppopods.ui.pages.label
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

/**
 * Action picker shown when a gesture row is tapped, mirroring HeyMelody's selector sheet.
 *
 * The list is filtered by state: media-only actions (playback, volume, game mode…) disappear in the
 * call tab, and call-only actions only show up there — the same split the official app uses.
 */
@Composable
fun GestureFunctionPickerDialog(
    show: Boolean,
    side: GestureSide,
    state: GestureState,
    gesture: GestureType,
    selected: GestureFunction,
    onDismissRequest: () -> Unit,
    onSelect: (GestureFunction) -> Unit,
) {
    // Official alignment: 拍照辅助 only appears on the 双击 row (OPPO spec), others per state.
    val options = GestureFunction.optionsFor(state).filter { it.availableFor(state, gesture) }
    WindowDialog(
        title = stringResource(R.string.gesture_picker_title, side.label(), gesture.label()),
        show = show,
        onDismissRequest = onDismissRequest,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = state.label() + " · " + stringResource(R.string.gesture_picker_hint),
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(options, key = { it.value }) { function ->
                    BasicComponent(
                        title = function.label(),
                        titleColor = if (function == selected) {
                            BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.primary)
                        } else {
                            BasicComponentDefaults.titleColor()
                        },
                        summary = if (function == selected) stringResource(R.string.gesture_saved) else null,
                        onClick = { onSelect(function) },
                    )
                }
            }
            Text(
                text = stringResource(R.string.gesture_picker_unsupported),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    text = stringResource(R.string.gesture_close),
                    onClick = onDismissRequest,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}
