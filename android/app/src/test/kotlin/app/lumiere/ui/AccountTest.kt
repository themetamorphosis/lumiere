package app.lumiere.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.AppGraph
import app.lumiere.FakeLumiere
import app.lumiere.FakePicker
import app.lumiere.NOWHERE
import app.lumiere.core.api.SESSION_ENDED
import app.lumiere.core.backup.movedText
import app.lumiere.core.library.ACCOUNT_OFFLINE
import app.lumiere.core.library.Library
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.library.MoveCounts
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.fakeDocuments
import app.lumiere.goTo
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.signInTo
import app.lumiere.testGraph
import app.lumiere.waitForDescription
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class AccountTest {
    @get:Rule(order = 0)
    val lumiere = FakeLumiere()

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<ComponentActivity>()

    private val picker = FakePicker()
    private val documents = fakeDocuments()

    private fun show(graph: AppGraph) = ui.setContent { picker.Around { LumiereApp(graph) } }

    private fun AppGraph.mode() = runBlocking { prefs.mode.first() }

    private fun AppGraph.accountTitles() = account.titles()

    private fun AppGraph.onThePhone() = library.titles()

    // Every title in a library, by name.
    private fun Library.titles() =
        runBlocking {
            MediaType.entries
                .flatMap { type ->
                    Status.entries.flatMap { shelf(LibraryQuery(type, it), 100).items }
                }.map { it.title }
                .sorted()
        }

    private fun field(label: String) = ui.onNode(hasText(label) and hasSetTextAction())

    private fun type(
        label: String,
        text: String,
    ) = field(label).performScrollTo().performTextReplacement(text)

    private fun submit() = ui.onNodeWithTag("submit").performScrollTo().performClick()

    private fun inDialog(text: String) = ui.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun waitFor(matcher: SemanticsMatcher) = ui.waitUntil(10_000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForMode(mode: AppMode?) = ui.waitUntil(10_000) { graph?.mode() == mode }

    private var graph: AppGraph? = null

    private fun signedIn(): AppGraph {
        val graph = testGraph(AppMode.Account, server = lumiere.address)
        graph.signInTo(lumiere)
        this.graph = graph
        show(graph)
        ui.waitForHome()
        return graph
    }

    private fun accountSettings() {
        ui.goTo("More")
        ui.waitForText("Your account")
    }

    /** Fills the sign-in form, already open, with the account's own details. */
    private fun signInWith(password: String) {
        ui.waitForText("Forgot password?")
        type("Email", lumiere.email)
        type("Password", password)
        submit()
    }

    @Test
    fun signingInFromTheWelcomeChecksTheFormThenOpensTheAccountsLibrary() {
        lumiere.seed("Heat")
        val graph = testGraph(server = lumiere.address).also { graph = it }
        show(graph)
        ui.waitForText("Use on this phone")
        ui.onNodeWithText("Sign in").performClick()
        ui.waitForText("Forgot password?")
        // The server typed under More is already there.
        ui.waitForText(lumiere.address)
        type("Server", "")
        submit()
        ui.waitForText("Enter your email address")
        ui.onNodeWithText("Enter your password").assertExists()
        ui.onNodeWithText("Enter the server's address, such as https://example.com/api/v1").assertExists()
        type("Server", lumiere.address)
        signInWith("wrong password")
        ui.waitForText("Incorrect email or password")
        type("Password", lumiere.password)
        submit()
        waitForMode(AppMode.Account)
        ui.waitForHome()
        assertEquals(listOf("Heat"), graph.accountTitles())
        assertEquals(lumiere.address, runBlocking { graph.prefs.server.first() })
    }

    @Test
    fun titlesOnThePhoneCanMoveToTheNewAccount() {
        lumiere.seed("Heat")
        val graph = testGraph(AppMode.Local, server = lumiere.address).also { graph = it }
        graph.seed(movie("Heat"), movie("Ronin", 1998))
        show(graph)
        ui.waitForHome()
        ui.goTo("More")
        ui.waitForText("On this phone")
        ui.onNodeWithText("Sign in").performClick()
        signInWith(lumiere.password)
        ui.waitForText(
            "You have 2 titles on this phone. Move them to your account? " +
                "They stay on the phone too, and any already in your account are left as they are.",
        )
        ui.onNodeWithText("Move them").performClick()
        val moved = "Moved to your account: ${movedText(MoveCounts(imported = 1, duplicate = 1, unconfirmed = 0))}"
        ui.waitUntil(10_000) { ui.onAllNodes(hasText(moved) and hasAnyAncestor(hasTestTag("account"))).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("Heat", "Ronin"), lumiere.titles())
        ui.onNodeWithText("Done").performClick()
        waitForMode(AppMode.Account)
        ui.waitUntil(10_000) { graph.accountTitles().size == 2 }
        // Still on the phone, for whenever it is used without the account.
        assertEquals(listOf("Heat", "Ronin"), graph.onThePhone())
    }

    @Test
    fun theTitlesCanStayOnThePhoneAlone() {
        val graph = testGraph(server = lumiere.address).also { graph = it }
        graph.seed(movie("Ronin"))
        show(graph)
        ui.waitForText("Use on this phone")
        ui.onNodeWithText("Sign in").performClick()
        signInWith(lumiere.password)
        ui.waitForText("Not now")
        ui.onNodeWithText("Not now").performClick()
        waitForMode(AppMode.Account)
        assertEquals(emptyList<String>(), lumiere.titles())
    }

    @Test
    fun creatingAnAccountTakesTheServersWordOnTheFields() {
        val graph = testGraph(server = lumiere.address).also { graph = it }
        show(graph)
        ui.waitForText("Use on this phone")
        ui.onNodeWithText("Sign in").performClick()
        ui.waitForText("Create account")
        ui.onNodeWithText("Create account").performClick()
        ui.waitForText("Name (optional)")
        type("Email", "grace@example.com")
        type("Password", "short")
        type("Name (optional)", "Grace")
        submit()
        ui.waitForText("Use at least 8 characters")
        type("Password", "long enough now")
        lumiere.instead["POST /auth/register"] =
            mockwebserver3.MockResponse(
                code = 422,
                body = """{"detail":[{"loc":["body","email"],"msg":"That address can't get email."}]}""",
            )
        submit()
        ui.waitForText("That address can't get email.")
        lumiere.instead.clear()
        submit()
        waitForMode(AppMode.Account)
        assertEquals("Grace", lumiere.name)
    }

    @Test
    fun aForgottenPasswordSendsALinkAndLeadsBack() {
        val graph = testGraph(server = lumiere.address).also { graph = it }
        show(graph)
        ui.waitForText("Use on this phone")
        ui.onNodeWithText("Sign in").performClick()
        ui.waitForText("Forgot password?")
        ui.onNodeWithText("Forgot password?").performClick()
        ui.waitForText("Send link")
        type("Email", lumiere.email)
        submit()
        ui.waitForText("If an account uses that address, a link to choose a new password is on its way. Open it on this phone.")
        assertEquals("POST /auth/password-reset/request", lumiere.asked.last())
        ui.onNodeWithText("Back to sign in").performClick()
        ui.waitForText("Forgot password?")
        assertNull(graph.mode())
    }

    @Test
    fun theAccountShowsWhoIsSignedInAndWhere() {
        signedIn()
        accountSettings()
        ui.onNodeWithText("Ada").assertExists()
        ui.onNodeWithText(lumiere.email).assertExists()
        ui.waitForText("Signed in to ${java.net.URI(lumiere.address).host}")
        // Your data is the phone's; the wishlist has no room in the bar.
        ui.onNodeWithText("Your data").assertDoesNotExist()
        ui.onNodeWithText("Wishlist").assertExists()
    }

    @Test
    fun signingOutAsksFirstThenTakesTheCopyOffThePhone() {
        lumiere.seed("Heat")
        val graph = signedIn()
        accountSettings()
        ui.onNodeWithText("Sign out").performScrollTo().performClick()
        ui.waitForText("Sign out?")
        inDialog("Cancel").performClick()
        ui.waitForNoText("Sign out?")
        ui.onNodeWithText("Sign out").performScrollTo().performClick()
        inDialog("Sign out").performClick()
        ui.waitForText("Use on this phone")
        assertNull(graph.mode())
        assertEquals(emptyList<String>(), graph.accountTitles())
        assertNull(graph.session.account.value)
        assertEquals("POST /auth/logout", lumiere.asked.last { !it.startsWith("GET /messages") && it != "GET /friends" })
    }

    @Test
    fun theLibraryCanComeToThePhoneOnTheWayOut() {
        lumiere.seed("Heat")
        lumiere.seed("Ronin")
        val graph = signedIn()
        graph.seed(movie("Heat"))
        accountSettings()
        ui.onNodeWithText("Change").performScrollTo().performClick()
        ui.waitForText("Use on this phone instead?")
        inDialog("Copy and sign out").performClick()
        ui.waitForText("Copied 1 title to this phone")
        waitForMode(AppMode.Local)
        assertEquals(listOf("Heat", "Ronin"), graph.onThePhone())
        assertNull(graph.session.account.value)
    }

    @Test
    fun aSessionTheServerEndedGoesBackToTheWelcomeAndSaysWhy() {
        val graph = signedIn()
        lumiere.revoke()
        runBlocking { graph.account.sync() }
        ui.waitForText(SESSION_ENDED)
        ui.waitForText("Use on this phone")
        assertNull(graph.mode())
    }

    @Test
    fun theProfileChecksTheHandleAndSavesIt() {
        signedIn()
        accountSettings()
        ui.onNodeWithText("Ada").performClick()
        ui.waitForText("Signed in as ${lumiere.email}. Friends find you by your handle.")
        type("Handle", "x")
        ui.onNodeWithText("Save").performScrollTo().performClick()
        ui.waitForText("Use 3 to 30 characters")
        type("Handle", "taken")
        ui.onNodeWithText("Save").performScrollTo().performClick()
        ui.waitForText("That handle is taken.")
        lumiere.instead["PATCH /auth/me"] = FakeLumiere.detail(503, "Down for maintenance")
        type("Handle", "ada_l")
        ui.onNodeWithText("Save").performScrollTo().performClick()
        ui.waitForText("Down for maintenance")
        lumiere.instead.clear()
        ui.onNodeWithText("Save").performScrollTo().performClick()
        ui.waitForNoText("Profile")
        assertEquals("ada_l", lumiere.handle)
        ui.waitForText("@ada_l")
    }

    @Test
    fun aNewPhotoGoesUpAsSoonAsItIsChosen() {
        signedIn()
        accountSettings()
        ui.onNodeWithText("Ada").performClick()
        ui.waitForText("Change photo")
        // Backing out of the picker changes nothing.
        ui.onNodeWithText("Change photo").performClick()
        assertEquals(0, lumiere.asked.count { it == "POST /upload" })
        val photo = documents.document("me.png")
        File(documents.folder, "me.png").outputStream().use {
            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        picker.next = photo
        lumiere.instead["POST /upload"] = FakeLumiere.detail(413, "That picture is too big.")
        ui.onNodeWithText("Change photo").performClick()
        ui.waitForText("That picture is too big.")
        lumiere.instead.clear()
        ui.onNodeWithText("Change photo").performClick()
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("avatar")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("/uploads/avatars/u1.png", lumiere.image)
    }

    @Test
    fun changesThatNeedTheServerSayWhyNotWhileItCannotBeReached() {
        lumiere.seed("Heat")
        val graph = signedIn()
        runBlocking { graph.prefs.setServer(NOWHERE) }
        ui.goTo("Library")
        ui.waitForDescription("Heat")
        ui.onNodeWithContentDescription("Heat").performClick()
        ui.waitForDescription("Add to favourites")
        ui.onNodeWithContentDescription("Add to favourites").performClick()
        ui.waitForText(ACCOUNT_OFFLINE)
        ui.onNodeWithText("Watching").performScrollTo().performClick()
        ui.waitForText(ACCOUNT_OFFLINE)
        ui.onNodeWithContentDescription("Edit").performClick()
        ui.waitForText("Edit title")
        ui.onNode(hasText("Save changes") and hasAnyAncestor(hasTestTag("sheet"))).performScrollTo().performClick()
        waitFor(hasText(ACCOUNT_OFFLINE) and hasAnyAncestor(hasTestTag("sheet")))
        assertEquals("watched", lumiere.items.single().getString("status"))
    }
}
