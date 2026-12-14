package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.AppGraph
import app.lumiere.FakeLumiere
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.WRONG_PASSPHRASE
import app.lumiere.core.backup.isLocked
import app.lumiere.core.settings.AppMode
import app.lumiere.core.telegram.BAD_TOKEN
import app.lumiere.core.telegram.FakeTelegram
import app.lumiere.core.telegram.NEEDS_PASSPHRASE
import app.lumiere.core.telegram.NO_LIBRARY
import app.lumiere.goTo
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.signInTo
import app.lumiere.testGraph
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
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

/** Telegram backup, through the screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class TelegramTest {
    @get:Rule(order = 0)
    val telegram = FakeTelegram()

    @get:Rule(order = 1)
    val lumiere = FakeLumiere()

    @get:Rule(order = 2)
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun graph(mode: AppMode = AppMode.Local) = testGraph(mode, telegram = telegram.base)

    private fun open(graph: AppGraph) {
        ui.setContent { LumiereApp(graph) }
        openPage()
    }

    private fun openPage() {
        ui.waitForHome()
        ui.goTo("More")
        ui.onNodeWithText("Your data").performClick()
        scrollTo("Telegram backup", "page")
    }

    private fun scrollTo(
        text: String,
        within: String,
    ) {
        ui.waitUntil(10_000) {
            runCatching { ui.onNode(hasTestTag(within) and hasScrollToNodeAction()).performScrollToNode(hasText(text)) }.isSuccess
        }
    }

    // Activated rather than touched: a row only just in view can be under the tab bar.
    private fun tap(
        text: String,
        within: String = "page",
    ) {
        scrollTo(text, within)
        val inside = hasText(text) and hasAnyAncestor(hasTestTag(within))
        ui.onNode(inside).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun sheet(text: String) = tap(text, "telegram-sheet")

    private fun restoring(text: String) = tap(text, "telegram-restore-sheet")

    private fun type(
        field: String,
        text: String,
    ) {
        ui.waitForText(field)
        ui.onNode(hasText(field) and hasSetTextAction()).performTextReplacement(text)
    }

    private fun library() = telegram.documents("lumiere-library").last()

    private fun AppGraph.state() = runBlocking { telegram.state() }

    private fun until(done: () -> Boolean) = ui.waitUntil(10_000, done)

    /** Another phone, which has already sent these films. */
    private fun sent(
        vararg films: String,
        passphrase: String? = null,
    ) {
        val other = graph()
        other.seed(*films.map { movie(it) }.toTypedArray())
        runBlocking {
            other.telegramLink.connect(telegram.token)
            if (passphrase != null) other.telegram.setPassphrase(passphrase)
            other.telegramSync.send(manual = true)
        }
    }

    private fun connected(graph: AppGraph) {
        runBlocking { graph.telegramLink.connect(telegram.token) }
    }

    @Test
    fun connectingSendsTheLibrary() {
        val graph = graph()
        graph.seed(movie("Heat"))
        open(graph)
        ui.onNodeWithText("Not connected").assertExists()
        tap("Telegram backup")
        ui.waitForText("Open @BotFather")
        sheet("Open @BotFather")
        type("Bot token", "nonsense")
        sheet("Connect")
        ui.waitForText(BAD_TOKEN)
        telegram.started = false
        type("Bot token", telegram.token)
        sheet("Connect")
        ui.waitForText("Open @my_library_bot")
        sheet("Open @my_library_bot")
        telegram.started = true
        sheet("Connect")
        ui.waitForText("Connected to @my_library_bot")
        until { graph.state()?.sentAt != null }
        ui.waitForText("Last sent: just now.")
        assertEquals("Lumière · 1 title", library().text.substringBeforeLast(" · "))
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForNoText("Send now")
        ui.onNodeWithText("Connected to @my_library_bot").assertExists()
    }

    @Test
    fun whatIsTypedIsNotKeptWithTheScreen() {
        val restored = StateRestorationTester(ui)
        val graph = graph()
        restored.setContent { LumiereApp(graph) }
        openPage()
        tap("Telegram backup")
        type("Bot token", telegram.token)
        restored.emulateSavedInstanceStateRestore()
        // The sheet is still open, its field empty again.
        ui.waitForText("Bot token")
        ui.onNode(hasText("Bot token") and hasSetTextAction()).assert(hasText(""))
    }

    @Test
    fun theOptionsChangeWhatIsSent() {
        val graph = graph()
        graph.seed(movie("Heat"))
        connected(graph)
        open(graph)
        tap("Telegram backup")
        sheet("Send now")
        until { telegram.documents("lumiere-list").isNotEmpty() && graph.state()?.sentAt != null }
        sheet("Daily")
        until { graph.state()?.every == BackupEvery.DAILY }
        sheet("Readable list")
        until { telegram.pinned.size == 1 }
        sheet("Post each change")
        until { graph.state()?.postChanges == true }
        sheet("Lock with a passphrase")
        type("Passphrase", "open sesame")
        sheet("Lock")
        until { isLocked(library().bytes) }
        ui.waitForText("Off while the backup is locked")
        sheet("Lock with a passphrase")
        until { !isLocked(library().bytes) }
        // Changing one's mind before locking locks nothing.
        sheet("Lock with a passphrase")
        type("Passphrase", "never")
        sheet("Lock with a passphrase")
        ui.waitForNoText("Passphrase")
        assertNull(runBlocking { graph.telegram.passphrase() })
    }

    @Test
    fun aShrunkLibraryWaitsForAYes() {
        sent("Heat", "Dune", "Alien")
        val graph = graph()
        connected(graph)
        graph.seed(movie("Ran"))
        open(graph)
        tap("Telegram backup")
        sheet("Send now")
        ui.waitForText("Send anyway")
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForText("Waiting for you: the library here is much smaller")
        tap("Telegram backup")
        sheet("Send anyway")
        until { graph.state()?.held == false }
        ui.waitForNoText("Send anyway")
        assertTrue(library().text.startsWith("Lumière · 1 title"))
    }

    @Test
    fun aRefusalIsShownAndDisconnectingIsAsked() {
        val graph = graph()
        connected(graph)
        telegram.refuse("sendDocument", 403, "Forbidden: bot was blocked by the user")
        open(graph)
        tap("Telegram backup")
        sheet("Send now")
        until { graph.state()?.stopped == true }
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForText("You blocked the bot. Unblock it in Telegram, then tap Send now.")
        tap("Telegram backup")
        sheet("Disconnect")
        ui.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        ui.waitForNoText("Disconnect Telegram?")
        sheet("Disconnect")
        ui.waitForText("Disconnect Telegram?")
        ui.onNode(hasText("Disconnect") and !hasAnyAncestor(hasTestTag("telegram-sheet"))).performClick()
        until { graph.state() == null }
        ui.waitForText("Bot token")
    }

    @Test
    fun anAccountHasTelegramAloneUnderYourData() {
        val graph = testGraph(AppMode.Account, server = lumiere.address, telegram = telegram.base)
        graph.signInTo(lumiere)
        open(graph)
        ui.onNodeWithText("Restore from Telegram").assertDoesNotExist()
        ui.onNodeWithText("Back up everything").assertDoesNotExist()
    }

    @Test
    fun aNewPhoneRestoresFromTheChat() {
        sent("Heat", "Dune")
        val graph = graph()
        open(graph)
        tap("Restore from Telegram")
        type("Bot token", telegram.token)
        restoring("Connect")
        ui.waitForText("Latest · 2 titles")
        restoring("Latest · 2 titles")
        ui.waitForText("This file holds 2 titles.")
        tap("Restore", "restore-sheet")
        ui.waitForText("Restored 2 titles")
        assertEquals(2, runBlocking { graph.phoneTitles() })
    }

    @Test
    fun aLockedBackupAsksForItsPassphrase() {
        sent("Heat", passphrase = "right")
        val graph = graph()
        open(graph)
        tap("Restore from Telegram")
        type("Bot token", telegram.token)
        restoring("Connect")
        ui.waitForText(NEEDS_PASSPHRASE)
        type("Passphrase", "wrong")
        restoring("Connect")
        ui.waitForText(WRONG_PASSPHRASE)
        type("Passphrase", "right")
        restoring("Connect")
        ui.waitForText("Latest · 1 title")
        // A file that will not open says why.
        library().bytes = library().bytes.copyOf(library().bytes.size - 1)
        restoring("Latest · 1 title")
        ui.waitForText(WRONG_PASSPHRASE)
    }

    @Test
    fun aChatWithNoLibrarySaysSo() {
        val graph = graph()
        connected(graph)
        open(graph)
        tap("Restore from Telegram")
        ui.waitForText(NO_LIBRARY)
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForNoText(NO_LIBRARY)
    }
}
