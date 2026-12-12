package app.lumiere.ui

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.AppGraph
import app.lumiere.FakeCatalogue
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.goTo
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.testGraph
import app.lumiere.waitForDescription
import app.lumiere.waitForHome
import app.lumiere.waitForText
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the catalogue adds to the screens: posters, a title's cast and trailer, and search while adding. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class CatalogueTest {
    @get:Rule(order = 0)
    val web = FakeCatalogue()

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun graph(
        key: String = "k",
        online: Boolean = true,
    ) = testGraph(AppMode.Local, web = web.base, key = key, online = flowOf(online))

    private fun show(graph: AppGraph) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
    }

    private fun pictures() = ui.onAllNodes(hasTestTag("picture"), useUnmergedTree = true).fetchSemanticsNodes().size

    private val sheet = hasAnyAncestor(hasTestTag("sheet"))

    private fun typeInNewSheet(title: String) {
        ui.onNodeWithContentDescription("Add").performClick()
        val field = hasText("Title") and hasSetTextAction() and sheet
        ui.waitUntil(10_000) { ui.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(field).performTextReplacement(title)
    }

    private fun AppGraph.movies(status: Status) = runBlocking { library.shelf(LibraryQuery(MediaType.MOVIE, status), 10).items }

    @Test
    fun aSavedPosterTakesThePlaceOfThePaintedOne() {
        val graph = graph()
        graph.seed(movie("Heat", 1995, Status.WATCHING).copy(tmdbId = 949))
        show(graph)
        assertEquals(0, pictures())
        graph.keepEnriching()
        ui.waitUntil(10_000) { pictures() > 0 }
    }

    @Test
    fun aTitlesPageShowsItsDirectorCastAndTrailer() {
        val graph = graph()
        graph.seed(movie("Heat", 1995, Status.WATCHING).copy(tmdbId = 949))
        show(graph)
        ui.waitForText("Heat")
        ui.onNodeWithText("Heat").performClick()
        ui.waitForText("Directed by Michael Mann")
        ui.onNodeWithText("Al Pacino").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Vincent Hanna").assertIsDisplayed()
        ui.onNodeWithText("Robert De Niro").assertIsDisplayed()
        ui.onNodeWithText("Watch trailer").performScrollTo().performClick()
        val opened = shadowOf(ui.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://www.youtube.com/watch?v=abc123", opened.dataString)
    }

    @Test
    fun choosingASearchResultSavesItWithWhatTheCatalogueKnows() {
        val graph = graph()
        show(graph)
        ui.goTo("Wishlist")
        ui.waitForText("No movies on your wishlist")
        typeInNewSheet("hea")
        ui.waitForText("Heat · 1995")
        ui.onNodeWithText("Heat · 1995").performScrollTo().performClick()
        ui.waitForDescription("Heat, 1995")
        val saved = graph.movies(Status.WISHLIST).single()
        assertEquals(949L, saved.draft.tmdbId)
        assertEquals(listOf("Crime"), saved.draft.genres)
        // Once is enough.
        typeInNewSheet("hea")
        ui.waitForText("Heat · 1995")
        ui.onNodeWithText("Heat · 1995").performScrollTo().performClick()
        ui.waitForText("You already have this title, marked Wishlist.")
    }

    @Test
    fun withNoKeyTheSheetSaysHowToGetSearch() {
        show(graph(key = ""))
        typeInNewSheet("heat")
        ui.waitForText("Add a TMDB key under More to browse titles.")
    }

    @Test
    fun offlineTheSheetSaysTheDetailsComeLater() {
        web.failing = 503
        show(graph(online = false))
        typeInNewSheet("heat")
        ui.waitForText("The catalogue isn't answering. Try again later. You can still save it now.")
    }
}
