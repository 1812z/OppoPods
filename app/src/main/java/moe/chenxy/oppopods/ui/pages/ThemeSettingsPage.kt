package moe.chenxy.oppopods.ui.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.ui.BottomBarStyle
import moe.chenxy.oppopods.ui.GlassSettings
import moe.chenxy.oppopods.ui.LocalAppearance
import moe.chenxy.oppopods.ui.components.AppearanceAction
import moe.chenxy.oppopods.ui.components.AppearanceCard
import moe.chenxy.oppopods.ui.components.AppearanceDialog
import moe.chenxy.oppopods.ui.components.AppearanceDropdown
import moe.chenxy.oppopods.ui.components.AppearanceIcon
import moe.chenxy.oppopods.ui.components.AppearanceItemMargin
import moe.chenxy.oppopods.ui.components.AppearancePage
import moe.chenxy.oppopods.ui.components.AppearanceTabs
import moe.chenxy.oppopods.ui.components.AppearanceButton
import top.yukonga.miuix.kmp.basic.ColorPalette
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.Layers
import top.yukonga.miuix.kmp.icon.symbol.Sidebar
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
internal fun ThemeSettingsPage(
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    monetEnabled: Boolean,
    onMonetChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenBlur: () -> Unit,
    onOpenWallpaper: () -> Unit,
) {
    val appearance = LocalAppearance.current
    var showColorDialog by remember { mutableStateOf(false) }
    var selectedColor by remember { mutableStateOf(Color(appearance.seedColor)) }

    AppearancePage(
        title = stringResource(R.string.theme_title),
        onBack = onBack,
        topBarContent = {
            AppearanceTabs(
                tabs = listOf(
                    stringResource(R.string.theme_follow_system),
                    stringResource(R.string.theme_light),
                    stringResource(R.string.theme_dark),
                ),
                selectedIndex = themeMode.coerceIn(0, 2),
                onSelect = onThemeModeChange,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
        },
        overlay = {
            AppearanceDialog(
                show = showColorDialog,
                title = stringResource(R.string.theme_color),
                onDismissRequest = { showColorDialog = false },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ColorPalette(
                        color = selectedColor,
                        onColorChanged = { selectedColor = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppearanceButton(
                            text = stringResource(R.string.cancel),
                            onClick = { showColorDialog = false },
                            modifier = Modifier.weight(1f),
                        )
                        AppearanceButton(
                            text = stringResource(R.string.save),
                            onClick = {
                                appearance.selectSeedColor(selectedColor.toArgb())
                                showColorDialog = false
                            },
                            modifier = Modifier.weight(1f),
                            role = GlassDialogButtonRole.Primary,
                        )
                    }
                }
            }
        },
    ) {
        item {
            AppearanceCard {
                SwitchPreference(
                    title = stringResource(R.string.color_monet),
                    summary = stringResource(R.string.appearance_monet_summary),
                    startAction = { AppearanceIcon(MiuixIcons.Symbol.Theme) },
                    insideMargin = AppearanceItemMargin,
                    checked = monetEnabled,
                    onCheckedChange = onMonetChange,
                )
                AnimatedVisibility(monetEnabled) {
                    AppearanceAction(
                        title = stringResource(R.string.theme_color),
                        summary = stringResource(R.string.theme_color_summary),
                        icon = MiuixIcons.Symbol.Tune,
                    ) {
                        selectedColor = Color(appearance.seedColor)
                        showColorDialog = true
                    }
                }
            }
        }
        item {
            AppearanceCard {
                AppearanceDropdown(
                    title = stringResource(R.string.appearance_navigation_style),
                    items = listOf(
                        stringResource(R.string.color_default),
                        stringResource(R.string.appearance_navigation_os3),
                        stringResource(R.string.appearance_navigation_os4),
                        stringResource(R.string.appearance_navigation_liquid),
                    ),
                    selectedIndex = appearance.bottomBarStyle.ordinal,
                    startAction = { AppearanceIcon(MiuixIcons.Symbol.Sidebar) },
                    insideMargin = AppearanceItemMargin,
                    onSelectedIndexChange = { appearance.selectBottomBar(BottomBarStyle.entries[it]) },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_glass),
                    startAction = { AppearanceIcon(MiuixIcons.Symbol.Layers) },
                    insideMargin = AppearanceItemMargin,
                    checked = appearance.glassEnabled,
                    onCheckedChange = appearance::setGlassEffects,
                )
                AnimatedVisibility(appearance.glassEnabled, enter = expandVertically(), exit = shrinkVertically()) {
                    AppearanceAction(
                        title = stringResource(R.string.appearance_blur),
                        icon = MiuixIcons.Symbol.Tune,
                        onClick = onOpenBlur,
                    )
                }
                AppearanceSlider(
                    title = stringResource(R.string.appearance_back_distance),
                    summary = stringResource(R.string.appearance_back_distance_summary),
                    icon = MiuixIcons.Symbol.Back,
                    value = appearance.backDistance,
                    max = 100,
                    step = 5,
                    showKeyPoints = true,
                    defaultValue = 50,
                    onChange = { appearance.backDistance = it },
                    onFinished = appearance::saveBackDistance,
                )
            }
        }
        item {
            AppearanceCard {
                AppearanceAction(stringResource(R.string.appearance_wallpaper), MiuixIcons.Symbol.Image, onClick = onOpenWallpaper)
            }
        }
    }
}

