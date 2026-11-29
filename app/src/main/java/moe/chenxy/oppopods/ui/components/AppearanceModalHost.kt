// Adapted from HyperIsland (MIT, copyright 2026 1812z). See LICENSE-HyperIsland.txt.
package moe.chenxy.oppopods.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.ui.LocalAppearance
import moe.chenxy.oppopods.ui.components.liquid.rememberCombinedBackdrop
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassBottomSheetDefaults
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.layout.BottomSheetDefaults
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.layout.DialogMotion
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

private class ModalLayer(val backdrop: LayerBackdrop?, val glass: Boolean)

internal data class WindowDialogGlass(val transparency: Int, val radius: Dp) {
    val tintStrength get() = 1f - transparency / 100f
}

private class ModalHostState(val backdrop: LayerBackdrop?) {
    val layers = mutableStateListOf<ModalLayer>()
}

private val LocalModalHost = staticCompositionLocalOf<ModalHostState?> { null }

/** Records the scene and bars below the root Scaffold's popup host. */
@Composable
internal fun AppearanceModalHost(captureScene: Boolean = true, content: @Composable () -> Unit) {
    val surface = MiuixTheme.colorScheme.surface
    val backdrop = if (captureScene && isRuntimeShaderSupported()) {
        rememberLayerBackdrop {
            drawRect(surface)
            drawContent()
        }
    } else {
        null
    }
    val host = remember(backdrop) { ModalHostState(backdrop) }

    CompositionLocalProvider(LocalModalHost provides host) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = if (captureScene) surface else Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            val capture = if (backdrop != null && host.layers.any { it.glass }) {
                Modifier.layerBackdrop(backdrop)
            } else {
                Modifier
            }
            Box(modifier = Modifier.fillMaxSize().then(capture)) {
                content()
            }
        }
    }
}

@Composable
internal fun AppearanceDialog(
    show: Boolean,
    title: String? = null,
    summary: String? = null,
    insideMargin: DpSize = DialogDefaults.insideMargin,
    backgroundColor: Color = GlassDialogDefaults.containerColor(),
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val glassSettings = LocalAppearance.current.interfaceGlass
    val glassEnabled = interfaceGlassEnabled()
    AppearanceModalSurface(show, onDismissFinished) { backdrop, capture, onHidden ->
        GlassDialog(
            show = show,
            backdrop = backdrop,
            modifier = capture,
            title = title,
            summary = summary,
            insideMargin = insideMargin,
            containerColor = backgroundColor,
            material = appearanceMaterial(GlassDialogDefaults.material(), glassSettings),
            stroke = if (backdrop != null) GlassDialogDefaults.stroke() else null,
            onDismissRequest = { onDismissRequest?.invoke() },
            onDismissFinished = onHidden,
        ) {
            ModalControlScope(glassEnabled, content)
        }
    }
}

@Composable
internal fun AppearanceWindowDialog(
    show: Boolean,
    title: String,
    glass: WindowDialogGlass? = null,
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    val cornerRadius = 32.dp
    val shape = remember { GlassShape(cornerRadius) }
    AppearanceModalSurface(show, null, glassEnabled = glass != null) { backdrop, capture, onHidden ->
        val surface = if (glass == null) {
            capture
        } else {
            capture.glassPanel(
                backdrop = backdrop,
                shape = shape,
                material = appearanceMaterial(GlassDialogDefaults.material(), glass.radius, glass.tintStrength),
                stroke = GlassDialogDefaults.stroke().takeIf { backdrop != null },
                shadow = null,
                shading = false,
                fallback = Modifier.clip(shape).background(GlassDialogDefaults.containerColor()),
            )
        }
        WindowDialog(
            show = show,
            modifier = surface,
            title = title,
            backgroundColor = if (glass == null) DialogDefaults.backgroundColor() else Color.Transparent,
            cornerRadius = cornerRadius,
            motion = if (glass == null) DialogMotion.Default else DialogMotion.Glass,
            onDismissRequest = onDismissRequest,
            onDismissFinished = onHidden,
        ) {
            ModalControlScope(glass != null, content, tintStrength = glass?.tintStrength)
        }
    }
}

