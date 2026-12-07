package moe.chenxy.oppopods.ui.pages

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.ui.EarphoneHeroArtwork
import moe.chenxy.oppopods.ui.components.EarphoneFeatureLink
import moe.chenxy.oppopods.config.ConfigManager
import moe.chenxy.oppopods.pods.NoiseControlMode
import moe.chenxy.oppopods.pods.FindEarbudsState
import moe.chenxy.oppopods.pods.WearStatus
import moe.chenxy.oppopods.ui.components.AncSwitch
import moe.chenxy.oppopods.ui.components.PodStatus
import moe.chenxy.oppopods.ui.components.PreferenceArrowIcon
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import moe.chenxy.oppopods.ui.components.AppearanceButton
import moe.chenxy.oppopods.ui.components.AppearanceCard
import moe.chenxy.oppopods.ui.components.AppearanceDialog
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import moe.chenxy.oppopods.ui.components.AppearanceDropdown
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

@Composable
fun PodDetailPage(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    bottomContentPadding: Dp = 16.dp,
    podName: String,
    connected: Boolean = true,
    batteryParams: BatteryParams,
    wearStatus: WearStatus = WearStatus(),
    ancMode: NoiseControlMode,
    onAncModeChange: (NoiseControlMode) -> Unit,
    smartAncLevel: NoiseControlMode? = null,
    transparencyVocalEnhancement: Boolean = false,
    onTransparencyVocalEnhancementChange: (Boolean) -> Unit = {},
    gameMode: Boolean = false,
    gameModeSupported: Boolean = false,
    onGameModeChange: (Boolean) -> Unit = {},
    spatialAudioMode: Int = ConfigManager.SPATIAL_AUDIO_OFF,
    onSpatialAudioModeChange: (Int) -> Unit = {},
    dualDeviceConnection: Boolean = false,
    onDualDeviceConnectionChange: (Boolean) -> Unit = {},
    findEarbudsState: FindEarbudsState = FindEarbudsState.IDLE,
    onFindEarbudsChange: ((Boolean) -> Unit)? = null,
    hiResAudio: Boolean = false,
    hiResSupported: Boolean = false,
    hiResMutexWithSpatialAudio: Boolean = false,
    onHiResChange: (Boolean) -> Unit = {},
    spatialAudioSupported: Boolean = false,
    spatialSoundSupported: Boolean = false,
    adaptiveModeEnabled: Boolean = true,
    equalizerVisible: Boolean = false,
    dualDeviceSupported: Boolean = false,
    onOpenEqualizer: () -> Unit = {},
    gesturesVisible: Boolean = false,
    onOpenGestures: () -> Unit = {},
    onOpenMoreFeatures: () -> Unit,
    boxImagePath: String? = null,
    modelFile: File? = null,
    artworkActive: Boolean = true,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    if (isLandscape) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .padding(contentPadding)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                EarphoneHeroArtwork(
                    boxImagePath = boxImagePath,
                    modelFile = modelFile,
                    description = podName,
                    isActive = artworkActive,
                    showStaticWhileLoading = false,
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .widthIn(max = 360.dp),
                )
                Text(
                    text = podName,
                    modifier = Modifier.padding(top = 12.dp),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PodControls(
                    connected = connected,
                    batteryParams = batteryParams,
                    wearStatus = wearStatus,
                    ancMode = ancMode,
                    onAncModeChange = onAncModeChange,
                    smartAncLevel = smartAncLevel,
                    transparencyVocalEnhancement = transparencyVocalEnhancement,
                    onTransparencyVocalEnhancementChange = onTransparencyVocalEnhancementChange,
                    gameMode = gameMode,
                    gameModeSupported = gameModeSupported,
                    onGameModeChange = onGameModeChange,
                    spatialAudioMode = spatialAudioMode,
                    onSpatialAudioModeChange = onSpatialAudioModeChange,
                    dualDeviceConnection = dualDeviceConnection,
                    onDualDeviceConnectionChange = onDualDeviceConnectionChange,
                    findEarbudsState = findEarbudsState,
                    onFindEarbudsChange = onFindEarbudsChange,
                    hiResAudio = hiResAudio,
                    hiResSupported = hiResSupported,
                    hiResMutexWithSpatialAudio = hiResMutexWithSpatialAudio,
                    onHiResChange = onHiResChange,
                    spatialAudioSupported = spatialAudioSupported,
                    spatialSoundSupported = spatialSoundSupported,
                    adaptiveModeEnabled = adaptiveModeEnabled,
                    equalizerVisible = equalizerVisible,
                    dualDeviceSupported = dualDeviceSupported,
                    onOpenEqualizer = onOpenEqualizer,
                    gesturesVisible = gesturesVisible,
                    onOpenGestures = onOpenGestures,
                    onOpenMoreFeatures = onOpenMoreFeatures,
                    bottomContentPadding = bottomContentPadding
                )
            }
        }
        return
    }

    val scrollState = rememberScrollState()
    val topPaddingPx = with(LocalDensity.current) { contentPadding.calculateTopPadding().roundToPx() }
    var artworkHeight by remember { mutableIntStateOf(0) }
    val artworkVisible by remember(scrollState, topPaddingPx) {
        derivedStateOf { scrollState.value < topPaddingPx + artworkHeight }
    }

    // Keep the artwork and its renderer composed when they scroll offscreen.
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(scrollState).padding(contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        EarphoneHeroArtwork(
            boxImagePath = boxImagePath,
            modelFile = modelFile,
            description = podName,
            isActive = artworkActive && artworkVisible,
            showStaticWhileLoading = false,
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .onSizeChanged { artworkHeight = it.height }
                .padding(vertical = 16.dp),
        )

        PodControls(
            connected = connected,
            batteryParams = batteryParams,
            wearStatus = wearStatus,
            ancMode = ancMode,
            onAncModeChange = onAncModeChange,
            smartAncLevel = smartAncLevel,
            transparencyVocalEnhancement = transparencyVocalEnhancement,
            onTransparencyVocalEnhancementChange = onTransparencyVocalEnhancementChange,
            gameMode = gameMode,
            gameModeSupported = gameModeSupported,
            onGameModeChange = onGameModeChange,
            spatialAudioMode = spatialAudioMode,
            onSpatialAudioModeChange = onSpatialAudioModeChange,
            dualDeviceConnection = dualDeviceConnection,
            onDualDeviceConnectionChange = onDualDeviceConnectionChange,
            findEarbudsState = findEarbudsState,
            onFindEarbudsChange = onFindEarbudsChange,
            hiResAudio = hiResAudio,
            hiResSupported = hiResSupported,
            hiResMutexWithSpatialAudio = hiResMutexWithSpatialAudio,
            onHiResChange = onHiResChange,
            spatialAudioSupported = spatialAudioSupported,
            spatialSoundSupported = spatialSoundSupported,
            adaptiveModeEnabled = adaptiveModeEnabled,
            equalizerVisible = equalizerVisible,
            dualDeviceSupported = dualDeviceSupported,
            onOpenEqualizer = onOpenEqualizer,
            gesturesVisible = gesturesVisible,
            onOpenGestures = onOpenGestures,
            onOpenMoreFeatures = onOpenMoreFeatures,
            bottomContentPadding = bottomContentPadding
        )
    }
}

