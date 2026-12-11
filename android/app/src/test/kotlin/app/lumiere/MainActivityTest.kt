package app.lumiere

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    @get:Rule
    val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun opensOnTheAppName() {
        ui.onNodeWithText("Lumière").assertIsDisplayed()
    }

    @Test
    fun comesBackAfterRecreation() {
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Lumière").assertIsDisplayed()
    }
}
