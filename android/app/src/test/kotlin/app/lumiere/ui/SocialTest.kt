package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import app.lumiere.AppGraph
import app.lumiere.FakeLumiere
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.goTo
import app.lumiere.signInTo
import app.lumiere.testGraph
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForText
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class SocialTest {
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
        ui.goTo("Social")
        return graph
    }

    private fun tab(name: String) = ui.onNode(hasText(name, substring = true) and hasAnyAncestor(hasTestTag("page"))).performClick()

    private fun typeIn(
        label: String,
        text: String,
    ) = ui.onNode(hasText(label) and hasSetTextAction()).performTextReplacement(text)

    private fun click(text: String) = ui.onNodeWithText(text).performClick()

    private fun chatWith(name: String) {
        ui.waitForText(name)
        click(name)
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("chat")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun clicks(path: String) = lumiere.asked.count { it == path }

    @Test
    fun withNoFriendsEachTabSaysWhatWillFillIt() {
        open()
        ui.waitForText("No friends yet")
        tab("Requests")
        ui.waitForText("No requests")
        tab("Chats")
        ui.waitForText("No chats yet")
    }

    @Test
    fun friendsShowByNameWithTheirHandleAndTheirPicture() {
        lumiere.social.befriend("grace")
        lumiere.social.befriend("alan")
        open()
        ui.waitForText("Grace Hopper")
        ui.waitForText("@grace")
        ui.waitForText("@alan")
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("person-picture"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aRequestToYouIsAcceptedAndTheNewFriendIsListed() {
        lumiere.social.asks("alan")
        lumiere.social.asks("grace")
        open()
        ui.waitForText("Requests · 2")
        tab("Requests")
        ui.waitForText("@alan")
        ui.waitForText("@grace")
        ui.onAllNodesWithText("Decline")[0].performClick()
        ui.waitForNoText("@grace")
        click("Accept")
        ui.waitForText("No requests")
        assertEquals(listOf("friends", "none"), listOf(lumiere.social.stateOf("alan"), lumiere.social.stateOf("grace")))
        tab("Friends")
        ui.waitForText("@alan")
    }

    @Test
    fun aRequestToYouCanBeDeclined() {
        lumiere.social.asks("alan")
        open()
        tab("Requests")
        ui.waitForText("@alan")
        click("Decline")
        ui.waitForText("No requests")
        assertEquals("none", lumiere.social.stateOf("alan"))
    }

    @Test
    fun youFindSomeoneAddThemAndTakeTheRequestBack() {
        open()
        click("Find people")
        ui.waitForText("Friends are found by handle. Type at least two letters.")
        typeIn("Handle, like @ada", "g")
        ui.onNodeWithText("Friends are found by handle. Type at least two letters.").assertIsDisplayed()
        typeIn("Handle, like @ada", "@gr")
        ui.waitForText("Grace Hopper")
        click("Add")
        ui.waitForText("Cancel request")
        assertEquals("outgoing", lumiere.social.stateOf("grace"))
        click("Cancel request")
        ui.waitForText("Add")
        assertEquals("none", lumiere.social.stateOf("grace"))
    }

    @Test
    fun aSearchWithNoMatchSaysSo() {
        open()
        click("Find people")
        typeIn("Handle, like @ada", "zz")
        ui.waitForText("No one found")
    }

    @Test
    fun aSearchThatFailsSaysWhy() {
        lumiere.instead["GET /friends/search"] = FakeLumiere.detail(500, "boom")
        open()
        click("Find people")
        typeIn("Handle, like @ada", "gr")
        ui.waitForText("The server had a problem. Try again in a moment.")
    }

    @Test
    fun someoneWhoAskedYouCanBeAcceptedFromTheSearch() {
        lumiere.social.asks("alan")
        open()
        click("Find people")
        typeIn("Handle, like @ada", "al")
        ui.waitForText("Accept")
        click("Accept")
        ui.waitForText("Message")
        assertEquals("friends", lumiere.social.stateOf("alan"))
    }

    @Test
    fun aFriendFoundInTheSearchOpensTheirChat() {
        lumiere.social.befriend("mary")
        open()
        click("Find people")
        typeIn("Handle, like @ada", "ma")
        ui.waitForText("Message")
        click("Message")
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("chat")).fetchSemanticsNodes().isNotEmpty() }
        ui.waitForText("Say hello, or send Mary a title.")
    }

    @Test
    fun aFriendIsRemovedOnlyAfterConfirming() {
        lumiere.social.befriend("alan")
        open()
        ui.waitForText("@alan")
        click("Remove")
        ui.waitForText("Remove @alan?")
        click("Keep")
        ui.waitForNoText("Remove @alan?")
        assertEquals("friends", lumiere.social.stateOf("alan"))
        click("Remove")
        ui.onNode(hasText("Remove") and hasAnyAncestor(isDialog())).performClick()
        ui.waitForText("No friends yet")
        assertEquals("none", lumiere.social.stateOf("alan"))
    }

    @Test
    fun youWriteAndTheMessageAppearsAtTheEnd() {
        lumiere.social.befriend("grace")
        open()
        chatWith("Grace Hopper")
        typeIn("Message", "hi Grace")
        ui.onNodeWithContentDescription("Send").performClick()
        ui.waitUntil(10_000) { lumiere.social.sentTo("grace").isNotEmpty() }
        ui.waitForText("hi Grace")
        assertEquals(
            "hi Grace",
            lumiere.social
                .sentTo("grace")
                .single()
                .getString("body"),
        )
    }

    @Test
    fun anEmptyMessageIsRefusedWithoutAskingTheServer() {
        lumiere.social.befriend("grace")
        open()
        chatWith("Grace Hopper")
        ui.onNodeWithContentDescription("Send").performClick()
        ui.waitForText("Write something or pick a title.")
        assertEquals(emptyList<Any>(), lumiere.social.sentTo("grace"))
    }

    @Test
    fun whatAFriendWritesArrivesByItselfAndIsMarkedRead() {
        lumiere.social.befriend("grace")
        open()
        chatWith("Grace Hopper")
        lumiere.social.says("grace", "hello from Grace")
        ui.waitForText("hello from Grace")
        ui.waitUntil(10_000) { clicks("POST /messages/u2/read") >= 1 }
    }

    @Test
    fun theBarCountsUnreadMessagesAndOpeningTheChatClearsTheCount() {
        lumiere.social.befriend("grace")
        open()
        ui.goTo("Home")
        lumiere.social.says("grace", "ping")
        lumiere.social.says("grace", "pong")
        ui.waitUntil(10_000) {
            ui.onAllNodes(hasText("2") and hasAnyAncestor(hasText("Social"))).fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodes(hasText("2")).fetchSemanticsNodes().isNotEmpty()
        }
        ui.goTo("Social")
        ui.waitForText("Chats · 2")
        tab("Chats")
        ui.waitForText("pong")
        chatWith("Grace Hopper")
        ui.waitForText("ping")
        ui.waitUntil(10_000) { clicks("POST /messages/u2/read") >= 1 }
        ui.waitUntil(10_000) { lumiere.asked.last() != "" && ui.onAllNodes(hasText("2")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun checkingStopsInTheBackgroundAndResumesInFront() {
        lumiere.social.befriend("grace")
        open()
        ui.waitUntil(10_000) { clicks("GET /messages/unread") >= 2 }
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(400)
        val frozen = clicks("GET /messages/unread")
        Thread.sleep(700)
        assertEquals(frozen, clicks("GET /messages/unread"))
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        ui.waitUntil(10_000) { clicks("GET /messages/unread") > frozen }
    }

    @Test
    fun youSendATitleFromYourLibraryAndNoTextIsNeeded() {
        lumiere.social.befriend("grace")
        lumiere.seed("Dune")
        lumiere.seed("Heat")
        val graph = open()
        runBlocking { graph.account.sync() }
        chatWith("Grace Hopper")
        ui.onNodeWithContentDescription("Send a title").performClick()
        ui.waitForText("Dune")
        typeIn("Search your library", "du")
        ui.waitForNoText("Heat")
        click("Dune")
        ui.waitForText("Sending Dune")
        ui.onNodeWithContentDescription("Send").performClick()
        ui.waitForNoText("Sending Dune")
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("sent-title")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(
            "Dune",
            lumiere.social
                .sentTo("grace")
                .single()
                .getJSONObject("attachment")
                .getString("title"),
        )
    }

    @Test
    fun aTitleWaitingToBeSentCanBeTakenBackAndTheLibrarySearchCanFindNothing() {
        lumiere.social.befriend("grace")
        lumiere.seed("Dune")
        val graph = open()
        runBlocking { graph.account.sync() }
        chatWith("Grace Hopper")
        ui.onNodeWithContentDescription("Send a title").performClick()
        typeIn("Search your library", "zzz")
        ui.waitForText("Nothing here")
        typeIn("Search your library", "dune")
        ui.waitForText("Dune")
        click("Dune")
        ui.waitForText("Sending Dune")
        ui.onNode(hasText("Remove") and hasAnyAncestor(hasTestTag("chat"))).performClick()
        ui.waitForNoText("Sending Dune")
    }

    @Test
    fun aTitleAFriendSentIsKeptOnTheWishlistWithOneTap() {
        lumiere.social.befriend("grace")
        lumiere.social.says("grace", null, title = "Dune")
        val graph = open()
        chatWith("Grace Hopper")
        ui.waitForText("Dune")
        click("Add to wishlist")
        ui.waitForText("Added Dune to your wishlist")
        assertTrue(lumiere.titles().contains("Dune"))
        assertEquals(Status.WISHLIST.wire, lumiere.items.single().getString("status"))
        assertEquals(MediaType.MOVIE.wire, lumiere.items.single().getString("mediaType"))
        click("Add to wishlist")
        ui.waitForText("You already have Dune, marked Wishlist")
        runBlocking { graph.account.sync() }
    }

    @Test
    fun aWishlistAddThatCannotBeMadeSaysWhy() {
        lumiere.social.befriend("grace")
        lumiere.social.says("grace", null, title = "Dune")
        open(online = true)
        lumiere.instead["POST /watchlist"] = FakeLumiere.detail(500, "boom")
        chatWith("Grace Hopper")
        ui.waitForText("Dune")
        click("Add to wishlist")
        ui.waitForText("The server had a problem. Try again in a moment.")
    }

    @Test
    fun aLongConversationLoadsEarlierMessagesOnRequest() {
        lumiere.social.befriend("grace")
        lumiere.social.pageSize = 2
        listOf("one", "two", "three").forEach { lumiere.social.says("grace", it) }
        open()
        chatWith("Grace Hopper")
        ui.waitForText("three")
        ui.waitForNoText("one")
        click("Earlier messages")
        ui.waitForText("one")
        ui.waitForNoText("Earlier messages")
    }

    @Test
    fun aFriendYouNoLongerHaveIsA404NotAForbidden() {
        lumiere.social.befriend("grace")
        open()
        lumiere.instead["GET /messages/u2"] = FakeLumiere.detail(404, "Conversation not found")
        chatWith("Grace Hopper")
        ui.waitForText("Conversation not found")
    }

    @Test
    fun theDraftAndTheTitleWaitingSurviveTheScreenTurning() {
        lumiere.social.befriend("grace")
        lumiere.seed("Dune")
        val restore = StateRestorationTester(ui)
        val graph = open(restoring = restore)
        runBlocking { graph.account.sync() }
        chatWith("Grace Hopper")
        typeIn("Message", "see this")
        ui.onNodeWithContentDescription("Send a title").performClick()
        ui.waitForText("Dune")
        click("Dune")
        ui.waitForText("Sending Dune")
        restore.emulateSavedInstanceStateRestore()
        ui.waitForText("Sending Dune")
        ui.waitForText("see this")
    }

    @Test
    fun offlineTheCalmBannerShowsAndNothingIsAsked() {
        open(online = false)
        ui.waitForText("You're offline")
        ui.waitForText("Friends and chats need a connection.")
        assertEquals(0, clicks("GET /friends"))
    }

    @Test
    fun aMessageThatFailsToSendKeepsTheDraftAndSaysWhy() {
        lumiere.social.befriend("grace")
        open()
        chatWith("Grace Hopper")
        lumiere.instead["POST /messages/u2"] = MockResponse(code = 500, body = "{}")
        typeIn("Message", "hello")
        ui.onNodeWithContentDescription("Send").performClick()
        ui.waitForText("The server had a problem. Try again in a moment.")
        ui.onNode(hasText("hello") and hasSetTextAction()).assertIsDisplayed()
    }

    @Test
    fun aDraftAloneSurvivesTheScreenTurning() {
        lumiere.social.befriend("grace")
        val restore = StateRestorationTester(ui)
        open(restoring = restore)
        chatWith("Grace Hopper")
        typeIn("Message", "just words")
        restore.emulateSavedInstanceStateRestore()
        ui.waitForText("just words")
    }
}
