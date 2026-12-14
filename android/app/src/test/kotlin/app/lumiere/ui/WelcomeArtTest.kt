package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import app.lumiere.core.settings.ThemeMode
import app.lumiere.testGraph
import app.lumiere.ui.theme.Ink
import app.lumiere.ui.theme.Paper
import app.lumiere.waitForText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class WelcomeArtTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theWelcomeIsTheLensLargeOnThePlainPage() {
        ui.setContent { LumiereApp(testGraph(theme = ThemeMode.Light)) }
        ui.waitForText("Use on this phone")
        ui.mainClock.advanceTimeBy(2_000)
        val lens = ui.onNodeWithTag("welcome-lens", useUnmergedTree = true).fetchSemanticsNode()
        val screen = ui.onRoot().captureToImage().asAndroidBitmap()
        assertEquals(Paper.toArgb(), screen.getPixel(2, 2))
        val x = lens.positionInRoot.x.toInt() + lens.size.width / 2
        val y = lens.positionInRoot.y.toInt() + lens.size.height / 2
        assertEquals(Ink.toArgb(), screen.getPixel(x, y))
    }
}
