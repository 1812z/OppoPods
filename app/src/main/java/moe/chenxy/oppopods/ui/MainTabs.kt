package moe.chenxy.oppopods.ui

import android.bluetooth.BluetoothDevice
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.libxposed.service.XposedService
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.pods.NoiseControlMode
import moe.chenxy.oppopods.pods.WearStatus
import moe.chenxy.oppopods.ui.dialogs.RestartScope
import moe.chenxy.oppopods.ui.dialogs.RestartScopeDialog
import moe.chenxy.oppopods.ui.components.AppearanceScaffold
import moe.chenxy.oppopods.ui.components.AppearanceTopBar
import moe.chenxy.oppopods.ui.components.WallpaperSurface
import moe.chenxy.oppopods.ui.components.capture
import moe.chenxy.oppopods.ui.pages.EarphonesTabPage
import moe.chenxy.oppopods.ui.pages.HomePage
import moe.chenxy.oppopods.ui.pages.SettingsPage
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Months
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.File

@Composable
internal fun MainTabsScaffold(
    tabs: List<MainTab>,
    selectedTab: MainTab,
    onTabSelected: (MainTab) -> Unit,
    xposedService: XposedService?,
    bluetoothServiceResponsive: Boolean,
    bluetoothEnabled: Boolean,
    bondedDeviceCount: Int,
    onBluetoothStatusClick: () -> Unit,
    onPairedBluetoothClick: () -> Unit,
    showEarphoneDetail: Boolean,
    mainTitle: String,
    displayTitle: String,
    displayBattery: BatteryParams,
    displayWearStatus: WearStatus,
    displayAnc: NoiseControlMode,
    onAncModeChange: (NoiseControlMode) -> Unit,
    smartAncLevel: NoiseControlMode?,
    displayTransparencyVocalEnhancement: Boolean,
    onTransparencyVocalEnhancementChange: (Boolean) -> Unit,
    displayGameMode: Boolean,
    gameModeSupported: Boolean,
    onGameModeChange: (Boolean) -> Unit,
    spatialAudioMode: Int,
    onSpatialAudioModeChange: (Int) -> Unit,
    equalizerVisible: Boolean,
    dualDeviceSupported: Boolean,
    onOpenEqualizer: () -> Unit,
    onOpenMoreFeatures: () -> Unit,
    displayDualDeviceConnection: Boolean,
    onDualDeviceConnectionChange: (Boolean) -> Unit,
    spatialAudioSupported: Boolean,
    spatialSoundSupported: Boolean,
    adaptiveModeEnabled: Boolean,
    earphonePrefs: List<EarphonePref>,
    artworkProductId: String?,
    artworkColor: Int?,
    artworkActive: Boolean,
    connectedDeviceAddress: String,
    connectingDeviceAddress: String?,
    showConnectErrorDialog: Boolean,
    onDeviceSelected: (BluetoothDevice) -> Unit,
    onConnectedDeviceClick: () -> Unit,
    onDeviceDisconnect: (BluetoothDevice) -> Unit,
    onDismissConnectError: () -> Unit,
    desktopIconHidden: MutableState<Boolean>,
    onDesktopIconHiddenChange: (Boolean) -> Unit,
    logLevel: MutableState<Int>,
    onLogLevelChange: (Int) -> Unit,
    islandMode: MutableState<Int>,
    onIslandModeChange: (Int) -> Unit,
    focusNotification: MutableState<Boolean>,
    onFocusNotificationChange: (Boolean) -> Unit,
    focusNotificationQuickActions: MutableState<Boolean>,
    onFocusNotificationQuickActionsChange: (Boolean) -> Unit,
    islandShowTimings: MutableState<Set<Int>>,
    onIslandShowTimingsChange: (Set<Int>) -> Unit,
    appLanguage: MutableState<Int>,
    onAppLanguageChange: (Int) -> Unit,
    autoGameMode: MutableState<Boolean>,
    onAutoGameModeChange: (Boolean) -> Unit,
    milinkCardFeatures: MutableState<Set<Int>>,
    onMilinkCardFeaturesChange: (Set<Int>) -> Unit,
    notificationClickAction: MutableState<Int>,
    onNotificationClickActionChange: (Int) -> Unit,
    moreClickAction: MutableState<Int>,
    onMoreClickActionChange: (Int) -> Unit,
    onOpenRfcommDebug: () -> Unit,
    fakeDeviceId: MutableState<String>,
    onFakeDeviceIdChange: (String) -> Unit,
    onOpenTheme: () -> Unit,
    onOpenLeAudio: () -> Unit,
    onOpenAbout: () -> Unit,
    showRestartScopeDialog: Boolean,
    restartingScopes: Boolean,
    onShowRestartScopeDialog: () -> Unit,
    onDismissRestartScopeDialog: () -> Unit,
    onRestartScopes: (List<String>) -> Unit,
    onBackToDevicePicker: () -> Unit,
    onOpenSystemHeadsetSettings: () -> Unit,
) {
    val pagerState = rememberPagerState(
        initialPage = selectedTab.ordinal,
        pageCount = { tabs.size },
    )
    val coroutineScope = rememberCoroutineScope()
    val mainPagerState = remember(pagerState, coroutineScope) {
        MainTabsPagerState(pagerState, coroutineScope)
    }
    val isLandscapeDetail = selectedTab == MainTab.Earphones &&
            showEarphoneDetail &&
            LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val currentEarphonePref = earphonePrefs.firstOrNull {
        it.address.equals(connectedDeviceAddress, ignoreCase = true)
    }

    LaunchedEffect(selectedTab) {
        val targetPage = selectedTab.ordinal
        if (mainPagerState.selectedPage != targetPage) {
            mainPagerState.animateToPage(targetPage)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        mainPagerState.syncPage()
    }

    LaunchedEffect(mainPagerState.selectedPage, tabs) {
        val page = mainPagerState.selectedPage
        if (page in tabs.indices && selectedTab != tabs[page]) {
            onTabSelected(tabs[page])
        }
    }

    val appearance = LocalAppearance.current
    val blur = appearance.glassEnabled && appearance.bottomBarGlass.enabled && isRuntimeShaderSupported()
    val backdrop = if (blur) rememberLayerBackdrop() else null

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            MainBottomNavigation(
                tabs = tabs,
                selectedTab = tabs.getOrElse(mainPagerState.selectedPage) { selectedTab },
                backdrop = backdrop,
                onTabClick = {
                    mainPagerState.animateToPage(it.ordinal)
                    onTabSelected(it)
                },
            )
        },
    ) { padding ->
        val pageBottomContentPadding = padding.calculateBottomPadding() + 28.dp
        WallpaperSurface(Modifier.fillMaxSize().capture(backdrop)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                key = { page -> tabs[page] },
            ) { page ->
                when (tabs[page]) {
                    MainTab.Module -> ModuleTabPage(
                        xposedService = xposedService,
                        bluetoothServiceResponsive = bluetoothServiceResponsive,
                        bluetoothEnabled = bluetoothEnabled,
                        bondedDeviceCount = bondedDeviceCount,
                        onBluetoothStatusClick = onBluetoothStatusClick,
                        onPairedBluetoothClick = onPairedBluetoothClick,
                        onOpenRfcommDebug = onOpenRfcommDebug,
                        pageBottomContentPadding = pageBottomContentPadding,
                        restartingScopes = restartingScopes,
                        onShowRestartScopeDialog = onShowRestartScopeDialog,
                    )

                    MainTab.Earphones -> EarphonesTabShell(
                        isLandscapeDetail = isLandscapeDetail,
                        showEarphoneDetail = showEarphoneDetail,
                        mainTitle = mainTitle,
                        displayTitle = displayTitle,
                        displayBattery = displayBattery,
                        displayWearStatus = displayWearStatus,
                        displayAnc = displayAnc,
                        onAncModeChange = onAncModeChange,
                        smartAncLevel = smartAncLevel,
                        displayTransparencyVocalEnhancement = displayTransparencyVocalEnhancement,
                        onTransparencyVocalEnhancementChange = onTransparencyVocalEnhancementChange,
                        displayGameMode = displayGameMode,
                        gameModeSupported = gameModeSupported,
                        onGameModeChange = onGameModeChange,
                        spatialAudioMode = spatialAudioMode,
                        onSpatialAudioModeChange = onSpatialAudioModeChange,
                        equalizerVisible = equalizerVisible,
                        dualDeviceSupported = dualDeviceSupported,
                        onOpenEqualizer = onOpenEqualizer,
                        onOpenMoreFeatures = onOpenMoreFeatures,
                        displayDualDeviceConnection = displayDualDeviceConnection,
                        onDualDeviceConnectionChange = onDualDeviceConnectionChange,
                        spatialAudioSupported = spatialAudioSupported,
                        spatialSoundSupported = spatialSoundSupported,
                        adaptiveModeEnabled = adaptiveModeEnabled,
                        boxImagePath = currentEarphonePref?.boxImagePath,
                        modelFile = currentEarphonePref?.heroModelFile(artworkProductId, artworkColor),
                        artworkActive = artworkActive,
                        connectedDeviceAddress = connectedDeviceAddress,
                        connectingDeviceAddress = connectingDeviceAddress,
                        showConnectErrorDialog = showConnectErrorDialog,
                        pageBottomContentPadding = pageBottomContentPadding,
                        onDeviceSelected = onDeviceSelected,
                        onConnectedDeviceClick = onConnectedDeviceClick,
                        onDeviceDisconnect = onDeviceDisconnect,
                        onDismissConnectError = onDismissConnectError,
                        onBackToDevicePicker = onBackToDevicePicker,
                        onOpenSystemHeadsetSettings = onOpenSystemHeadsetSettings,
                    )

                    MainTab.Settings -> SettingsTabPage(
                        pageBottomContentPadding = pageBottomContentPadding,
                        desktopIconHidden = desktopIconHidden,
                        onDesktopIconHiddenChange = onDesktopIconHiddenChange,
                        logLevel = logLevel,
                        onLogLevelChange = onLogLevelChange,
                        islandMode = islandMode,
                        onIslandModeChange = onIslandModeChange,
                        focusNotification = focusNotification,
                        onFocusNotificationChange = onFocusNotificationChange,
                        focusNotificationQuickActions = focusNotificationQuickActions,
                        onFocusNotificationQuickActionsChange = onFocusNotificationQuickActionsChange,
                        islandShowTimings = islandShowTimings,
                        onIslandShowTimingsChange = onIslandShowTimingsChange,
                        appLanguage = appLanguage,
                        onAppLanguageChange = onAppLanguageChange,
                        autoGameMode = autoGameMode,
                        onAutoGameModeChange = onAutoGameModeChange,
                        milinkCardFeatures = milinkCardFeatures,
                        onMilinkCardFeaturesChange = onMilinkCardFeaturesChange,
                        notificationClickAction = notificationClickAction,
                        onNotificationClickActionChange = onNotificationClickActionChange,
                        moreClickAction = moreClickAction,
                        onMoreClickActionChange = onMoreClickActionChange,
                        fakeDeviceId = fakeDeviceId,
                        onFakeDeviceIdChange = onFakeDeviceIdChange,
                        onOpenTheme = onOpenTheme,
                        onOpenLeAudio = onOpenLeAudio,
                        onOpenAbout = onOpenAbout,
                    )
                }
            }

            if (isLandscapeDetail) {
                LandscapeDetailActions(
                    onBackToDevicePicker = onBackToDevicePicker,
                    onOpenSystemHeadsetSettings = onOpenSystemHeadsetSettings,
                )
            }
        }

        RestartScopeDialog(
            show = showRestartScopeDialog,
            scopes = restartScopeOptions,
            onDismissRequest = { if (!restartingScopes) onDismissRestartScopeDialog() },
            onConfirm = onRestartScopes,
        )
    }
}

