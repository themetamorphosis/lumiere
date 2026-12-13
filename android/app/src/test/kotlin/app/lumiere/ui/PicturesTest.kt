package app.lumiere.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import app.lumiere.core.media.PosterStore
import app.lumiere.ui.common.LocalPictures
import app.lumiere.ui.common.Pictures
import app.lumiere.ui.common.rememberPicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "mdpi")
class PicturesTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun picture(name: String) {
        folder.root.resolve(name).outputStream().use {
            Bitmap.createBitmap(1000, 1500, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun aPictureIsDecodedNearTheShownSizeAndOnlyOnce() {
        picture("a")
        val pictures = Pictures(PosterStore(folder.root), PosterStore(folder.root))
        var shown by mutableStateOf(true)
        var seen: ImageBitmap? = null
        ui.setContent {
            CompositionLocalProvider(LocalPictures provides pictures) {
                if (shown) seen = rememberPicture("a", 150.dp)
            }
        }
        ui.waitUntil { seen != null }
        val first = seen
        // At least what is shown, and no more than twice it.
        assertTrue("${first?.width}", first!!.width in 150..300)

        shown = false
        ui.waitForIdle()
        folder.root.resolve("a").delete()
        seen = null
        shown = true
        ui.waitForIdle()
        assertNotNull(seen)
        assertSame(first, seen)
    }

    @Test
    fun aPictureShownFullWidthKeepsItsPixels() {
        picture("b")
        val pictures = Pictures(PosterStore(folder.root), PosterStore(folder.root))
        var seen: ImageBitmap? = null
        ui.setContent {
            CompositionLocalProvider(LocalPictures provides pictures) { seen = rememberPicture("b") }
        }
        ui.waitUntil { seen != null }
        assertEquals(1000, seen!!.width)
    }
}
