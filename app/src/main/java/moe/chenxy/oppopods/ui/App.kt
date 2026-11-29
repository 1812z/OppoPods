package moe.chenxy.oppopods.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.ui.components.AppearanceModalHost
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

@Composable
fun App(
    themeMode: MutableState<Int> = mutableStateOf(0),
    onThemeModeChange: (Int) -> Unit = {},
    accentMode: MutableState<Int> = mutableStateOf(0),
    onAccentModeChange: (Int) -> Unit = {},
    appLanguage: MutableState<Int> = mutableStateOf(AppLocale.SYSTEM),
    onAppLanguageChange: (Int) -> Unit = {},
    openEarphones: Boolean = false,
    onEarphonesOpened: () -> Unit = {},
) {
    val colorSchemeMode = when (themeMode.value) {
        1 -> ColorSchemeMode.Light
        2 -> ColorSchemeMode.Dark
        else -> ColorSchemeMode.System
    }
    val backStack: NavBackStack = remember { mutableStateListOf<NavKey>(Screen.Main) }

    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(ConfigManager.PREFS_NAME, Context.MODE_PRIVATE) }
    val appearance = remember(prefs) { AppearanceSettings(prefs) }
    val wallpaper = rememberAppWallpaper(prefs)

    AppLocale.Provider(language = appLanguage.value) {
        CompositionLocalProvider(LocalAppearance provides appearance, LocalAppWallpaper provides wallpaper) {
            AppTheme(colorSchemeMode = colorSchemeMode, accentMode = accentMode.value, seedColor = Color(appearance.seedColor)) {
                AppearanceModalHost {
                    MainUI(
                        backStack = backStack,
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        accentMode = accentMode,
                        onAccentModeChange = onAccentModeChange,
                        appLanguage = appLanguage,
                        onAppLanguageChange = onAppLanguageChange,
                        openEarphones = openEarphones,
                        onEarphonesOpened = onEarphonesOpened,
                    )
                }
            }
        }
    }
}
