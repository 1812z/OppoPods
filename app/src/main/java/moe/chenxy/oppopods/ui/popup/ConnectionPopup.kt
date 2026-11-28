package moe.chenxy.oppopods.ui.popup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.artwork.ui.EarphoneHeroArtwork
import moe.chenxy.oppopods.ui.components.AppearanceButton
import moe.chenxy.oppopods.ui.components.AppearanceDialog
import moe.chenxy.oppopods.ui.components.PodStatus
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import top.yukonga.miuix.kmp.basic.Text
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
    containerColor: Color,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
) {
    val name = device.name.ifBlank { stringResource(R.string.earphones) }

    AppearanceDialog(
        show = show,
        insideMargin = DpSize.Zero,
        backgroundColor = containerColor,
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
    ) {
        val background = settings.background
        Box(Modifier.fillMaxWidth()) {
            if (background != null) {
                PopupBackgroundImage(
                    bitmap = background,
                    parameters = settings.parameters,
                    modifier = Modifier.matchParentSize().alpha(0.86f),
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EarphoneHeroArtwork(
                    boxImagePath = resources?.boxImagePath,
                    modelFile = resources?.heroModelFile(device.productId, device.color),
                    description = name,
                    isActive = show,
                    modifier = Modifier.size(width = 166.dp, height = 126.dp),
                    contentScale = ContentScale.Fit,
                )
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(
                            color = if (background != null) MiuixTheme.colorScheme.surface.copy(alpha = 0.92f)
                            else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(22.dp),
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
                AppearanceButton(
                    text = stringResource(R.string.connection_popup_confirm),
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    role = GlassDialogButtonRole.Primary,
                )
            }
        }
    }
}
