package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.AppGraph
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.model.Item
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
import app.lumiere.waitForText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ItemSheetTest {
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

    private val sheet = hasAnyAncestor(hasTestTag("sheet"))

    private fun inSheet(matcher: SemanticsMatcher) = ui.onNode(matcher and sheet)

    private fun tap(text: String) = inSheet(hasText(text)).performScrollTo().performClick()

    private fun field(label: String) = inSheet(hasText(label) and hasSetTextAction())

    private fun type(
        label: String,
        text: String,
    ) = field(label).performScrollTo().performTextReplacement(text)

    private fun waitForSheet(text: String) =
        ui.waitUntil(10_000) { ui.onAllNodes(hasText(text) and sheet).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForNoSheet() = ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("sheet")).fetchSemanticsNodes().isEmpty() }

    private fun openNew() {
        ui.waitForDescription("Add")
        // Pressed as a screen reader would: a touch can land while the shelf is still sliding in, and be dropped.
        ui.onNodeWithContentDescription("Add").performSemanticsAction(SemanticsActions.OnClick)
        waitForSheet("New title")
    }

    /** Opens a card's page, then its editor. */
    private fun open(card: String) {
        ui.waitForDescription(card)
        ui.onNodeWithContentDescription(card).performClick()
        ui.waitForDescription("Edit")
        ui.onNodeWithContentDescription("Edit").performClick()
        waitForSheet("Edit title")
    }

    private fun AppGraph.shelf(
        type: MediaType,
        status: Status,
    ): List<Item> = runBlocking { library.shelf(LibraryQuery(type, status), 100).items }

    @Test
    fun quickAddSavesATitleAndTurnsToItsShelf() {
        val graph = testGraph(AppMode.Local)
        show(graph)
        openNew()
        type("Title", "Dark")
        tap("TV")
        type("Year", "20x17")
        tap("Watching")
        tap("Save title")
        waitForNoSheet()
        ui.waitForDescription("Dark, 2017")
        val dark = graph.shelf(MediaType.TV, Status.WATCHING).single()
        assertEquals(2017, dark.year)
        // No details yet: they are fetched later.
        assertTrue(dark.needsEnrich)
    }

    @Test
    fun theEmptyShelfsButtonStartsANewTitleAimedAtThatShelf() {
        val graph = testGraph(AppMode.Local)
        show(graph, "Wishlist")
        ui.waitForText("Add a title")
        ui.onNodeWithText("Add a title").performClick()
        waitForSheet("New title")
        inSheet(hasText("Wishlist")).assertIsSelected()
        type("Title", "Ronin")
        tap("Save title")
        waitForNoSheet()
        ui.waitForDescription("Ronin")
    }

    @Test
    fun addingToTheOtherShelfSaysWhereItWent() {
        val graph = testGraph(AppMode.Local)
        show(graph)
        openNew()
        type("Title", "Ronin")
        tap("Wishlist")
        tap("Save title")
        ui.waitForText("Added Ronin to your wishlist")
        ui.onNode(navTab("Wishlist")).performClick()
        ui.waitForDescription("Ronin")
        openNew()
        type("Title", "Heat")
        tap("Watched")
        tap("Save title")
        ui.waitForText("Added Heat to your library")
    }

    @Test
    fun aTitleNeedsANameAndAWholeYear() {
        val graph = testGraph(AppMode.Local)
        show(graph)
        openNew()
        type("Year", "19")
        tap("Save title")
        waitForSheet("Add a title")
        waitForSheet("Use a four-digit year")
        assertEquals(emptyList<Item>(), graph.shelf(MediaType.MOVIE, Status.WATCHED))
        // Typing again takes the complaint away.
        type("Title", "Heat")
        type("Year", "1995")
        tap("Save title")
        waitForNoSheet()
    }

    @Test
    fun theSameTitleTwiceIsRefused() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat"))
        show(graph)
        openNew()
        type("Title", "heat")
        tap("Save title")
        waitForSheet("You already have this title, marked Watched.")
        inSheet(hasContentDescription("Close")).performClick()
        waitForNoSheet()
        assertEquals(1, graph.shelf(MediaType.MOVIE, Status.WATCHED).size)
    }

    @Test
    fun everyFieldCanBeEdited() {
        val graph = testGraph(AppMode.Local)
        val saved =
            graph
                .seed(movie("Dark", 2017, type = MediaType.TV).copy(description = "Four families.", tmdbId = 70523, runtime = 1500))
                .single()
        show(graph)
        ui.onNodeWithText("TV").performClick()
        open("Dark, 2017")
        field("Title").assertTextContains("Dark")
        type("Title", "Dark!")
        tap("Watching")
        type("Year", "2018")
        type("End year", "2020")
        type("Genres", "Drama, Mystery")
        type("Cover address", "https://x/p.jpg")
        type("Notes", "Season 2")
        inSheet(hasContentDescription("Favourite")).performScrollTo().performClick()
        inSheet(hasContentDescription("Favourite")).assertIsSelected()
        tap("Save changes")
        waitForNoSheet()
        val edited = runBlocking { graph.library.item(saved.id)!! }
        assertEquals(
            saved.draft.copy(
                title = "Dark!",
                status = Status.WATCHING,
                year = 2018,
                endYear = 2020,
                genres = listOf("Drama", "Mystery"),
                coverUrl = "https://x/p.jpg",
                notes = "Season 2",
                favorite = true,
            ),
            edited.draft,
        )
    }

    @Test
    fun aSeriesStillRunningHasNoEndYearToType() {
        val graph = testGraph(AppMode.Local)
        val saved = graph.seed(movie("One Piece", type = MediaType.ANIME)).single()
        show(graph)
        ui.onNodeWithText("Anime").performClick()
        open("One Piece")
        type("End year", "2001")
        inSheet(isToggleable() and hasText("Still running")).performScrollTo().performClick()
        inSheet(isToggleable() and hasText("Still running")).assertIsOn()
        assertEquals(0, ui.onAllNodes(hasText("End year") and sheet).fetchSemanticsNodes().size)
        tap("Save changes")
        waitForNoSheet()
        val edited = runBlocking { graph.library.item(saved.id)!! }
        assertTrue(edited.draft.running)
        assertNull(edited.draft.endYear)
    }

    @Test
    fun aDeletedTitleCanBeBroughtBack() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat"))
        show(graph)
        open("Heat")
        tap("Delete")
        waitForNoSheet()
        ui.waitForNoDescription("Heat")
        ui.waitForText("Deleted Heat")
        ui.onNodeWithText("Undo").performClick()
        ui.waitForDescription("Heat")
    }

    @Test
    fun aTitleThatHasGoneMeanwhileJustClosesTheEditor() {
        val graph = testGraph(AppMode.Local)
        val heat = graph.seed(movie("Heat")).single()
        show(graph)
        open("Heat")
        runBlocking { graph.library.delete(heat.id) }
        tap("Save changes")
        waitForNoSheet()
        assertEquals(emptyList<Item>(), graph.shelf(MediaType.MOVIE, Status.WATCHED))
    }

    @Test
    fun theTextFieldsKeepWhatIsTypedUntilSaved() {
        show(testGraph(AppMode.Local))
        openNew()
        field("Title").performTextInput("Hea")
        field("Title").performTextInput("t")
        field("Title").assertTextContains("Heat")
        field("Title").performTextClearance()
    }
}
