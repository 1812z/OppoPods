// Adapted from HyperIsland (MIT, copyright 2026 1812z). See LICENSE-HyperIsland.txt.
package moe.chenxy.oppopods.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.ui.AppWallpaperImage
import moe.chenxy.oppopods.ui.GlassSettings
import moe.chenxy.oppopods.ui.LocalAppWallpaper
import moe.chenxy.oppopods.ui.LocalAppearance
import moe.chenxy.oppopods.ui.components.liquid.rememberCombinedBackdrop
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRowDefaults
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterial
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical

private val LocalPageBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
private val LocalWallpaperBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
internal val AppearanceItemMargin = PaddingValues(horizontal = 18.dp, vertical = 14.dp)

@Composable
internal fun NavigationBackground(content: @Composable () -> Unit) {
    val wallpaper = LocalAppWallpaper.current
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        if (wallpaper?.image != null) AppWallpaperImage(wallpaper, Modifier.matchParentSize())
        content()
    }
}

@Composable
internal fun WallpaperSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val wallpaper = LocalAppWallpaper.current
    val surface = MiuixTheme.colorScheme.surface
    val transition = LocalNavTransitionScope.current
    val backdrop = if (wallpaper?.image != null && LocalAppearance.current.glassEnabled && isRuntimeShaderSupported()) {
        rememberLayerBackdrop {
            drawRect(surface)
            drawContent()
        }
    } else {
        null
    }
    Box(modifier.background(surface)) {
        if (wallpaper?.image != null) {
            AppWallpaperImage(wallpaper, Modifier.matchParentSize().capture(backdrop))
        }
        CompositionLocalProvider(LocalWallpaperBackdrop provides backdrop) {
            // Keep the wallpaper and its capture outside the layer that recedes during back.
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val depth = if (transition.gesture != null) transition.relativeDepth.coerceIn(0f, 1f) else 0f
                    val direction = if (transition.layoutDirection == LayoutDirection.Rtl) 1f else -1f
                    translationX = direction * size.width * depth * 0.025f
                    scaleX = 1f - depth * 0.035f
                    scaleY = scaleX
                },
            ) {
                content()
            }
        }
    }
}

internal fun Modifier.capture(backdrop: LayerBackdrop?): Modifier =
    if (backdrop == null) this else layerBackdrop(backdrop)

@Composable
internal fun AppearanceScaffold(
    topBar: @Composable () -> Unit,
    overlay: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val appearance = LocalAppearance.current
    val capture = appearance.glassEnabled && appearance.interfaceGlass.enabled && isRuntimeShaderSupported()
    val surface = MiuixTheme.colorScheme.surface
    val wallpaper = LocalWallpaperBackdrop.current
    val backdrop = if (capture) {
        rememberLayerBackdrop {
            if (wallpaper == null) drawRect(surface)
            drawContent()
        }
    } else {
        null
    }
    CompositionLocalProvider(LocalPageBackdrop provides backdrop) {
        Scaffold(containerColor = Color.Transparent, topBar = topBar) { padding ->
            Box(Modifier.fillMaxSize().capture(backdrop)) { content(padding) }
            overlay()
        }
    }
}

@Composable
internal fun appearanceBackdrop(): Backdrop? {
    val content = LocalPageBackdrop.current ?: return null
    val wallpaper = LocalWallpaperBackdrop.current ?: return content
    return rememberCombinedBackdrop(wallpaper, content)
}

@Composable
internal fun appearanceMaterial(
    base: GlassMaterial,
    settings: GlassSettings,
): GlassMaterial = appearanceMaterial(base, settings.radius, settings.tintStrength)

internal fun appearanceMaterial(base: GlassMaterial, radius: Dp, strength: Float): GlassMaterial =
    base.copy(
        blurRadius = radius,
        first = base.first.copy(color = base.first.color.copy(alpha = base.first.color.alpha * strength)),
        second = base.second?.let { it.copy(color = it.color.copy(alpha = it.color.alpha * strength)) },
        third = base.third?.let { it.copy(color = it.color.copy(alpha = it.color.alpha * strength)) },
    )

