package moe.chenxy.oppopods.artwork.ui

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource

@Composable
internal fun rememberArtworkPainter(path: String?, fallback: Int, sampleSize: Int = 1): Painter =
    remember(path, sampleSize) {
        path?.let {
            runCatching {
                val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                BitmapFactory.decodeFile(it, options)?.let { image -> BitmapPainter(image.asImageBitmap()) }
            }.getOrNull()
        }
    } ?: painterResource(fallback)
