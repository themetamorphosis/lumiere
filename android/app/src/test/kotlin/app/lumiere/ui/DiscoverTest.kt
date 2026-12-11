package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.AppGraph
import app.lumiere.FakeCatalogue
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.media.ResponseCache
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.goTo
import app.lumiere.testGraph
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForSelected
import app.lumiere.waitForText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class DiscoverTest {
    @get:Rule(order = 0)
    val web = FakeCatalogue()

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun graph(
        key: String = "k",
        online: Boolean = true,
    ) = testGraph(AppMode.Local, web = web.base, key = key, online = flowOf(online))

    private fun open(graph: AppGraph) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo("Discover")
    }

    private val page = hasTestTag("discover")

    /** Scrolls the page until [text] is on it. */
    private fun scrollTo(text: String) {
        ui.waitUntil(10_000) {
            runCatching { ui.onNode(page and hasScrollToNodeAction()).performScrollToNode(hasText(text)) }.isSuccess
        }
    }

    private val sheet = hasAnyAncestor(hasTestTag("catalogue-sheet"))

    private fun waitForCards() =
        ui.waitUntil(10_000) { ui.onAllNodes(hasContentDescription("Heat, 1995")).fetchSemanticsNodes().isNotEmpty() }

    // Activated rather than touched: rows arriving at different times move the cards about,
    // and one can be under the tab bar at the moment of the touch.
    private fun tapCard(description: String) {
        ui.onAllNodes(hasContentDescription(description)).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun openHeat() {
        waitForCards()
        tapCard("Heat, 1995")
        ui.waitForText("Directed by Michael Mann")
    }

    private fun tapInSheet(text: String) = ui.onNode(hasText(text) and sheet).performScrollTo().performClick()

    private fun AppGraph.movies(status: Status) = runBlocking { library.shelf(LibraryQuery(MediaType.MOVIE, status), 10).items }

    @Test
    fun itShowsWhatIsTrendingPopularAndTopRated() {
        open(graph())
        waitForCards()
        ui.onNodeWithText("Trending now").assertIsDisplayed()
        scrollTo("Popular")
        scrollTo("Top rated")
        scrollTo("Explore")
    }

    @Test
    fun aTitleOpensWithItsDetailsAndCanBeAddedToTheWishlistOnce() {
        val graph = graph()
        open(graph)
        openHeat()
        tapInSheet("Add to wishlist")
        ui.waitForText("Added Heat to your wishlist")
        assertEquals(
            949L,
            graph
                .movies(Status.WISHLIST)
                .single()
                .draft.tmdbId,
        )
        openHeat()
        tapInSheet("Add to wishlist")
        ui.waitForText("You already have Heat, marked Wishlist")
    }

    @Test
    fun itCanBeAddedAsWatched() {
        val graph = graph()
        open(graph)
        openHeat()
        tapInSheet("Watched")
        tapInSheet("Add to library")
        ui.waitForText("Added Heat to your library")
        assertEquals("Heat", graph.movies(Status.WATCHED).single().title)
    }

    @Test
    fun aTitleWithLittleToItStillOpensAndCloses() {
        open(graph())
        waitForCards()
        tapCard("Ronin")
        ui.waitForText("Watch trailer")
        ui.onNodeWithText("Cast").assertDoesNotExist()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("catalogue-sheet")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun anOpenTitleIsStillOpenAfterTheScreenIsRebuilt() {
        val graph = graph()
        val restore = StateRestorationTester(ui)
        restore.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo("Discover")
        openHeat()
        restore.emulateSavedInstanceStateRestore()
        ui.waitForText("Directed by Michael Mann")
        ui.onNode(hasText("Add to wishlist") and sheet).assertExists()
    }

    @Test
    fun theExplorerAsksForWhatIsChosen() {
        open(graph())
        waitForCards()
        scrollTo("Explore")
        scrollTo("Action")
        ui.onNode(hasText("Crime") and hasAnyAncestor(hasTestTag("genres"))).performScrollTo().performClick()
        scrollTo("2020s")
        ui.onNodeWithText("1990s").performScrollTo().performClick()
        scrollTo("Newest")
        ui.onNodeWithText("Newest").performClick()
        ui.waitUntil(10_000) {
            web.asked.toList().any {
                it.encodedPath == "/discover/movie" &&
                    it.queryParameter("with_genres") == "80" &&
                    it.queryParameter("primary_release_date.gte") == "1990-01-01" &&
                    it.queryParameter("sort_by") == "primary_release_date.desc"
            }
        }
    }

    @Test
    fun theKindOfTitleCanBeChanged() {
        open(graph())
        waitForCards()
        ui.onNodeWithText("TV").performClick()
        ui.waitForSelected("TV")
        ui.waitUntil(10_000) { web.asked.toList().any { it.encodedPath == "/trending/tv/day" } }
    }

    @Test
    fun searchingShowsMatchesAndOpensOne() {
        open(graph())
        ui.onNode(hasText("Search every title") and hasSetTextAction()).performTextReplacement("hea")
        ui.waitForText("Heat · 1995")
        ui.waitForNoText("Trending now")
        ui.onNodeWithText("Heat · 1995").performClick()
        ui.waitForText("Directed by Michael Mann")
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithContentDescription("Clear search").performClick()
        ui.waitForText("Trending now")
    }

    @Test
    fun withNoKeyItSaysSoAndLeadsToTheSettings() {
        val graph = graph(key = "")
        open(graph)
        ui.waitForText("Add a TMDB key under More to browse titles.")
        ui.onNodeWithText("Open settings").performClick()
        val key = hasText("TMDB key") and hasSetTextAction()
        ui.onNodeWithTag("page").performScrollToNode(key)
        ui.onNode(key).performTextReplacement("typed")
        val server = hasText("Lumière server") and hasSetTextAction()
        ui.onNodeWithTag("page").performScrollToNode(server)
        ui.onNode(server).performTextReplacement("https://x/api/v1")
        ui.waitUntil(10_000) { runBlocking { graph.prefs.server.first() } == "https://x/api/v1" }
        assertEquals("typed", runBlocking { graph.prefs.tmdbKey.first() })
        ui.onNodeWithTag("page").performScrollToNode(hasText("not endorsed or certified", substring = true))
    }

    @Test
    fun theSettingsShowWhatWasSaved() {
        val graph = graph()
        runBlocking { graph.prefs.setServer("https://saved") }
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo("More")
        val server = hasText("Lumière server") and hasSetTextAction()
        ui.onNodeWithTag("page").performScrollToNode(server)
        ui.waitForText("https://saved")
        ui.onNode(server).assertTextContains("https://saved")
    }

    @Test
    fun offlineItShowsWhatWasSavedAndSaysHowOldItIs() {
        web.failing = 503
        val graph = graph(online = false)
        val threeHoursAgo = System.currentTimeMillis() - 3 * 3_600_000 - 60_000
        runBlocking {
            (graph.library as ResponseCache).keep("movie:trending", """{"results":[{"title":"Heat","year":1995}]}""", threeHoursAgo)
        }
        open(graph)
        ui.waitForText("Last updated 3 hours ago")
        ui.onNodeWithText("You're offline").assertIsDisplayed()
        waitForCards()
    }

    @Test
    fun aShelfThatFailsCanBeTriedAgain() {
        web.failing = 500
        open(graph())
        ui.waitForText("The catalogue isn't answering. Try again later.")
        web.failing = null
        ui.onAllNodes(hasText("Try again")).onFirst().performClick()
        waitForCards()
    }
}
