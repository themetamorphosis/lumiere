package app.lumiere

import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.library.SaveResult
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.data.Installer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.util.UUID

/** An address where nothing answers: tests never touch the internet. */
const val NOWHERE = "http://127.0.0.1:1"

/** The app process as tests run it: the same, but with no catalogue to reach. */
class TestApplication : LumiereApplication() {
    override fun createGraph() =
        AppGraph(
            this,
            endpoints = Endpoints(NOWHERE, NOWHERE, NOWHERE, NOWHERE, NOWHERE),
            builtIn = BuiltIn("", ""),
            later = {},
            scheduleBackups = {},
            sessionKey = { TEST_KEY },
            scheduleTelegram = {},
        )
}

/** An app graph with its own settings and library, with the mode and theme already saved. It is online unless told otherwise. */
fun testGraph(
    mode: AppMode? = null,
    theme: ThemeMode? = null,
    online: Flow<Boolean> = flowOf(true),
    web: String = NOWHERE,
    key: String = "",
    /** The Lumière server typed under More. */
    server: String? = null,
    later: () -> Unit = {},
    scheduleBackups: (BackupEvery) -> Unit = {},
    /** How often friends and chats are checked, in milliseconds: quick, so tests need not wait. */
    pollEvery: Long = 150,
    /** Where newer apps are looked for; only an update test asks. */
    releases: String = "$NOWHERE/releases/",
    checkUpdates: Boolean = false,
    installer: Installer = Installer { true },
    telegram: String = NOWHERE,
    scheduleTelegram: () -> Unit = {},
): AppGraph {
    val name = "test-${UUID.randomUUID()}"
    val graph =
        AppGraph(
            ApplicationProvider.getApplicationContext<Context>(),
            name,
            databaseName = "$name.db",
            online = online,
            endpoints = Endpoints(web, web, web, "$web/img/", telegram),
            builtIn = BuiltIn(key, ""),
            later = later,
            scheduleBackups = scheduleBackups,
            sessionKey = { TEST_KEY },
            pollEvery = pollEvery,
            releases = releases,
            checkUpdates = checkUpdates,
            installer = installer,
            scheduleTelegram = scheduleTelegram,
        )
    runBlocking {
        if (server != null) graph.prefs.setServer(server)
        if (mode != null) graph.prefs.setMode(mode)
        if (theme != null) graph.prefs.setTheme(theme)
    }
    return graph
}

/** A place in the bottom tab bar or the tablet rail. */
fun navTab(name: String) = (hasText(name) or hasContentDescription(name)) and isSelectable()

/** A place in the bar or rail that is the chosen one. */
fun chosenTab(name: String) =
    navTab(name) and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Selected, true)

/** Waits for Home: the app has read its settings and is showing its first page. */
fun ComposeContentTestRule.waitForHome() = waitUntil(10_000) { onAllNodes(hasTestTag("home")).fetchSemanticsNodes().isNotEmpty() }

/** Goes to a place from Home: in the bar or rail, or, for More, by its button on Home. */
fun ComposeContentTestRule.goTo(place: String) {
    if (place == "More") onNodeWithContentDescription("More").performClick() else onNode(navTab(place)).performClick()
}

/** Waits for text to appear: settings are read and written off the main thread. */
fun ComposeTestRule.waitForText(text: String) = waitUntil(10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

/** Waits for the control labelled [text] to be the chosen one: choices are saved, then read back. */
fun ComposeContentTestRule.waitForSelected(text: String) =
    waitUntil(10_000) { onAllNodes(hasText(text) and isSelected()).fetchSemanticsNodes().isNotEmpty() }

/** Waits for text to go. */
fun ComposeTestRule.waitForNoText(text: String) = waitUntil(10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

fun movie(
    title: String,
    year: Int? = null,
    status: Status = Status.WATCHED,
    type: MediaType = MediaType.MOVIE,
) = ItemDraft(title, type, status, year = year)

/** Puts titles in the library, in order, so the last is the most recent. */
fun AppGraph.seed(vararg drafts: ItemDraft): List<Item> = runBlocking { drafts.map { (library.add(it) as SaveResult.Saved).item } }

/** Waits for something described as [description] to appear: the library is read off the main thread. */
fun ComposeContentTestRule.waitForDescription(description: String) =
    waitUntil(10_000) { onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty() }

fun ComposeContentTestRule.waitForNoDescription(description: String) =
    waitUntil(10_000) { onAllNodesWithContentDescription(description).fetchSemanticsNodes().isEmpty() }

/** Signs in to [server] (already typed under More) and reads the account's library. */
fun AppGraph.signInTo(server: FakeLumiere) =
    runBlocking {
        session.signIn(server.email, server.password)
        account.sync()
    }

/** Seals the session in tests, which have no Android Keystore. */
val TEST_KEY = javax.crypto.spec.SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
