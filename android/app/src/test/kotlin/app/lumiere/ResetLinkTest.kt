package app.lumiere

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ResetLinkTest {
    @get:Rule(order = 0)
    val lumiere = FakeLumiere()

    @get:Rule(order = 1)
    val ui = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<LumiereApplication>()

    private fun link(token: String) =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://localhost/reset-password#token=$token"), app, MainActivity::class.java)

    private fun password(text: String) = ui.onNode(hasText("New password") and hasSetTextAction()).performTextReplacement(text)

    @Test
    fun theLinkFromTheEmailSetsANewPasswordThenOffersToSignIn() {
        runBlocking { app.graph.prefs.setServer(lumiere.address) }
        Robolectric.buildActivity(MainActivity::class.java, link("t1")).setup()
        ui.waitForText("Set password")
        password("short")
        ui.onNodeWithText("Set password").performClick()
        ui.waitForText("Use at least 8 characters")
        lumiere.instead["POST /auth/password-reset/confirm"] = FakeLumiere.detail(400, "This reset link has expired.")
        password("a new password")
        ui.onNodeWithText("Set password").performClick()
        ui.waitForText("This reset link has expired.")
        lumiere.instead.clear()
        ui.onNodeWithText("Set password").performClick()
        ui.waitForText("Your password is changed. Sign in with it.")
        ui.onNodeWithTag("submit").performClick()
        ui.waitForText("Forgot password?")
        assertEquals(2, lumiere.asked.count { it == "POST /auth/password-reset/confirm" })
    }

    @Test
    fun aLinkOpenedWhileTheAppIsRunningIsTakenToo() {
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup()
        ui.waitForText("Use on this phone")
        screen.newIntent(link("t2"))
        ui.waitForText("Set password")
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForNoText("Set password")
        // Anything else the app is opened with is not a link.
        screen.newIntent(Intent(app, MainActivity::class.java))
        ui.waitForIdle()
        ui.onNodeWithText("Set password").assertDoesNotExist()
    }
}
