package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.GlassButton
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PageTitle
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.PosterCard
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.Segments
import app.lumiere.ui.theme.LumiereTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

// Bitmaps need Robolectric's native graphics.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PiecesTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aPosterCardReadsAsOneThingAndOpensOnATap() {
        var opened = 0
        val poster = ImageBitmap(20, 30)
        ui.setContent {
            LumiereTheme(ThemeMode.Dark) {
                Column {
                    PosterCard("Dune: Part Two", 2024, onClick = { opened++ }, modifier = Modifier.width(120.dp), favorite = true)
                    PosterCard("Arrival", null, onClick = {}, modifier = Modifier.width(120.dp), poster = poster)
                }
            }
        }
        ui.onNodeWithContentDescription("Dune: Part Two, 2024, favourite").performClick()
        assertEquals(1, opened)
        ui.onNodeWithContentDescription("Arrival").assertIsDisplayed()
    }

    @Test
    fun segmentsKeepOneChoiceAndGlassButtonsAreNamed() {
        var chosen by mutableStateOf("Films")
        var pressed = 0
        ui.setContent {
            LumiereTheme(ThemeMode.Dark) {
                Column {
                    Segments(listOf("Films", "Series"), chosen, { it }, { chosen = it })
                    GlassButton(R.drawable.ic_add, "Add", { pressed++ })
                    GlassButton(R.drawable.ic_search, "Search", { pressed++ }, solid = true)
                    PageTitle("Library", onBack = { pressed++ }, lead = "Your")
                }
            }
        }
        ui.onNodeWithText("Films").assertIsSelected()
        ui.onNodeWithText("Series").performClick()
        ui.onNodeWithText("Series").assertIsSelected()
        ui.onNodeWithText("Films").assertIsNotSelected()
        listOf("Add", "Search", "Back").forEach { ui.onNodeWithContentDescription(it).performClick() }
        assertEquals(3, pressed)
        ui.onNodeWithText("Your").assertIsDisplayed()
    }

    @Test
    fun emptyStatesChipsAndTheOfflineBanner() {
        var acted = 0
        var picked by mutableStateOf(false)
        ui.setContent {
            LumiereTheme(ThemeMode.Light) {
                Column {
                    PillChip("Favourites", picked, onClick = { picked = true })
                    OfflineBanner()
                    EmptyState(R.drawable.ic_movie, "Nothing here yet", "Add a title to start.") {
                        PrimaryButton(onClick = { acted++ }) { Text("Add a title") }
                    }
                    EmptyState(R.drawable.ic_bookmark, "No wishlist", "Save titles for later.")
                }
            }
        }
        ui.onNodeWithText("Add a title").performClick()
        assertEquals(1, acted)
        ui.onNodeWithText("No wishlist").assertExists()
        ui.onNodeWithText("Favourites").performClick()
        ui.onNodeWithText("Favourites").assertIsSelected()
        ui.onNodeWithText("You're offline").assertIsDisplayed()
        ui.onNodeWithText("Everything on this phone still works.").assertIsDisplayed()
    }

    @Test
    fun aLongTitleStaysInsideANarrowPoster() {
        val long = "Everything Everywhere All at Once"
        ui.setContent {
            LumiereTheme(ThemeMode.Dark) { PosterCard(long, 2022, onClick = {}, modifier = Modifier.width(104.dp)) }
        }
        val card = ui.onNodeWithContentDescription("$long, 2022").fetchSemanticsNode().boundsInRoot
        // The first is the one lettered on the artwork; the second is the caption under it.
        val lettered = ui.onAllNodesWithText(long.uppercase(), useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot
        assertTrue("$lettered is outside $card", lettered.left >= card.left && lettered.right <= card.right)
        assertTrue("$lettered starts above $card", lettered.top >= card.top)
    }
}