@Composable
private fun PodControls(
    connected: Boolean,
    batteryParams: BatteryParams,
    wearStatus: WearStatus,
    ancMode: NoiseControlMode,
    onAncModeChange: (NoiseControlMode) -> Unit,
    smartAncLevel: NoiseControlMode?,
    transparencyVocalEnhancement: Boolean,
    onTransparencyVocalEnhancementChange: (Boolean) -> Unit,
    gameMode: Boolean,
    gameModeSupported: Boolean,
    onGameModeChange: (Boolean) -> Unit,
    spatialAudioMode: Int,
    onSpatialAudioModeChange: (Int) -> Unit,
    dualDeviceConnection: Boolean,
    onDualDeviceConnectionChange: (Boolean) -> Unit,
    findEarbudsState: FindEarbudsState,
    onFindEarbudsChange: ((Boolean) -> Unit)?,
    hiResAudio: Boolean,
    hiResSupported: Boolean,
    hiResMutexWithSpatialAudio: Boolean,
    onHiResChange: (Boolean) -> Unit,
    spatialAudioSupported: Boolean,
    spatialSoundSupported: Boolean,
    adaptiveModeEnabled: Boolean,
    equalizerVisible: Boolean,
    dualDeviceSupported: Boolean,
    onOpenEqualizer: () -> Unit,
    gesturesVisible: Boolean,
    onOpenGestures: () -> Unit,
    onOpenMoreFeatures: () -> Unit,
    bottomContentPadding: Dp
) {
    val spatialAudioValues = listOf(
        ConfigManager.SPATIAL_AUDIO_OFF,
        ConfigManager.SPATIAL_AUDIO_FIXED,
        ConfigManager.SPATIAL_AUDIO_HEAD_TRACKING,
    )

    AppearanceCard(
        modifier = Modifier.padding(horizontal = 12.dp)
    ) {
        if (connected) {
            PodStatus(
                batteryParams = batteryParams,
                wearStatus = wearStatus,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp),
            )
        } else {
            Text(
                text = stringResource(R.string.earphone_disconnected),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
    }

    AppearanceCard(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp).alpha(if (connected) 1f else 0.55f)
    ) {
        AncSwitch(
            enabled = connected,
            ancStatus = ancMode,
            onAncModeChange = onAncModeChange,
            smartAncLevel = smartAncLevel,
            adaptiveModeEnabled = adaptiveModeEnabled,
            transparencyVocalEnhancement = transparencyVocalEnhancement,
            onTransparencyVocalEnhancementChange = onTransparencyVocalEnhancementChange
        )
    }

    AppearanceCard(
        modifier = Modifier.padding(horizontal = 12.dp)
    ) {
        if (gameModeSupported) {
            SwitchPreference(
                title = stringResource(R.string.game_mode),
                summary = stringResource(R.string.game_mode_summary),
                enabled = connected,
                checked = gameMode,
                onCheckedChange = onGameModeChange
            )
        }
        if (hiResSupported) {
            val spatialOn = spatialAudioMode != ConfigManager.SPATIAL_AUDIO_OFF
            val blockedBySpatial = hiResMutexWithSpatialAudio && spatialOn && !hiResAudio
            HiResSwitchPreference(
                title = stringResource(R.string.hi_res_audio),
                summary = stringResource(
                    if (blockedBySpatial) R.string.hi_res_audio_mutex_summary else R.string.hi_res_audio_summary
                ),
                checked = hiResAudio,
                enabled = connected && !blockedBySpatial,
                onCheckedChange = onHiResChange
            )
        }
        if (spatialAudioSupported) {
            val spatialAudioOptions = listOf(
                stringResource(R.string.off),
                stringResource(R.string.spatial_audio_fixed),
                stringResource(R.string.spatial_audio_head_tracking),
            )
            AppearanceDropdown(
                title = stringResource(R.string.spatial_audio),
                summary = stringResource(R.string.spatial_audio_summary),
                enabled = connected,
                items = spatialAudioOptions,
                selectedIndex = spatialAudioValues.indexOf(spatialAudioMode).coerceAtLeast(0),
                onSelectedIndexChange = { onSpatialAudioModeChange(spatialAudioValues[it]) }
            )
        }
        if (spatialSoundSupported) {
            SwitchPreference(
                enabled = connected,
                title = stringResource(R.string.spatial_sound),
                summary = stringResource(if (spatialAudioMode != ConfigManager.SPATIAL_AUDIO_OFF) R.string.enabled else R.string.off),
                checked = spatialAudioMode != ConfigManager.SPATIAL_AUDIO_OFF,
                onCheckedChange = {
                    onSpatialAudioModeChange(if (it) ConfigManager.SPATIAL_AUDIO_FIXED else ConfigManager.SPATIAL_AUDIO_OFF)
                }
            )
        }
        if (equalizerVisible) {
            BasicComponent(
                enabled = connected,
                title = stringResource(R.string.eq_preset_title),
                summary = stringResource(R.string.eq_preset_summary),
                onClick = onOpenEqualizer,
                endActions = { PreferenceArrowIcon() },
            )
        }
        if (gesturesVisible) {
            EarphoneFeatureLink(title = R.string.gesture_title, enabled = connected, onOpen = onOpenGestures)
        }
        if (dualDeviceSupported) {
            SwitchPreference(
                enabled = connected,
                title = stringResource(R.string.dual_device_connection),
                summary = stringResource(if (dualDeviceConnection) R.string.enabled else R.string.off),
                checked = dualDeviceConnection,
                onCheckedChange = onDualDeviceConnectionChange
            )
        }
        if (onFindEarbudsChange != null) {
            FindEarbudsPreference(connected, findEarbudsState, onFindEarbudsChange)
        }
    }

    AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
        EarphoneFeatureLink(R.string.earphone_more_features, enabled = connected, onOpen = onOpenMoreFeatures)
    }

    androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(bottomContentPadding))
}

