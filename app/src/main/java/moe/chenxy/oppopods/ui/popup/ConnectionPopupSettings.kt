package moe.chenxy.oppopods.ui.popup

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.util.AtomicFile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.chenxy.oppopods.OppoPodsApp
import moe.chenxy.oppopods.config.ConnectionPopupPreferences
import moe.chenxy.oppopods.ui.AdjustedBackgroundImage
import moe.chenxy.oppopods.ui.DEFAULT_WALLPAPER_DARK_BRIGHTNESS
import moe.chenxy.oppopods.ui.MAX_WALLPAPER_BLUR_RADIUS
import moe.chenxy.oppopods.ui.readBackgroundBitmap
import moe.chenxy.oppopods.ui.writeBackgroundBitmap
import java.io.File
import java.io.IOException

private const val PREF_BLUR = "connection_popup_background_blur"
private const val PREF_BRIGHTNESS = "connection_popup_background_brightness"
private const val PREF_DARK_BRIGHTNESS = "connection_popup_background_dark_brightness"
private const val PREF_BLUR_BEHIND = "connection_popup_blur_behind"
private const val PREF_GLASS = "connection_popup_glass"
private const val PREF_GLASS_TRANSPARENCY = "connection_popup_glass_transparency"
private const val PREF_GLASS_RADIUS = "connection_popup_glass_radius"
internal const val MAX_POPUP_BLUR_RADIUS = 80

internal data class PopupImageParameters(
    val blur: Int,
    val brightness: Int,
    val darkBrightness: Int,
)

@Stable
internal class ConnectionPopupSettings(context: Context, private val prefs: SharedPreferences) {
    private val file = AtomicFile(File(context.filesDir, "connection_popup_background.webp"))

    var enabled by mutableStateOf(ConnectionPopupPreferences.isEnabled(prefs))
        private set
    var skipLandscape by mutableStateOf(ConnectionPopupPreferences.skipsLandscape(prefs))
        private set
    var blurBehind by mutableStateOf(prefs.getBoolean(PREF_BLUR_BEHIND, false))
        private set
    var glassEnabled by mutableStateOf(prefs.getBoolean(PREF_GLASS, false))
        private set
    var glassTransparency by mutableStateOf(prefs.getInt(PREF_GLASS_TRANSPARENCY, 18).coerceIn(0, 100))
    var glassRadius by mutableStateOf(prefs.getInt(PREF_GLASS_RADIUS, 30).coerceIn(0, MAX_POPUP_BLUR_RADIUS))
    var background by mutableStateOf<Bitmap?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var parameters by mutableStateOf(
        PopupImageParameters(
            blur = prefs.getInt(PREF_BLUR, 0).coerceIn(0, MAX_WALLPAPER_BLUR_RADIUS.toInt()),
            brightness = prefs.getInt(PREF_BRIGHTNESS, 100).coerceIn(0, 100),
            darkBrightness = prefs.getInt(PREF_DARK_BRIGHTNESS, DEFAULT_WALLPAPER_DARK_BRIGHTNESS.toInt()).coerceIn(0, 100),
        ),
    )
        private set

    fun updateSkipLandscape(enabled: Boolean) {
        skipLandscape = enabled
        ConnectionPopupPreferences.setSkipsLandscape(prefs, OppoPodsApp.xposedService, enabled)
    }

    fun updateBlurBehind(enabled: Boolean) {
        blurBehind = enabled
        prefs.edit().putBoolean(PREF_BLUR_BEHIND, enabled).apply()
    }

    fun updateGlassEnabled(enabled: Boolean) {
        glassEnabled = enabled
        prefs.edit().putBoolean(PREF_GLASS, enabled).apply()
    }

    fun saveGlassParameters() {
        prefs.edit()
            .putInt(PREF_GLASS_TRANSPARENCY, glassTransparency)
            .putInt(PREF_GLASS_RADIUS, glassRadius)
            .apply()
    }

    suspend fun load() {
        background = withContext(Dispatchers.IO) {
            try {
                readBackgroundBitmap(file)
            } catch (_: IOException) {
                null
            }
        }
        loading = false
    }

    fun updateEnabled(enabled: Boolean) {
        this.enabled = enabled
        ConnectionPopupPreferences.setEnabled(prefs, OppoPodsApp.xposedService, enabled)
    }

    suspend fun saveBackground(bitmap: Bitmap?) {
        withContext(Dispatchers.IO) {
            if (bitmap == null) {
                file.delete()
                check(!file.baseFile.exists())
            } else {
                writeBackgroundBitmap(file, bitmap)
            }
        }
        background = bitmap
    }

    fun saveParameters(parameters: PopupImageParameters) {
        this.parameters = parameters
        prefs.edit()
            .putInt(PREF_BLUR, parameters.blur)
            .putInt(PREF_BRIGHTNESS, parameters.brightness)
            .putInt(PREF_DARK_BRIGHTNESS, parameters.darkBrightness)
            .apply()
    }
}

@Composable
internal fun rememberConnectionPopupSettings(prefs: SharedPreferences): ConnectionPopupSettings {
    val context = LocalContext.current.applicationContext
    val settings = remember(context, prefs) { ConnectionPopupSettings(context, prefs) }
    LaunchedEffect(settings) { settings.load() }
    return settings
}

@Composable
internal fun PopupBackgroundImage(
    bitmap: Bitmap,
    parameters: PopupImageParameters,
    modifier: Modifier = Modifier,
) {
    AdjustedBackgroundImage(
        image = remember(bitmap) { bitmap.asImageBitmap() },
        blurRadius = parameters.blur,
        brightness = parameters.brightness,
        darkBrightness = parameters.darkBrightness,
        modifier = modifier,
    )
}
