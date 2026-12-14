package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.testGraph
import app.lumiere.waitForHome
import app.lumiere.waitForText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class SpotlightSurfaceTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theSpotlightSitsOnThePageWithNoBoxBehindIt() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Dune", 2024, Status.WATCHING))
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.waitForText("you left off")
        ui.mainClock.advanceTimeBy(2_000)
        val art = ui.onNodeWithTag("spotlight-art", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val screen = ui.onRoot().captureToImage().asAndroidBitmap()
        val y = art.center.y.roundToInt()
        // Just left of the poster is the same colour as the very edge of the page.
        assertEquals(screen.getPixel(2, y), screen.getPixel(art.left.roundToInt() - 12, y))
    }
}
