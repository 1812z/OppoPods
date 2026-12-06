package moe.chenxy.oppopods.artwork.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.chenxy.oppopods.OppoPodsApp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.artwork.PodImagePrefs
import moe.chenxy.oppopods.artwork.PodImageResource
import moe.chenxy.oppopods.artwork.PodArtworkDownload
import moe.chenxy.oppopods.artwork.PodArtworkDownload.Status
import moe.chenxy.oppopods.ui.components.EarphoneFeatureLink
import moe.chenxy.oppopods.ui.components.AppearanceDialog
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import moe.chenxy.oppopods.ui.components.AppearanceCard
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import moe.chenxy.oppopods.ui.components.AppearanceButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun EarphoneArtworkCard(
    address: String,
    name: String,
    productId: String?,
    color: Int?,
    earphone: EarphonePref?,
    picker: ArtworkPicker,
) {
    val context = LocalContext.current
    val prefs = remember(context) { PodArtworkDownload.prefs(context) }
    val downloadStatuses by PodArtworkDownload.status.collectAsState()
    val status = downloadStatuses[address.uppercase()]
    val downloading = status == Status.DOWNLOADING || status == Status.WAITING
    val hasArtwork = earphone?.modelFile(null, null) != null ||
        PodImageResource.entries.any { earphone?.hasImage(it) == true }
    val scope = rememberCoroutineScope()

    var showImport by remember(address) { mutableStateOf(false) }
    var showClear by remember(address) { mutableStateOf(false) }
    var saving by remember(address) { mutableStateOf(false) }
    var saveFailed by remember(address) { mutableStateOf(false) }
    val busy = saving || picker.busy

    fun updateImages(write: () -> Unit, onSuccess: () -> Unit) {
        if (busy) return
        saving = true
        saveFailed = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { write() }
                onSuccess()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                saveFailed = true
                // Return to the resource card so the error is visible.
                showImport = false
                showClear = false
            } finally {
                saving = false
            }
        }
    }

    AppearanceCard(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 20.dp)) {
        ArtworkPreview(earphone, enabled = !busy) { slot ->
            picker.pick(address, name, slot)
        }

        EarphoneFeatureLink(R.string.import_melody_images, R.string.import_melody_images_summary) {
            if (!busy) showImport = true
        }
        BasicComponent(
            title = stringResource(R.string.earphone_artwork_download),
            summary = stringResource(when {
                status == Status.WAITING -> R.string.earphone_artwork_waiting
                status == Status.DOWNLOADING -> R.string.earphone_artwork_downloading
                productId == null -> R.string.earphone_artwork_unknown_model
                status == Status.FAILED -> R.string.earphone_artwork_download_failed
                status == Status.DONE && hasArtwork -> R.string.earphone_artwork_download_done
                else -> R.string.earphone_artwork_download_summary
            }),
            enabled = productId != null && !busy && !downloading,
            endActions = { if (downloading) InfiniteProgressIndicator() },
            onClick = {
                if (productId != null) {
                    saveFailed = false
                    PodArtworkDownload.schedule(context, address, name, productId, color, manual = true)
                }
            },
        )
        BasicComponent(
            title = stringResource(R.string.earphone_artwork_clear),
            summary = stringResource(R.string.earphone_artwork_clear_summary),
            enabled = (hasArtwork || downloading) && !busy,
            onClick = { showClear = true },
        )
        if (saveFailed) {
            Text(
                text = stringResource(R.string.earphone_artwork_save_failed),
                color = MiuixTheme.colorScheme.error,
                style = MiuixTheme.textStyles.body2,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }

    MelodyImageImportDialog(
        show = showImport,
        targetName = name,
        saving = saving,
        onDismissRequest = { if (!busy) showImport = false },
        onImport = { artwork ->
            updateImages(
                write = { PodImagePrefs.saveControlArtwork(context, prefs, OppoPodsApp.xposedService, address, name, artwork) },
                onSuccess = { showImport = false },
            )
        },
    )
    AppearanceDialog(
        title = stringResource(R.string.earphone_artwork_clear),
        summary = stringResource(R.string.earphone_artwork_clear_confirm),
        show = showClear,
        onDismissRequest = { if (!busy) showClear = false },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppearanceButton(
                text = stringResource(R.string.cancel),
                onClick = { showClear = false },
                enabled = !busy,
                modifier = Modifier.weight(1f),
            )
            AppearanceButton(
                text = stringResource(R.string.earphone_artwork_clear_action),
                onClick = {
                    PodArtworkDownload.cancel(context, address)
                    updateImages(
                        write = { PodImagePrefs.clearImages(context, prefs, OppoPodsApp.xposedService, address) },
                        onSuccess = { showClear = false },
                    )
                },
                enabled = !busy,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun ArtworkPreview(
    earphone: EarphonePref?,
    enabled: Boolean,
    onPick: (PodImageResource) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (resource in PodImageResource.entries) {
            val path = earphone?.imagePath(resource)
            val (default, description) = when (resource) {
                PodImageResource.BOX -> R.drawable.img_box to R.string.custom_image_box
                PodImageResource.LEFT -> R.drawable.img_left to R.string.custom_image_left
                PodImageResource.RIGHT -> R.drawable.img_right to R.string.custom_image_right
            }
            Box(
                modifier = Modifier.weight(1f).height(64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.earphone_artwork_replace),
                        onClick = { onPick(resource) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = rememberArtworkPainter(path, default, sampleSize = 4),
                    contentDescription = stringResource(description),
                    modifier = Modifier.padding(8.dp).height(48.dp),
                    contentScale = ContentScale.Fit,
                )
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Edit),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(15.dp),
                )
            }
        }
    }
}
