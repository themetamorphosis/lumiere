package app.lumiere.ui.common

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import app.lumiere.core.media.Fetched
import app.lumiere.core.media.PosterStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Where pictures come from: the library's own, and [previews] of titles only being browsed. */
class Pictures(
    val saved: PosterStore,
    val previews: PosterStore,
) {
    // Decoded pictures, so a poster scrolled back into view is neither read nor decoded again.
    private val decoded =
        object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / MEMORY_SHARE).toInt()) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ) = value.width * value.height * BYTES_PER_PIXEL
        }

    fun held(key: String): ImageBitmap? = decoded.get(key)

    fun hold(
        key: String,
        picture: ImageBitmap,
    ) {
        decoded.put(key, picture)
    }
}

/** Absent where there is no app around a piece, which then shows its painted artwork. */
val LocalPictures = staticCompositionLocalOf<Pictures?> { null }

// No picture is drawn wider than a screen.
private const val WIDEST = 1080
private const val MEMORY_SHARE = 8
private const val BYTES_PER_PIXEL = 4

/** The library's picture called [name], decoded for a place [shown] wide; null until read, or with none. */
@Composable
fun rememberPicture(
    name: String?,
    shown: Dp = Dp.Unspecified,
): ImageBitmap? = rememberDecoded(name, shown) { pictures, wanted -> pictures.saved.file(wanted) }

/** The picture at [url], fetched into the cache the first time. */
@Composable
fun rememberPreview(
    url: String?,
    shown: Dp = Dp.Unspecified,
): ImageBitmap? =
    rememberDecoded(url, shown) { pictures, wanted ->
        (pictures.previews.fetch(wanted) as? Fetched.Ok)?.let { pictures.previews.file(it.value) }
    }

@Composable
private fun rememberDecoded(
    wanted: String?,
    shown: Dp,
    find: suspend (Pictures, String) -> File?,
): ImageBitmap? {
    val pictures = LocalPictures.current
    val width = if (shown == Dp.Unspecified) WIDEST else with(LocalDensity.current) { shown.roundToPx() }.coerceIn(1, WIDEST)
    val key = "$width $wanted"
    val held = if (wanted == null) null else pictures?.held(key)
    val bitmap by produceState(held, key) {
        value = held ?: withContext(Dispatchers.IO) {
            if (wanted == null || pictures == null) return@withContext null
            find(pictures, wanted)?.let { decode(it, width) }?.also { pictures.hold(key, it) }
        }
    }
    // The held one is used at once, so a poster does not blink while the state catches up.
    return held ?: bitmap
}

// Read at no more than twice the width it is shown at, so a wall of posters stays light.
private fun decode(
    file: File,
    width: Int,
): ImageBitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, size)
    var sample = 1
    while (size.outWidth / (sample * 2) >= width) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
}

/** [picture], or the title's painted artwork while there is none. */
@Composable
fun Artwork(
    title: String,
    picture: ImageBitmap?,
    modifier: Modifier = Modifier,
    named: Boolean = false,
) {
    // The picture fades in over the painted artwork once it has been read.
    Crossfade(picture, modifier, tween(FADE_MS), label = "artwork") {
        if (it != null) {
            Image(it, null, Modifier.fillMaxSize().testTag("picture"), contentScale = ContentScale.Crop)
        } else {
            PosterArt(title, Modifier.fillMaxSize(), named)
        }
    }
}
