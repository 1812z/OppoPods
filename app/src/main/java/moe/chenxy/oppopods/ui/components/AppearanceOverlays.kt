package moe.chenxy.oppopods.ui.components

import androidx.compose.animation.EnterTransition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpSize
import moe.chenxy.oppopods.ui.LocalAppearance
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.DropdownArrowEndAction
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassBottomSheetDefaults
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogDefaults
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.PopupLayout

@Composable
internal fun appearancePopupVisuals(backdrop: Backdrop?) = GlassPopupDefaults.visuals(
    material = appearanceMaterial(GlassPopupDefaults.material(), LocalAppearance.current.interfaceGlass),
    stroke = GlassPopupDefaults.stroke().takeIf { backdrop != null },
)

@Composable
internal fun AppearanceMultiDropdown(title: String, summary: String, items: List<DropdownItem>) {
    val expanded = remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = rememberGlassPopupAnchor()
    val backdrop = appearanceBackdrop()

    BasicComponent(
        modifier = Modifier.onGloballyPositioned { bounds = it.boundsInWindow() },
        title = title,
        summary = summary,
        insideMargin = AppearanceItemMargin,
        role = Role.DropdownList,
        onClick = { expanded.value = true },
        endActions = {
            Row(Modifier.glassPopupAnchorValue(anchor), horizontalArrangement = Arrangement.End) {
                DropdownArrowEndAction(actionColor = MiuixTheme.colorScheme.onSurfaceVariantActions)
            }
        },
    )
    PopupLayout(
        visible = expanded,
        enterTransition = EnterTransition.None,
        enableWindowDim = false,
        enableBackHandler = false,
        renderInRootScaffold = false,
    ) {
        Box(Modifier.fillMaxSize()) {
            GlassDropdownPopup(
                show = expanded.value,
                onDismissRequest = { expanded.value = false },
                anchorBounds = bounds,
                anchor = anchor,
                backdrop = backdrop,
                visuals = appearancePopupVisuals(backdrop),
            ) {
                items.forEach { item ->
                    GlassPopupItem(text = item.text, selected = item.selected, onClick = { item.onClick?.invoke() })
                }
            }
        }
    }
}

@Composable
internal fun AppearanceDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    summary: String? = null,
    content: @Composable () -> Unit,
) {
    val backdrop = appearanceBackdrop()
    val glass = LocalAppearance.current.interfaceGlass
    GlassDialog(
        show = show,
        title = title,
        summary = summary,
        onDismissRequest = onDismissRequest,
        backdrop = backdrop,
        material = appearanceMaterial(GlassDialogDefaults.material(), glass),
        stroke = GlassDialogDefaults.stroke().takeIf { backdrop != null },
        renderInRootScaffold = false,
        content = content,
    )
}

@Composable
internal fun AppearanceBottomSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    insideMargin: DpSize,
    startAction: @Composable () -> Unit,
    title: String?,
    endAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val backdrop = appearanceBackdrop()
    val glass = LocalAppearance.current.interfaceGlass
    GlassBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        insideMargin = insideMargin,
        startAction = startAction,
        endAction = endAction,
        title = title,
        backdrop = backdrop,
        material = appearanceMaterial(GlassBottomSheetDefaults.material(), glass),
        stroke = GlassBottomSheetDefaults.stroke().takeIf { backdrop != null },
        renderInRootScaffold = false,
        content = content,
    )
}
