package app.lumiere

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
}
