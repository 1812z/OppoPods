package moe.chenxy.oppopods.artwork.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.PodArtworkDownload
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
internal fun AutoArtworkDownloadPreference() {
    val context = LocalContext.current
    var enabled by remember(context) { mutableStateOf(PodArtworkDownload.isAutoEnabled(context)) }

    SwitchPreference(
        title = stringResource(R.string.earphone_artwork_auto),
        summary = stringResource(R.string.earphone_artwork_auto_summary),
        checked = enabled,
        onCheckedChange = {
            PodArtworkDownload.setAutoEnabled(context, it)
            enabled = it
        },
    )
}