@Composable
internal fun AppearanceCard(
    modifier: Modifier = Modifier,
    pressFeedbackType: PressFeedbackType = PressFeedbackType.None,
    showIndication: Boolean = false,
    colors: CardColors = CardDefaults.defaultColors(),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val appearance = LocalAppearance.current
    val glass = appearance.cardGlass
    val modalGlass = LocalModalGlassEnabled.current
    if (modalGlass == true) {
        Card(
            modifier = modifier,
            colors = colors.copy(color = modalCardFill()),
            pressFeedbackType = pressFeedbackType,
            showIndication = showIndication,
            onClick = onClick,
            content = content,
        )
        return
    }
    val backdrop = LocalWallpaperBackdrop.current.takeIf { glass.enabled && modalGlass == null }
    if (backdrop == null) {
        Card(
            modifier = modifier,
            colors = colors,
            pressFeedbackType = pressFeedbackType,
            showIndication = showIndication,
            onClick = onClick,
            content = content,
        )
        return
    }
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val shape = remember { GlassShape(CardDefaults.CornerRadius) }
    val tint = colors.color.copy(alpha = colors.color.alpha * 0.3f * glass.tintStrength)
    val panel = Modifier.glassPanel(
        backdrop = backdrop,
        shape = shape,
        material = appearanceMaterial(GlassMaterials.puredThinGlass(dark), glass),
        stroke = GlassEdgeStrokes.forTheme(dark),
        shadow = null,
        shading = false,
    )
    if (pressFeedbackType != PressFeedbackType.None) {
        Card(
            modifier = modifier,
            colors = colors.copy(color = Color.Transparent),
            pressFeedbackType = pressFeedbackType,
            showIndication = showIndication,
            onClick = onClick,
        ) {
            Column(Modifier.graphicsLayer().then(panel).background(tint), content = content)
        }
    } else {
        Box(modifier = modifier, propagateMinConstraints = true) {
            Box(Modifier.matchParentSize().graphicsLayer().then(panel))
            Card(
                colors = colors.copy(color = tint),
                showIndication = showIndication,
                onClick = onClick,
                content = content,
            )
        }
    }
}

@Composable
internal fun AppearanceDetailScaffold(
    title: String,
    onBack: () -> Unit,
    scrollBehavior: ScrollBehavior,
    actions: @Composable RowScope.() -> Unit = {},
    topBarContent: @Composable () -> Unit = {},
    overlay: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    WallpaperSurface(Modifier.fillMaxSize()) {
        AppearanceScaffold(
            overlay = overlay,
            topBar = {
                AppearanceTopBar(
                    title = title,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        GlassIconButton(onClick = onBack) {
                            Icon(rememberSymbolPainter(MiuixIcons.Symbol.Back), stringResource(R.string.appearance_back))
                        }
                    },
                    actions = actions,
                    bottomContent = topBarContent,
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
                content(padding)
            }
        }
    }
}

