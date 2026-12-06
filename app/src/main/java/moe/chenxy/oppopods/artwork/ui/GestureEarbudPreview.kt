package moe.chenxy.oppopods.artwork.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import java.io.File
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.artwork.GestureArtwork
import moe.chenxy.oppopods.artwork.PodImageResource

@Composable
internal fun GestureEarbudPreview(
    earphone: EarphonePref?,
    side: Int,
    action: Int?,
    wireAction: Int?,
    playing: Boolean,
    description: String,
) {
    val left = side == 1
    val resource = if (left) PodImageResource.LEFT else PodImageResource.RIGHT
    val fallback = if (left) R.drawable.img_left else R.drawable.img_right
    val previews = earphone?.gesturePreviews.orEmpty()
    val path = remember(previews, side, action, wireAction) {
        sequenceOf(action, wireAction).filterNotNull().firstNotNullOfOrNull { type ->
            previews[GestureArtwork.key(side, type)]?.takeIf { path ->
                File(path).length() in 1..GestureArtwork.MAX_PREVIEW_BYTES.toLong()
            }
        }
    }
    val result = if (path != null) {
        // The Compose loader decodes the embedded earbud bitmap before publishing the composition.
        rememberLottieComposition(LottieCompositionSpec.File(path))
    } else null
    val loaded = result?.value
    var previousComposition by remember(earphone?.address, side, previews) {
        mutableStateOf<LottieComposition?>(null)
    }
    if (loaded != null) {
        SideEffect { previousComposition = loaded }
    }
    val composition = loaded ?: previousComposition.takeIf { result?.isLoading == true }
    val height = (LocalConfiguration.current.screenHeightDp * 0.22f).coerceIn(88f, 176f).dp

    Box(
        modifier = Modifier.fillMaxWidth().height(height).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val hasEarbudBitmap = composition?.images?.values?.any { it.bitmap != null } == true
        if (!hasEarbudBitmap) {
            Image(
                painter = rememberArtworkPainter(earphone?.imagePath(resource), fallback, sampleSize = 2),
                contentDescription = null,
                modifier = Modifier.fillMaxHeight(0.8f).fillMaxWidth(0.55f),
                contentScale = ContentScale.Fit,
            )
        }
        if (composition != null) {
            LottieAnimation(
                composition = composition,
                iterations = LottieConstants.IterateForever,
                isPlaying = playing && loaded != null,
                modifier = Modifier.fillMaxSize(),
                maintainOriginalImageBounds = true,
            )
        }
    }
}
