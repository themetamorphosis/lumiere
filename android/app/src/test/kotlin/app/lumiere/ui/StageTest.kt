package app.lumiere.ui

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import app.lumiere.core.auth.BeamMood
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.common.Beam
import app.lumiere.ui.common.Stage
import app.lumiere.ui.common.StageMoving
import app.lumiere.ui.common.rememberReducedMotion
import app.lumiere.ui.theme.LumiereTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class StageTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private var mood by mutableStateOf(BeamMood.Idle)

    private fun show() {
        ui.setContent {
            LumiereTheme(ThemeMode.Dark) { Stage(mood, still = rememberReducedMotion(), modifier = Modifier.fillMaxSize()) }
        }
        ui.waitForIdle()
    }

    private fun beam() = ui.onNodeWithTag("stage").fetchSemanticsNode().config[Beam]

    private fun moving() = ui.onNodeWithTag("stage").fetchSemanticsNode().config[StageMoving]

    /** Steps the clock frame by frame for [millis], so every moment of an effect is drawn. */
    private fun play(millis: Long) {
        ui.mainClock.autoAdvance = false
        repeat((millis / 16).toInt()) { ui.mainClock.advanceTimeByFrame() }
        ui.mainClock.autoAdvance = true
    }

    @Test
    fun theBeamFlickersOnThenFollowsEveryMood() {
        show()
        assertEquals(true, moving())
        play(1_200)
        BeamMood.entries.forEach {
            mood = it
            play(1_000)
            assertEquals(it, beam())
        }
    }

    @Test
    fun withAnimationsRemovedEverythingHoldsStill() {
        Settings.Global.putFloat(ui.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        show()
        assertEquals(false, moving())
        BeamMood.entries.forEach {
            mood = it
            ui.waitForIdle()
            assertEquals(it, beam())
        }
    }
}
