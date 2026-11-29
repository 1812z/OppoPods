package moe.chenxy.oppopods.artwork.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import android.widget.ImageView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.VfxModel
import moe.chenxy.oppopods.artwork.isArtworkWebp
import java.io.File
import java.nio.ByteBuffer

private sealed interface HeroAsset {
    data class Model(val model: VfxModel) : HeroAsset
    data class Picture(val drawable: Drawable) : HeroAsset
    data object Unavailable : HeroAsset
}

@Composable
internal fun EarphoneHeroArtwork(
    boxImagePath: String?,
    modelFile: File?,
    description: String,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.FillWidth,
    showStaticWhileLoading: Boolean = true,
) {
    var hasShownFallback by remember { mutableStateOf(false) }

    key(modelFile?.path) {
        val asset by produceState<HeroAsset?>(null, modelFile) {
            if (modelFile == null) return@produceState
            value = withContext(Dispatchers.IO) {
                runCatching {
                    require(modelFile.length() in 1L..(64L * 1024 * 1024))
                    val bytes = modelFile.readBytes()
                    if (isArtworkWebp(bytes)) {
                        val drawable = ImageDecoder.decodeDrawable(
                            ImageDecoder.createSource(ByteBuffer.wrap(bytes)),
                        ) { decoder, info, _ ->
                            val width = info.size.width
                            val height = info.size.height
                            val longest = maxOf(width, height)
                            if (longest > 1_536) {
                                decoder.setTargetSize(
                                    (width.toLong() * 1_536 / longest).toInt().coerceAtLeast(1),
                                    (height.toLong() * 1_536 / longest).toInt().coerceAtLeast(1),
                                )
                            }
                        }
                        HeroAsset.Picture(drawable)
                    } else {
                        HeroAsset.Model(requireNotNull(VfxModel.parse(bytes)) { "Invalid earbud model" })
                    }
                }.getOrElse {
                    Log.w("OppoPods-Artwork", "Could not load earbud model", it)
                    HeroAsset.Unavailable
                }
            }
        }
        val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        val canAnimate = isActive && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        var assetReady by remember { mutableStateOf(false) }
        var assetFailed by remember { mutableStateOf(false) }
        val onReady = { assetReady = true }
        val onFailure = {
            assetFailed = true
            assetReady = false
        }

        val fallbackNeeded = modelFile == null || asset == HeroAsset.Unavailable || assetFailed
        val artworkAlpha by animateFloatAsState(
            targetValue = if (assetReady && !fallbackNeeded) 1f else 0f,
            animationSpec = if (showStaticWhileLoading) snap() else tween(durationMillis = 180),
            label = "Earphone artwork reveal",
        )
        val staticAlpha = when {
            fallbackNeeded -> 1f
            showStaticWhileLoading || hasShownFallback -> 1f - artworkAlpha
            else -> 0f
        }
        SideEffect {
            // A model downloaded while the page is open can crossfade from the existing artwork.
            if (fallbackNeeded) hasShownFallback = true
        }

        Box(
            modifier = modifier.semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            // Keep the hero measured at the same size while waiting for the first frame.
            Image(
                painter = rememberArtworkPainter(boxImagePath, R.drawable.img_box),
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().alpha(staticAlpha),
                contentScale = contentScale,
            )
            if (!assetFailed) {
                when (val loaded = asset) {
                    is HeroAsset.Model -> FilamentHero(
                        model = loaded.model,
                        active = canAnimate,
                        ready = assetReady,
                        artworkAlpha = artworkAlpha,
                        modifier = Modifier.matchParentSize(),
                        onReady = onReady,
                        onFailure = onFailure,
                    )
                    is HeroAsset.Picture -> AnimatedHero(
                        drawable = loaded.drawable,
                        active = canAnimate,
                        modifier = Modifier.matchParentSize().alpha(artworkAlpha),
                        onReady = onReady,
                        onFailure = onFailure,
                    )
                    HeroAsset.Unavailable, null -> Unit
                }
            }
        }
    }
}

@Composable
private fun AnimatedHero(
    drawable: Drawable,
    active: Boolean,
    modifier: Modifier,
    onReady: () -> Unit,
    onFailure: () -> Unit,
) {
    AndroidView(
        factory = { context ->
            ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        },
        modifier = modifier,
        onRelease = { (it.drawable as? AnimatedImageDrawable)?.stop() },
        update = { view ->
            runCatching {
                if (view.drawable !== drawable) view.setImageDrawable(drawable)
                (drawable as? AnimatedImageDrawable)?.let { animation ->
                    if (!active) {
                        animation.stop()
                    } else if (!animation.isRunning) {
                        animation.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        animation.start()
                    }
                }
            }.onSuccess { onReady() }
                .onFailure {
                    Log.w("OppoPods-Artwork", "Could not display earbud animation", it)
                    onFailure()
                }
        },
    )
}

@Composable
private fun FilamentHero(
    model: VfxModel,
    active: Boolean,
    ready: Boolean,
    artworkAlpha: Float,
    modifier: Modifier,
    onReady: () -> Unit,
    onFailure: () -> Unit,
) {
    val context = LocalContext.current
    val controller = remember(context, model) {
        runCatching { PodModelController(context, model, onReady, onFailure) }
            .onFailure { Log.w("OppoPods-Artwork", "Could not start Filament", it) }
            .getOrNull()
    }
    if (controller == null) {
        LaunchedEffect(model) { onFailure() }
        return
    }

    DisposableEffect(controller, active) {
        if (active) controller.start()
        onDispose { controller.stop() }
    }
    Box(modifier = modifier) {
        AndroidView(
            factory = { controller.view },
            // TextureView must be drawn to create its surface.
            modifier = Modifier.matchParentSize().alpha(artworkAlpha.coerceAtLeast(0.01f)),
            onRelease = { controller.release() },
            update = {},
        )
        if (ready) {
            Box(
                modifier = Modifier.align(Alignment.Center)
                    .fillMaxWidth(0.8f)
                    .fillMaxHeight(0.85f)
                    .pointerInput(controller) {
                        awaitEachGesture {
                            var lastPosition = awaitFirstDown(requireUnconsumed = false).also { it.consume() }.position
                            var lastDistance = 0f
                            var zoomed = false
                            controller.beginTouch()
                            try {
                                while (true) {
                                    val pressed = awaitPointerEvent().changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break
                                    if (pressed.size >= 2) {
                                        zoomed = true
                                        val distance = (pressed[0].position - pressed[1].position).getDistance()
                                        if (lastDistance > 0f && distance > 0f) controller.zoom(distance / lastDistance)
                                        lastDistance = distance
                                        pressed.forEach { it.consume() }
                                    } else if (!zoomed) {
                                        val change = pressed.first()
                                        val delta = change.position - lastPosition
                                        lastPosition = change.position
                                        controller.drag(delta.x, delta.y)
                                        change.consume()
                                    }
                                }
                            } finally {
                                controller.endTouch()
                            }
                        }
                    },
            )
        }
    }
}
