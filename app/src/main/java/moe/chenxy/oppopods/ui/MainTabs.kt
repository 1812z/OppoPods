package moe.chenxy.oppopods.ui

import android.bluetooth.BluetoothDevice
import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.libxposed.service.XposedService
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.bluetooth.EarphoneAddresses
import moe.chenxy.oppopods.pods.NoiseControlMode
import moe.chenxy.oppopods.pods.FindEarbudsState
import moe.chenxy.oppopods.pods.WearStatus
import moe.chenxy.oppopods.ui.dialogs.RestartScope
import moe.chenxy.oppopods.ui.dialogs.RestartScopeDialog
import moe.chenxy.oppopods.ui.components.AppearanceButton
import moe.chenxy.oppopods.ui.components.AppearanceDialog
import moe.chenxy.oppopods.ui.components.AppearanceScaffold
import moe.chenxy.oppopods.ui.components.AppearanceTopBar
import moe.chenxy.oppopods.ui.components.WallpaperSurface
import moe.chenxy.oppopods.ui.components.capture
import moe.chenxy.oppopods.ui.pages.DevicePickerPage
import moe.chenxy.oppopods.ui.pages.MyDevicesPage
import moe.chenxy.oppopods.ui.pages.PodDetailPage
import moe.chenxy.oppopods.ui.pages.HomePage
import moe.chenxy.oppopods.ui.pages.SettingsPage
import moe.chenxy.oppopods.utils.miuiStrongToast.data.BatteryParams
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Months
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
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
    hasBluetoothPermission: Boolean,
    onRequestBluetoothPermission: () -> Unit,
    bondedDeviceCount: Int,
    onBluetoothStatusClick: () -> Unit,
    onPairedBluetoothClick: () -> Unit,
    earphonesPage: EarphonesPage,
    detailConnected: Boolean,
    detailDevice: EarphonePref?,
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
    gesturesVisible: Boolean,
    onOpenGestures: () -> Unit,
    onOpenMoreFeatures: () -> Unit,
    displayDualDeviceConnection: Boolean,
    onDualDeviceConnectionChange: (Boolean) -> Unit,
    findEarbudsState: FindEarbudsState,
    onFindEarbudsChange: ((Boolean) -> Unit)?,
    displayHiRes: Boolean,
    hiResSupported: Boolean,
    hiResMutexWithSpatialAudio: Boolean,
    onHiResChange: (Boolean) -> Unit,
    spatialAudioSupported: Boolean,
    spatialSoundSupported: Boolean,
    adaptiveModeEnabled: Boolean,
    earphonePrefs: List<EarphonePref>,
    earphoneAddresses: EarphoneAddresses,
    waitingForAddresses: Boolean,
    artworkProductId: String?,
    artworkColor: Int?,
    artworkActive: Boolean,
    connectedDeviceAddress: String,
    connectingDeviceAddress: String?,
    showConnectErrorDialog: Boolean,
    onDeviceSelected: (BluetoothDevice) -> Unit,
    onConnectedDeviceClick: () -> Unit,
    onDeviceDisconnect: (String) -> Unit,
    onDeviceConnect: (String) -> Unit,
    onDismissConnectError: () -> Unit,
    appLanguage: MutableState<Int>,
    onAppLanguageChange: (Int) -> Unit,
    onOpenRfcommDebug: () -> Unit,
    onOpenConnectionPopup: () -> Unit,
    onOpenFocusNotification: () -> Unit,
    onOpenSuperIsland: () -> Unit,
    onOpenDeviceInterconnection: () -> Unit,
    onOpenBehavior: () -> Unit,
    onOpenMiscellaneous: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenLeAudio: () -> Unit,
    onOpenAbout: () -> Unit,
    showRestartScopeDialog: Boolean,
    restartingScopes: Boolean,
    onShowRestartScopeDialog: () -> Unit,
    onDismissRestartScopeDialog: () -> Unit,
    onRestartScopes: (List<String>) -> Unit,
    onBackToMyDevices: () -> Unit,
    onOpenDevicePicker: () -> Unit,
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
                        earphonesPage = earphonesPage,
                        detailConnected = detailConnected,
                        earphonePrefs = earphonePrefs,
                        earphoneAddresses = earphoneAddresses,
                        waitingForAddresses = waitingForAddresses,
                        bluetoothEnabled = bluetoothEnabled,
                        hasBluetoothPermission = hasBluetoothPermission,
                        onRequestBluetoothPermission = onRequestBluetoothPermission,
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
                        gesturesVisible = gesturesVisible,
                        onOpenGestures = onOpenGestures,
                        onOpenMoreFeatures = onOpenMoreFeatures,
                        displayDualDeviceConnection = displayDualDeviceConnection,
                        onDualDeviceConnectionChange = onDualDeviceConnectionChange,
                        findEarbudsState = findEarbudsState,
                        onFindEarbudsChange = onFindEarbudsChange,
                        displayHiRes = displayHiRes,
                        hiResSupported = hiResSupported,
                        hiResMutexWithSpatialAudio = hiResMutexWithSpatialAudio,
                        onHiResChange = onHiResChange,
                        spatialAudioSupported = spatialAudioSupported,
                        spatialSoundSupported = spatialSoundSupported,
                        adaptiveModeEnabled = adaptiveModeEnabled,
                        boxImagePath = detailDevice?.boxImagePath,
                        modelFile = detailDevice?.heroModelFile(artworkProductId.takeIf { detailConnected }, artworkColor.takeIf { detailConnected }),
                        artworkActive = artworkActive,
                        connectedDeviceAddress = connectedDeviceAddress,
                        connectingDeviceAddress = connectingDeviceAddress,
                        showConnectErrorDialog = showConnectErrorDialog,
                        pageBottomContentPadding = pageBottomContentPadding,
                        onDeviceSelected = onDeviceSelected,
                        onConnectedDeviceClick = onConnectedDeviceClick,
                        onDeviceDisconnect = onDeviceDisconnect,
                        onDeviceConnect = onDeviceConnect,
                        onDismissConnectError = onDismissConnectError,
                        onBackToMyDevices = onBackToMyDevices,
                        onOpenDevicePicker = onOpenDevicePicker,
                        onOpenSystemHeadsetSettings = onOpenSystemHeadsetSettings,
                    )

                    MainTab.Settings -> SettingsTabPage(
                        pageBottomContentPadding = pageBottomContentPadding,
                        appLanguage = appLanguage,
                        onAppLanguageChange = onAppLanguageChange,
                        onOpenConnectionPopup = onOpenConnectionPopup,
                        onOpenFocusNotification = onOpenFocusNotification,
                        onOpenSuperIsland = onOpenSuperIsland,
                        onOpenDeviceInterconnection = onOpenDeviceInterconnection,
                        onOpenBehavior = onOpenBehavior,
                        onOpenMiscellaneous = onOpenMiscellaneous,
                        onOpenTheme = onOpenTheme,
                        onOpenLeAudio = onOpenLeAudio,
                        onOpenAbout = onOpenAbout,
                    )
                }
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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassIconButton(onClick = onOpenRfcommDebug) {
                            Icon(painter = rememberSymbolPainter(MiuixIcons.Symbol.Months), contentDescription = "RFCOMM debug")
                        }
                        GlassIconButton(
                            onClick = {
                                if (!restartingScopes) onShowRestartScopeDialog()
                            },
                        ) {
                            Icon(painter = rememberSymbolPainter(MiuixIcons.Symbol.Refresh), contentDescription = "Restart scope")
                        }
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

