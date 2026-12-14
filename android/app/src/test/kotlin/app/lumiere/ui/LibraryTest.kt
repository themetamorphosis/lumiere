package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.lumiere.AppGraph
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.goTo
import app.lumiere.movie
import app.lumiere.navTab
import app.lumiere.seed
import app.lumiere.testGraph
import app.lumiere.waitForDescription
import app.lumiere.waitForHome
import app.lumiere.waitForNoDescription
import app.lumiere.waitForNoText
import app.lumiere.waitForText
import kotlinx.coroutines.flow.MutableStateFlow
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
class LibraryTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun show(
        graph: AppGraph,
        tab: String = "Library",
    ) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo(tab)
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performClick()

    private fun tab(name: String) = ui.onNode(hasText(name) and isSelectable() and !hasAnyAncestor(hasTestTag("filters")))

    private fun row(name: String) = ui.onNode(hasText(name) and hasAnyAncestor(hasTestTag("filters")))

    private fun menuIsOpen() = ui.onNodeWithTag("filters").assertExists()

    private fun menuIsClosed() = ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("filters")).fetchSemanticsNodes().isEmpty() }

    /** A finger put down on [kind]'s tab and left there until the menu is out. */
    private fun hold(kind: String) {
        tab(kind).performTouchInput { down(center) }
        ui.mainClock.advanceTimeBy(1_000)
        ui.waitForIdle()
        menuIsOpen()
        // Let the menu finish growing, so its rows are where they will stay.
        ui.mainClock.advanceTimeBy(2_000)
    }

    /** Slides the held finger over [name]'s row, without lifting it. */
    private fun slideTo(
        kind: String,
        name: String,
    ) {
        val from = tab(kind).fetchSemanticsNode().boundsInRoot
        val to = row(name).fetchSemanticsNode().boundsInRoot
        tab(kind).performTouchInput { moveTo(to.center - from.topLeft) }
        ui.waitForIdle()
    }

    private fun lift(kind: String) {
        tab(kind).performTouchInput { up() }
        ui.waitForIdle()
    }

    /** One touch: hold [kind], slide to [name], let go. */
    private fun pick(
        name: String,
        kind: String = "Movies",
    ) {
        hold(kind)
        slideTo(kind, name)
        lift(kind)
        menuIsClosed()
    }

    private fun press(description: String) = ui.onNodeWithContentDescription(description).performClick()

    private fun search(words: String) {
        if (ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty()) press("Search")
        ui.onNode(hasSetTextAction()).performTextClearance()
        ui.onNode(hasSetTextAction()).performTextInput(words)
    }

    private fun shows(vararg cards: String) = cards.forEach { ui.waitForDescription(it) }

    private fun hides(vararg cards: String) = cards.forEach { ui.waitForNoDescription(it) }

    private fun top(text: String) =
        ui
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    @Test
    fun eachShelfShowsItsOwnTitles() {
        val graph = testGraph(AppMode.Local)
        graph.seed(
            movie("Heat", 1995),
            movie("Ran", status = Status.WATCHING),
            movie("Ronin", status = Status.WISHLIST),
            movie("Dark", type = MediaType.TV),
            movie("Frieren", type = MediaType.ANIME),
        )
        show(graph)
        shows("Heat, 1995")
        hides("Ran", "Ronin", "Dark")
        ui.onNodeWithText("1 title").assertIsDisplayed()
        pick("Watching")
        shows("Ran")
        hides("Heat, 1995")
        pick("Watched")
        tap("TV")
        shows("Dark")
        tap("Anime")
        shows("Frieren")
        ui.onNode(navTab("Wishlist")).performClick()
        shows("Ronin")
    }

    @Test
    fun searchAndTheFavouritesFilterNarrowTheShelf() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat", 1995), movie("Ronin", 1998).copy(favorite = true))
        show(graph)
        shows("Heat, 1995", "Ronin, 1998, favourite")
        ui.onNodeWithText("2 titles").assertIsDisplayed()
        search("heat")
        hides("Ronin, 1998, favourite")
        shows("Heat, 1995")
        search("zzz")
        ui.waitForText("Nothing matches")
        tap("Show everything")
        shows("Heat, 1995", "Ronin, 1998, favourite")
        pick("Favourites")
        ui.onNode(hasText("Favourites") and isSelected()).assertExists()
        ui.onNode(hasText("Watched") and isSelected()).assertDoesNotExist()
        hides("Heat, 1995")
        pick("Watched")
        shows("Heat, 1995")
        search("ron")
        hides("Heat, 1995")
        press("Clear search")
        shows("Heat, 1995")
    }

    @Test
    fun theSearchFieldOpensOnItsButtonAndClosingItForgetsTheWords() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat", 1995), movie("Ronin", 1998))
        show(graph)
        shows("Heat, 1995", "Ronin, 1998")
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        search("heat")
        hides("Ronin, 1998")
        press("Search")
        shows("Ronin, 1998")
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp")
    fun thePosterGridFitsThreeAcrossOnANarrowPhone() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat", 1995), movie("Ran", 1985), movie("Ronin", 1998))
        show(graph)
        shows("Heat, 1995", "Ran, 1985", "Ronin, 1998")
        val tops =
            listOf("Heat, 1995", "Ran, 1985", "Ronin, 1998")
                .map {
                    ui
                        .onNodeWithContentDescription(it)
                        .fetchSemanticsNode()
                        .boundsInRoot.top
                }
        assertEquals(1, tops.distinct().size)
    }

    @Test
    fun theShelfCanBeAListSortedAnotherWay() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Alpha", 1990), movie("Beta", 2020))
        show(graph)
        shows("Alpha, 1990")
        press("Show as list")
        ui.waitForText("Alpha")
        // Newest change first, then by name.
        assertTrue(top("Beta") < top("Alpha"))
        press("Sort")
        tap("Title")
        ui.waitUntil(10_000) { top("Alpha") < top("Beta") }
        press("Sort")
        ui.onNode(hasText("Title")).assertIsSelected()
        tap("Year")
        ui.waitUntil(10_000) { top("Beta") < top("Alpha") }
        press("Show as grid")
        shows("Alpha, 1990")
    }

    @Test
    fun theHeartInTheListMarksAFavourite() {
        val graph = testGraph(AppMode.Local)
        val heat = graph.seed(movie("Heat", 1995).copy(genres = listOf("Crime", "Drama"))).single()
        show(graph)
        shows("Heat, 1995")
        press("Show as list")
        ui.waitForText("1995 · Crime, Drama")
        press("Add Heat to favourites")
        ui.waitForDescription("Remove Heat from favourites")
        assertTrue(runBlocking { graph.library.item(heat.id)!!.favorite })
        press("Remove Heat from favourites")
        ui.waitForDescription("Add Heat to favourites")
    }

    @Test
    fun startWatchingMovesAWishlistTitleIntoTheLibrary() {
        val graph = testGraph(AppMode.Local)
        val (ronin, _) = graph.seed(movie("Ronin", status = Status.WISHLIST), movie("Ran", status = Status.WISHLIST))
        show(graph, "Wishlist")
        shows("Ronin", "Ran")
        press("Start watching Ronin")
        hides("Ronin")
        ui.waitForText("Ronin moved to Watching")
        assertEquals(Status.WATCHING, runBlocking { graph.library.item(ronin.id)!!.status })
        press("Show as list")
        ui.waitForText("Ran")
        press("Start watching Ran")
        ui.waitForText("No movies on your wishlist")
    }

    @Test
    fun anEmptyShelfSaysWhatIsMissing() {
        show(testGraph(AppMode.Local))
        ui.waitForText("No watched movies yet")
        ui.onNodeWithText("Add a title").assertIsDisplayed()
        pick("Watching")
        ui.waitForText("No movies in progress")
        tap("TV")
        ui.waitForText("No TV shows in progress")
        pick("Watched", "TV")
        tap("Anime")
        ui.waitForText("No watched anime yet")
        ui.onNode(navTab("Wishlist")).performClick()
        ui.waitForText("No movies on your wishlist")
    }

    @Test
    fun withTheWishlistUnderMoreItCanGoBack() {
        show(testGraph(AppMode.Account), "More")
        tap("Wishlist")
        ui.waitForText("No movies on your wishlist")
        press("Back")
        ui.onNodeWithText("Appearance").assertIsDisplayed()
    }

    @Test
    fun offlineIsSaidCalmlyAndTheShelfStillWorks() {
        val online = MutableStateFlow(false)
        val graph = testGraph(AppMode.Local, online = online)
        graph.seed(movie("Heat", 1995))
        show(graph)
        shows("Heat, 1995")
        ui.waitForText("You're offline")
        online.value = true
        ui.waitForNoText("You're offline")
    }

    @Test
    fun aLongShelfReadsMoreAsItIsScrolled() {
        val graph = testGraph(AppMode.Local)
        graph.seed(*Array(130) { movie("Film $it") })
        show(graph)
        shows("Film 129")
        ui.onNodeWithText("130 titles").assertIsDisplayed()
        // The first one added is at the very bottom, two pages down.
        ui.waitUntil(20_000) {
            runCatching { ui.onNode(hasTestTag("shelf")).performScrollToNode(hasContentDescription("Film 0")) }.isSuccess
        }
    }

    private fun library(): AppGraph {
        val graph = testGraph(AppMode.Local)
        graph.seed(
            movie("Heat", 1995),
            movie("Dark", type = MediaType.TV),
            movie("Lost", status = Status.WATCHING, type = MediaType.TV),
            movie("Ronin", status = Status.WISHLIST),
        )
        show(graph)
        shows("Heat, 1995")
        return graph
    }

    @Test
    fun theFiltersAreNotOnThePageUntilATabIsHeld() {
        library()
        ui.onNodeWithTag("filters").assertDoesNotExist()
        ui.onNodeWithText("Watching").assertDoesNotExist()
        ui.onNodeWithText("Favourites").assertDoesNotExist()
        // The chosen tab says which shelf is on show.
        tab("Movies").assert(hasText("Watched"))
        tap("TV")
        shows("Dark")
        ui.onNodeWithTag("filters").assertDoesNotExist()
        tab("TV").assert(hasText("Watched"))
    }

    @Test
    fun holdingAnotherTabPicksForThatKindInOneTouch() {
        library()
        pick("Watching", "TV")
        shows("Lost")
        hides("Heat, 1995", "Dark")
        tab("TV").assertIsSelected().assert(hasText("Watching"))
    }

    @Test
    fun theFingerCanSlideAcrossTheRowsBeforeSettling() {
        library()
        hold("TV")
        slideTo("TV", "Favourites")
        slideTo("TV", "Watched")
        slideTo("TV", "Watching")
        lift("TV")
        menuIsClosed()
        shows("Lost")
        ui.onNode(hasText("Favourites") and isSelected()).assertDoesNotExist()
    }

    @Test
    fun theMenuShowsWhatIsOnAlready() {
        library()
        hold("Movies")
        row("Watched").assertIsSelected()
        row("Watching").assertIsNotSelected()
        row("Favourites").assertIsNotSelected()
        lift("Movies")
    }

    @Test
    fun liftingWithoutSlidingLeavesTheMenuToBeTapped() {
        library()
        hold("TV")
        lift("TV")
        menuIsOpen()
        // Lifting did not count as a tap on the tab.
        tab("Movies").assertIsSelected()
        row("Watching").performClick()
        menuIsClosed()
        shows("Lost")
    }

    @Test
    fun aTapOutsideOrBackClosesTheOpenMenu() {
        library()
        hold("TV")
        lift("TV")
        ui.onNodeWithContentDescription("Close filters").performClick()
        menuIsClosed()
        hold("TV")
        lift("TV")
        ui.activity.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        menuIsClosed()
        tab("Movies").assertIsSelected()
        shows("Heat, 1995")
    }

    @Test
    fun lettingGoAwayFromEveryRowChangesNothing() {
        library()
        hold("TV")
        slideTo("TV", "Watching")
        tab("TV").performTouchInput { moveTo(Offset(center.x, -300f)) }
        lift("TV")
        menuIsClosed()
        tab("Movies").assertIsSelected().assert(hasText("Watched"))
        shows("Heat, 1995")
    }

    @Test
    fun aTouchTakenAwayClosesTheMenu() {
        library()
        hold("TV")
        tab("TV").performTouchInput { cancel() }
        menuIsClosed()
        tab("Movies").assertIsSelected()
    }

    @Test
    fun aFingerThatMovesOffStraightAwayOpensNothing() {
        library()
        tab("TV").performTouchInput {
            down(center)
            moveBy(Offset(0f, -400f))
        }
        ui.mainClock.advanceTimeBy(1_000)
        ui.onNodeWithTag("filters").assertDoesNotExist()
        tab("TV").performTouchInput { up() }
    }

    @Test
    fun aScreenReaderOpensTheMenuWithALongPressAndChoosesFromIt() {
        library()
        tab("TV")
            .assert(SemanticsMatcher("long press is named") { it.config.getOrNull(SemanticsActions.OnLongClick)?.label == "Show filters" })
            .performSemanticsAction(SemanticsActions.OnLongClick)
        ui.waitForIdle()
        ui.onNodeWithTag("filters").assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "TV filters"))
        row("Watching").performSemanticsAction(SemanticsActions.OnClick)
        menuIsClosed()
        shows("Lost")
    }

    @Test
    fun onTheWishlistTheMenuHoldsOnlyFavourites() {
        val graph = testGraph(AppMode.Local)
        graph.seed(
            movie("Ronin", 1998, status = Status.WISHLIST),
            movie("Heat", 1995, status = Status.WISHLIST).copy(favorite = true),
        )
        show(graph, "Wishlist")
        shows("Ronin, 1998")
        hold("Movies")
        row("Favourites").assertExists()
        ui.onNodeWithText("Watched").assertDoesNotExist()
        slideTo("Movies", "Favourites")
        lift("Movies")
        menuIsClosed()
        hides("Ronin, 1998")
        tab("Movies").assert(hasText("Favourites"))
    }
}