@Composable
private fun FindEarbudsPreference(
    connected: Boolean,
    state: FindEarbudsState,
    onRingingChange: (Boolean) -> Unit,
) {
    var showConfirmation by remember(connected, state) { mutableStateOf(false) }
    BasicComponent(
        enabled = connected && (state == FindEarbudsState.IDLE || state == FindEarbudsState.RINGING),
        title = stringResource(R.string.find_earbuds),
        summary = stringResource(
            when (state) {
                FindEarbudsState.IDLE -> R.string.find_earbuds_play
                FindEarbudsState.STARTING -> R.string.find_earbuds_starting
                FindEarbudsState.RINGING -> R.string.find_earbuds_stop
                FindEarbudsState.STOPPING -> R.string.find_earbuds_stopping
            },
        ),
        onClick = {
            if (state == FindEarbudsState.RINGING) onRingingChange(false)
            if (state == FindEarbudsState.IDLE) showConfirmation = true
        },
    )
    AppearanceDialog(
        show = showConfirmation,
        title = stringResource(R.string.find_earbuds),
        summary = stringResource(R.string.find_earbuds_warning),
        onDismissRequest = { showConfirmation = false },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppearanceButton(
                text = stringResource(R.string.cancel),
                modifier = Modifier.weight(1f),
                onClick = { showConfirmation = false },
            )
            AppearanceButton(
                text = stringResource(R.string.find_earbuds_play),
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                onClick = {
                    showConfirmation = false
                    onRingingChange(true)
                },
            )
        }
    }
}

