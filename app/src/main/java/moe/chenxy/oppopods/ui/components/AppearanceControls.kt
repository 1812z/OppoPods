// Glass control fills follow HyperIsland (MIT, copyright 2026 1812z). See LICENSE-HyperIsland.txt.
package moe.chenxy.oppopods.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import moe.chenxy.oppopods.ui.LocalAppearance
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextButtonColors
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldColors
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

// A modal sets its own glass state. Page controls follow the card glass setting.
internal val LocalModalGlassEnabled = staticCompositionLocalOf<Boolean?> { null }
internal val LocalModalGlassTintStrength = staticCompositionLocalOf<Float?> { null }

@Composable
private fun glassControlsEnabled(): Boolean {
    val appearance = LocalAppearance.current
    return LocalModalGlassEnabled.current ?: (appearance.glassEnabled && appearance.cardGlass.enabled)
}

@Composable
private fun modalControlTintStrength(): Float =
    1f - (1f - (LocalModalGlassTintStrength.current ?: LocalAppearance.current.interfaceGlass.tintStrength)) * 0.9f

@Composable
internal fun modalCardFill(): Color {
    val color = GlassCardDefaults.color()
    return color.copy(alpha = color.alpha * modalControlTintStrength())
}

@Composable
private fun modalInteractiveFill(color: Color): Color {
    if (LocalModalGlassEnabled.current != true) return color
    return color.copy(alpha = 0.1f + (modalControlTintStrength() - 0.1f) * color.alpha)
}

@Composable
private fun glassFieldColors(): TextFieldColors {
    val colors = GlassTextFieldDefaults.textFieldColors()
    return colors.copy(backgroundColor = modalInteractiveFill(colors.backgroundColor))
}

/** Controlled entry point for forms that validate and persist each edit. */
@Suppress("DEPRECATION")
@Composable
internal fun AppearanceTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    enabled: Boolean = true,
    useLabelAsPlaceholder: Boolean = false,
    singleLine: Boolean = false,
    textStyle: TextStyle = MiuixTheme.textStyles.main,
) {
    if (glassControlsEnabled()) {
        GlassTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            colors = glassFieldColors(),
            label = label,
            enabled = enabled,
            useLabelAsPlaceholder = useLabelAsPlaceholder,
            singleLine = singleLine,
            textStyle = textStyle,
        )
    } else {
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            label = label,
            enabled = enabled,
            useLabelAsPlaceholder = useLabelAsPlaceholder,
            singleLine = singleLine,
            textStyle = textStyle,
        )
    }
}

@Composable
internal fun AppearanceTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    label: String = "",
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default,
) {
    if (glassControlsEnabled()) {
        GlassTextField(
            state = state,
            modifier = modifier,
            colors = glassFieldColors(),
            label = label,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            lineLimits = lineLimits,
        )
    } else {
        TextField(
            state = state,
            modifier = modifier,
            label = label,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            lineLimits = lineLimits,
        )
    }
}

@Composable
internal fun AppearanceButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: TextButtonColors? = null,
    role: GlassDialogButtonRole? = null,
    cornerRadius: Dp? = null,
) {
    val scheme = MiuixTheme.colorScheme
    val resolvedRole = role ?: when {
        colors?.textColor == scheme.error -> GlassDialogButtonRole.Destructive
        colors?.color == scheme.primary -> GlassDialogButtonRole.Primary
        else -> GlassDialogButtonRole.Normal
    }
    if (glassControlsEnabled()) {
        val glass = GlassDialogButtonDefaults.buttonColors(resolvedRole)
        val usesTint = LocalModalGlassEnabled.current == true && resolvedRole != GlassDialogButtonRole.Primary
        GlassDialogButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            role = resolvedRole,
            cornerRadius = cornerRadius ?: GlassDialogButtonDefaults.CornerRadius,
            colors = glass.copy(
                color = if (usesTint) modalCardFill() else modalInteractiveFill(glass.color),
                disabledColor = if (usesTint) modalCardFill() else modalInteractiveFill(glass.disabledColor),
            ),
        ) {
            Text(text, style = MiuixTheme.textStyles.button)
        }
    } else {
        TextButton(
            text = text,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            cornerRadius = cornerRadius ?: ButtonDefaults.CornerRadius,
            colors = colors ?: if (resolvedRole == GlassDialogButtonRole.Primary) {
                ButtonDefaults.textButtonColorsPrimary()
            } else {
                ButtonDefaults.textButtonColors()
            },
        )
    }
}
