package moe.chenxy.oppopods.ui.popup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.artwork.ui.EarphoneHeroArtwork
import moe.chenxy.oppopods.ui.components.PodStatus
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class PopupEarphone(
    val address: String,
    val name: String,
    val productId: String?,
    val color: Int?,
    val battery: BatteryParams,
)

@Composable
internal fun ConnectionPopup(
    device: PopupEarphone,
    resources: EarphonePref?,
    settings: ConnectionPopupSettings,
    show: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
) {
    EarphonePopupWindow(settings, show, onDismiss, onDismissFinished) { wallpaper ->
        ConnectionPopupContent(device, resources, settings, wallpaper, show, onOpenSettings, onDismiss)
    }
}

@Composable
private fun ConnectionPopupContent(
    device: PopupEarphone,
    resources: EarphonePref?,
    settings: ConnectionPopupSettings,
    wallpaper: Backdrop?,
    show: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = device.name.ifBlank { stringResource(R.string.earphones) }
    val background = settings.background
    val surface = MiuixTheme.colorScheme.surface
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        EarphoneHeroArtwork(
            boxImagePath = resources?.boxImagePath,
            modelFile = resources?.heroModelFile(device.productId, device.color),
            description = name,
            isActive = show,
            modifier = Modifier.size(width = 226.dp, height = 176.dp),
            contentScale = ContentScale.Fit,
        )
        Column(
            modifier = Modifier.fillMaxWidth()
                .popupWallpaperGlass(
                    backdrop = wallpaper,
                    settings = settings,
                    radius = 22.dp,
                    fallback = Modifier.background(
                        color = if (background != null) surface.copy(alpha = 0.92f)
                        else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                        shape = RoundedCornerShape(22.dp),
                    ),
                )
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = name,
                style = MiuixTheme.textStyles.main,
                color = MiuixTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            PodStatus(batteryParams = device.battery, compact = true)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PopupActionButton(
                text = stringResource(R.string.settings),
                onClick = onOpenSettings,
                backdrop = wallpaper,
                settings = settings,
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Normal,
            )
            PopupActionButton(
                text = stringResource(R.string.connection_popup_confirm),
                onClick = onDismiss,
                backdrop = wallpaper,
                settings = settings,
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Primary,
            )
        }
    }
}
