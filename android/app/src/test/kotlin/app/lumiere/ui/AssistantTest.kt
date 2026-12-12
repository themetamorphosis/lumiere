package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.AppGraph
import app.lumiere.FakeAssistant
import app.lumiere.FakeAssistant.Companion.DONE
import app.lumiere.FakeAssistant.Companion.added
import app.lumiere.FakeAssistant.Companion.library
import app.lumiere.FakeAssistant.Companion.search
import app.lumiere.FakeAssistant.Companion.text
import app.lumiere.FakeLumiere
import app.lumiere.core.settings.AppMode
import app.lumiere.goTo
import app.lumiere.signInTo
import app.lumiere.testGraph
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForText
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class AssistantTest {
    @get:Rule(order = 0)
    val lumiere = FakeLumiere()

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun open(
        online: Boolean = true,
        restoring: StateRestorationTester? = null,
    ): AppGraph {
        val graph = testGraph(AppMode.Account, online = flowOf(online), server = lumiere.address)
        graph.signInTo(lumiere)
        if (restoring == null) ui.setContent { LumiereApp(graph) } else restoring.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo("More")
        ui.waitForText("Assistant")
        ui.onNodeWithText("Assistant").performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("assistant")).fetchSemanticsNodes().isNotEmpty() }
        return graph
    }

    private fun type(text: String) = ui.onNode(hasText("Message") and hasSetTextAction()).performTextReplacement(text)

    private fun send() = ui.onNodeWithContentDescription("Send").performClick()

    private fun ask(text: String) {
        type(text)
        send()
    }

    @Test
    fun anAnswerStreamsInWithItsToolCardsAndAnAddButton() {
        lumiere.assistant.answers +=
            listOf(listOf(library(12), search("Dune", "Arrival"), text("Try "), text("these."), DONE))
        open()
        ui.waitForText("Ask about a title, or what to watch next")
        ask("What next?")
        ui.waitForText("Try these.")
        ui.onNodeWithText("What next?").assertIsDisplayed()
        ui.onNodeWithText("Read your library · 12 titles").assertIsDisplayed()
        ui.onNodeWithText("Dune").assertIsDisplayed()
        assertEquals(listOf(listOf("What next?")), lumiere.assistant.questions)

        ui.onNodeWithContentDescription("Add Dune").performClick()
        ui.waitForText("Added Dune to your wishlist")
        assertEquals(listOf("Dune"), lumiere.titles())
        ui.onNodeWithContentDescription("Add Dune").performClick()
        ui.waitForText("You already have Dune, marked Wishlist")
    }

    @Test
    fun aTitleTheAssistantAddedShowsInTheLibrary() {
        lumiere.assistant.answers +=
            listOf(listOf(added("Arrival"), added("Arrival", "Item already exists in your watchlist"), text("Done."), DONE))
        lumiere.seed("Arrival")
        open()
        ask("Add Arrival")
        ui.waitForText("Done.")
        ui.onNodeWithText("Added Arrival to your library").assertIsDisplayed()
        ui.onNodeWithText("Could not add Arrival: Item already exists in your watchlist").assertIsDisplayed()
        ui.waitUntil(10_000) { lumiere.asked.count { it == "GET /watchlist" } >= 2 }
    }

    @Test
    fun aToolItDoesNotKnowOnlySpeaksWhenItFailed() {
        val unknown = """{"type":"tool","id":"x","name":"rate","result":{"error":"Unknown tool: rate"}}"""
        val quiet = """{"type":"tool","id":"y","name":"rate","result":{}}"""
        val failedSearch = """{"type":"tool","id":"z","name":"searchMedia","result":{"results":[],"error":"Failed to search media."}}"""
        lumiere.assistant.answers += listOf(listOf(unknown, quiet, failedSearch, text("Hm."), DONE))
        open()
        ask("x")
        ui.waitForText("Hm.")
        ui.onNodeWithText("Unknown tool: rate").assertIsDisplayed()
        ui.onNodeWithText("Failed to search media.").assertIsDisplayed()
    }

    @Test
    fun aStreamCutShortOffersRetryAndRetryAsksAgain() {
        lumiere.assistant.answers += listOf(listOf(text("Half an ans")), listOf(text("The whole answer."), DONE))
        open()
        ask("hello")
        ui.waitForText("The answer was cut off.")
        ui.onNodeWithText("Half an ans").assertIsDisplayed()
        ui.onNodeWithText("Retry").performClick()
        ui.waitForText("The whole answer.")
        ui.waitForNoText("The answer was cut off.")
        assertEquals(listOf(listOf("hello"), listOf("hello")), lumiere.assistant.questions)
        assertTrue(ui.onAllNodesWithText("Half an ans").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theServersRefusalIsShownWithRetry() {
        lumiere.assistant.refuse = FakeLumiere.detail(429, "Too many requests. Try again in a minute.")
        open()
        ask("hello")
        ui.waitForText("Too many requests. Try again in a minute.")
        lumiere.assistant.refuse = null
        ui.onNodeWithText("Retry").performClick()
        ui.waitForText("Sure.")
    }

    @Test
    fun anErrorEventIsShownInTheServersWords() {
        lumiere.assistant.answers += listOf(listOf("""{"type":"error","message":"The AI provider returned 502."}"""))
        open()
        ask("hello")
        ui.waitForText("The AI provider returned 502.")
    }

    @Test
    fun aQuestionTheServerWouldRefuseIsKeptInTheBoxWithTheReason() {
        open()
        ask("   ")
        ui.waitForText("Write a question first.")
        assertTrue(lumiere.assistant.questions.isEmpty())
    }

    @Test
    fun aSuggestionIsAskedWithOneTap() {
        open()
        ui.onNodeWithText("Recommend something from my library").performClick()
        ui.waitForText("Sure.")
        assertEquals(listOf(listOf("Recommend something from my library")), lumiere.assistant.questions)
    }

    @Test
    fun newChatStartsOver() {
        open()
        ask("hello")
        ui.waitForText("Sure.")
        ui.onNodeWithText("New chat").performClick()
        ui.waitForText("Ask about a title, or what to watch next")
        assertTrue(ui.onAllNodesWithText("Sure.").fetchSemanticsNodes().isEmpty())
        ask("again")
        ui.waitForText("Sure.")
        assertEquals(listOf("again"), lumiere.assistant.questions.last())
    }

    @Test
    fun aServerWithoutAnAssistantSaysSo() {
        lumiere.assistant.enabled = false
        open()
        ui.waitForText("The assistant isn't set up")
        assertTrue(ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun offlineItSaysSo() {
        open(online = false)
        ui.waitForText("Questions need a connection.")
    }

    @Test
    fun theConversationAndTheDraftSurviveTheScreenTurning() {
        val restoring = StateRestorationTester(ui)
        open(restoring = restoring)
        ask("hello")
        ui.waitForText("Sure.")
        type("half a thought")
        restoring.emulateSavedInstanceStateRestore()
        ui.waitForText("Sure.")
        ui.onNodeWithText("half a thought").assertIsDisplayed()
    }
}
