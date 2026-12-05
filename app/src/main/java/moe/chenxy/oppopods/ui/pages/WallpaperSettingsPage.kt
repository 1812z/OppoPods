// Adapted from HyperIsland (MIT, copyright 2026 1812z). See LICENSE-HyperIsland.txt.
package moe.chenxy.oppopods.ui.pages

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.ui.components.AppearanceCard
import moe.chenxy.oppopods.ui.components.AppearancePage
import android.content.Context
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.ui.AppWallpaperImage
import moe.chenxy.oppopods.ui.AppWallpaperState
import moe.chenxy.oppopods.ui.DEFAULT_WALLPAPER_DARK_BRIGHTNESS
import moe.chenxy.oppopods.ui.LocalAppWallpaper
import moe.chenxy.oppopods.ui.MAX_WALLPAPER_BLUR_RADIUS
import moe.chenxy.oppopods.ui.MAX_WALLPAPER_BRIGHTNESS
import moe.chenxy.oppopods.ui.MAX_WALLPAPER_DARK_BRIGHTNESS
import moe.chenxy.oppopods.ui.PREF_WALLPAPER_BLUR_RADIUS
import moe.chenxy.oppopods.ui.PREF_WALLPAPER_BRIGHTNESS
import moe.chenxy.oppopods.ui.PREF_WALLPAPER_DARK_BRIGHTNESS
import moe.chenxy.oppopods.ui.components.AppearanceButton
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter

@Composable
internal fun WallpaperSettingsPage(onBack: () -> Unit) {
    val wallpaper = LocalAppWallpaper.current ?: return
    val context = LocalContext.current.applicationContext
    val prefs = context.getSharedPreferences(ConfigManager.PREFS_NAME, Context.MODE_PRIVATE)
    val onFailure = {
        Toast.makeText(context, R.string.appearance_wallpaper_update_failed, Toast.LENGTH_SHORT).show()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) wallpaper.replace(uri, onFailure)
    }

    AppearancePage(title = stringResource(R.string.appearance_wallpaper), onBack = onBack) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WallpaperPickerCard(
                    wallpaper = wallpaper,
                    onClick = { picker.launch(arrayOf("image/*")) },
                )
                if (wallpaper.image != null) {
                    AppearanceButton(
                        text = stringResource(R.string.appearance_wallpaper_remove),
                        onClick = { wallpaper.replace(null, onFailure) },
                        enabled = !wallpaper.busy,
                    )
                }
            }
        }
        item {
            val blurRadius = wallpaper.blurRadius.coerceIn(0, MAX_WALLPAPER_BLUR_RADIUS)
            val brightness = wallpaper.brightness.coerceIn(0, MAX_WALLPAPER_BRIGHTNESS)
            val darkBrightness = wallpaper.darkBrightness.coerceIn(0, MAX_WALLPAPER_DARK_BRIGHTNESS)
            AppearanceCard(modifier = Modifier.fillMaxWidth()) {
                AppearanceSlider(
                    title = stringResource(R.string.appearance_wallpaper_blur),
                    value = blurRadius.toInt(),
                    max = MAX_WALLPAPER_BLUR_RADIUS.toInt(),
                    unit = " dp",
                    onChange = { wallpaper.blurRadius = it.toLong() },
                    onFinished = { prefs.edit().putLong(PREF_WALLPAPER_BLUR_RADIUS, wallpaper.blurRadius).apply() },
                )
                AppearanceSlider(
                    title = stringResource(R.string.appearance_wallpaper_brightness),
                    value = brightness.toInt(),
                    max = MAX_WALLPAPER_BRIGHTNESS.toInt(),
                    onChange = { wallpaper.brightness = it.toLong() },
                    onFinished = { prefs.edit().putLong(PREF_WALLPAPER_BRIGHTNESS, wallpaper.brightness).apply() },
                )
                AppearanceSlider(
                    title = stringResource(R.string.appearance_wallpaper_dark_brightness),
                    summary = stringResource(R.string.appearance_wallpaper_dark_brightness_summary),
                    value = darkBrightness.toInt(),
                    max = MAX_WALLPAPER_DARK_BRIGHTNESS.toInt(),
                    defaultValue = DEFAULT_WALLPAPER_DARK_BRIGHTNESS.toInt(),
                    onChange = { wallpaper.darkBrightness = it.toLong() },
                    onFinished = { prefs.edit().putLong(PREF_WALLPAPER_DARK_BRIGHTNESS, wallpaper.darkBrightness).apply() },
                )
            }
        }
    }
}

@Composable
private fun WallpaperPickerCard(wallpaper: AppWallpaperState, onClick: () -> Unit) {
    val pickerLabel = stringResource(R.string.appearance_wallpaper_choose_image)
    val image = wallpaper.image
    val imageRatio = image?.let { it.width.toFloat() / it.height } ?: 1f
    Card(
        modifier = Modifier
            .widthIn(max = 320.dp)
            .heightIn(max = 320.dp)
            .aspectRatio(imageRatio)
            .semantics { if (image != null) contentDescription = pickerLabel },
        insideMargin = PaddingValues(0.dp),
        showIndication = true,
        onClick = onClick.takeUnless { wallpaper.busy },
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            if (image == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(rememberSymbolPainter(MiuixIcons.Symbol.Image), contentDescription = null, modifier = Modifier.size(32.dp))
                    Text(pickerLabel)
                }
            } else {
                AppWallpaperImage(wallpaper, Modifier.matchParentSize())
            }
        }
    }
}
