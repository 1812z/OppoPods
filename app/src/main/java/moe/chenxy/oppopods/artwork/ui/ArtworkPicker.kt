package moe.chenxy.oppopods.artwork.ui

import android.content.ActivityNotFoundException
import android.os.Parcelable
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import moe.chenxy.oppopods.OppoPodsApp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.PodArtworkDownload
import moe.chenxy.oppopods.artwork.PodImagePrefs
import moe.chenxy.oppopods.artwork.PodImageResource

@Parcelize
private data class ArtworkSelection(
    val address: String,
    val name: String,
    val slot: PodImageResource,
) : Parcelable

internal class ArtworkPicker(
    val busy: Boolean,
    val pick: (address: String, name: String, slot: PodImageResource) -> Unit,
)

/** Kept above the detail route so a picker result is still bound to the original earbud. */
@Composable
internal fun rememberArtworkPicker(): ArtworkPicker {
    val context = LocalContext.current
    val prefs = remember(context) { PodArtworkDownload.prefs(context) }
    val scope = rememberCoroutineScope()
    var selection by rememberSaveable { mutableStateOf<ArtworkSelection?>(null) }
    var saving by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = selection
        selection = null
        if (uri != null && target != null) {
            saving = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        PodImagePrefs.saveImage(
                            context, prefs, OppoPodsApp.xposedService,
                            target.address, target.name, target.slot, uri,
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Toast.makeText(context, R.string.earphone_artwork_save_failed, Toast.LENGTH_SHORT).show()
                } finally {
                    saving = false
                }
            }
        }
    }
    return ArtworkPicker(busy = saving || selection != null) { address, name, slot ->
        if (!saving && selection == null) {
            selection = ArtworkSelection(address, name, slot)
            try {
                picker.launch("image/*")
            } catch (_: ActivityNotFoundException) {
                selection = null
                Toast.makeText(context, R.string.earphone_artwork_picker_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
