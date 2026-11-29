package moe.chenxy.oppopods.ui.popup

import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import moe.chenxy.oppopods.ui.components.AppearanceButton
import moe.chenxy.oppopods.ui.components.LocalModalGlassEnabled
import moe.chenxy.oppopods.ui.components.LocalModalGlassTintStrength
import moe.chenxy.oppopods.ui.components.appearanceMaterial
import moe.chenxy.oppopods.ui.components.capture
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialogButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDialogDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import java.util.function.Consumer

@Composable
internal fun EarphonePopupBackdrop(
    window: Window,
    settings: ConnectionPopupSettings,
    show: Boolean,
    content: @Composable () -> Unit,
) {
    val behindRadius = with(LocalDensity.current) { 20.dp.roundToPx().coerceAtMost(80) }
    DisposableEffect(window, settings.blurBehind, behindRadius) {
        if (settings.blurBehind) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { setBlurBehindRadius(behindRadius) }
        }
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND) }
    }
    val dim by animateFloatAsState(
        targetValue = if (show && !settings.blurBehind) 0.14f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "Earphone popup background dim",
    )
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim))) {
        content()
    }
}

@Composable
internal fun EarphonePopupWindow(
    settings: ConnectionPopupSettings,
    show: Boolean,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    maxWidth: Dp = 420.dp,
    content: @Composable (Backdrop?) -> Unit,
) {
    val surfaceContent: @Composable () -> Unit = {
        PopupWallpaperSurface(settings, content)
    }
    if (settings.glassEnabled) {
        var mounted by remember { mutableStateOf(false) }
        if (show) {
            SideEffect { mounted = true }
            EarphonePopupGlassDialog(settings, maxWidth, onDismiss, surfaceContent)
        } else if (mounted) {
            LaunchedEffect(Unit) {
                mounted = false
                onDismissFinished()
            }
        }
    } else {
        WindowDialog(
            show = show,
            insideMargin = DpSize.Zero,
            enableWindowDim = settings.blurBehind,
            onDismissRequest = onDismiss,
            onDismissFinished = onDismissFinished,
            maxWidth = maxWidth,
        ) {
            CompositionLocalProvider(LocalModalGlassEnabled provides false, content = surfaceContent)
        }
    }
}

@Composable
private fun PopupWallpaperSurface(
    settings: ConnectionPopupSettings,
    content: @Composable (Backdrop?) -> Unit,
) {
    val background = settings.background
    val surface = MiuixTheme.colorScheme.surface
    val wallpaper = if (background != null && settings.glassEnabled && isRuntimeShaderSupported()) {
        rememberLayerBackdrop {
            drawRect(surface)
            drawContent()
        }
    } else {
        null
    }
    Box(Modifier.fillMaxWidth()) {
        if (background != null) {
            PopupBackgroundImage(
                bitmap = background,
                parameters = settings.parameters,
                modifier = Modifier.matchParentSize().capture(wallpaper).alpha(0.86f),
            )
        }
        content(wallpaper)
    }
}

@Composable
private fun EarphonePopupGlassDialog(
    settings: ConnectionPopupSettings,
    maxWidth: Dp,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val panelWidth = minOf(maxWidth, (configuration.screenWidthDp.dp - 24.dp).coerceAtLeast(1.dp))
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val density = LocalDensity.current
        val panelWidthPx = with(density) { panelWidth.roundToPx() }
        val cornerRadius = 32.dp
        val cornerPx = with(density) { cornerRadius.toPx() }
        val marginPx = with(density) { 12.dp.roundToPx() }
        val blurPx = with(density) { settings.glassRadius.dp.roundToPx().coerceAtMost(150) }
        val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        var blurAvailable by remember(window) { mutableStateOf(window?.windowManager?.isCrossWindowBlurEnabled == true) }

        if (window != null) {
            DisposableEffect(window, landscape, panelWidthPx, cornerPx, marginPx, blurPx, settings.blurBehind) {
                val manager = window.windowManager
                val listener = Consumer<Boolean> { blurAvailable = it }
                manager.addCrossWindowBlurEnabledListener(window.context.mainExecutor, listener)
                window.setBackgroundDrawable(GradientDrawable().apply {
                    setColor(android.graphics.Color.argb(1, 0, 0, 0))
                    this.cornerRadius = cornerPx
                })
                window.setBackgroundBlurRadius(blurPx)
                window.setDimAmount(if (settings.blurBehind) 0.28f else 0f)
                window.setGravity(if (landscape) Gravity.CENTER else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                window.attributes = window.attributes.apply { y = if (landscape) 0 else marginPx }
                window.setLayout(panelWidthPx, WindowManager.LayoutParams.WRAP_CONTENT)
                onDispose {
                    manager.removeCrossWindowBlurEnabledListener(listener)
                    window.setBackgroundBlurRadius(0)
                }
            }
        }

        val tint = 1f - settings.glassTransparency / 100f
        val color = GlassDialogDefaults.containerColor()
        val surface = if (blurAvailable) color.copy(alpha = tint) else color
        val shape = remember { GlassShape(cornerRadius) }
        Box(
            Modifier.width(panelWidth).glassPanel(
                backdrop = null,
                shape = shape,
                stroke = GlassDialogDefaults.stroke().takeIf { isRuntimeShaderSupported() },
                shadow = null,
                fallback = Modifier.clip(shape).background(surface),
            ),
        ) {
            CompositionLocalProvider(
                LocalModalGlassEnabled provides true,
                LocalModalGlassTintStrength provides tint,
                content = content,
            )
        }
    }
}

@Composable
internal fun PopupActionButton(
    text: String,
    onClick: () -> Unit,
    backdrop: Backdrop?,
    settings: ConnectionPopupSettings,
    modifier: Modifier,
    role: GlassDialogButtonRole = GlassDialogButtonRole.Normal,
) {
    Box(
        modifier.popupWallpaperGlass(backdrop, settings, GlassDialogButtonDefaults.CornerRadius),
    ) {
        AppearanceButton(text = text, onClick = onClick, modifier = Modifier.fillMaxWidth(), role = role)
    }
}

@Composable
internal fun Modifier.popupWallpaperGlass(
    backdrop: Backdrop?,
    settings: ConnectionPopupSettings,
    radius: Dp,
    fallback: Modifier = Modifier,
): Modifier {
    if (backdrop == null) return then(fallback)
    val shape = remember(radius) { GlassShape(radius) }
    return glassPanel(
        backdrop = backdrop,
        shape = shape,
        material = appearanceMaterial(
            GlassDialogDefaults.material(),
            settings.glassRadius.dp,
            1f - settings.glassTransparency / 100f,
        ),
        stroke = GlassDialogDefaults.stroke(),
        shadow = null,
        shading = false,
        fallback = fallback,
    )
}
