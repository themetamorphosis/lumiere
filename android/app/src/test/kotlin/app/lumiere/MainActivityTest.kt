package app.lumiere

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class MainActivityTest {
    @get:Rule
    val ui = createAndroidComposeRule<MainActivity>()

    private fun page(name: String) = ui.onNode(hasText(name) and isHeading())

    private fun recreate() {
        ui.activityRule.scenario.recreate()
        ui.waitForIdle()
    }

    @Test
    fun firstLaunchOffersBothWaysAndSignInSaysItIsNotHereYet() {
        ui.waitForText("Use on this phone")
        ui.onNodeWithText("Lumière").assertIsDisplayed()
        ui.onNodeWithText("Sign in").performClick()
        ui.waitForText("Accounts come in a later update")
        ui.onNodeWithText("Not now").performClick()
        ui.waitForNoText("Accounts come in a later update")
        ui.onNodeWithText("Sign in").performClick()
        ui.onNodeWithText("Start on this phone").performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(hasText("Home") and isHeading()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theChoiceAndThePlaceComeBackAfterTheActivityIsRecreated() {
        ui.waitForText("Use on this phone")
        ui.onNodeWithText("Use on this phone").performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(hasText("Home") and isHeading()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(navTab("Library")).performClick()
        page("Library").assertIsDisplayed()
        recreate()
        page("Library").assertIsDisplayed()
        ui.onNode(chosenTab("Library")).assertIsDisplayed()
    }

    @Test
    fun theThemeChoiceIsKept() {
        ui.waitForText("Use on this phone")
        ui.onNodeWithText("Use on this phone").performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(navTab("More")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(navTab("More")).performClick()
        ui.onNodeWithText("Light").performClick()
        // Turned straight away: the choice is still saved.
        recreate()
        ui.waitForSelected("Light")
    }

    private fun openLibraryOnThisPhone() {
        ui.waitForText("Use on this phone")
        ui.onNodeWithText("Use on this phone").performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(navTab("Library")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(navTab("Library")).performClick()
    }

    @Test
    fun theShelfIsSetTheSameAfterTheActivityIsRecreated() {
        (ui.activity.application as LumiereApplication).graph.seed(movie("Dark", status = Status.WATCHING, type = MediaType.TV))
        openLibraryOnThisPhone()
        ui.waitForText("TV")
        ui.onNodeWithText("TV").performClick()
        ui.onNodeWithText("Watching").performClick()
        ui.waitForDescription("Show as list")
        ui.onNode(hasSetTextAction()).performTextInput("dark")
        ui.onNodeWithContentDescription("Show as list").performClick()
        recreate()
        ui.waitForText("dark")
        ui.onNodeWithText("TV").assertIsSelected()
        ui.onNodeWithText("Watching").assertIsSelected()
        ui.onNodeWithContentDescription("Show as grid").assertIsDisplayed()
    }

    @Test
    fun aHalfTypedTitleIsStillThereAfterTheActivityIsRecreated() {
        openLibraryOnThisPhone()
        ui.waitForDescription("Add")
        ui.onNodeWithContentDescription("Add").performClick()
        val title = hasText("Title") and hasSetTextAction()
        ui.waitUntil(10_000) { ui.onAllNodes(title).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(title).performTextInput("Hea")
        recreate()
        ui.waitUntil(10_000) { ui.onAllNodes(title).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(title).assertTextContains("Hea")
    }

    @Test
    fun anEditInProgressIsStillThereAfterTheActivityIsRecreated() {
        (ui.activity.application as LumiereApplication).graph.seed(movie("Heat"))
        openLibraryOnThisPhone()
        ui.waitForDescription("Heat")
        ui.onNodeWithContentDescription("Heat").performClick()
        val title = hasText("Title") and hasSetTextAction()
        ui.waitUntil(10_000) { ui.onAllNodes(title).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(title).performTextReplacement("Heat 2")
        recreate()
        ui.waitUntil(10_000) { ui.onAllNodes(title).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(title).assertTextContains("Heat 2")
    }
}