@Composable
internal fun AppearanceBottomSheet(
    show: Boolean,
    title: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    endAction: (@Composable () -> Unit)? = null,
    backgroundColor: Color = GlassBottomSheetDefaults.containerColor(),
    insideMargin: DpSize = BottomSheetDefaults.insideMargin,
    onDismissRequest: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val glassSettings = LocalAppearance.current.interfaceGlass
    val glassEnabled = interfaceGlassEnabled()
    val scopedStartAction: (@Composable () -> Unit)? = if (startAction != null) {
        { ModalControlScope(glassEnabled, startAction) }
    } else {
        null
    }
    val scopedEndAction: (@Composable () -> Unit)? = if (endAction != null) {
        { ModalControlScope(glassEnabled, endAction) }
    } else {
        null
    }
    AppearanceModalSurface(show, onDismissFinished) { backdrop, capture, onHidden ->
        GlassBottomSheet(
            show = show,
            backdrop = backdrop,
            modifier = capture,
            title = title,
            startAction = scopedStartAction,
            endAction = scopedEndAction,
            containerColor = backgroundColor,
            material = appearanceMaterial(GlassBottomSheetDefaults.material(), glassSettings),
            stroke = if (backdrop != null) GlassBottomSheetDefaults.stroke() else null,
            insideMargin = insideMargin,
            onDismissRequest = onDismissRequest,
            onDismissFinished = onHidden,
        ) {
            ModalControlScope(glassEnabled, content)
        }
    }
}

// Miuix invokes these slots from its root popup host, outside the caller's composition locals.
@Composable
private fun ModalControlScope(
    glassEnabled: Boolean,
    content: @Composable () -> Unit,
    tintStrength: Float? = null,
) {
    CompositionLocalProvider(
        LocalModalGlassEnabled provides glassEnabled,
        LocalModalGlassTintStrength provides tintStrength,
        content = content,
    )
}

@Composable
private fun AppearanceModalSurface(
    show: Boolean,
    onDismissFinished: (() -> Unit)?,
    glassEnabled: Boolean = interfaceGlassEnabled(),
    content: @Composable (Backdrop?, Modifier, () -> Unit) -> Unit,
) {
    var mounted by remember { mutableStateOf(false) }
    if (!show && !mounted) return
    if (show && !mounted) SideEffect { mounted = true }

    val host = LocalModalHost.current
    val panelBackdrop = if (host?.backdrop != null) rememberLayerBackdrop() else null
    val layer = remember(panelBackdrop, glassEnabled) { ModalLayer(panelBackdrop, glassEnabled) }
    DisposableEffect(host, layer) {
        host?.layers?.add(layer)
        onDispose { host?.layers?.remove(layer) }
    }

    val layers = host?.layers.orEmpty()
    val index = layers.indexOf(layer)
    val isTopmost = index < 0 || index == layers.lastIndex
    val scene = host?.backdrop?.takeIf { glassEnabled }
    val backdrop = if (scene != null) {
        // A panel can sample the scene and the panels below it in display order.
        val below = layers.take(if (index < 0) layers.size else index).mapNotNull(ModalLayer::backdrop)
        if (below.isEmpty()) scene else rememberCombinedBackdrop(scene, below)
    } else {
        null
    }
    val capture = if (panelBackdrop != null && !isTopmost && layers.drop(index + 1).any { it.glass }) {
        Modifier.layerBackdrop(panelBackdrop)
    } else {
        Modifier
    }

    content(backdrop, capture) {
        if (!show) mounted = false
        onDismissFinished?.invoke()
    }
}

@Composable
private fun interfaceGlassEnabled(): Boolean {
    val appearance = LocalAppearance.current
    return appearance.glassEnabled && appearance.interfaceGlass.enabled
}
