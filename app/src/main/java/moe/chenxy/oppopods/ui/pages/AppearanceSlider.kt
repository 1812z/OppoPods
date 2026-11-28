package moe.chenxy.oppopods.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import kotlin.math.roundToInt
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.ui.components.AppearanceDialog
import moe.chenxy.oppopods.ui.components.AppearanceIcon
import moe.chenxy.oppopods.ui.components.AppearanceItemMargin
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AppearanceSlider(
    title: String,
    value: Int,
    max: Int,
    onChange: (Int) -> Unit,
    onFinished: () -> Unit,
    summary: String? = null,
    icon: ImageVector? = null,
    unit: String = "%",
    step: Int = 1,
    showKeyPoints: Boolean = false,
    defaultValue: Int? = null,
) {
    var showInput by remember { mutableStateOf(false) }
    val input = rememberTextFieldState()
    val resetVisible = defaultValue != null && value != defaultValue

    SliderPreference(
        title = title,
        summary = summary,
        value = value.toFloat(),
        valueText = if (resetVisible) null else "$value$unit",
        valueRange = 0f..max.toFloat(),
        steps = max / step - 1,
        showKeyPoints = showKeyPoints,
        keyPoints = if (showKeyPoints) listOf(0f, 25f, 50f, 75f, 100f) else null,
        startAction = icon?.let { { AppearanceIcon(it) } },
        endActions = if (resetVisible) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$value$unit", color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    IconButton(onClick = {
                        onChange(checkNotNull(defaultValue))
                        onFinished()
                    }) {
                        Icon(MiuixIcons.Refresh, stringResource(R.string.appearance_reset))
                    }
                }
            }
        } else {
            null
        },
        insideMargin = AppearanceItemMargin,
        onClick = {
            input.setTextAndPlaceCursorAtEnd(value.toString())
            showInput = true
        },
        onValueChange = { onChange(it.roundToInt()) },
        onValueChangeFinished = onFinished,
    )

    if (showInput) {
        val focus = LocalFocusManager.current
        val entered = input.text.toString().toIntOrNull()
        val valid = entered != null && entered in 0..max
        val save = {
            if (entered != null && entered in 0..max) {
                onChange((entered.toFloat() / step).roundToInt() * step)
                onFinished()
                focus.clearFocus()
                showInput = false
            }
        }

        AppearanceDialog(
            show = showInput,
            title = title,
            onDismissRequest = { showInput = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TextField(
                    state = input,
                    modifier = Modifier.fillMaxWidth(),
                    label = "0–$max$unit",
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    onKeyboardAction = { save() },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearanceButton(stringResource(R.string.cancel), { showInput = false }, Modifier.weight(1f))
                    AppearanceButton(
                        text = stringResource(R.string.save),
                        onClick = save,
                        modifier = Modifier.weight(1f),
                        enabled = valid,
                        role = GlassDialogButtonRole.Primary,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AppearanceButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: GlassDialogButtonRole = GlassDialogButtonRole.Normal,
) {
    GlassDialogButton(onClick = onClick, modifier = modifier, enabled = enabled, role = role) {
        Text(text, style = MiuixTheme.textStyles.button)
    }
}
