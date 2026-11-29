package moe.chenxy.oppopods.ui.popup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.ui.components.AppearanceItemMargin
import moe.chenxy.oppopods.ui.components.appearanceMaterial
import moe.chenxy.oppopods.ui.components.capture
import moe.chenxy.oppopods.ui.components.liquid.rememberCombinedBackdrop
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.DropdownArrowEndAction
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val spatialAudioModes = listOf(
    ConfigManager.SPATIAL_AUDIO_OFF,
    ConfigManager.SPATIAL_AUDIO_FIXED,
    ConfigManager.SPATIAL_AUDIO_HEAD_TRACKING,
)

@Composable
internal fun PopupSpatialAudioMenu(
    enabled: Boolean,
    selectedMode: Int,
    onModeChange: (Int) -> Unit,
    settings: ConnectionPopupSettings,
    wallpaper: Backdrop?,
    content: @Composable (Modifier, @Composable () -> Unit) -> Unit,
) {
    if (!enabled) {
        content(Modifier) {}
        return
    }

    var expanded by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val valueAnchor = rememberGlassPopupAnchor()
    val labels = listOf(
        stringResource(R.string.off),
        stringResource(R.string.spatial_audio_fixed),
        stringResource(R.string.spatial_audio_head_tracking),
    )
    val selectedIndex = spatialAudioModes.indexOf(selectedMode).coerceAtLeast(0)
    val colorScheme = MiuixTheme.colorScheme
    val background = colorScheme.surface
    val bodyBackdrop = if (settings.glassEnabled && isRuntimeShaderSupported()) {
        rememberLayerBackdrop {
            if (wallpaper == null) drawRect(background)
            drawContent()
        }
    } else {
        null
    }
    val menuBackdrop = if (wallpaper != null && bodyBackdrop != null) {
        rememberCombinedBackdrop(wallpaper, bodyBackdrop)
    } else {
        bodyBackdrop
    }

    Box {
        content(Modifier.capture(bodyBackdrop)) {
            BasicComponent(
                modifier = Modifier.onGloballyPositioned { bounds = it.boundsInWindow() },
                title = stringResource(R.string.spatial_audio),
                summary = stringResource(R.string.spatial_audio_summary),
                insideMargin = AppearanceItemMargin,
                role = Role.DropdownList,
                onClick = { expanded = !expanded },
                endActions = {
                    val actionColor = colorScheme.onSurfaceVariantActions
                    Row(
                        modifier = Modifier.glassPopupAnchorValue(valueAnchor),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = labels[selectedIndex],
                            modifier = Modifier.padding(end = 8.dp).weight(1f, fill = false),
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = actionColor,
                            textAlign = TextAlign.End,
                        )
                        DropdownArrowEndAction(actionColor = actionColor)
                    }
                },
            )
        }
        bounds?.let { row ->
            // The menu and its anchor share the dialog's coordinate system.
            Box(Modifier.matchParentSize()) {
                GlassDropdownPopup(
                    show = expanded,
                    onDismissRequest = { expanded = false },
                    anchorBounds = row,
                    anchor = valueAnchor,
                    backdrop = menuBackdrop,
                    visuals = GlassPopupDefaults.visuals(
                        material = appearanceMaterial(
                            GlassPopupDefaults.material(),
                            settings.glassRadius.dp,
                            1f - settings.glassTransparency / 100f,
                        ),
                        stroke = GlassPopupDefaults.stroke().takeIf { menuBackdrop != null },
                    ),
                ) {
                    labels.forEachIndexed { index, label ->
                        GlassPopupItem(
                            text = label,
                            selected = index == selectedIndex,
                            onClick = {
                                expanded = false
                                if (index != selectedIndex) onModeChange(spatialAudioModes[index])
                            },
                        )
                    }
                }
            }
        }
    }
}
