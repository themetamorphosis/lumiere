package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.FakeLumiere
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class AdminTest {
    @get:Rule(order = 0)
    val lumiere = FakeLumiere()

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun open(
        section: String? = "Overview",
        online: Boolean = true,
        restoring: StateRestorationTester? = null,
    ) {
        lumiere.role = "admin"
        val graph = testGraph(AppMode.Account, online = flowOf(online), server = lumiere.address)
        graph.signInTo(lumiere)
        if (restoring == null) ui.setContent { LumiereApp(graph) } else restoring.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo("More")
        ui.waitForText("Admin")
        ui.onNodeWithText("Admin").performClick()
        ui.waitForText("Overview")
        if (section != "Overview" && section != null) tab(section)
    }

    private fun tab(name: String) = ui.onNode(hasText(name) and hasAnyAncestor(hasTestTag("page"))).performScrollTo().performClick()

    private fun typeIn(
        label: String,
        text: String,
    ) = ui.onNode(hasText(label) and hasSetTextAction() and !hasAnyAncestor(hasTestTag("asking"))).performTextReplacement(text)

    // Pressed by its action, not by a touch: at the foot of a long page the floating bar can sit over a button.
    private fun click(text: String) = ui.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

    private fun inSheet(text: String) = ui.onNode(hasText(text) and hasAnyAncestor(hasTestTag("user-sheet")))

    private fun act(label: String) = inSheet(label).performScrollTo().performClick()

    // The buttons of an asking dialog are tagged: a sheet may be a dialog window too.
    private fun confirm(label: String) =
        ui.onNodeWithTag(if (label == "Cancel") "cancel" else "confirm").performSemanticsAction(SemanticsActions.OnClick)

    private fun asked(call: String) = lumiere.asked.count { it == call }

    private fun person(name: String) {
        ui.waitForText(name)
        ui.onNode(hasText(name) and !hasAnyAncestor(hasTestTag("user-sheet"))).performScrollTo().performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("user-sheet")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aPlainAccountHasNoAdminEntry() {
        val graph = testGraph(AppMode.Account, online = flowOf(true), server = lumiere.address)
        graph.signInTo(lumiere)
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo("More")
        ui.waitForText("Share links")
        assertTrue(ui.onAllNodesWithText("Admin").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theOverviewShowsTheCountsAndTheSignupChartAndRefreshesOnRequest() {
        open()
        ui.waitForText("Total users")
        ui.onNode(hasText("Total users")).assert(hasText("4"))
        ui.onNode(hasText("Admins")).assert(hasText("2"))
        ui.onNode(hasText("Suspended")).assert(hasText("1"))
        ui.onNode(hasText("Titles")).assert(hasText("90"))
        ui.onNodeWithContentDescription("New signups, last 30 days").assertExists()
        ui.waitForText("Drama")
        assertEquals(1, asked("GET /admin/stats"))
        click("Refresh")
        ui.waitUntil(10_000) { asked("GET /admin/stats") == 2 }
    }

    @Test
    fun anAdminWhoWasDemotedIsToldTheyHaveNoAccess() {
        open()
        lumiere.role = "user"
        click("Refresh")
        ui.waitForText("You do not have access to the admin panel.")
    }

    @Test
    fun peopleAreFoundByNameAndFilteredByRoleAndStatus() {
        open("Users")
        ui.waitForText("Bo")
        ui.waitForText("4 people")
        typeIn("Search users", "bo")
        ui.waitForNoText("Cy")
        ui.waitForText("1 person")
        typeIn("Search users", "")
        ui.waitForText("Cy")
        click("Admins")
        ui.waitForNoText("Bo")
        click("Suspended")
        ui.waitForText("No one matches")
        click("Anyone")
        ui.waitForText("Di")
        click("Any status")
        click("Email")
        ui.waitForText("4 people")
    }

    @Test
    fun aLongListIsReadAPageAtATime() {
        (5..30).forEach { lumiere.admin.person("x$it", "p$it@example.com", "Person $it") }
        open("Users")
        ui.waitForText("Load more")
        assertEquals(1, asked("GET /admin/users"))
        click("Load more")
        // Thirty rows are slow to draw on a busy machine.
        ui.waitUntil(60_000) { asked("GET /admin/users") == 2 && ui.onAllNodesWithText("Load more").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aPersonsPageShowsTheirCountsLinksAndLatestTitles() {
        open("Users")
        person("Bo")
        inSheet("bo@example.com").assertExists()
        inSheet("Titles: 3").assertExists()
        inSheet("Favourites: 1").assertExists()
        inSheet("bo-picks").assertExists()
        inSheet("Heat · movie · watched").assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("user-sheet")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun youAreNotOfferedActionsOnYourself() {
        open("Users")
        person("Ada")
        inSheet("This is you. Nobody changes their own role or account from here.").assertExists()
        assertTrue(ui.onAllNodes(hasText("Suspend") and hasAnyAncestor(hasTestTag("user-sheet"))).fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodes(hasText("Delete") and hasAnyAncestor(hasTestTag("user-sheet"))).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun makingSomeoneAdminAsksFirstThenDoesItAndOffersTheOpposite() {
        open("Users")
        person("Bo")
        act("Make admin")
        ui.waitForText("Make this person an admin?")
        ui.waitForText("They will see and can use everything in the admin panel.")
        confirm("Cancel")
        ui.waitForNoText("Make this person an admin?")
        assertEquals(0, asked("PATCH /admin/users/u2"))
        act("Make admin")
        confirm("Make admin")
        ui.waitForText("Role changed")
        inSheet("Remove admin").assertExists()
        assertEquals(
            "admin",
            lumiere.admin.users
                .first { it.getString("id") == "u2" }
                .getString("role"),
        )
    }

    @Test
    fun suspendingAndRestoringEachAskFirst() {
        open("Users")
        person("Bo")
        act("Suspend")
        ui.waitForText("Suspend this account?")
        confirm("Suspend")
        ui.waitForText("Account suspended")
        inSheet("Restore").assertExists()
        act("Restore")
        ui.waitForText("Restore this account?")
        confirm("Restore")
        ui.waitForText("Account restored")
        inSheet("Suspend").assertExists()
    }

    @Test
    fun signingSomeoneOutEverywhereAsksFirst() {
        open("Users")
        person("Bo")
        act("Sign out everywhere")
        ui.waitForText("Sign this person out everywhere?")
        confirm("Sign out everywhere")
        ui.waitForText("Signed out everywhere")
        assertEquals(1, asked("POST /admin/users/u2/revoke-sessions"))
    }

    @Test
    fun theServersRefusalIsShownAsItWasSaid() {
        open("Users")
        lumiere.instead["PATCH /admin/users/u3"] = FakeLumiere.detail(400, "At least one active admin must remain")
        person("Cy")
        act("Remove admin")
        confirm("Remove admin")
        ui.waitForText("At least one active admin must remain")
        inSheet("Remove admin").assertExists()
    }

    @Test
    fun deletingNeedsTheEmailTypedAndRemovesThePerson() {
        open("Users")
        person("Bo")
        act("Delete")
        ui.waitForText("Delete this account?")
        ui.onNodeWithTag("confirm").assertIsNotEnabled()
        ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("asking"))).performTextReplacement("bo@exam")
        ui.onNodeWithTag("confirm").assertIsNotEnabled()
        ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("asking"))).performTextReplacement(" BO@example.com ")
        ui.onNodeWithTag("confirm").assertIsEnabled()
        confirm("Delete")
        ui.waitForText("Account deleted")
        ui.waitForNoText("Bo")
        assertEquals(listOf("u1", "u3", "u4"), lumiere.admin.users.map { it.getString("id") })
    }

    @Test
    fun cancellingADeletionChangesNothing() {
        open("Users")
        person("Bo")
        act("Delete")
        ui.waitForText("Delete this account?")
        confirm("Cancel")
        ui.waitForNoText("Delete this account?")
        assertEquals(0, asked("DELETE /admin/users/u2"))
    }

    @Test
    fun everyonesShareLinksCanBeSearchedAndRevokedAfterAsking() {
        open("Share links")
        ui.waitForText("Bo's picks")
        ui.waitForText("bo-picks · bo@example.com")
        typeIn("Search links", "zzz")
        ui.waitForText("No share links")
        typeIn("Search links", "")
        ui.waitForText("Bo's picks")
        ui.onNodeWithContentDescription("Revoke bo-picks").performClick()
        ui.waitForText("Revoke this link?")
        confirm("Cancel")
        assertEquals(0, asked("DELETE /admin/share-links/l1"))
        ui.onNodeWithContentDescription("Revoke bo-picks").performClick()
        confirm("Revoke")
        ui.waitForText("No share links")
        assertEquals(1, asked("DELETE /admin/share-links/l1"))
    }

    @Test
    fun aLinkTheServerCannotRevokeSaysWhy() {
        open("Share links")
        ui.waitForText("Bo's picks")
        lumiere.instead["DELETE /admin/share-links/l1"] = FakeLumiere.detail(404, "Share link not found")
        ui.onNodeWithContentDescription("Revoke bo-picks").performClick()
        confirm("Revoke")
        ui.waitForText("Share link not found")
    }

    @Test
    fun theMediaCacheIsSearchedFilteredAndEntriesRemovedAfterAsking() {
        open("Media cache")
        ui.waitForText("Heat")
        ui.waitForText("Cowboy Bebop")
        click("Anime")
        ui.waitForNoText("Heat")
        click("All kinds")
        ui.waitForText("Heat")
        typeIn("Search cache", "heat")
        ui.waitForNoText("Cowboy Bebop")
        ui.onNodeWithContentDescription("Remove Heat").performClick()
        ui.waitForText("Remove this entry?")
        confirm("Remove")
        ui.waitForText("No cache entries")
        assertEquals(1, asked("DELETE /admin/media-cache/m1"))
    }

    @Test
    fun flushingTheCacheChoosesWhatToDropAndSaysHowMuchWentOrWhy() {
        open("Media cache")
        ui.waitForText("Heat")
        click("Flush cache")
        ui.waitForText("What should be flushed?")
        ui.onNode(hasText("Everything") and hasAnyAncestor(hasTestTag("flush"))).performClick()
        ui.waitForText("Catalogue lookups, overview numbers and unread counts are all dropped.")
        confirm("Flush")
        ui.waitForText("Dropped 12 keys")
        click("Flush cache")
        ui.onNode(hasText("Catalogue") and hasAnyAncestor(hasTestTag("flush"))).performClick()
        lumiere.instead["POST /admin/cache/flush"] = FakeLumiere.detail(503, "Redis is unavailable")
        confirm("Flush")
        ui.waitForText("Redis is unavailable")
    }

    @Test
    fun theAuditLogReadsAsWhoDidWhatAndIsFilteredByAction() {
        open("Audit log")
        ui.waitForText("Changed a role")
        ui.waitForText("by ada@example.com · email: bo@example.com · from: user · to: admin")
        typeIn("Action", "cache")
        ui.waitForText("Nothing logged")
        typeIn("Action", "")
        ui.waitForText("Changed a role")
    }

    @Test
    fun anActionTakenHereIsRecordedInTheLog() {
        open("Users")
        person("Bo")
        act("Suspend")
        confirm("Suspend")
        ui.waitForText("Account suspended")
        assertTrue(lumiere.admin.log.any { it.getString("action") == "user.suspend" && it.getString("targetId") == "u2" })
    }

    @Test
    fun theSystemPageShowsHowTheServerIsDoing() {
        open("System")
        ui.waitForText("1.4.0")
        ui.waitForText("1d 2h")
        ui.onNode(hasText("Database")).assert(hasText("OK"))
        ui.onNode(hasText("Database version")).assert(hasText("17.2"))
        ui.onNode(hasText("Mail")).assert(hasText("Not set up"))
        ui.onNode(hasText("Catalogue")).assert(hasText("Set up"))
        ui.onNode(hasText("Migrations")).assert(hasText("2"))
        ui.onNode(hasText("Redis")).assert(hasText("OK"))
        ui.onNode(hasText("Job queue")).assert(hasText("1 of 64"))
    }

    @Test
    fun aSystemPageThatCannotBeReadSaysWhy() {
        lumiere.instead["GET /admin/system"] = FakeLumiere.detail(500, "boom")
        open("System")
        ui.waitForText("The server had a problem. Try again in a moment.")
    }

    @Test
    fun aPersonWhoIsGoneByTheTimeTheyAreOpenedIsSaidSo() {
        open("Users")
        ui.waitForText("Bo")
        lumiere.instead["GET /admin/users/u2"] = FakeLumiere.detail(404, "User not found")
        ui.onNodeWithText("Bo").performClick()
        ui.waitForText("User not found")
    }

    @Test
    fun offlineTheCalmBannerShowsAndNothingIsAsked() {
        open(online = false)
        ui.waitForText("You're offline")
        ui.waitForText("Admin figures show when you're back online.")
        assertEquals(0, asked("GET /admin/stats"))
        tab("Users")
        assertEquals(0, asked("GET /admin/users"))
    }

    @Test
    fun theSectionAndWhatWasTypedSurviveTheScreenTurning() {
        val restore = StateRestorationTester(ui)
        open(section = "Users", restoring = restore)
        ui.waitForText("Bo")
        typeIn("Search users", "cy")
        ui.waitForNoText("Bo")
        restore.emulateSavedInstanceStateRestore()
        ui.waitForText("Cy")
        ui.onNode(hasText("cy") and hasSetTextAction()).assertExists()
    }
}