@Composable
private fun ModuleTabPage(
    xposedService: XposedService?,
    bluetoothServiceResponsive: Boolean,
    bluetoothEnabled: Boolean,
    bondedDeviceCount: Int,
    onBluetoothStatusClick: () -> Unit,
    onPairedBluetoothClick: () -> Unit,
    onOpenRfcommDebug: () -> Unit,
    pageBottomContentPadding: Dp,
    restartingScopes: Boolean,
    onShowRestartScopeDialog: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    AppearanceScaffold(
        topBar = {
            AppearanceTopBar(
                title = stringResource(R.string.app_name),
                largeTitle = stringResource(R.string.app_name),
                scrollBehavior = scrollBehavior,
                actions = {
                    GlassIconButton(onClick = onOpenRfcommDebug) {
                        Icon(imageVector = MiuixIcons.Months, contentDescription = "RFCOMM debug")
                    }
                    GlassIconButton(
                        onClick = {
                            if (!restartingScopes) onShowRestartScopeDialog()
                        }
                    ) {
                        Icon(imageVector = MiuixIcons.Refresh, contentDescription = "Restart scope")
                    }
                },
            )
        },
    ) { pagePadding ->
        HomePage(
            modifier = Modifier
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            xposedService = xposedService,
            bluetoothServiceResponsive = bluetoothServiceResponsive,
            bluetoothEnabled = bluetoothEnabled,
            bondedDeviceCount = bondedDeviceCount,
            onBluetoothStatusClick = onBluetoothStatusClick,
            onPairedBluetoothClick = onPairedBluetoothClick,
            contentPadding = pagePadding,
            bottomContentPadding = pageBottomContentPadding,
        )
    }
}

