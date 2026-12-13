package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.lumiere.AppGraph
import app.lumiere.chosenTab
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.goTo
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.testGraph
import app.lumiere.waitForDescription
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForSelected
import app.lumiere.waitForText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class TitlePageTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun openFromLibrary(
        graph: AppGraph,
        card: String,
    ) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo("Library")
        ui.waitForDescription(card)
        ui.onNodeWithContentDescription(card).performClick()
        ui.waitForDescription("Back")
    }

    private fun AppGraph.read(item: Item) = runBlocking { library.item(item.id)!! }

    private fun backInTheLibrary() {
        ui.waitForDescription("Search")
        ui.onNode(chosenTab("Library")).assertIsDisplayed()
        ui.onNodeWithTag("title-page").assertDoesNotExist()
    }

    @Test
    fun aTitlesPageTellsWhatIsKnownAboutIt() {
        val graph = testGraph(AppMode.Local)
        graph.seed(
            movie("Dune: Part Two", 2024).copy(
                genres = listOf("Science Fiction"),
                runtime = 166,
                description = "Paul joins the Fremen.",
                notes = "IMAX",
            ),
        )
        openFromLibrary(graph, "Dune: Part Two, 2024")
        ui.onNode(hasText("Dune: Part Two") and isHeading()).assertIsDisplayed()
        listOf("Movie · 2024", "Science Fiction", "2h 46m", "Paul joins the Fremen.", "Your notes", "IMAX")
            .forEach { ui.onNodeWithText(it).assertExists() }
        // Already watched, so there is nothing left to mark.
        ui.onNodeWithText("Mark as watched").assertDoesNotExist()
    }

    @Test
    fun itsStatusAndHeartChangeHere() {
        val graph = testGraph(AppMode.Local)
        val heat = graph.seed(movie("Heat")).single()
        openFromLibrary(graph, "Heat")
        ui.onNodeWithContentDescription("Add to favourites").performClick()
        ui.waitForDescription("Remove from favourites")
        assertTrue(graph.read(heat).favorite)
        ui.onNodeWithText("Watching").performScrollTo().performClick()
        ui.waitForSelected("Watching")
        assertEquals(Status.WATCHING, graph.read(heat).status)
        ui.onNodeWithText("Mark as watched").performScrollTo().performClick()
        ui.waitForNoText("Mark as watched")
        ui.onNodeWithText("Watched").assertIsSelected()
        assertEquals(Status.WATCHED, graph.read(heat).status)
    }

    // Building the shelf again on the way back is what made opening a title stutter.
    @Test
    fun thePageBehindIsKeptNotBuiltAgain() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat"))
        openFromLibrary(graph, "Heat")
        // Hidden from a screen reader while covered.
        ui.onNodeWithContentDescription("Heat").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back").performClick()
        backInTheLibrary()
        val before = ui.onNodeWithContentDescription("Heat").fetchSemanticsNode().layoutInfo
        ui.onNodeWithContentDescription("Heat").performClick()
        ui.waitForDescription("Back")
        ui.onNodeWithContentDescription("Back").performClick()
        backInTheLibrary()
        assertSame(before, ui.onNodeWithContentDescription("Heat").fetchSemanticsNode().layoutInfo)
    }

    @Test
    fun theBackButtonAndTheBackGestureBothReturn() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat"))
        openFromLibrary(graph, "Heat")
        ui.onNodeWithContentDescription("Back").performClick()
        backInTheLibrary()
        ui.waitForDescription("Heat")
        ui.onNodeWithContentDescription("Heat").performClick()
        ui.waitForDescription("Back")
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        backInTheLibrary()
    }

    @Test
    fun aTitleDeletedElsewhereClosesItsPage() {
        val graph = testGraph(AppMode.Local)
        val heat = graph.seed(movie("Heat")).single()
        openFromLibrary(graph, "Heat")
        runBlocking { graph.library.delete(heat.id) }
        ui.waitForText("No watched movies yet")
    }

    @Test
    fun seriesAndAnimeSayWhatTheyAre() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Dark", type = MediaType.TV), movie("Frieren", type = MediaType.ANIME))
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo("Library")
        listOf(Triple("TV", "Dark", "TV show"), Triple("Anime", "Frieren", "Anime")).forEach { (tab, title, kind) ->
            ui.waitForText(tab)
            ui.onNodeWithText(tab).performClick()
            ui.waitForDescription(title)
            ui.onNodeWithContentDescription(title).performClick()
            ui.waitForText(kind)
            ui.onNodeWithContentDescription("Back").performClick()
            backInTheLibrary()
        }
    }
}
