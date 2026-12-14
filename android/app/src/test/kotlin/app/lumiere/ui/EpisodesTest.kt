package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import app.lumiere.AppGraph
import app.lumiere.FakeLumiere
import app.lumiere.core.media.ShowEpisodes
import app.lumiere.core.media.ShowStore
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.Episode
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.settings.AppMode
import app.lumiere.goTo
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.signInTo
import app.lumiere.testGraph
import app.lumiere.waitForDescription
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A show with two aired seasons, a special and an episode still to come. */
fun showEpisodes(running: Boolean = true) =
    ShowEpisodes(
        listOf(
            Episode(0, 1, "Behind the scenes", "2020-01-01", 10),
            Episode(1, 1, "Pilot", "2020-02-01", 45),
            Episode(1, 2, "The Shore", "2020-02-08", 45),
            Episode(2, 1, "Return", "2021-02-01", 45),
            Episode(2, 2, "Later", "2099-02-08", 45),
        ),
        running,
    )

fun AppGraph.seedShow(
    title: String = "Dark",
    status: Status = Status.WATCHING,
    show: ShowEpisodes = showEpisodes(),
    type: MediaType = MediaType.TV,
): Item {
    val item = seed(ItemDraft(title, type, status, running = show.running)).single()
    runBlocking { (library as ShowStore).keepShow(item.id, show) }
    return item
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class EpisodesTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val server = FakeLumiere()

    private fun AppGraph.watched(item: Item) = runBlocking { library.show(item.id).watches.associate { it.ref to it.plays } }

    private fun AppGraph.status(item: Item) = runBlocking { library.item(item.id)!!.status }

    private fun start(graph: AppGraph) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
    }

    // A show under way, or on the wishlist, is the one Home puts large.
    private fun openShow(graph: AppGraph) {
        start(graph)
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("spotlight-art"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("spotlight-art", useUnmergedTree = true).performClick()
        ui.waitForDescription("Back")
    }

    // Brings a part of the title page on screen.
    private fun show(description: String) {
        ui.waitUntil(10_000) {
            runCatching {
                ui.onNode(hasTestTag("title-page")).performScrollToNode(hasContentDescription(description))
            }.isSuccess
        }
    }

    private fun press(description: String) {
        show(description)
        ui.onNodeWithContentDescription(description).performClick()
    }

    private fun chip(text: String) {
        ui.waitUntil(10_000) {
            runCatching { ui.onNode(hasTestTag("title-page")).performScrollToNode(hasText(text)) }.isSuccess
        }
        ui.onNodeWithText(text).performClick()
    }

    private fun choose(text: String) {
        ui.waitForText(text)
        ui.onNodeWithText(text).performClick()
    }

    @Test
    fun aTapTicksAnEpisodeAndASecondAsksWhatToDo() {
        val graph = testGraph(AppMode.Local)
        val dark = graph.seedShow(status = Status.WATCHING)
        openShow(graph)
        ui.waitForText("0 of 3 episodes")
        press("S1 · E1, Pilot, not watched")
        ui.waitForText("1 of 3 episodes")
        press("S1 · E1, Pilot, watched")
        choose("Watched again")
        show("S1 · E1, Pilot, watched 2 times")
        ui.onNodeWithText("×2", useUnmergedTree = true).assertExists()
        press("S1 · E1, Pilot, watched 2 times")
        choose("Not watched")
        ui.waitForText("0 of 3 episodes")
        assertEquals(emptyMap<EpisodeRef, Int>(), graph.watched(dark))
    }

    @Test
    fun holdingAnEpisodeMarksUpToHereAndUpToDateIsSaid() {
        val graph = testGraph(AppMode.Local)
        val dark = graph.seedShow(status = Status.WISHLIST)
        openShow(graph)
        chip("Season 2")
        show("S2 · E2, Later, not aired yet")
        ui.onNodeWithContentDescription("S2 · E2, Later, not aired yet").assertIsNotEnabled()
        show("S2 · E1, Return, not watched")
        ui.onNodeWithContentDescription("S2 · E1, Return, not watched").performTouchInput { longClick() }
        choose("Mark up to here")
        ui.waitForText("3 of 3 episodes")
        ui.onNodeWithText("Up to date").assertExists()
        assertEquals(setOf(EpisodeRef(1, 1), EpisodeRef(1, 2), EpisodeRef(2, 1)), graph.watched(dark).keys)
        assertEquals(Status.WATCHING, graph.status(dark))
    }

    @Test
    fun aSeasonIsMarkedAndUnmarkedFromItsMenu() {
        val graph = testGraph(AppMode.Local)
        val dark = graph.seedShow()
        openShow(graph)
        press("Season options")
        choose("Mark season watched")
        ui.waitForText("2 of 3 episodes")
        chip("Specials")
        press("S0 · E1, Behind the scenes, not watched")
        show("S0 · E1, Behind the scenes, watched")
        // A special never counts.
        assertEquals(3, graph.watched(dark).size)
        chip("Season 1")
        press("Season options")
        choose("Unmark season")
        ui.waitForText("0 of 3 episodes")
        assertEquals(setOf(EpisodeRef(0, 1)), graph.watched(dark).keys)
    }

    @Test
    fun aShowNoCatalogueKnowsIsToldItsEpisodes() {
        val graph = testGraph(AppMode.Local)
        val mine = graph.seed(ItemDraft("Dark", MediaType.TV, Status.WATCHING)).single()
        openShow(graph)
        ui.waitForText("Set episodes")
        ui.onNodeWithText("Set episodes").performScrollTo().performClick()
        ui.onNodeWithText("Save").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("2, x")
        ui.onNodeWithText("Save").assertIsNotEnabled()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Set episodes").performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("2, 3")
        ui.onNodeWithText("Save").assertIsEnabled().performClick()
        ui.waitForText("0 of 5 episodes")
        press("S1 · E1, Episode 1, not watched")
        ui.waitForText("1 of 5 episodes")
        ui.onNodeWithText("Change").performScrollTo().performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("4")
        ui.onNodeWithText("Save").performClick()
        ui.waitForText("1 of 4 episodes")
        assertEquals(
            listOf(4),
            runBlocking {
                graph.library
                    .item(mine.id)!!
                    .draft.seasons
            },
        )
    }

    @Test
    fun aFilmCountsTheTimesItWasWatched() {
        val graph = testGraph(AppMode.Local)
        val heat = graph.seed(movie("Heat")).single()
        start(graph)
        ui.goTo("Library")
        ui.waitForDescription("Heat")
        ui.onNodeWithContentDescription("Heat").performClick()
        ui.waitForText("Watched once")
        ui.onNodeWithText("Watched again").performScrollTo().performClick()
        ui.waitForText("Watched 2 times")
        val dates = runBlocking { graph.library.item(heat.id)!!.watches }
        assertEquals(2, dates.size)
        ui.onAllNodes(hasContentDescription("Forget", substring = true))[0].performScrollTo().performClick()
        ui.waitForText("Watched once")
    }

    @Test
    fun aShowSetToWatchedByHandAsksAboutItsEpisodes() {
        val graph = testGraph(AppMode.Local)
        val dark = graph.seedShow()
        openShow(graph)
        ui.onNodeWithText("Watched").performClick()
        ui.waitForText("Mark all 3 aired episodes too?")
        ui.onNodeWithText("Not now").performClick()
        ui.waitForNoText("Mark all 3 aired episodes too?")
        assertEquals(emptyMap<EpisodeRef, Int>(), graph.watched(dark))
        ui.onNodeWithText("Watched").performClick()
        choose("Mark all")
        ui.waitForText("3 of 3 episodes")
        // Nothing left to ask about.
        ui.onNodeWithText("Watched").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Mark all").assertDoesNotExist()
    }

    @Test
    fun nothingIsAskedWhenEveryAiredEpisodeIsTicked() {
        val graph = testGraph(AppMode.Local)
        val dark = graph.seedShow()
        runBlocking { graph.library.setWatched(dark.id, listOf(EpisodeRef(1, 1), EpisodeRef(1, 2), EpisodeRef(2, 1)), true) }
        openShow(graph)
        ui.waitForText("3 of 3 episodes")
        ui.onNodeWithText("Watched").performClick()
        ui.waitUntil(10_000) { graph.status(dark) == Status.WATCHED }
        ui.waitForIdle()
        ui.onNodeWithText("Mark all").assertDoesNotExist()
    }

    @Test
    fun theSameIsAskedAfterEditingButNotForAFilm() {
        val graph = testGraph(AppMode.Local)
        graph.seedShow()
        openShow(graph)
        ui.onNodeWithContentDescription("Edit").performClick()
        ui.waitForText("Save changes")
        ui
            .onAllNodes(
                hasText("Watched") and
                    androidx.compose.ui.test
                        .hasAnyAncestor(hasTestTag("sheet")),
            )[0]
            .performScrollTo()
            .performClick()
        ui.onNodeWithText("Save changes").performScrollTo().performClick()
        ui.waitForText("Mark all 3 aired episodes too?")
    }

    @Test
    fun theWatchedShelfTakesABegunShowAndOnlyItHasABar() {
        val graph = testGraph(AppMode.Local)
        val begun = graph.seedShow(title = "Dark")
        val done = graph.seedShow(title = "Fleabag", status = Status.WATCHED)
        runBlocking {
            graph.library.tick(begun.id, EpisodeRef(1, 1))
            graph.library.tick(done.id, EpisodeRef(1, 1))
        }
        start(graph)
        ui.goTo("Library")
        ui.onNodeWithText("TV").performClick()
        ui.waitForDescription("Dark, S1 · E1")
        ui.waitForDescription("Fleabag, S1 · E1")
        val bars = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        ui.onAllNodes(bars, useUnmergedTree = true).assertCountEquals(1)
        ui.onNodeWithContentDescription("Show as list").performClick()
        ui.waitForDescription("Add Dark to favourites")
        ui.onAllNodes(bars, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun cardsSayHowFarAlongAndTickTheNextWhenHeld() {
        val graph = testGraph(AppMode.Local)
        val dark = graph.seedShow(status = Status.WATCHED)
        runBlocking { graph.library.tick(dark.id, EpisodeRef(1, 1)) }
        start(graph)
        ui.goTo("Library")
        ui.onNodeWithText("TV").performClick()
        ui.waitForDescription("Dark, S1 · E1")
        ui.onNodeWithContentDescription("Dark, S1 · E1").performTouchInput { longClick() }
        choose("+1 · S1 · E2")
        ui.waitForDescription("Dark, S1 · E2")
        ui.onNodeWithContentDescription("Show as list").performClick()
        ui.waitForDescription("Add Dark to favourites")
        ui.onNodeWithText("S1 · E2").assertIsDisplayed()
        ui.onNodeWithText("Dark").performTouchInput { longClick() }
        choose("+1 · S2 · E1")
        ui.waitForText("S2 · E1")
        // Nothing left that has aired.
        ui.onNodeWithText("Dark").performTouchInput { longClick() }
        ui.waitForIdle()
        ui.onNodeWithText("+1", substring = true).assertDoesNotExist()
    }

    @Test
    fun homeShowsTheNextEpisodeAndCountsThem() {
        val graph = testGraph(AppMode.Local)
        val dark = graph.seedShow()
        runBlocking { graph.library.tick(dark.id, EpisodeRef(1, 1)) }
        start(graph)
        ui.waitForText("Next: S1 · E2, The Shore")
        ui.onNodeWithContentDescription("Watched S1 · E2 of Dark").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForText("Next: S2 · E1, Return")
        ui.onNodeWithText("2 episodes watched", substring = true, useUnmergedTree = true).assertExists()
        ui
            .onNodeWithContentDescription("Dark, Watched an episode today", substring = true, ignoreCase = true)
            .assertExists()
    }

    @Test
    fun inAccountModeARefusedChangeSaysWhy() {
        server.seed("Heat")
        val graph = testGraph(AppMode.Account, server = server.address)
        graph.signInTo(server)
        server.instead["PATCH /watchlist/w1"] = FakeLumiere.detail(500, "Not today.")
        start(graph)
        ui.goTo("Library")
        ui.waitForDescription("Heat")
        ui.onNodeWithContentDescription("Heat").performClick()
        ui.waitForDescription("Back")
        ui.onNodeWithText("Watched again").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForText("The server had a problem. Try again in a moment.")
    }
}
