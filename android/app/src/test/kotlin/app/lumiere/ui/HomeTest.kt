package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import app.lumiere.AppGraph
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.testGraph
import app.lumiere.waitForDescription
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForText
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun show(graph: AppGraph) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    private fun status(
        graph: AppGraph,
        id: String,
    ) = runBlocking { graph.library.item(id)!!.status }

    private fun waitForSheet(text: String) =
        ui.waitUntil(10_000) {
            ui.onAllNodes(hasText(text) and hasAnyAncestor(hasTestTag("sheet"))).fetchSemanticsNodes().isNotEmpty()
        }

    @Test
    fun anEmptyLibraryInvitesTheFirstTitle() {
        show(testGraph(AppMode.Local))
        ui.waitForText("Your library starts here")
        tap("Add a title")
        waitForSheet("New title")
        ui.onNode(hasText("Watching") and hasAnyAncestor(hasTestTag("sheet"))).assertIsSelected()
    }

    @Test
    fun theSpotlightShowsTheWholePoster() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Dune", 2024, Status.WATCHING))
        show(graph)
        ui.waitForText("you left off")
        // Posters are two wide by three high; any other shape crops them.
        val art = ui.onNodeWithTag("spotlight-art", useUnmergedTree = true).fetchSemanticsNode().size
        assertEquals(2f / 3f, art.width / art.height.toFloat(), 0.01f)
    }

    @Test
    fun theAddButtonStartsANewTitle() {
        show(testGraph(AppMode.Local))
        ui.onNodeWithContentDescription("Add").performClick()
        waitForSheet("New title")
    }

    @Test
    fun whatIsBeingWatchedComesFirstAndCanBeMarkedWatched() {
        val graph = testGraph(AppMode.Local)
        val (_, dune) =
            graph.seed(
                movie("Heat", status = Status.WISHLIST),
                movie("Dune", 2024, Status.WATCHING).copy(genres = listOf("Science Fiction", "Adventure"), runtime = 166),
            )
        show(graph)
        ui.waitForText("you left off")
        ui.onNodeWithText("Pick up where", substring = true).assertIsDisplayed()
        listOf("Dune", "Science Fiction", "2024", "2h 46m").forEach { ui.onNodeWithText(it).assertExists() }
        tap("Mark as watched")
        ui.waitForText("Dune moved to Watched")
        assertEquals(Status.WATCHED, status(graph, dune.id))
        // Nothing is being watched now, so the wishlist steps up.
        ui.waitForText("you are")
    }

    @Test
    fun withNothingStartedTheWishlistIsOfferedAndCanBeStarted() {
        val graph = testGraph(AppMode.Local)
        val ronin = graph.seed(movie("Ronin", status = Status.WISHLIST)).single()
        show(graph)
        ui.waitForText("you are")
        tap("Start watching")
        ui.waitForText("Ronin moved to Watching")
        assertEquals(Status.WATCHING, status(graph, ronin.id))
        ui.waitForText("you left off")
    }

    @Test
    fun withOnlyWatchedTitlesTheLatestAreShownAndOpen() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat", 1995))
        show(graph)
        ui.waitForText("you watched")
        tap("See details")
        ui.waitForDescription("Edit")
        ui.onNodeWithTag("title-page").assertIsDisplayed()
    }

    private fun poster(title: String) = ui.onNode(hasTestTag("spotlight-art") and hasContentDescription(title))

    @Test
    fun theNextPosterShowsBesideTheCentreOne() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Ran", status = Status.WATCHING), movie("Heat", status = Status.WATCHING))
        show(graph)
        ui.waitForText("Heat")
        val page = ui.onRoot().fetchSemanticsNode().boundsInRoot
        val centre = poster("Heat").fetchSemanticsNode().boundsInRoot
        val next = poster("Ran").fetchSemanticsNode().boundsInRoot
        assertEquals(page.center.x, centre.center.x, 1f)
        assertTrue("beside it", next.left > centre.right)
        assertTrue("on the screen", next.left < page.right - 16)
        assertTrue("smaller", next.height < centre.height)
    }

    @Test
    fun aTapOnTheSidePosterBringsItToTheCentre() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Ran", status = Status.WATCHING), movie("Heat", status = Status.WATCHING))
        show(graph)
        ui.waitForText("Heat")
        poster("Ran").performClick()
        ui.waitForText("Ran")
        ui.waitForNoText("Heat")
        ui.onNodeWithTag("title-page").assertDoesNotExist()
        poster("Ran").performClick()
        ui.waitForDescription("Back")
        ui.onNodeWithTag("title-page").assertIsDisplayed()
    }

    @Test
    fun swipingShowsTheNextTitleAndATapOpensIt() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Ran", status = Status.WATCHING), movie("Heat", status = Status.WATCHING))
        show(graph)
        ui.waitForText("Heat")
        poster("Heat").performTouchInput { swipeLeft() }
        ui.waitForText("Ran")
        tap("Ran")
        ui.waitForDescription("Back")
        ui.onNodeWithTag("title-page").assertIsDisplayed()
    }

    @Test
    fun offlineIsSaidOnHomeToo() {
        show(testGraph(AppMode.Local, online = flowOf(false)))
        ui.waitForText("You're offline")
    }
}
