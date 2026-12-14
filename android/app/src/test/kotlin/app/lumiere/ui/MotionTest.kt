package app.lumiere.ui

import androidx.activity.BackEventCompat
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
import org.junit.Assert.assertEquals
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
    fun aBackSwipeCanBeGivenUpOrFinished() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Dune", 2021))
        ui.setContent { LumiereApp(graph) }
        ui.goTo("Library")
        ui.waitForDescription("Dune, 2021")
        ui.onNodeWithContentDescription("Dune, 2021").performClick()
        ui.waitForIdle()
        val back = ui.activity.onBackPressedDispatcher

        fun swipe(end: () -> Unit) {
            ui.runOnUiThread {
                back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
                back.dispatchOnBackProgressed(BackEventCompat(100f, 0f, 0.5f, BackEventCompat.EDGE_LEFT))
            }
            // The swipe is under the finger for a while before it ends.
            ui.waitForIdle()
            ui.runOnUiThread(end)
            ui.waitForIdle()
        }
        swipe { back.dispatchOnBackCancelled() }
        ui.onNodeWithTag("title-page").assertExists()
        swipe { back.onBackPressed() }
        ui.onNodeWithTag("title-page").assertDoesNotExist()
    }

    // Where the add screen's top is: a sheet slides, a page stays put and fades.
    private fun top() =
        ui
            .onNodeWithTag("sheet")
            .fetchSemanticsNode()
            .positionInRoot.y

    @Test
    fun aScreenOpenedOverThePlacesFadesInAndOutWithoutSliding() {
        val graph = testGraph(AppMode.Local)
        ui.setContent { LumiereApp(graph) }
        ui.goTo("Library")

        ui.mainClock.autoAdvance = false
        ui.onNodeWithContentDescription("Add").performClick()
        ui.mainClock.advanceTimeBy(FADE_MS / 2L)
        val opening = top()
        ui.mainClock.advanceTimeBy(FADE_MS * 3L)
        assertEquals(top(), opening)

        ui.onNodeWithContentDescription("Close").performClick()
        ui.mainClock.advanceTimeBy(FADE_MS / 2L)
        // Still there, fading where it stands.
        assertEquals(opening, top())
        ui.mainClock.advanceTimeBy(FADE_MS * 3L)
        ui.onNodeWithTag("sheet").assertDoesNotExist()
    }
}
