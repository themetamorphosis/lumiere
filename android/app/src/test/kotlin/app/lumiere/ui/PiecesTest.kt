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
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.model.Status
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.PosterCard
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.StatusChip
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
                    PosterCard(
                        "Dune: Part Two",
                        2024,
                        onClick = { opened++ },
                        modifier = Modifier.width(120.dp),
                        status = Status.WATCHED,
                        favorite = true,
                    )
                    PosterCard("Arrival", null, onClick = {}, modifier = Modifier.width(120.dp), poster = poster)
                }
            }
        }
        ui.onNodeWithContentDescription("Dune: Part Two, 2024, Watched, favourite").performClick()
        assertEquals(1, opened)
        ui.onNodeWithContentDescription("Arrival").assertIsDisplayed()
    }

    @Test
    fun emptyStatesStatusesChipsAndTheOfflineBanner() {
        var acted = 0
        var picked by mutableStateOf(false)
        ui.setContent {
            LumiereTheme(ThemeMode.Light) {
                Column {
                    Status.entries.forEach { StatusChip(it) }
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
        listOf("Watched", "Watching", "Wishlist").forEach { ui.onNodeWithText(it).assertIsDisplayed() }
        ui.onNodeWithText("Favourites").performClick()
        ui.onNodeWithText("Favourites").assertIsSelected()
        ui.onNodeWithText("You're offline").assertIsDisplayed()
        ui.onNodeWithText("Everything on this phone still works.").assertIsDisplayed()
    }

    @Test
    fun aLongTitleOnANarrowCardStaysClearOfTheFilmMark() {
        val long = "Everything Everywhere All at Once"
        ui.setContent {
            LumiereTheme(ThemeMode.Dark) { PosterCard(long, 2022, onClick = {}, modifier = Modifier.width(104.dp)) }
        }
        val mark = ui.onNodeWithTag("film-mark", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        // The first is the one on the card; the second is the caption under it.
        val onCard = ui.onAllNodesWithText(long, useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot
        assertTrue("mark ends at ${mark.bottom}, title starts at ${onCard.top}", mark.bottom <= onCard.top)
    }
}
