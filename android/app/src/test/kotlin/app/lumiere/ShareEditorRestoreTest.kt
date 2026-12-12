package app.lumiere

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.core.settings.AppMode
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ShareEditorRestoreTest {
    @get:Rule(order = 0)
    val lumiere = FakeLumiere()

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun anOpenEditorAndWhatIsTypedInItComeBackWhenTheScreenTurns() {
        val graph = (ui.activity.application as LumiereApplication).graph
        runBlocking {
            graph.prefs.setServer(lumiere.address)
            graph.prefs.setMode(AppMode.Account)
        }
        graph.signInTo(lumiere)
        ui.waitForHome()
        ui.goTo("More")
        ui.waitForText("Share links")
        ui.onNodeWithText("Share links").performClick()
        ui.waitForText("New link")
        ui.onNodeWithText("New link").performClick()
        ui.onNode(hasText("Handle") and hasSetTextAction()).performScrollTo().performTextReplacement("kept-handle")
        ui.onNodeWithText("Anime").performScrollTo().performClick()
        ui.activityRule.scenario.recreate()
        ui.waitForText("Create link")
        ui.onNode(hasText("kept-handle")).assertExists()
        ui.onNodeWithText("Shows: Anime. Nothing chosen on a row means all of it. Notes are never shown.").assertExists()
    }

    @Test
    fun theLinksPageComesBackWithNoEditorOpen() {
        val graph = (ui.activity.application as LumiereApplication).graph
        runBlocking {
            graph.prefs.setServer(lumiere.address)
            graph.prefs.setMode(AppMode.Account)
        }
        graph.signInTo(lumiere)
        ui.waitForHome()
        ui.goTo("More")
        ui.waitForText("Share links")
        ui.onNodeWithText("Share links").performClick()
        ui.waitForText("New link")
        ui.activityRule.scenario.recreate()
        ui.waitForText("New link")
        ui.onNodeWithText("Create link").assertDoesNotExist()
    }
}