@Composable
private fun EarphonesTabShell(
    isLandscapeDetail: Boolean,
    showEarphoneDetail: Boolean,
    mainTitle: String,
    displayTitle: String,
    displayBattery: BatteryParams,
    displayWearStatus: WearStatus,
    displayAnc: NoiseControlMode,
    onAncModeChange: (NoiseControlMode) -> Unit,
    smartAncLevel: NoiseControlMode?,
    displayTransparencyVocalEnhancement: Boolean,
    onTransparencyVocalEnhancementChange: (Boolean) -> Unit,
    displayGameMode: Boolean,
    gameModeSupported: Boolean,
    onGameModeChange: (Boolean) -> Unit,
    spatialAudioMode: Int,
    onSpatialAudioModeChange: (Int) -> Unit,
    equalizerVisible: Boolean,
    dualDeviceSupported: Boolean,
    onOpenEqualizer: () -> Unit,
    onOpenMoreFeatures: () -> Unit,
    displayDualDeviceConnection: Boolean,
    onDualDeviceConnectionChange: (Boolean) -> Unit,
    spatialAudioSupported: Boolean,
    spatialSoundSupported: Boolean,
    adaptiveModeEnabled: Boolean,
    boxImagePath: String?,
    modelFile: File?,
    artworkActive: Boolean,
    connectedDeviceAddress: String,
    connectingDeviceAddress: String?,
    showConnectErrorDialog: Boolean,
    pageBottomContentPadding: Dp,
    onDeviceSelected: (BluetoothDevice) -> Unit,
    onConnectedDeviceClick: () -> Unit,
    onDeviceDisconnect: (BluetoothDevice) -> Unit,
    onDismissConnectError: () -> Unit,
    onBackToDevicePicker: () -> Unit,
    onOpenSystemHeadsetSettings: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    AppearanceScaffold(
        topBar = {
            if (!isLandscapeDetail) {
                AppearanceTopBar(
                    title = mainTitle.ifEmpty { stringResource(R.string.pod_info) },
                    largeTitle = mainTitle.ifEmpty { stringResource(R.string.pod_info) },
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        if (showEarphoneDetail) {
                            GlassIconButton(onClick = onBackToDevicePicker) {
                                Icon(imageVector = MiuixIcons.Back, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (showEarphoneDetail) {
                            EarphoneDetailActions(
                                onOpenSystemHeadsetSettings = onOpenSystemHeadsetSettings,
                            )
                        }
                    },
                )
            }
        },
    ) { pagePadding ->
        EarphonesTabPage(
            showEarphoneDetail = showEarphoneDetail,
            displayTitle = displayTitle,
            displayBattery = displayBattery,
            displayWearStatus = displayWearStatus,
            displayAnc = displayAnc,
            onAncModeChange = onAncModeChange,
            smartAncLevel = smartAncLevel,
            displayTransparencyVocalEnhancement = displayTransparencyVocalEnhancement,
            onTransparencyVocalEnhancementChange = onTransparencyVocalEnhancementChange,
            displayGameMode = displayGameMode,
            gameModeSupported = gameModeSupported,
            onGameModeChange = onGameModeChange,
            spatialAudioMode = spatialAudioMode,
            onSpatialAudioModeChange = onSpatialAudioModeChange,
            equalizerVisible = equalizerVisible,
            dualDeviceSupported = dualDeviceSupported,
            onOpenEqualizer = onOpenEqualizer,
            onOpenMoreFeatures = onOpenMoreFeatures,
            displayDualDeviceConnection = displayDualDeviceConnection,
            onDualDeviceConnectionChange = onDualDeviceConnectionChange,
            spatialAudioSupported = spatialAudioSupported,
            spatialSoundSupported = spatialSoundSupported,
            adaptiveModeEnabled = adaptiveModeEnabled,
            boxImagePath = boxImagePath,
            modelFile = modelFile,
            artworkActive = artworkActive,
            connectedDeviceAddress = connectedDeviceAddress,
            connectingDeviceAddress = connectingDeviceAddress,
            showConnectErrorDialog = showConnectErrorDialog,
            contentPadding = pagePadding,
            pageBottomContentPadding = pageBottomContentPadding,
            nestedScrollConnection = scrollBehavior.nestedScrollConnection,
            onDeviceSelected = onDeviceSelected,
            onConnectedDeviceClick = onConnectedDeviceClick,
            onDeviceDisconnect = onDeviceDisconnect,
            onDismissConnectError = onDismissConnectError,
        )
    }
}

@Composable
private fun SettingsTabPage(
    pageBottomContentPadding: Dp,
    desktopIconHidden: MutableState<Boolean>,
    onDesktopIconHiddenChange: (Boolean) -> Unit,
    logLevel: MutableState<Int>,
    onLogLevelChange: (Int) -> Unit,
    islandMode: MutableState<Int>,
    onIslandModeChange: (Int) -> Unit,
    focusNotification: MutableState<Boolean>,
    onFocusNotificationChange: (Boolean) -> Unit,
    focusNotificationQuickActions: MutableState<Boolean>,
    onFocusNotificationQuickActionsChange: (Boolean) -> Unit,
    islandShowTimings: MutableState<Set<Int>>,
    onIslandShowTimingsChange: (Set<Int>) -> Unit,
    appLanguage: MutableState<Int>,
    onAppLanguageChange: (Int) -> Unit,
    autoGameMode: MutableState<Boolean>,
    onAutoGameModeChange: (Boolean) -> Unit,
    milinkCardFeatures: MutableState<Set<Int>>,
    onMilinkCardFeaturesChange: (Set<Int>) -> Unit,
    notificationClickAction: MutableState<Int>,
    onNotificationClickActionChange: (Int) -> Unit,
    moreClickAction: MutableState<Int>,
    onMoreClickActionChange: (Int) -> Unit,
    fakeDeviceId: MutableState<String>,
    onFakeDeviceIdChange: (String) -> Unit,
    onOpenTheme: () -> Unit,
    onOpenLeAudio: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    AppearanceScaffold(
        topBar = {
            AppearanceTopBar(
                title = stringResource(R.string.settings),
                largeTitle = stringResource(R.string.settings),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { pagePadding ->
        SettingsPage(
            modifier = Modifier
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = pagePadding.calculateTopPadding(),
                bottom = pageBottomContentPadding,
            ),
            desktopIconHidden = desktopIconHidden,
            onDesktopIconHiddenChange = onDesktopIconHiddenChange,
            logLevel = logLevel,
            onLogLevelChange = onLogLevelChange,
            islandMode = islandMode,
            onIslandModeChange = onIslandModeChange,
            focusNotification = focusNotification,
            onFocusNotificationChange = onFocusNotificationChange,
            focusNotificationQuickActions = focusNotificationQuickActions,
            onFocusNotificationQuickActionsChange = onFocusNotificationQuickActionsChange,
            islandShowTimings = islandShowTimings,
            onIslandShowTimingsChange = onIslandShowTimingsChange,
            appLanguage = appLanguage,
            onAppLanguageChange = onAppLanguageChange,
            autoGameMode = autoGameMode,
            onAutoGameModeChange = onAutoGameModeChange,
            milinkCardFeatures = milinkCardFeatures,
            onMilinkCardFeaturesChange = onMilinkCardFeaturesChange,
            notificationClickAction = notificationClickAction,
            onNotificationClickActionChange = onNotificationClickActionChange,
            moreClickAction = moreClickAction,
            onMoreClickActionChange = onMoreClickActionChange,
            fakeDeviceId = fakeDeviceId,
            onFakeDeviceIdChange = onFakeDeviceIdChange,
            onOpenTheme = onOpenTheme,
            onOpenLeAudio = onOpenLeAudio,
            onOpenAbout = onOpenAbout,
        )
    }
}

@Composable
private fun LandscapeDetailActions(
    onBackToDevicePicker: () -> Unit,
    onOpenSystemHeadsetSettings: () -> Unit,
) {
    IconButton(
        modifier = Modifier
            .padding(top = 8.dp, start = 8.dp)
            .zIndex(1f),
        onClick = onBackToDevicePicker,
    ) {
        Icon(imageVector = MiuixIcons.Back, contentDescription = "Back")
    }
    Box(Modifier.fillMaxSize()) {
        IconButton(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 8.dp)
                .zIndex(1f),
            onClick = onOpenSystemHeadsetSettings,
        ) {
            Icon(
                imageVector = MiuixIcons.Settings,
                contentDescription = stringResource(R.string.click_action_system_settings),
            )
        }
    }
}

@Composable
private fun EarphoneDetailActions(
    onOpenSystemHeadsetSettings: () -> Unit,
) {
    IconButton(onClick = onOpenSystemHeadsetSettings) {
        Icon(
            imageVector = MiuixIcons.Settings,
            contentDescription = stringResource(R.string.click_action_system_settings),
        )
    }
}

private val restartScopeOptions = listOf(
    RestartScope("com.android.bluetooth", "Bluetooth"),
    RestartScope("com.milink.service", "MiLink Service"),
    RestartScope("com.xiaomi.bluetooth", "Mi Bluetooth"),
)
