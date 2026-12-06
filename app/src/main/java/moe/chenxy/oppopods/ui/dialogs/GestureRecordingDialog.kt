package moe.chenxy.oppopods.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.gesture.GestureCaptureSession
import moe.chenxy.oppopods.gesture.GestureSide
import moe.chenxy.oppopods.gesture.GestureType
import moe.chenxy.oppopods.ui.pages.label
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

/**
 * Recording window shown right after an action is picked for a gesture row.
 *
 * The intent is to remove the guesswork from protocol work: the label is fixed by the selection
 * before any press happens, the user presses as many times as they like, and the captured frames are
 * listed live so they can see whether the earbud responds at all. Confirming stores the window; the
 * whole set is appended to the exported log.
 */
@Composable
fun GestureRecordingDialog(
    show: Boolean,
    gesture: GestureType,
    side: GestureSide,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
) {
    // Ticks so the elapsed time and frame list refresh while the window is open.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(show) {
        if (!show) return@LaunchedEffect
        while (true) {
            delay(300)
            tick++
        }
    }

    val samples = remember(tick, show) {
        // The open window has no Session object yet; read the accumulated size instead.
        GestureCaptureSession.currentSampleCount()
    }

    WindowDialog(
        title = stringResource(R.string.gesture_record_title, gesture.label()),
        show = show,
        onDismissRequest = onCancel,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.gesture_record_hint, side.label()),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Text(
                        text = stringResource(R.string.gesture_record_count, samples),
                        fontSize = 13.sp,
                        color = if (samples > 0) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                    )
                    if (samples == 0) {
                        Text(
                            text = stringResource(R.string.gesture_record_empty_hint),
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            val frames = remember(tick, show) { GestureCaptureSession.currentSamples() }
            if (frames.isNotEmpty()) {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                    itemsIndexed(frames) { index, sample ->
                        Text(
                            text = "${index + 1}. +${sample.offsetMs}ms  ${sample.label}\n    ${sample.raw}",
                            modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    text = stringResource(R.string.cancel),
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(R.string.gesture_record_finish),
                    onClick = onFinish,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}
