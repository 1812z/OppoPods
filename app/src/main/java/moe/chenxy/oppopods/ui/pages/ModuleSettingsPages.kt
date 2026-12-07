package moe.chenxy.oppopods.ui.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.ui.AutoArtworkDownloadPreference
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.config.NotificationPopupBottom
import moe.chenxy.oppopods.ui.components.AppearanceAction
import moe.chenxy.oppopods.ui.components.AppearanceCard
import moe.chenxy.oppopods.ui.components.AppearanceDropdown
import moe.chenxy.oppopods.ui.components.AppearanceMultiDropdown
import moe.chenxy.oppopods.ui.components.AppearancePage
import moe.chenxy.oppopods.ui.components.AppearanceTextField
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
internal fun FocusNotificationSettingsPage(
    focusNotification: MutableState<Boolean>,
    onFocusNotificationChange: (Boolean) -> Unit,
    focusNotificationQuickActions: MutableState<Boolean>,
    onFocusNotificationQuickActionsChange: (Boolean) -> Unit,
    notificationClickAction: MutableState<Int>,
    onNotificationClickActionChange: (Int) -> Unit,
    moreClickAction: MutableState<Int>,
    onMoreClickActionChange: (Int) -> Unit,
    popupBottom: NotificationPopupBottom,
    onPopupBottomChange: (NotificationPopupBottom) -> Unit,
    useSpatialSoundLabel: Boolean,
    onOpenPopupAppearance: () -> Unit,
    onBack: () -> Unit,
) {
    val notificationClickActionValues = listOf(
        ConfigManager.NOTIFICATION_CLICK_MODULE_POPUP,
        ConfigManager.NOTIFICATION_CLICK_SYSTEM_SETTINGS,
        ConfigManager.NOTIFICATION_CLICK_HEYTAP,
    )
    val notificationClickActionOptions = listOf(
        stringResource(R.string.notification_click_module_popup),
        stringResource(R.string.click_action_system_settings),
        stringResource(R.string.click_action_heytap),
    )
    val moreClickActionValues = listOf(
        ConfigManager.MORE_CLICK_HEYTAP,
        ConfigManager.MORE_CLICK_SYSTEM_SETTINGS,
        ConfigManager.MORE_CLICK_MODULE,
    )
    val moreClickActionOptions = listOf(
        stringResource(R.string.click_action_heytap),
        stringResource(R.string.click_action_system_settings),
        stringResource(R.string.click_action_module),
    )
    val expandSpec: FiniteAnimationSpec<IntSize> =
        folmeSpring(damping = 0.9f, response = 0.3f)
    val shrinkSpec: FiniteAnimationSpec<IntSize> =
        folmeSpring(damping = 1.0f, response = 0.3f)

    val opensModulePopup = notificationClickAction.value == ConfigManager.NOTIFICATION_CLICK_MODULE_POPUP
    val popupBottomOptions = listOf(
        stringResource(R.string.notification_popup_bottom_none),
        stringResource(R.string.game_mode),
        stringResource(if (useSpatialSoundLabel) R.string.spatial_sound else R.string.spatial_audio),
    )

    AppearancePage(title = stringResource(R.string.focus_notification), onBack = onBack) {
        item {
            SmallTitle(text = stringResource(R.string.focus_notification))
            AppearanceCard {
                SwitchPreference(
                    title = stringResource(R.string.focus_notification),
                    summary = stringResource(R.string.focus_notification_summary),
                    checked = focusNotification.value,
                    onCheckedChange = { onFocusNotificationChange(it) }
                )
                AnimatedVisibility(
                    visible = focusNotification.value,
                    enter = expandVertically(
                        animationSpec = expandSpec,
                        expandFrom = Alignment.Top,
                    ) + fadeIn(animationSpec = tween(220, delayMillis = 40)),
                    exit = shrinkVertically(
                        animationSpec = shrinkSpec,
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(animationSpec = tween(120)),
                ) {
                    Column {
                        SwitchPreference(
                            title = stringResource(R.string.focus_notification_quick_actions),
                            checked = focusNotificationQuickActions.value,
                            onCheckedChange = onFocusNotificationQuickActionsChange,
                        )
                        AppearanceDropdown(
                            title = stringResource(R.string.notification_click_action),
                            summary = stringResource(R.string.notification_click_action_summary),
                            items = notificationClickActionOptions,
                            selectedIndex = notificationClickActionValues.indexOf(notificationClickAction.value).coerceAtLeast(0),
                            onSelectedIndexChange = { onNotificationClickActionChange(notificationClickActionValues[it]) }
                        )
                        AnimatedVisibility(
                            visible = opensModulePopup,
                            enter = expandVertically(
                                animationSpec = expandSpec,
                                expandFrom = Alignment.Top,
                            ) + fadeIn(animationSpec = tween(220, delayMillis = 40)),
                            exit = shrinkVertically(
                                animationSpec = shrinkSpec,
                                shrinkTowards = Alignment.Top,
                            ) + fadeOut(animationSpec = tween(120)),
                        ) {
                            AppearanceDropdown(
                                title = stringResource(R.string.more_click_action),
                                summary = stringResource(R.string.more_click_action_summary),
                                items = moreClickActionOptions,
                                selectedIndex = moreClickActionValues.indexOf(moreClickAction.value).coerceAtLeast(0),
                                onSelectedIndexChange = { onMoreClickActionChange(moreClickActionValues[it]) }
                            )
                        }
                    }
                }
            }
        }
        item {
            SmallTitle(text = stringResource(R.string.connection_popup_settings))
            AppearanceCard {
                AppearanceDropdown(
                    title = stringResource(R.string.notification_popup_bottom_area),
                    items = popupBottomOptions,
                    selectedIndex = popupBottom.ordinal,
                    enabled = opensModulePopup,
                    onSelectedIndexChange = { onPopupBottomChange(NotificationPopupBottom.entries[it]) },
                )
                AppearanceAction(
                    title = stringResource(R.string.notification_popup_open_appearance),
                    enabled = opensModulePopup,
                    onClick = onOpenPopupAppearance,
                )
            }
        }
    }
}

@Composable
internal fun SuperIslandSettingsPage(
    islandMode: MutableState<Int>,
    onIslandModeChange: (Int) -> Unit,
    islandShowTimings: MutableState<Set<Int>>,
    onIslandShowTimingsChange: (Set<Int>) -> Unit,
    islandExpandable: MutableState<Boolean>,
    onIslandExpandableChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val islandModeValues = listOf(ConfigManager.ISLAND_MODE_NONE, ConfigManager.ISLAND_MODE_OFFICIAL, ConfigManager.ISLAND_MODE_MODULE)
    val islandModeOptions = listOf(
        stringResource(R.string.island_mode_none),
        stringResource(R.string.island_mode_official),
        stringResource(R.string.island_mode_module),
    )
    val islandShowTimingOptions = listOf(
        ConfigManager.ISLAND_SHOW_TIMING_CONNECTED to stringResource(R.string.island_show_timing_connected),
        ConfigManager.ISLAND_SHOW_TIMING_WEARING to stringResource(R.string.island_show_timing_wearing),
        ConfigManager.ISLAND_SHOW_TIMING_REMOVED to stringResource(R.string.island_show_timing_removed),
        ConfigManager.ISLAND_SHOW_TIMING_IN_CASE to stringResource(R.string.island_show_timing_in_case),
    )
    val islandShowTimingItems = islandShowTimingOptions.map { (value, text) ->
        DropdownItem(
            text = text,
            selected = value in islandShowTimings.value,
            onClick = {
                val selected = islandShowTimings.value
                onIslandShowTimingsChange(
                    if (value in selected) selected - value else selected + value
                )
            },
        )
    }

    AppearancePage(title = stringResource(R.string.island_mode), onBack = onBack) {
        item {
            AppearanceCard {
                AppearanceDropdown(
                    title = stringResource(R.string.island_mode),
                    summary = stringResource(R.string.island_mode_summary),
                    items = islandModeOptions,
                    selectedIndex = islandModeValues.indexOf(islandMode.value).coerceAtLeast(0),
                    onSelectedIndexChange = { onIslandModeChange(islandModeValues[it]) }
                )
                if (islandMode.value == ConfigManager.ISLAND_MODE_MODULE) {
                    AppearanceMultiDropdown(
                        title = stringResource(R.string.island_show_timing),
                        summary = stringResource(R.string.island_show_timing_summary),
                        items = islandShowTimingItems,
                    )
                    SwitchPreference(
                        title = stringResource(R.string.island_expandable),
                        summary = stringResource(R.string.island_expandable_summary),
                        checked = islandExpandable.value,
                        onCheckedChange = onIslandExpandableChange,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DeviceInterconnectionSettingsPage(
    milinkCardFeatures: MutableState<Set<Int>>,
    onMilinkCardFeaturesChange: (Set<Int>) -> Unit,
    fakeDeviceId: MutableState<String>,
    onFakeDeviceIdChange: (String) -> Unit,
    onBack: () -> Unit,
) {
    val milinkCardFeatureOptions = listOf(
        ConfigManager.MILINK_CARD_GAME_MODE to stringResource(R.string.game_mode),
        ConfigManager.MILINK_CARD_FIND_EARBUDS to stringResource(R.string.find_earbuds),
        ConfigManager.MILINK_CARD_SPATIAL_AUDIO to stringResource(R.string.spatial_audio),
    )
    val milinkCardFeatureItems = milinkCardFeatureOptions.map { (value, text) ->
        DropdownItem(
            text = text,
            selected = value in milinkCardFeatures.value,
            onClick = {
                val selected = milinkCardFeatures.value
                val updated = when {
                    value in selected -> selected - value
                    value == ConfigManager.MILINK_CARD_GAME_MODE ->
                        selected - ConfigManager.MILINK_CARD_FIND_EARBUDS + value
                    value == ConfigManager.MILINK_CARD_FIND_EARBUDS ->
                        selected - ConfigManager.MILINK_CARD_GAME_MODE + value
                    else -> selected + value
                }
                onMilinkCardFeaturesChange(updated)
            },
        )
    }

    AppearancePage(title = stringResource(R.string.settings_device_interconnection), onBack = onBack) {
        item {
            AppearanceCard {
                AppearanceMultiDropdown(
                    title = stringResource(R.string.milink_card_features),
                    summary = stringResource(R.string.milink_card_features_summary),
                    items = milinkCardFeatureItems,
                )
                BasicComponent(
                    title = stringResource(R.string.settings_spoofing_parameters),
                    summary = stringResource(R.string.fake_device_id_summary),
                )
                AppearanceTextField(
                    value = fakeDeviceId.value,
                    onValueChange = { onFakeDeviceIdChange(it.trim()) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                )
            }
        }
    }
}

@Composable
internal fun BehaviorSettingsPage(
    autoSwitchAudioOutput: Boolean,
    onAutoSwitchAudioOutputChange: (Boolean) -> Unit,
    autoGameMode: MutableState<Boolean>,
    onAutoGameModeChange: (Boolean) -> Unit,
    forceHeadsetIcon: MutableState<Boolean>,
    onForceHeadsetIconChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    AppearancePage(title = stringResource(R.string.settings_behavior), onBack = onBack) {
        item {
            AppearanceCard {
                SwitchPreference(
                    title = stringResource(R.string.auto_game_mode),
                    checked = autoGameMode.value,
                    onCheckedChange = onAutoGameModeChange,
                )
                SwitchPreference(
                    title = stringResource(R.string.auto_switch_audio_output),
                    summary = stringResource(R.string.auto_switch_audio_output_summary),
                    checked = autoSwitchAudioOutput,
                    onCheckedChange = onAutoSwitchAudioOutputChange,
                )
                SwitchPreference(
                    title = stringResource(R.string.force_headset_icon),
                    summary = stringResource(R.string.force_headset_icon_summary),
                    checked = forceHeadsetIcon.value,
                    onCheckedChange = onForceHeadsetIconChange,
                )
                AutoArtworkDownloadPreference()
            }
        }
    }
}

@Composable
internal fun MiscellaneousSettingsPage(
    desktopIconHidden: MutableState<Boolean>,
    onDesktopIconHiddenChange: (Boolean) -> Unit,
    logLevel: MutableState<Int>,
    onLogLevelChange: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val logLevelValues = listOf(ConfigManager.LOG_LEVEL_OFF, ConfigManager.LOG_LEVEL_BASIC, ConfigManager.LOG_LEVEL_DEBUG)
    val logLevelOptions = listOf(
        stringResource(R.string.log_level_off),
        stringResource(R.string.log_level_basic),
        stringResource(R.string.log_level_debug),
    )

    AppearancePage(title = stringResource(R.string.settings_miscellaneous), onBack = onBack) {
        item {
            AppearanceCard {
                AppearanceDropdown(
                    title = stringResource(R.string.log_level),
                    summary = stringResource(R.string.log_level_summary),
                    items = logLevelOptions,
                    selectedIndex = logLevelValues.indexOf(logLevel.value).coerceAtLeast(0),
                    onSelectedIndexChange = { onLogLevelChange(logLevelValues[it]) }
                )
                SwitchPreference(
                    title = stringResource(R.string.hide_desktop_icon),
                    summary = stringResource(R.string.hide_desktop_icon_summary),
                    checked = desktopIconHidden.value,
                    onCheckedChange = { onDesktopIconHiddenChange(it) }
                )
            }
        }
    }
}
