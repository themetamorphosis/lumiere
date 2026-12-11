package app.lumiere

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders each screen, light and dark, into build/screens/ for a person to look
 * at (nothing is compared yet).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule
    val ui = createComposeRule()

    @Test
    fun startScreenLight() = shoot("start-light")

    @Test
    @Config(qualifiers = "+night")
    fun startScreenDark() = shoot("start-dark")

    private fun shoot(name: String) {
        ui.setContent { LumiereRoot() }
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use {
            ui
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        assertTrue(file.length() > 0)
    }
}
