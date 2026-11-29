package moe.chenxy.oppopods.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.transition.NavMotion
import top.yukonga.miuix.kmp.nav.transition.NavSettlePhase
import top.yukonga.miuix.kmp.nav.transition.NavSettleSpec
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.nav.transition.navDirectionalTransition
import top.yukonga.miuix.kmp.nav.transition.navGraphicsTransition

internal fun MutableList<NavKey>.openScreen(source: Screen, destination: Screen) {
    // A rendered page can still receive a second tap before Compose reflects the first push.
    if (lastOrNull() == source && destination !in this) add(destination)
}

internal fun MutableList<NavKey>.closeScreen(source: Screen) {
    if (size > 1 && lastOrNull() == source) removeAt(lastIndex)
}

internal fun appNavigationTransition(backDistance: () -> Int) = navDirectionalTransition(
    push = NavTransitions.MiuixDefault,
    pop = NavTransitions.MiuixDefault,
    predictivePop = navGraphicsTransition(
        // The driver's progress may be almost 1 while the panel is still halfway onscreen.
        // Use a timed settle so the spring cannot finish that small driver distance in one frame.
        motion = NavMotion(
            commit = NavSettleSpec.Tween(360, CubicBezierEasing(0.3f, 0.1f, 0.35f, 1f)),
            cancel = NavSettleSpec.Tween(280, FastOutSlowInEasing),
        ),
    ) { scope ->
        if (scope.relativeDepth <= 0f) {
            val direction = if (scope.layoutDirection == LayoutDirection.Rtl) -1 else 1
            val progress = -scope.relativeDepth
            val fraction = backDistance().coerceIn(1, 100) / 100f
            val release = scope.gesture?.progress.takeIf { scope.settle?.phase == NavSettlePhase.Commit }
            val distance = predictiveBackOffset(progress, fraction, release)
            translationX = (direction * scope.layoutSize.width * distance).roundToInt().toFloat()
        }
    },
)

internal fun predictiveBackOffset(progress: Float, distanceFraction: Float, releaseProgress: Float?): Float {
    val progressInBounds = progress.coerceIn(0f, 1f)
    if (releaseProgress == null) return progressInBounds * distanceFraction
    val release = releaseProgress.coerceIn(0f, 0.999f)
    val settleFraction = ((progressInBounds - release) / (1f - release)).coerceIn(0f, 1f)
    return progressInBounds * distanceFraction + settleFraction * (1f - distanceFraction)
}
