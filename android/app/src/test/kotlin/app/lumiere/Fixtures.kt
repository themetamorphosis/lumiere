package app.lumiere

import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.util.UUID

/** An app graph with its own settings and library, with the mode and theme already saved. It is online unless told otherwise. */
fun testGraph(
    mode: AppMode? = null,
    theme: ThemeMode? = null,
    online: Flow<Boolean> = flowOf(true),
): AppGraph {
    val name = "test-${UUID.randomUUID()}"
    val graph = AppGraph(ApplicationProvider.getApplicationContext<Context>(), name, databaseName = "$name.db", online = online)
    runBlocking {
        if (mode != null) graph.prefs.setMode(mode)
        if (theme != null) graph.prefs.setTheme(theme)
    }
    return graph
}

/** A place in the bottom pill bar or the tablet rail: the chosen one shows its name, the others only describe it. */
fun navTab(name: String) = (hasText(name) or hasContentDescription(name)) and isSelectable()

/** A place in the bar or rail that is the chosen one. */
fun chosenTab(name: String) =
    navTab(name) and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Selected, true)

/** Waits for text to appear: settings are read and written off the main thread. */
fun ComposeContentTestRule.waitForText(text: String) = waitUntil(10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

/** Waits for the control labelled [text] to be the chosen one: choices are saved, then read back. */
fun ComposeContentTestRule.waitForSelected(text: String) =
    waitUntil(10_000) { onAllNodes(hasText(text) and isSelected()).fetchSemanticsNodes().isNotEmpty() }

/** Waits for text to go. */
fun ComposeContentTestRule.waitForNoText(text: String) = waitUntil(10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