@Composable
internal fun BlurEffectSettingsPage(onBack: () -> Unit) {
    val appearance = LocalAppearance.current
    AppearancePage(title = stringResource(R.string.appearance_blur), onBack = onBack) {
        item {
            BlurSectionTitle(R.string.appearance_top_bar)
            AppearanceCard {
                SwitchPreference(
                    title = stringResource(R.string.appearance_top_bar_effect),
                    checked = appearance.topBarGlass,
                    insideMargin = AppearanceItemMargin,
                    onCheckedChange = appearance::setTopBarEffect,
                )
            }
        }
        item {
            GlassSection(R.string.appearance_interface, R.string.appearance_interface_effect, appearance.interfaceGlass)
        }
        item {
            GlassSection(R.string.appearance_navigation_style_section, R.string.appearance_navigation_effect, appearance.bottomBarGlass)
        }
        item {
            GlassSection(
                R.string.appearance_cards,
                R.string.appearance_card_effect,
                appearance.cardGlass,
                summary = stringResource(R.string.appearance_card_effect_summary),
            )
        }
    }
}

@Composable
private fun BlurSectionTitle(title: Int) {
    SmallTitle(
        text = stringResource(title),
        modifier = Modifier.padding(top = 4.dp),
        insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 8.dp),
    )
}

@Composable
private fun GlassSection(section: Int, title: Int, glass: GlassSettings, summary: String? = null) {
    BlurSectionTitle(section)
    AppearanceCard {
        SwitchPreference(
            title = stringResource(title),
            summary = summary,
            checked = glass.enabled,
            insideMargin = AppearanceItemMargin,
            onCheckedChange = glass::setEffectEnabled,
        )
        AnimatedVisibility(glass.enabled, enter = expandVertically(), exit = shrinkVertically()) {
            Column {
                AppearanceSlider(
                    title = stringResource(R.string.appearance_transparency),
                    value = glass.transparency,
                    max = 100,
                    onChange = { glass.transparency = it },
                    onFinished = glass::saveTransparency,
                )
                AppearanceSlider(
                    title = stringResource(R.string.appearance_radius),
                    value = glass.blurRadius,
                    max = 80,
                    unit = " dp",
                    onChange = { glass.blurRadius = it },
                    onFinished = glass::saveBlurRadius,
                )
            }
        }
    }
}
