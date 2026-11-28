package moe.chenxy.oppopods.artwork.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.PodImageResource
import moe.chenxy.oppopods.pods.DeviceModelRegistry
import moe.chenxy.oppopods.artwork.MelodyImageCandidate
import moe.chenxy.oppopods.artwork.MelodyArtworkImporter
import moe.chenxy.oppopods.ui.components.AppearanceDialog
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import moe.chenxy.oppopods.ui.components.AppearanceButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MelodyImageImportDialog(
    show: Boolean,
    targetName: String,
    saving: Boolean,
    onDismissRequest: () -> Unit,
    onImport: (Map<PodImageResource, ByteArray>) -> Unit,
) {
    if (!show) return
    var candidates by remember { mutableStateOf<List<MelodyImageCandidate>>(emptyList()) }
    var selected by remember { mutableStateOf<MelodyImageCandidate?>(null) }
    var hasRoot by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    var importing by remember { mutableStateOf(false) }
    var importFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val found = withContext(Dispatchers.IO) { MelodyArtworkImporter.scan() }
        hasRoot = found != null
        candidates = found.orEmpty()
        selected = candidates.singleOrNull()
        loading = false
    }

    AppearanceDialog(
        title = stringResource(R.string.import_melody_images),
        summary = targetName.takeIf { it.isNotBlank() },
        show = true,
        onDismissRequest = { if (!importing && !saving) onDismissRequest() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading || importing || saving) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    InfiniteProgressIndicator()
                }
            } else if (candidates.isNotEmpty()) {
                Card {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                        items(candidates, key = { it.imageDir }) { candidate ->
                            MelodyArtworkRow(candidate, selected?.imageDir == candidate.imageDir) {
                                selected = candidate
                                importFailed = false
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(
                        if (!hasRoot) R.string.import_melody_images_root_required else R.string.import_melody_images_empty,
                    ),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (!loading && candidates.isEmpty() && hasRoot) {
                Text(
                    text = stringResource(R.string.import_melody_images_hint),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (importFailed) Text(stringResource(R.string.earphone_artwork_save_failed))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppearanceButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismissRequest,
                    enabled = !importing && !saving,
                    modifier = Modifier.weight(1f),
                )
                AppearanceButton(
                    text = stringResource(R.string.import_melody_images_action),
                    onClick = importImages@{
                        val candidate = selected ?: return@importImages
                        importing = true
                        importFailed = false
                        scope.launch {
                            try {
                                val images = withContext(Dispatchers.IO) { MelodyArtworkImporter.readImages(candidate) }
                                if (images.size == PodImageResource.entries.size) onImport(images)
                                else importFailed = true
                            } finally {
                                importing = false
                            }
                        }
                    },
                    enabled = selected != null && !importing && !saving,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

private val artworkModelId = Regex("(?i)(?:^|_)([0-9a-f]{6})(?:_|$)")

@Composable
private fun MelodyArtworkRow(candidate: MelodyImageCandidate, selected: Boolean, onSelect: () -> Unit) {
    val context = LocalContext.current
    val model = remember(context, candidate.label) {
        val id = artworkModelId.find(candidate.label)?.groupValues?.get(1)
        DeviceModelRegistry.byProductId(context, id)?.modelName
    }
    val preview = remember(candidate.imageDir) {
        val options = BitmapFactory.Options().apply { inSampleSize = 4 }
        BitmapFactory.decodeByteArray(candidate.boxBytes, 0, candidate.boxBytes.size, options)
            ?.let { BitmapPainter(it.asImageBitmap()) }
    }
    BasicComponent(
        title = model ?: stringResource(R.string.earphone_artwork_local_pack),
        summary = candidate.label.removePrefix("control_"),
        onClick = onSelect,
        endActions = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = preview ?: painterResource(R.drawable.img_box),
                    contentDescription = null,
                    modifier = Modifier.size(42.dp),
                    contentScale = ContentScale.Fit,
                )
                Checkbox(state = if (selected) ToggleableState.On else ToggleableState.Off, onClick = onSelect)
            }
        },
    )
}
