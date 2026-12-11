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
import app.lumiere.AppGraph
import app.lumiere.chosenTab
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.goTo
import app.lumiere.navTab
import app.lumiere.testGraph
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForSelected
import app.lumiere.waitForText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ShellTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun show(graph: AppGraph) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
    }

    private fun page(name: String) = ui.onNode(hasText(name) and isHeading())

    private fun open(name: String) {
        ui.goTo(name)
        page(name).assertIsDisplayed()
        ui.onNode(chosenTab(name)).assertIsDisplayed()
    }

    private fun home() {
        ui.goTo("Home")
        atHome()
    }

    private fun atHome() {
        ui.onNodeWithTag("home").assertIsDisplayed()
        ui.onNode(chosenTab("Home")).assertIsDisplayed()
    }

    /** More opens from its button on Home, and Home stays chosen. */
    private fun more() {
        ui.goTo("More")
        page("More").assertIsDisplayed()
        ui.onNode(chosenTab("Home")).assertIsDisplayed()
    }

    private fun press(description: String) = ui.onNodeWithContentDescription(description).performClick()

    private fun back() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    @Test
    fun everyPlaceInTheBarOpensItsOwnPage() {
        show(testGraph(AppMode.Local))
        atHome()
        ui.waitForText("Your library starts here")
        open("Library")
        ui.waitForText("No watched movies yet")
        open("Discover")
        ui.onNodeWithText("Discover is on its way").assertIsDisplayed()
        open("Wishlist")
        ui.waitForText("No movies on your wishlist")
        home()
        assertEquals(0, ui.onAllNodes(navTab("Social")).fetchSemanticsNodes().size)
        assertEquals(0, ui.onAllNodes(navTab("More")).fetchSemanticsNodes().size)
    }

    @Test
    fun moreOpensFromHomeAndGoesBackToIt() {
        show(testGraph(AppMode.Local))
        more()
        ui.onNodeWithText("Appearance").assertIsDisplayed()
        press("Back")
        atHome()
    }

    @Test
    fun backFromAPlaceGoesHome() {
        show(testGraph(AppMode.Local))
        open("Discover")
        open("Library")
        back()
        atHome()
    }

    @Test
    fun withAnAccountSocialTakesTheWishlistsSeatAndTheWishlistIsUnderMore() {
        show(testGraph(AppMode.Account))
        open("Social")
        ui.onNodeWithText("Friends and chats").assertIsDisplayed()
        assertEquals(0, ui.onAllNodes(navTab("Wishlist")).fetchSemanticsNodes().size)
        home()
        more()
        ui.onNodeWithText("Wishlist").performClick()
        page("Wishlist").assertIsDisplayed()
        // Opened from More, so the page can go back to it.
        press("Back")
        page("More").assertIsDisplayed()
        ui.onNodeWithText("Signed in to a Lumière server").assertIsDisplayed()
    }

    @Test
    fun appearanceChangesAtOnceAndIsSaved() {
        val graph = testGraph(AppMode.Local)
        show(graph)
        more()
        ui.onNodeWithText("Dark").assertIsSelected()
        ui.onNodeWithText("Light").performClick()
        ui.waitForSelected("Light")
        assertEquals(ThemeMode.Light, runBlocking { graph.prefs.theme.first() })
        ui.onNodeWithText("System").performClick()
        ui.waitForSelected("System")
        assertEquals(ThemeMode.System, runBlocking { graph.prefs.theme.first() })
    }

    @Test
    fun choosingAgainAsksFirstThenGoesBackToTheWelcome() {
        val graph = testGraph(AppMode.Local)
        show(graph)
        more()
        ui.onNodeWithText("On this phone").assertIsDisplayed()
        ui.onNodeWithText("Change").performClick()
        ui.waitForText("Choose again?")
        ui.onNodeWithText("Cancel").performClick()
        ui.waitForNoText("Choose again?")
        ui.onNodeWithText("Change").performClick()
        ui.onNodeWithText("Choose again").performClick()
        ui.waitForText("Use on this phone")
        assertNull(runBlocking { graph.prefs.mode.first() })
    }

    @Test
    @Config(qualifiers = "w1000dp-h800dp")
    fun aTabletGetsARail() {
        show(testGraph(AppMode.Local))
        open("Library")
        home()
    }
}
