package app.lumiere.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import app.lumiere.AppGraph
import app.lumiere.FakeLumiere
import app.lumiere.core.api.SERVER_TROUBLE
import app.lumiere.core.settings.AppMode
import app.lumiere.goTo
import app.lumiere.signInTo
import app.lumiere.testGraph
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForText
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ShareLinksTest {
    @get:Rule(order = 0)
    val lumiere = FakeLumiere()

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun open(online: Boolean = true): AppGraph {
        val graph = testGraph(AppMode.Account, online = flowOf(online), server = lumiere.address)
        graph.signInTo(lumiere)
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo("More")
        ui.waitForText("Share links")
        ui.onNodeWithText("Share links").performClick()
        ui.waitForText("New link")
        return graph
    }

    private fun type(
        label: String,
        text: String,
    ) = ui.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextReplacement(text)

    private fun submit() = ui.onNodeWithTag("submit").performScrollTo().performClick()

    private fun chip(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    @Test
    fun sharingIsOnlyUnderMoreWithAnAccountAndStartsEmpty() {
        open()
        ui.waitForText("No share links yet")
    }

    @Test
    fun aLinkIsCheckedMadeListedAndItsFiltersKept() {
        open()
        ui.onNodeWithText("New link").performClick()
        ui.waitForText("Create link")
        type("Handle", "ab")
        submit()
        ui.waitForText("Use 3 to 32 characters")
        type("Handle", "Heat-Fans")
        type("Label", "Films I loved")
        chip("Watched")
        chip("Movies")
        chip("Favourites only")
        submit()
        ui.waitForText("Films I loved")
        // "Films I loved" is also what was typed, so wait for the editor to close and the list to show the link.
        ui.waitForNoText("Create link")
        ui.waitUntil(10_000) {
            ui.onAllNodes(hasText("Watched · Movies · Favourites", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        val made = lumiere.shares.links.single()
        assertEquals("heat-fans", made.getString("slug"))
        assertEquals("watched", made.getJSONArray("statuses").getString(0))
        assertEquals("movie", made.getJSONArray("mediaTypes").getString(0))
        assertTrue(made.getBoolean("favoritesOnly"))
    }

    @Test
    fun aTakenHandleIsSaidOnTheHandle() {
        lumiere.shares.add("heat-fans")
        open()
        ui.onNodeWithText("New link").performClick()
        type("Handle", "heat-fans")
        submit()
        ui.waitForText("That handle is already taken")
    }

    @Test
    fun theLimitIsSaidAboveTheButton() {
        repeat(20) { lumiere.shares.add("link-$it") }
        open()
        ui.onNodeWithText("New link").performClick()
        type("Handle", "one-more")
        submit()
        ui.waitForText("You can have at most 20 share links. Revoke one first.")
    }

    @Test
    fun aLinkIsChangedWithoutLosingItsFilters() {
        lumiere.shares.add("heat-fans", "Heat", listOf("watched"))
        open()
        ui.waitForText("Heat")
        ui.onNodeWithText("Heat").performClick()
        ui.waitForText("Save")
        type("Label", "Heat and more")
        submit()
        ui.waitForText("Heat and more")
        assertEquals(
            "watched",
            lumiere.shares.links
                .single()
                .getJSONArray("statuses")
                .getString(0),
        )
    }

    @Test
    fun aLinkIsCopiedAndHandedToAnotherApp() {
        lumiere.shares.add("heat-fans")
        open()
        ui.waitForText("heat-fans")
        ui.onNodeWithContentDescription("Copy link heat-fans").performClick()
        val clip = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals("https://lumiere.example.com/share/heat-fans", clip?.getItemAt(0)?.text.toString())
        ui.waitForText("Link copied")
        ui.onNodeWithContentDescription("Share link heat-fans").performClick()
        val chooser = shadowOf(ui.activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals("https://lumiere.example.com/share/heat-fans", send.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun aLinkIsRevokedOnlyAfterAsking() {
        lumiere.shares.add("heat-fans")
        open()
        ui.waitForText("heat-fans")
        ui.onNodeWithContentDescription("Revoke heat-fans").performClick()
        ui.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        ui.waitForNoText("Revoke this link?")
        assertEquals(1, lumiere.shares.links.size)
        ui.onNodeWithContentDescription("Revoke heat-fans").performClick()
        ui.onNode(hasText("Revoke") and hasAnyAncestor(isDialog())).performClick()
        ui.waitForText("No share links yet")
        assertTrue(lumiere.shares.links.isEmpty())
    }

    @Test
    fun aLinkRevokedElsewhereDisappearsWithAMessage() {
        lumiere.shares.add("heat-fans")
        open()
        ui.waitForText("heat-fans")
        lumiere.shares.links.clear()
        ui.onNodeWithContentDescription("Revoke heat-fans").performClick()
        ui.onNode(hasText("Revoke") and hasAnyAncestor(isDialog())).performClick()
        ui.waitForText("Share link not found")
    }

    @Test
    fun offlineTheListIsCalmAndNothingCanBeMade() {
        open(online = false)
        ui.onNodeWithText("You're offline").assertExists()
        ui.onNodeWithText("New link").performClick()
        type("Handle", "heat-fans")
        // The phone says offline up front; the request is not even tried.
        submit()
        ui.waitForText("You're offline. Try again when you're connected.")
        assertTrue(lumiere.shares.links.isEmpty())
    }

    @Test
    fun aListThatCannotBeReadSaysWhy() {
        lumiere.instead["GET /share"] = FakeLumiere.detail(500, "boom")
        open()
        ui.waitForText(SERVER_TROUBLE)
    }
}