internal enum class EarphonesPage {
    MyDevices,
    AddDevice,
    Controls,
}

@Composable
private fun EarphonesTabShell(
    earphonesPage: EarphonesPage,
    detailConnected: Boolean,
    earphonePrefs: List<EarphonePref>,
    earphoneAddresses: EarphoneAddresses,
    waitingForAddresses: Boolean,
    bluetoothEnabled: Boolean,
    hasBluetoothPermission: Boolean,
    onRequestBluetoothPermission: () -> Unit,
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
    gesturesVisible: Boolean,
    onOpenGestures: () -> Unit,
    onOpenMoreFeatures: () -> Unit,
    displayDualDeviceConnection: Boolean,
    onDualDeviceConnectionChange: (Boolean) -> Unit,
    findEarbudsState: FindEarbudsState,
    onFindEarbudsChange: ((Boolean) -> Unit)?,
    displayHiRes: Boolean,
    hiResSupported: Boolean,
    hiResMutexWithSpatialAudio: Boolean,
    onHiResChange: (Boolean) -> Unit,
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
    onDeviceDisconnect: (String) -> Unit,
    onDeviceConnect: (String) -> Unit,
    onDismissConnectError: () -> Unit,
    onBackToMyDevices: () -> Unit,
    onOpenDevicePicker: () -> Unit,
    onOpenSystemHeadsetSettings: () -> Unit,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    AnimatedContent(
        targetState = earphonesPage,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val enteringSubpage = targetState != EarphonesPage.MyDevices
            val direction = if (enteringSubpage) {
                AnimatedContentTransitionScope.SlideDirection.Start
            } else {
                AnimatedContentTransitionScope.SlideDirection.End
            }
            val motion = tween<IntOffset>(280, easing = FastOutSlowInEasing)
            val enter = slideIntoContainer(direction, motion) { offset ->
                if (enteringSubpage) offset else offset / 5
            } + fadeIn(tween(200))
            val exit = slideOutOfContainer(direction, motion) { offset ->
                if (enteringSubpage) offset / 5 else offset
            } + fadeOut(tween(200))
            enter togetherWith exit
        },
        label = "Earphones page",
    ) { page ->
        val isLandscapeDetail = page == EarphonesPage.Controls && isLandscape
        val isCurrentPage = earphonesPage == page
        val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
        var showMacDialog by remember { mutableStateOf(false) }
        val title = when (page) {
            EarphonesPage.Controls -> displayTitle.ifBlank { stringResource(R.string.pod_info) }
            EarphonesPage.AddDevice -> stringResource(R.string.select_device)
            EarphonesPage.MyDevices -> stringResource(R.string.my_devices)
        }
        AppearanceScaffold(
            topBar = {
                if (!isLandscapeDetail) {
                    AppearanceTopBar(
                        title = title,
                        scrollBehavior = scrollBehavior,
                        navigationIcon = {
                            if (page != EarphonesPage.MyDevices) {
                                GlassIconButton(onClick = onBackToMyDevices) {
                                    Icon(rememberSymbolPainter(MiuixIcons.Symbol.Back), stringResource(R.string.appearance_back))
                                }
                            }
                        },
                        actions = {
                            if (page == EarphonesPage.Controls) {
                                EarphoneDetailActions(detailConnected, onOpenSystemHeadsetSettings)
                            } else if (page == EarphonesPage.AddDevice && hasBluetoothPermission) {
                                GlassIconButton(onClick = { showMacDialog = true }) {
                                    Icon(rememberSymbolPainter(MiuixIcons.Symbol.Add), stringResource(R.string.input_mac_manually))
                                }
                            } else if (page == EarphonesPage.MyDevices) {
                                GlassIconButton(onClick = onOpenDevicePicker) {
                                    Icon(rememberSymbolPainter(MiuixIcons.Symbol.Add), stringResource(R.string.add_earphone))
                                }
                            }
                        },
                    )
                }
            },
            overlay = {
                if (isLandscapeDetail) {
                    LandscapeDetailActions(
                        onBackToMyDevices = onBackToMyDevices,
                        detailConnected = detailConnected,
                        onOpenSystemHeadsetSettings = onOpenSystemHeadsetSettings,
                    )
                }
            },
        ) { pagePadding ->
            if (waitingForAddresses && page != EarphonesPage.Controls) {
                Box(
                    Modifier.fillMaxSize().padding(pagePadding),
                    contentAlignment = Alignment.Center,
                ) {
                    InfiniteProgressIndicator()
                }
                return@AppearanceScaffold
            }
            val pageModifier = Modifier
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
            when (page) {
                EarphonesPage.Controls -> PodDetailPage(
                    modifier = pageModifier,
                    contentPadding = pagePadding,
                    bottomContentPadding = pageBottomContentPadding,
                    podName = title,
                    connected = detailConnected,
                    batteryParams = if (detailConnected) displayBattery else BatteryParams(),
                    wearStatus = if (detailConnected) displayWearStatus else WearStatus(),
                    ancMode = displayAnc,
                    onAncModeChange = onAncModeChange,
                    smartAncLevel = smartAncLevel,
                    transparencyVocalEnhancement = displayTransparencyVocalEnhancement,
                    onTransparencyVocalEnhancementChange = onTransparencyVocalEnhancementChange,
                    gameMode = displayGameMode,
                    gameModeSupported = gameModeSupported,
                    onGameModeChange = onGameModeChange,
                    spatialAudioMode = spatialAudioMode,
                    onSpatialAudioModeChange = onSpatialAudioModeChange,
                    equalizerVisible = equalizerVisible,
                    dualDeviceSupported = dualDeviceSupported,
                    onOpenEqualizer = onOpenEqualizer,
                    gesturesVisible = gesturesVisible,
                    onOpenGestures = onOpenGestures,
                    onOpenMoreFeatures = onOpenMoreFeatures,
                    dualDeviceConnection = displayDualDeviceConnection,
                    onDualDeviceConnectionChange = onDualDeviceConnectionChange,
                    findEarbudsState = findEarbudsState,
                    onFindEarbudsChange = onFindEarbudsChange,
                    hiResAudio = displayHiRes,
                    hiResSupported = hiResSupported,
                    hiResMutexWithSpatialAudio = hiResMutexWithSpatialAudio,
                    onHiResChange = onHiResChange,
                    spatialAudioSupported = spatialAudioSupported,
                    spatialSoundSupported = spatialSoundSupported,
                    adaptiveModeEnabled = adaptiveModeEnabled,
                    boxImagePath = boxImagePath,
                    modelFile = modelFile,
                    artworkActive = artworkActive && isCurrentPage,
                )
                EarphonesPage.AddDevice -> DevicePickerPage(
                    modifier = pageModifier,
                    earphoneAddresses = earphoneAddresses,
                    hasPermission = hasBluetoothPermission,
                    onRequestPermission = onRequestBluetoothPermission,
                    showMacDialog = showMacDialog && isCurrentPage,
                    onDismissMacDialog = { showMacDialog = false },
                    connectedDeviceAddress = connectedDeviceAddress,
                    connectingDeviceAddress = connectingDeviceAddress,
                    contentPadding = pagePadding,
                    bottomContentPadding = pageBottomContentPadding,
                    onDeviceSelected = onDeviceSelected,
                    onConnectedDeviceClick = onConnectedDeviceClick,
                    onDeviceDisconnect = onDeviceDisconnect,
                )
                EarphonesPage.MyDevices -> MyDevicesPage(
                    modifier = pageModifier,
                    devices = earphonePrefs,
                    bluetoothEnabled = bluetoothEnabled,
                    hasPermission = hasBluetoothPermission,
                    onRequestPermission = onRequestBluetoothPermission,
                    connectedAddress = connectedDeviceAddress,
                    connectingAddress = connectingDeviceAddress,
                    hiResAudio = displayHiRes,
                    contentPadding = pagePadding,
                    bottomContentPadding = pageBottomContentPadding,
                    onOpenDevice = onConnectedDeviceClick,
                    onConnect = onDeviceConnect,
                    onDisconnect = onDeviceDisconnect,
                )
            }
        }
    }

    AppearanceDialog(
        title = stringResource(R.string.connect_failed),
        show = showConnectErrorDialog,
        onDismissRequest = onDismissConnectError,
    ) {
        AppearanceButton(
            text = stringResource(R.string.confirm),
            onClick = onDismissConnectError,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColorsPrimary(),
        )
    }
}

