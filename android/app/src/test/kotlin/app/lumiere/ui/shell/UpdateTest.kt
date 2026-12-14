package app.lumiere.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import app.lumiere.core.nav.Place
import app.lumiere.core.settings.AppMode
import app.lumiere.core.update.Update
import app.lumiere.data.Installer
import app.lumiere.goTo
import app.lumiere.testGraph
import app.lumiere.ui.LumiereApp
import app.lumiere.waitForHome
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** What the app hands to Android: here it only remembers, and says yes or no. */
private class FakeInstaller(
    var accepts: Boolean = true,
) : Installer {
    val installed = mutableListOf<String>()

    override suspend fun install(apk: File): Boolean {
        installed += apk.readText()
        return accepts
    }
}

private const val APK = "a signed app, as far as this test knows"

@RunWith(RobolectricTestRunner::class)
class UpdateTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private val installer = FakeInstaller()

    // What the APK's address answers with.
    private var apk: () -> MockResponse = { MockResponse.Builder().body(APK).build() }
    private val server =
        MockWebServer().apply {
            dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        if (request.url.encodedPath.endsWith("latest.json")) latest() else apk()
                }
            start()
        }
    private val graph by lazy {
        testGraph(
            mode = AppMode.Local,
            releases = server.url("/releases/").toString(),
            checkUpdates = true,
            installer = installer,
        )
    }

    @After
    fun close() = server.close()

    private fun latest(): MockResponse {
        val sum = MessageDigest.getInstance("SHA-256").digest(APK.toByteArray()).joinToString("") { "%02x".format(it) }
        val url = server.url("/releases/download/v1.0.5/lumiere-1.0.5.apk")
        return MockResponse
            .Builder()
            .body("""{"versionCode":2000000,"versionName":"1.0.5","sha256":"$sum","url":"$url"}""")
            .build()
    }

    private fun open() {
        ui.setContent { LumiereApp(graph) }
        ui.waitForText("Update available")
    }

    private fun ComposeContentTestRule.waitForText(text: String) =
        waitUntil(10_000) {
            ShadowLooper.idleMainLooper()
            onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun button(text: String) = ui.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))

    private fun gone(text: String) = ui.waitUntil(10_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    @Test
    fun aNewerAppDownloadsAndGoesToAndroid() {
        installer.accepts = false
        open()
        ui.onNodeWithText("Version 1.0.5", substring = true).assertExists()
        button("Update").performClick()
        // Android said no (or the person did): it can be tried again.
        ui.waitForText("The update was not installed. Try again.")
        assertEquals(listOf(APK), installer.installed)
        installer.accepts = true
        button("Try again").performClick()
        ui.waitForText("Install the update")
        ui.waitUntil(10_000) { installer.installed.size == 2 }
        button("Install").performClick()
        ui.waitUntil(10_000) { installer.installed.size == 3 }
        button("Later").performClick()
        gone("Install the update")
        assertTrue((graph.updater.state.value as Update.Available).dismissed)
    }

    @Test
    fun laterHidesTheOfferUntilMoreShowsItAgain() {
        open()
        button("Later").performClick()
        gone("Update available")
        ui.waitForHome()
        ui.goTo(Place.More.title)
        ui
            .onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasText("Update to 1.0.5"))
        ui.onNodeWithText("Update to 1.0.5").performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForText("Update available")
    }

    @Test
    fun aDownloadShowsItsProgressAndCanBeCancelled() {
        apk = {
            MockResponse
                .Builder()
                .body("x".repeat(200_000))
                .throttleBody(10_000, 100, TimeUnit.MILLISECONDS)
                .build()
        }
        open()
        button("Update").performClick()
        ui.waitUntil(10_000) {
            ShadowLooper.idleMainLooper()
            (graph.updater.state.value as? Update.Downloading)?.progress != null
        }
        ui.waitForText("Downloading update")
        button("Cancel").performClick()
        gone("Downloading update")
        assertTrue(installer.installed.isEmpty())
    }

    @Test
    fun aDownloadOfUnknownSizeStillShowsItIsBusy() {
        apk = {
            MockResponse
                .Builder()
                .body(APK)
                .headersDelay(5, TimeUnit.SECONDS)
                .build()
        }
        open()
        button("Update").performClick()
        ui.waitForText("Downloading update")
        button("Cancel").performClick()
        gone("Downloading update")
    }
}
