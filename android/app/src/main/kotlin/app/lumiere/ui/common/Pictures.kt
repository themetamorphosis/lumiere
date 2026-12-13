package app.lumiere.ui.common

import android.graphics.BitmapFactory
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
import androidx.compose.ui.platform.testTag
import app.lumiere.core.media.Fetched
import app.lumiere.core.media.PosterStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Where pictures come from: the library's own, and [previews] of titles only being browsed. */
class Pictures(
    val saved: PosterStore,
    val previews: PosterStore,
)

/** Absent where there is no app around a piece, which then shows its painted artwork. */
val LocalPictures = staticCompositionLocalOf<Pictures?> { null }

// No picture is drawn wider than a screen.
private const val WIDEST = 1080

/** The library's picture called [name], once it has been read; null until then, or with none. */
@Composable
fun rememberPicture(name: String?): ImageBitmap? {
    val pictures = LocalPictures.current
    val bitmap by produceState<ImageBitmap?>(null, name) {
        value = withContext(Dispatchers.IO) { name?.let { pictures?.saved?.file(it) }?.let(::decode) }
    }
    return bitmap
}

/** The picture at [url], fetched into the cache the first time. */
@Composable
fun rememberPreview(url: String?): ImageBitmap? {
    val pictures = LocalPictures.current
    val bitmap by produceState<ImageBitmap?>(null, url) {
        value =
            withContext(Dispatchers.IO) {
                val store = pictures?.previews
                if (url == null || store == null) return@withContext null
                (store.fetch(url) as? Fetched.Ok)?.let { store.file(it.value) }?.let(::decode)
            }
    }
    return bitmap
}

// Read at no more than the size it can be shown, so a wall of posters stays light.
private fun decode(file: File): ImageBitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, size)
    val options = BitmapFactory.Options().apply { inSampleSize = maxOf(size.outWidth / WIDEST, 1) }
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