/**
 * Hi-Res switch with the official HI-RES WIRELESS badge right next to the title.
 * [SwitchPreference] only takes a plain-string title (a badge could only go to the far left
 * or beside the switch), so this mirrors it on top of the content-slot [BasicComponent].
 */
@Composable
private fun HiResSwitchPreference(
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    // BasicComponentColors.color(enabled) is internal to miuix; pick the field directly.
    val titleColors = BasicComponentDefaults.titleColor()
    val summaryColors = BasicComponentDefaults.summaryColor()
    val titleColor = if (enabled) titleColors.color else titleColors.disabledColor
    val summaryColor = if (enabled) summaryColors.color else summaryColors.disabledColor
    BasicComponent(
        endActions = {
            Switch(
                checked = checked,
                onCheckedChange = currentOnCheckedChange,
                enabled = enabled,
                colors = SwitchDefaults.switchColors(),
            )
        },
        onClick = { if (enabled) onCheckedChange(!checked) },
        role = Role.Switch,
        enabled = enabled,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = titleColor,
            )
            Image(
                painter = painterResource(R.drawable.ic_hires_badge),
                contentDescription = null,
                modifier = Modifier.padding(start = 6.dp).height(18.dp),
            )
        }
        Text(
            text = summary,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = summaryColor,
        )
    }
}