@Composable
private fun SettingsTabPage(
    pageBottomContentPadding: Dp,
    appLanguage: MutableState<Int>,
    onAppLanguageChange: (Int) -> Unit,
    onOpenConnectionPopup: () -> Unit,
    onOpenFocusNotification: () -> Unit,
    onOpenSuperIsland: () -> Unit,
    onOpenDeviceInterconnection: () -> Unit,
    onOpenBehavior: () -> Unit,
    onOpenMiscellaneous: () -> Unit,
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
            appLanguage = appLanguage,
            onAppLanguageChange = onAppLanguageChange,
            onOpenConnectionPopup = onOpenConnectionPopup,
            onOpenFocusNotification = onOpenFocusNotification,
            onOpenSuperIsland = onOpenSuperIsland,
            onOpenDeviceInterconnection = onOpenDeviceInterconnection,
            onOpenBehavior = onOpenBehavior,
            onOpenMiscellaneous = onOpenMiscellaneous,
            onOpenTheme = onOpenTheme,
            onOpenLeAudio = onOpenLeAudio,
            onOpenAbout = onOpenAbout,
        )
    }
}

@Composable
private fun LandscapeDetailActions(
    onBackToMyDevices: () -> Unit,
    detailConnected: Boolean,
    onOpenSystemHeadsetSettings: () -> Unit,
) {
    IconButton(
        modifier = Modifier
            .padding(top = 8.dp, start = 8.dp)
            .zIndex(1f),
        onClick = onBackToMyDevices,
    ) {
        Icon(painter = rememberSymbolPainter(MiuixIcons.Symbol.Back), contentDescription = stringResource(R.string.appearance_back))
    }
    Box(Modifier.fillMaxSize()) {
        IconButton(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 8.dp)
                .zIndex(1f),
            enabled = detailConnected,
            onClick = onOpenSystemHeadsetSettings,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Settings),
                contentDescription = stringResource(R.string.click_action_system_settings),
            )
        }
    }
}

@Composable
private fun EarphoneDetailActions(
    detailConnected: Boolean,
    onOpenSystemHeadsetSettings: () -> Unit,
) {
    GlassIconButton(
        onClick = {
            if (detailConnected) onOpenSystemHeadsetSettings()
        },
    ) {
        if (detailConnected) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Settings),
                contentDescription = stringResource(R.string.click_action_system_settings),
            )
        } else {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Settings),
                contentDescription = stringResource(R.string.click_action_system_settings),
                tint = MiuixTheme.colorScheme.disabledOnSurface,
            )
        }
    }
}

private val restartScopeOptions = listOf(
    RestartScope("com.android.bluetooth", "Bluetooth"),
    RestartScope("com.milink.service", "MiLink Service"),
    RestartScope("com.xiaomi.bluetooth", "Mi Bluetooth"),
    RestartScope("com.android.settings", "Settings"),
)
