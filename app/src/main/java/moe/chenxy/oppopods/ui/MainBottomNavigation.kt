package moe.chenxy.oppopods.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.ui.components.LiquidGlassNavigationBar
import moe.chenxy.oppopods.ui.components.appearanceMaterial
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MainBottomNavigation(
    tabs: List<MainTab>,
    selectedTab: MainTab,
    backdrop: Backdrop?,
    onTabClick: (MainTab) -> Unit,
) {
    val appearance = LocalAppearance.current
    val glass = appearance.bottomBarGlass
    val surface = MiuixTheme.colorScheme.surface
    val container = MiuixTheme.colorScheme.surfaceContainer
    val onSelect: (Int) -> Unit = { onTabClick(tabs[it]) }

    when (appearance.bottomBarStyle) {
        BottomBarStyle.Default -> NavigationBar(
            modifier = bottomBarBlur(backdrop, surface, glass, RectangleShape),
            color = if (backdrop == null) surface else Color.Transparent,
        ) {
            tabs.forEach { tab ->
                NavigationBarItem(selectedTab == tab, { onTabClick(tab) }, icon = tab.icon, label = tab.title())
            }
        }
        BottomBarStyle.Os3 -> FloatingNavigationBar(
            modifier = bottomBarBlur(backdrop, container, glass, RoundedCornerShape(FloatingToolbarDefaults.CornerRadius)),
            color = if (backdrop == null) container else Color.Transparent,
        ) {
            tabs.forEach { tab ->
                FloatingNavigationBarItem(selectedTab == tab, { onTabClick(tab) }, icon = tab.icon, label = tab.title())
            }
        }
        BottomBarStyle.Os4 -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            GlassNavigationBar(
                selectedIndex = tabs.indexOf(selectedTab),
                onSelect = onSelect,
                items = tabs.map { GlassNavigationItem(icon = it.icon, label = it.title()) },
                backdrop = backdrop,
                material = appearanceMaterial(GlassNavigationBarDefaults.material(), glass),
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .widthIn(max = 76.dp * tabs.size + GlassNavigationBarDefaults.ContentPaddingHorizontal * 2),
            )
        }
        BottomBarStyle.LiquidGlass -> LiquidGlassNavigationBar(
            selectedIndex = tabs.indexOf(selectedTab),
            onTabSelected = onSelect,
            items = tabs.map { NavigationItem(icon = it.icon, label = it.title()) },
            backdrop = backdrop,
            blurRadius = glass.radius,
            tintStrength = glass.tintStrength,
            enabled = true,
        )
    }
}

@Composable
private fun bottomBarBlur(backdrop: Backdrop?, color: Color, settings: GlassSettings, shape: Shape): Modifier {
    if (backdrop == null) return Modifier
    return Modifier.textureBlur(
        backdrop = backdrop,
        shape = shape,
        blurRadius = settings.blurRadius.toFloat(),
        noiseCoefficient = 0f,
        colors = BlurDefaults.blurColors(
            blendColors = listOf(BlendColorEntry(color.copy(alpha = settings.tintStrength))),
        ),
    )
}