@Composable
internal fun AppearancePage(
    title: String,
    onBack: () -> Unit,
    topBarContent: @Composable () -> Unit = {},
    overlay: @Composable () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    AppearanceDetailScaffold(
        title = title,
        onBack = onBack,
        scrollBehavior = MiuixScrollBehavior(),
        topBarContent = topBarContent,
        overlay = overlay,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical(),
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
internal fun AppearanceTopBar(
    title: String,
    largeTitle: String = title,
    subtitle: String = "",
    scrollBehavior: ScrollBehavior? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val backdrop = if (LocalAppearance.current.topBarGlass) appearanceBackdrop() else null
    // 回到顶部时 contentOffset 常残留极小的负值（列表整像素回弹），若只比较 `< 0f`
    // 按钮玻璃会一直挂着不消失。顶栏完全展开即代表内容已回到顶部，直接判定为未滚动。
    val scrolled = remember(scrollBehavior) {
        derivedStateOf {
            val state = scrollBehavior?.state ?: return@derivedStateOf false
            if (state.heightOffsetLimit != 0f && state.collapsedFraction <= 0.001f) {
                false
            } else {
                state.contentOffset < -1f
            }
        }
    }
    val band = GlassTopAppBarDefaults.bandBrush(MiuixTheme.colorScheme.surface)
    GlassTopAppBar(
        title = title,
        largeTitle = largeTitle,
        subtitle = subtitle,
        isContentScrolled = scrolled.value,
        modifier = if (backdrop == null) Modifier.background(band) else Modifier,
        progressiveBlur = backdrop != null,
        backdrop = backdrop,
        bandBrush = SolidColor(Color.Transparent),
        bandOverhang = 0.dp,
        scrollBehavior = scrollBehavior,
        navigationIcon = navigationIcon,
        actions = actions,
        bottomContent = bottomContent,
    )
}

@Composable
internal fun AppearanceTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = GlassSegmentedTabRowDefaults.Height,
    inTopBar: Boolean = true,
    enabled: Boolean = true,
) {
    val appearance = LocalAppearance.current
    val glass = appearance.interfaceGlass
    val backdrop = if (inTopBar) {
        if (appearance.topBarGlass) appearanceBackdrop() else null
    } else {
        // A tab inside the recorded page can only sample the separate wallpaper layer.
        LocalWallpaperBackdrop.current.takeIf { glass.enabled }
    }
    val tint = MiuixTheme.colorScheme.surface
    val fallbackBackdrop = remember(tint) { TintBackdrop(tint) }
    // The native tab track inherits a fixed action-bar underlay. Draw our material separately.
    val trackModifier = modifier.glassPanel(
        backdrop = backdrop,
        shape = GlassSegmentedTabRowDefaults.shape(),
        material = appearanceMaterial(GlassSegmentedTabRowDefaults.material(), glass),
        stroke = GlassSegmentedTabRowDefaults.stroke().takeIf { backdrop != null },
        shadow = GlassShadows.Float.takeIf { LocalAppWallpaper.current?.image == null },
        shading = false,
    )
    GlassSegmentedTabRow(
        tabs = tabs,
        selectedIndex = selectedIndex,
        onSelect = { if (enabled) onSelect(it) },
        backdrop = fallbackBackdrop,
        surfaceAlpha = 0f,
        height = height,
        shadow = null,
        trackColor = if (backdrop != null) Color.Transparent else GlassSegmentedTabRowDefaults.restingTrackColor(),
        modifier = if (enabled) trackModifier else trackModifier.alpha(0.5f)
            .clearAndSetSemantics {
                contentDescription = tabs.joinToString()
                disabled()
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            },
    )
}

@Composable
internal fun AppearanceDropdown(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    insideMargin: PaddingValues = AppearanceItemMargin,
    enabled: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
) {
    val backdrop = appearanceBackdrop()
    GlassDropdownPreference(
        title = title,
        summary = summary,
        items = items,
        selectedIndex = selectedIndex,
        backdrop = backdrop,
        visuals = appearancePopupVisuals(backdrop),
        renderInRootScaffold = false,
        enabled = enabled,
        startAction = startAction,
        insideMargin = insideMargin,
        onSelectedIndexChange = onSelectedIndexChange,
        onExpandedChange = onExpandedChange,
    )
}

// The tab track uses a fixed tint so the recorded page cannot sample itself.
private class TintBackdrop(private val color: Color) : Backdrop {

    override val isCoordinatesDependent: Boolean = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) {
        drawRect(color)
    }
}

@Composable
internal fun AppearanceAction(
    title: String,
    icon: VariableSymbol? = null,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    BasicComponent(
        title = title,
        summary = summary,
        startAction = icon?.let { { AppearanceIcon(it) } },
        endActions = {
            PreferenceArrowIcon(
                tint = if (enabled) {
                    MiuixTheme.colorScheme.onSurfaceVariantActions
                } else {
                    MiuixTheme.colorScheme.disabledOnSurface
                },
            )
        },
        insideMargin = AppearanceItemMargin,
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
internal fun PreferenceArrowIcon(tint: Color = LocalContentColor.current) {
    Icon(
        painter = rememberSymbolPainter(MiuixIcons.Symbol.Next, weight = SymbolWeights.Light, defaultSize = 16.dp),
        contentDescription = null,
        modifier = Modifier.size(width = 10.dp, height = 16.dp),
        tint = tint,
    )
}

@Composable
internal fun AppearanceIcon(symbol: VariableSymbol) {
    Icon(
        modifier = Modifier.padding(end = 16.dp),
        painter = rememberSymbolPainter(symbol),
        contentDescription = null,
        tint = MiuixTheme.colorScheme.onBackground,
    )
}

