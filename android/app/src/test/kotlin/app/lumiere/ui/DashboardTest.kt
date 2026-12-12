package app.lumiere.ui

import android.app.Application
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.lumiere.AppGraph
import app.lumiere.FakeLumiere
import app.lumiere.chosenTab
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.signInTo
import app.lumiere.testGraph
import app.lumiere.waitForDescription
import app.lumiere.waitForHome
import app.lumiere.waitForSelected
import app.lumiere.waitForText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class DashboardTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val lumiere = FakeLumiere()

    private fun show(graph: AppGraph) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
    }

    private fun stocked(mode: AppMode = AppMode.Local): AppGraph {
        val graph = testGraph(mode)
        graph.seed(
            movie("Heat", 1995).copy(genres = listOf("Crime"), runtime = 170),
            movie("Dark", type = MediaType.TV).copy(genres = listOf("Mystery"), runtime = 600, favorite = true),
            movie("Lost", type = MediaType.TV).copy(genres = listOf("Mystery")),
            movie("Ronin", 1998, Status.WISHLIST),
            movie("Frieren", 2023, Status.WATCHING, MediaType.ANIME),
        )
        return graph
    }

    // Pressed as a screen reader would: scrolled only just into view, a touch could land on the tab bar.
    private fun tap(description: String) {
        ui.waitForDescription(description)
        ui.onNodeWithContentDescription(description).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun assertPage(name: String) {
        ui.waitUntil(10_000) { ui.onAllNodes(hasText(name) and isHeading()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun assertShelf(vararg titles: String) = titles.forEach { ui.waitForDescription(it) }

    @Test
    fun anEmptyLibraryHasNoNumbersYet() {
        show(testGraph(AppMode.Local))
        ui.waitForText("Your library starts here")
        ui.onNodeWithText("Your numbers").assertDoesNotExist()
    }

    @Test
    fun oneTitleIsEnoughForADashboard() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat", 1995).copy(runtime = 60))
        show(graph)
        ui.waitForDescription("1 hour watched, 1 title, 1 added this week")
        ui.onNodeWithContentDescription("Watched: 1").assertExists()
        ui.onNodeWithText("Top genres").assertDoesNotExist()
        ui.onNodeWithText("Continue watching").assertDoesNotExist()
        ui.onNodeWithText("Favourites").assertDoesNotExist()
    }

    @Test
    fun theNumbersAreShown() {
        show(stocked())
        ui.waitForDescription("13 hours watched, 5 titles, 5 added this week")
        listOf(
            "Watched: 3",
            "Watching: 1",
            "Wishlist: 1",
            "Favourites: 1",
            "Movies: 2",
            "TV: 2",
            "Anime: 1",
            "Mystery: 2",
            "Crime: 1",
            "Active on 1 day in the past year",
        ).forEach { ui.onNodeWithContentDescription(it).assertExists() }
        listOf("Your numbers", "Continue watching", "Favourites", "Past year", "Top genres", "What you keep", "Recent activity")
            .forEach { ui.onNodeWithText(it).assertExists() }
    }

    @Test
    fun theWatchedTileOpensTheShelfWithMostOfThem() {
        show(stocked())
        tap("Watched: 3")
        assertPage("Library")
        ui.onNode(chosenTab("Library")).assertIsDisplayed()
        ui.waitForSelected("Watched")
        ui.onNodeWithText("TV").assertIsSelected()
        assertShelf("Dark, favourite", "Lost")
    }

    @Test
    fun theWatchingTileOpensWhatIsUnderWay() {
        show(stocked())
        tap("Watching: 1")
        assertPage("Library")
        ui.waitForSelected("Watching")
        assertShelf("Frieren, 2023")
    }

    @Test
    fun theWishlistTileOpensTheWishlist() {
        show(stocked())
        tap("Wishlist: 1")
        assertPage("Wishlist")
        ui.onNode(chosenTab("Wishlist")).assertIsDisplayed()
        assertShelf("Ronin, 1998")
    }

    @Test
    fun withAnAccountTheWishlistTileStillOpensItAndBackLeadsHome() {
        val graph = testGraph(AppMode.Account, server = lumiere.address)
        lumiere.seed("Ronin", status = "wishlist")
        graph.signInTo(lumiere)
        show(graph)
        tap("Wishlist: 1")
        assertPage("Wishlist")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForHome()
    }

    @Test
    fun theFavouritesTileShowsOnlyThem() {
        show(stocked())
        tap("Favourites: 1")
        assertPage("Library")
        ui.waitForSelected("Favourites")
        assertShelf("Dark, favourite")
        ui.onNodeWithContentDescription("Lost").assertDoesNotExist()
    }

    @Test
    fun aKindOpensItsShelf() {
        show(stocked())
        tap("Anime: 1")
        assertPage("Library")
        assertShelf("Frieren, 2023")
    }

    @Test
    fun aGenreOpensTheTitlesThatHaveIt() {
        show(stocked())
        tap("Crime: 1")
        assertPage("Library")
        assertShelf("Heat, 1995")
        ui.onNode(hasText("Crime")).assertExists()
    }

    @Test
    fun somethingBeingWatchedOpensFromItsRow() {
        show(stocked())
        tap("Frieren, 2023")
        ui.waitForDescription("Edit")
        ui.onNodeWithTag("title-page").assertIsDisplayed()
    }

    @Test
    fun aFavouriteOpensFromTheDeck() {
        show(stocked())
        tap("Dark, favourite")
        ui.waitForDescription("Edit")
        ui.onNodeWithTag("title-page").assertIsDisplayed()
    }

    @Test
    fun recentActivityOpensItsTitle() {
        show(stocked())
        // A real touch: the last rows scroll clear of the bar.
        ui.waitForDescription("Ronin, added today")
        ui.onNodeWithContentDescription("Ronin, added today").performScrollTo().performClick()
        ui.waitForDescription("Edit")
        ui.onNodeWithTag("title-page").assertIsDisplayed()
    }

    @Test
    fun everyKindOfActivityIsNamed() {
        val graph = testGraph(AppMode.Local)
        val (a, b, c) = graph.seed(movie("A", status = Status.WISHLIST), movie("B"), movie("C"))
        kotlinx.coroutines.runBlocking {
            graph.library.setStatus(a.id, Status.WATCHING)
            graph.library.setStatus(a.id, Status.WATCHED)
            graph.library.setStatus(b.id, Status.WISHLIST)
            graph.library.toggleFavorite(c.id)
            graph.library.update(c.id, c.draft.copy(favorite = true, notes = "x"))
        }
        show(graph)
        listOf("C, edited today", "C, added to favourites today", "B, moved to the wishlist today", "A, watched today", "A, started today")
            .forEach { ui.waitForDescription(it) }
    }

    @Test
    fun theStatsCanBeSharedAsAPicture() {
        show(stocked())
        ui.waitForText("Share my stats")
        ui.onNodeWithText("Share my stats").performScrollTo().performClick()
        val app = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        var chooser: Intent? = null
        ui.waitUntil(10_000) {
            chooser = chooser ?: app.nextStartedActivity
            chooser != null
        }
        val started = chooser!!
        assertEquals(Intent.ACTION_CHOOSER, started.action)
        val send = started.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val uri = send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        val picture =
            ui.activity.contentResolver
                .openInputStream(uri)!!
                .use(BitmapFactory::decodeStream)
        assertNotNull(picture)
        assertEquals(1080, picture.width)
    }

    @Test
    fun theScrollIsKeptAcrossProcessDeath() {
        val graph = stocked()
        val restoration = StateRestorationTester(ui)
        restoration.setContent { LumiereApp(graph) }
        ui.waitForDescription("Ronin, added today")
        ui.onNodeWithContentDescription("Ronin, added today").performScrollTo().assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        ui.waitForDescription("Ronin, added today")
        ui.onNodeWithContentDescription("Ronin, added today").assertIsDisplayed()
    }

    @Test
    fun fiveHundredTitlesStillMakeADashboard() {
        val graph = testGraph(AppMode.Local)
        graph.seed(*Array(500) { movie("Title $it").copy(genres = listOf("Drama"), runtime = 60, favorite = it % 5 == 0) })
        show(graph)
        ui.waitForDescription("500 hours watched, 500 titles, 500 added this week")
        ui.onNode(hasContentDescription("Drama: 500")).assertExists()
    }
}
