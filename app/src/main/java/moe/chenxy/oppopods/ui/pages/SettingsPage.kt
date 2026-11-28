package moe.chenxy.oppopods.ui.pages

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.ui.AutoArtworkDownloadPreference
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.ui.AppLocale
import top.yukonga.miuix.kmp.basic.BasicComponent
import moe.chenxy.oppopods.ui.components.AppearanceCard
import moe.chenxy.oppopods.ui.components.AppearanceAction
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.DropdownItem
import moe.chenxy.oppopods.ui.components.AppearanceTextField
import moe.chenxy.oppopods.ui.components.AppearanceDropdown
import moe.chenxy.oppopods.ui.components.AppearanceMultiDropdown
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight

@Composable
fun SettingsPage(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    appLanguage: MutableState<Int> = mutableStateOf(AppLocale.SYSTEM),
    onAppLanguageChange: (Int) -> Unit = {},
    autoGameMode: MutableState<Boolean> = mutableStateOf(false),
    onAutoGameModeChange: (Boolean) -> Unit = {},
    milinkCardFeatures: MutableState<Set<Int>> = mutableStateOf(ConfigManager.DEFAULT_MILINK_CARD_FEATURES),
    onMilinkCardFeaturesChange: (Set<Int>) -> Unit = {},
    fakeDeviceId: MutableState<String> = mutableStateOf(ConfigManager.DEFAULT_FAKE_DEVICE_ID),
    onFakeDeviceIdChange: (String) -> Unit = {},
    onOpenTheme: () -> Unit = {},
    onOpenMiscellaneous: () -> Unit = {},
    onOpenLeAudio: () -> Unit = {},
    onOpenAbout: () -> Unit = {}
) {
    val languageOptions = listOf(
        stringResource(R.string.language_system),
        stringResource(R.string.language_chinese),
        stringResource(R.string.language_english),
    )
    val milinkCardFeatureOptions = listOf(
        ConfigManager.MILINK_CARD_GAME_MODE to stringResource(R.string.game_mode),
        ConfigManager.MILINK_CARD_SPATIAL_AUDIO to stringResource(R.string.spatial_audio),
    )
    val milinkCardFeatureItems = milinkCardFeatureOptions.map { (value, text) ->
        DropdownItem(
            text = text,
            selected = value in milinkCardFeatures.value,
            onClick = {
                val selected = milinkCardFeatures.value
                onMilinkCardFeaturesChange(if (value in selected) selected - value else selected + value)
            },
        )
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 12.dp,
            start = 12.dp,
            end = 12.dp
        ),
    ) {
        item {
            AppearanceCard {
                BasicComponent(
                    title = stringResource(R.string.theme_title),
                    summary = stringResource(R.string.theme_color_summary),
                    onClick = onOpenTheme,
                    endActions = {
                        Icon(
                            imageVector = MiuixIcons.Basic.ArrowRight,
                            contentDescription = null,
                        )
                    },
                )
            }
        }

        item {
            AppearanceCard(modifier = Modifier.padding(top = 12.dp)) {
                AppearanceDropdown(
                    title = stringResource(R.string.language),
                    summary = stringResource(R.string.language_summary),
                    items = languageOptions,
                    selectedIndex = appLanguage.value.coerceIn(languageOptions.indices),
                    onSelectedIndexChange = { onAppLanguageChange(it) }
                )
            }
        }

        item {
            AppearanceCard(modifier = Modifier.padding(top = 12.dp)) {
                AutoArtworkDownloadPreference()
            }
        }

        item {
            AppearanceCard(modifier = Modifier.padding(top = 12.dp)) {
                SwitchPreference(
                    title = stringResource(R.string.auto_game_mode),
                    checked = autoGameMode.value,
                    onCheckedChange = { onAutoGameModeChange(it) }
                )
                AppearanceMultiDropdown(
                    title = stringResource(R.string.milink_card_features),
                    summary = stringResource(R.string.milink_card_features_summary),
                    items = milinkCardFeatureItems,
                )
                BasicComponent(
                    title = stringResource(R.string.fake_device_id),
                    summary = stringResource(R.string.fake_device_id_summary)
                )
                AppearanceTextField(
                    value = fakeDeviceId.value,
                    onValueChange = { onFakeDeviceIdChange(it.trim()) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                )
            }
        }

        item {
            AppearanceCard(modifier = Modifier.padding(top = 12.dp)) {
                BasicComponent(
                    title = stringResource(R.string.le_audio_title),
                    summary = stringResource(R.string.le_audio_summary),
                    onClick = onOpenLeAudio,
                    endActions = {
                        Icon(imageVector = MiuixIcons.Basic.ArrowRight, contentDescription = null)
                    },
                )
            }
        }

        item {
            AppearanceCard(modifier = Modifier.padding(top = 12.dp)) {
                AppearanceAction(
                    title = stringResource(R.string.settings_miscellaneous),
                    onClick = onOpenMiscellaneous,
                )
                BasicComponent(
                    title = stringResource(R.string.about),
                    summary = "OppoPods-Enhanced",
                    onClick = onOpenAbout,
                    endActions = {
                        Icon(
                            imageVector = MiuixIcons.Basic.ArrowRight,
                            contentDescription = null,
                        )
                    },
                )
            }
        }
    }
}
