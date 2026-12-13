package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.goTo
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.testGraph
import app.lumiere.ui.common.FADE_MS
import app.lumiere.ui.common.Loaded
import app.lumiere.ui.theme.LumiereTheme
import app.lumiere.waitForDescription
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MotionTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun whatWasWaitedForFadesInOverTheLoadingIndicator() {
        var value by mutableStateOf<String?>(null)
        ui.mainClock.autoAdvance = false
        ui.setContent { LumiereTheme(ThemeMode.Dark) { Loaded(value) { Text(it) } } }
        ui.onNodeWithContentDescription("Loading").assertExists()

        value = "Dune"
        ui.mainClock.advanceTimeBy(FADE_MS / 2L)
        // Half way: the indicator is still leaving while the title arrives.
        ui.onNodeWithContentDescription("Loading").assertExists()
        ui.onNodeWithText("Dune").assertExists()

        ui.mainClock.advanceTimeBy(FADE_MS * 2L)
        ui.onNodeWithContentDescription("Loading").assertDoesNotExist()
        ui.onNodeWithText("Dune").assertExists()
    }

    @Test
    fun goingBackFromATitlesPageFadesItAway() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Dune", 2021))
        ui.setContent { LumiereApp(graph) }
        ui.goTo("Library")
        ui.waitForDescription("Dune, 2021")
        ui.onNodeWithContentDescription("Dune, 2021").performClick()
        ui.waitForIdle()

        ui.mainClock.autoAdvance = false
        ui.onNodeWithContentDescription("Back").performClick()
        ui.mainClock.advanceTimeBy(FADE_MS / 2L)
        ui.onNodeWithTag("title-page").assertExists()
        ui.mainClock.advanceTimeBy(FADE_MS * 2L)
        ui.onNodeWithTag("title-page").assertDoesNotExist()
    }

    @Test
    fun aSheetsCloseButtonSlidesItAway() {
        val graph = testGraph(AppMode.Local)
        ui.setContent { LumiereApp(graph) }
        ui.goTo("Library")
        ui.onNodeWithContentDescription("Add").performClick()
        ui.waitForIdle()

        ui.mainClock.autoAdvance = false
        ui.onNodeWithContentDescription("Close").performClick()
        ui.mainClock.advanceTimeBy(48)
        // Still on screen, on its way down.
        ui.onNodeWithTag("sheet").assertExists()
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        ui.onNodeWithTag("sheet").assertDoesNotExist()
    }
}
