package moe.chenxy.oppopods.ui

import android.content.SharedPreferences
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

internal enum class BottomBarStyle(val key: String) {
    Default("default"), Os3("os3"), Os4("os4"), LiquidGlass("liquid_glass"),
}

@Stable
internal class AppearanceSettings(private val prefs: SharedPreferences) {
    var bottomBarStyle by mutableStateOf(
        BottomBarStyle.entries.firstOrNull { it.key == prefs.getString("navigation_bar_style", null) }
            ?: if (prefs.getBoolean("floating_bottom_bar", false)) BottomBarStyle.Os3 else BottomBarStyle.Default,
    )
        private set
    var glassEnabled by mutableStateOf(prefs.getBoolean("glass_effects_enabled", true))
        private set
    var topBarGlass by mutableStateOf(prefs.getBoolean("top_bar_glass_enabled", true))
        private set
    var seedColor by mutableStateOf(prefs.getInt("theme_seed_color", 0xFF6750A4.toInt()))
        private set
    var backDistance by mutableStateOf(prefs.getInt("predictive_back_distance", 50).coerceIn(0, 100))
    val interfaceGlass = GlassSettings(prefs, "interface", true)
    val bottomBarGlass = GlassSettings(prefs, "navigation_bar", prefs.getBoolean("blur_bottom_bar", true))
    val cardGlass = GlassSettings(prefs, "card", false)

    fun selectBottomBar(style: BottomBarStyle) {
        bottomBarStyle = style
        prefs.edit().putString("navigation_bar_style", style.key).apply()
    }

    fun setGlassEffects(enabled: Boolean) {
        glassEnabled = enabled
        prefs.edit().putBoolean("glass_effects_enabled", enabled).apply()
    }

    fun setTopBarEffect(enabled: Boolean) {
        topBarGlass = enabled
        prefs.edit().putBoolean("top_bar_glass_enabled", enabled).apply()
    }

    fun selectSeedColor(color: Int) {
        seedColor = color
        prefs.edit().putInt("theme_seed_color", color).apply()
    }

    fun saveBackDistance() {
        prefs.edit().putInt("predictive_back_distance", backDistance).apply()
    }
}

@Stable
internal class GlassSettings(
    private val prefs: SharedPreferences,
    private val prefix: String,
    defaultEnabled: Boolean,
) {
    var enabled by mutableStateOf(prefs.getBoolean("${prefix}_glass_enabled", defaultEnabled))
        private set
    var transparency by mutableStateOf(prefs.getInt("${prefix}_glass_transparency", 5).coerceIn(0, 100))
    var blurRadius by mutableStateOf(prefs.getInt("${prefix}_glass_blur_radius", 30).coerceIn(0, 80))

    val tintStrength get() = 1f - transparency / 100f
    val radius get() = blurRadius.dp

    fun setEffectEnabled(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean("${prefix}_glass_enabled", value).apply()
    }

    fun saveTransparency() {
        prefs.edit().putInt("${prefix}_glass_transparency", transparency).apply()
    }

    fun saveBlurRadius() {
        prefs.edit().putInt("${prefix}_glass_blur_radius", blurRadius).apply()
    }
}

internal val LocalAppearance = staticCompositionLocalOf<AppearanceSettings> {
    error("Appearance settings must be provided by App")
}
