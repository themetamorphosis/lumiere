package app.lumiere

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import app.lumiere.core.backup.BackupKind
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.core.telegram.FakeTelegram
import app.lumiere.ui.LumiereApp
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.PosterCard
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.RoundButton
import app.lumiere.ui.common.Segments
import app.lumiere.ui.seedShow
import app.lumiere.ui.theme.LumiereTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders each screen, light and dark, into build/screens/ for a person to look
 * at (nothing is compared yet).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule(order = 0)
    val web = FakeCatalogue()

    @get:Rule(order = 1)
    val ui = createComposeRule()

    @get:Rule(order = 2)
    val lumiere = FakeLumiere()

    @get:Rule(order = 3)
    val telegram = FakeTelegram()

    @Test
    fun episodesDark() = episodes("episodes-dark", ThemeMode.Dark)

    @Test
    fun episodesLight() = episodes("episodes-light", ThemeMode.Light)

    @Test
    fun progressCardDark() = progressCard("progress-card-dark", ThemeMode.Dark)

    @Test
    fun progressCardLight() = progressCard("progress-card-light", ThemeMode.Light)

    @Test
    fun continueNextDark() = continueNext("continue-next-dark", ThemeMode.Dark)

    @Test
    fun continueNextLight() = continueNext("continue-next-light", ThemeMode.Light)

    // A show one episode in.
    private fun watchingShow(
        theme: ThemeMode,
        status: Status = Status.WATCHING,
    ): AppGraph {
        val graph = testGraph(AppMode.Local, theme)
        val show = graph.seedShow(status = status)
        runBlocking { graph.library.tick(show.id, EpisodeRef(1, 1)) }
        return graph
    }

    private fun episodes(
        name: String,
        theme: ThemeMode,
    ) {
        open(watchingShow(theme, Status.WATCHED), "Library")
        ui.onNodeWithText("TV").performClick()
        press("Dark, S1 · E1")
        ui.waitForText("1 of 3 episodes")
        ui.onNode(hasTestTag("title-page")).performScrollToNode(hasContentDescription("S1 · E2, The Shore, not watched"))
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    private fun progressCard(
        name: String,
        theme: ThemeMode,
    ) {
        open(watchingShow(theme, Status.WATCHED), "Library")
        ui.onNodeWithText("TV").performClick()
        ui.waitForDescription("Dark, S1 · E1")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    private fun continueNext(
        name: String,
        theme: ThemeMode,
    ) {
        ui.setContent { LumiereApp(watchingShow(theme)) }
        ui.waitForText("Next: S1 · E2, The Shore")
        ui.onNodeWithText("Continue watching").performScrollTo()
        ui.onRoot().performTouchInput { swipeUp(centerY, centerY * 0.55f) }
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    private fun browsing(theme: ThemeMode) = testGraph(AppMode.Local, theme, web = web.base, key = "k")

    @Test
    fun discoverDark() = discover("discover-dark", ThemeMode.Dark)

    @Test
    fun discoverLight() = discover("discover-light", ThemeMode.Light)

    @Test
    fun discoverNoKeyDark() {
        open(testGraph(AppMode.Local), "Discover")
        ui.waitForText("Nothing to browse yet")
        ui.mainClock.advanceTimeBy(2_000)
        shoot("discover-no-key-dark")
    }

    @Test
    fun catalogueSheetDark() {
        open(browsing(ThemeMode.Dark), "Discover")
        ui.waitForDescription("Heat, 1995")
        ui.onAllNodes(hasContentDescription("Heat, 1995")).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForText("Directed by Michael Mann")
        ui.mainClock.advanceTimeBy(2_000)
        shoot("catalogue-sheet-dark", ui.onNode(hasTestTag("catalogue-sheet")))
    }

    @Test
    fun searchWhileAddingLight() {
        open(browsing(ThemeMode.Light), "Library")
        press("Add")
        val field = hasText("Title") and hasSetTextAction()
        ui.waitUntil(10_000) { ui.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(field).performTextInput("hea")
        ui.waitForText("Heat · 1995")
        ui.mainClock.advanceTimeBy(2_000)
        shoot("sheet-search-light", ui.onNode(hasTestTag("sheet")))
    }

    @Test
    fun dataDark() = data("data-dark", ThemeMode.Dark)

    @Test
    fun dataLight() = data("data-light", ThemeMode.Light)

    private fun data(
        name: String,
        theme: ThemeMode,
    ) {
        openData(stocked(theme), FakePicker())
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    @Test
    fun restoreDark() = restore("restore-dark", ThemeMode.Dark)

    @Test
    fun restoreLight() = restore("restore-light", ThemeMode.Light)

    private fun restore(
        name: String,
        theme: ThemeMode,
    ) {
        val documents = fakeDocuments()
        val picker = FakePicker()
        val file = documents.document("theirs.lumiere")
        val other = testGraph(AppMode.Local)
        other.seed(movie("Heat", 1995), movie("Alien", 1979), movie("Arrival", 2016))
        runBlocking { other.files.backUp(file, BackupKind.FULL) }
        openData(stocked(theme), picker)
        picker.next = file
        activate("Restore a backup")
        ui.waitForText("This file holds 3 titles.")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("restore-sheet")))
    }

    @Test
    fun importDark() = importing("import-dark", ThemeMode.Dark)

    @Test
    fun importLight() = importing("import-light", ThemeMode.Light)

    private fun importing(
        name: String,
        theme: ThemeMode,
    ) {
        openData(stocked(theme), FakePicker())
        activate("Import a list")
        ui.waitForText("Paste titles")
        ui
            .onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("import-sheet")))
            .performTextInput("Heat (1995)\nSicario (2015)\nDark (2017–2020)")
        ui.waitForText("3 ready to import · 0 can't be read")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("import-sheet")))
    }

    @Test
    fun telegramConnectDark() = telegramSheet("telegram-connect-dark", ThemeMode.Dark, connected = false)

    @Test
    fun telegramConnectLight() = telegramSheet("telegram-connect-light", ThemeMode.Light, connected = false)

    @Test
    fun telegramDark() = telegramSheet("telegram-dark", ThemeMode.Dark, connected = true)

    @Test
    fun telegramLight() = telegramSheet("telegram-light", ThemeMode.Light, connected = true)

    @Test
    fun telegramRestoreDark() = telegramRestore("telegram-restore-dark", ThemeMode.Dark)

    @Test
    fun telegramRestoreLight() = telegramRestore("telegram-restore-light", ThemeMode.Light)

    private fun telegramGraph(
        theme: ThemeMode,
        connected: Boolean,
    ): AppGraph {
        val graph = testGraph(AppMode.Local, theme, telegram = telegram.base)
        graph.seed(movie("Arrival", 2016), movie("Heat", 1995))
        if (connected) {
            runBlocking {
                graph.telegramLink.connect(telegram.token)
                graph.telegramSync.send(manual = true)
            }
        }
        return graph
    }

    private fun telegramSheet(
        name: String,
        theme: ThemeMode,
        connected: Boolean,
    ) {
        openData(telegramGraph(theme, connected), FakePicker())
        fromData("Telegram backup")
        ui.waitForText(if (connected) "Connected to @my_library_bot" else "Open @BotFather")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("telegram-sheet")))
    }

    private fun telegramRestore(
        name: String,
        theme: ThemeMode,
    ) {
        openData(telegramGraph(theme, connected = true), FakePicker())
        fromData("Restore from Telegram")
        ui.waitForText("Latest · 2 titles")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("telegram-restore-sheet")))
    }

    // Rows at the foot of Your data, which have to be scrolled to.
    private fun fromData(text: String) {
        ui.onNode(hasTestTag("page") and hasScrollToNodeAction()).performScrollToNode(hasText(text))
        activate(text)
    }

    private fun openData(
        graph: AppGraph,
        picker: FakePicker,
    ) {
        ui.setContent { picker.Around { LumiereApp(graph) } }
        ui.waitForHome()
        ui.goTo("More")
        activate("Your data")
        ui.waitForText("Back up everything")
    }

    private fun activate(text: String) {
        ui.waitForText(text)
        ui.onNode(hasText(text)).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun discover(
        name: String,
        theme: ThemeMode,
    ) {
        open(browsing(theme), "Discover")
        ui.waitForDescription("Heat, 1995")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    @Test
    fun welcomeLight() = app("welcome-light", testGraph(theme = ThemeMode.Light))

    @Test
    fun welcomeDark() = app("welcome-dark", testGraph())

    @Test
    fun homeLight() = home("home-light", ThemeMode.Light)

    @Test
    fun homeDark() = home("home-dark", ThemeMode.Dark)

    @Test
    fun homeEmptyDark() = app("home-empty-dark", testGraph(AppMode.Local))

    @Test
    fun titleLight() = title("title-light", ThemeMode.Light)

    @Test
    fun titleDark() = title("title-dark", ThemeMode.Dark)

    @Test
    fun moreLight() = app("more-light", testGraph(AppMode.Local, ThemeMode.Light), tab = "More")

    @Test
    fun moreDark() = app("more-dark", signedIn(ThemeMode.Dark), tab = "More")

    @Test
    fun moreAccountLight() = app("more-account-light", signedIn(ThemeMode.Light), tab = "More")

    @Test
    fun signInLight() = signIn("sign-in-light", ThemeMode.Light)

    @Test
    fun signInDark() = signIn("sign-in-dark", ThemeMode.Dark)

    @Test
    fun profileLight() = profile("profile-light", ThemeMode.Light)

    @Test
    fun profileDark() = profile("profile-dark", ThemeMode.Dark)

    @Test
    fun resetDark() {
        val graph = testGraph(theme = ThemeMode.Dark)
        graph.resetLink.value = "t"
        ui.setContent { LumiereApp(graph) }
        ui.waitForText("Set password")
        ui.mainClock.advanceTimeBy(2_000)
        shoot("reset-dark", ui.onNode(hasTestTag("reset")))
    }

    @Test
    fun shareLinksLight() = shareLinks("share-links-light", ThemeMode.Light)

    @Test
    fun shareLinksDark() = shareLinks("share-links-dark", ThemeMode.Dark)

    @Test
    fun shareEditorDark() {
        open(signedIn(ThemeMode.Dark), "More")
        ui.waitForText("Share links")
        ui.onNodeWithText("Share links").performClick()
        ui.waitForText("New link")
        ui.onNodeWithText("New link").performClick()
        ui.waitForText("Create link")
        ui.mainClock.advanceTimeBy(2_000)
        shoot("share-editor-dark", ui.onNode(hasTestTag("share-editor")))
    }

    @Test
    fun adminOverviewLight() = admin("admin-overview-light", ThemeMode.Light, "Overview", "Total users")

    @Test
    fun adminOverviewDark() = admin("admin-overview-dark", ThemeMode.Dark, "Overview", "Total users")

    @Test
    fun adminUsersLight() = admin("admin-users-light", ThemeMode.Light, "Users", "Bo")

    @Test
    fun adminUsersDark() = admin("admin-users-dark", ThemeMode.Dark, "Users", "Bo")

    @Test
    fun adminSystemDark() = admin("admin-system-dark", ThemeMode.Dark, "System", "1.4.0")

    @Test
    fun adminUserSheetDark() {
        admin(null, ThemeMode.Dark, "Users", "Bo")
        ui.onNodeWithText("Bo").performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForText("Titles: 3")
        ui.mainClock.advanceTimeBy(2_000)
        shoot("admin-user-sheet-dark", ui.onNode(hasTestTag("user-sheet")))
    }

    private fun admin(
        name: String?,
        theme: ThemeMode,
        section: String,
        ready: String,
    ) {
        lumiere.role = "admin"
        open(signedIn(theme), "More")
        ui.waitForText("Admin")
        ui.onNodeWithText("Admin").performClick()
        ui.waitForText("Overview")
        if (section != "Overview") {
            ui.onNode(hasText(section) and hasAnyAncestor(hasTestTag("page"))).performSemanticsAction(SemanticsActions.OnClick)
        }
        ui.waitForText(ready)
        ui.mainClock.advanceTimeBy(2_000)
        if (name != null) shoot(name)
    }

    @Test
    fun publicListLight() = publicList("public-list-light", ThemeMode.Light)

    @Test
    fun publicListDark() = publicList("public-list-dark", ThemeMode.Dark)

    private fun shareLinks(
        name: String,
        theme: ThemeMode,
    ) {
        lumiere.shares.add("heat-fans", "Films I loved", listOf("watched"), listOf("movie"), true)
        lumiere.shares.add("everything")
        open(signedIn(theme), "More")
        ui.waitForText("Share links")
        ui.onNodeWithText("Share links").performClick()
        ui.waitForText("Films I loved")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    private fun publicList(
        name: String,
        theme: ThemeMode,
    ) {
        lumiere.seed("Heat")
        lumiere.seed("Dune: Part Two")
        lumiere.shares.add("heat-fans", "Films I loved")
        val graph = testGraph(theme = theme, server = lumiere.address)
        graph.shareLink.value = "heat-fans"
        ui.setContent { LumiereApp(graph) }
        ui.waitForText("Dune: Part Two")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("public-list")))
    }

    private fun signedIn(theme: ThemeMode): AppGraph {
        lumiere.name = "Ada Lovelace"
        lumiere.handle = "ada"
        val graph = testGraph(AppMode.Account, theme, server = lumiere.address)
        graph.signInTo(lumiere)
        return graph
    }

    private fun signIn(
        name: String,
        theme: ThemeMode,
    ) {
        ui.setContent { LumiereApp(testGraph(theme = theme, server = lumiere.address)) }
        ui.waitForText("Use on this phone")
        ui.onNodeWithText("Sign in").performClick()
        ui.waitForText("Forgot password?")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("account")))
    }

    private fun profile(
        name: String,
        theme: ThemeMode,
    ) {
        open(signedIn(theme), "More")
        ui.waitForText("Ada Lovelace")
        ui.onNodeWithText("Ada Lovelace").performClick()
        ui.waitForText("Change photo")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("profile")))
    }

    @Test
    fun socialLight() = social("social-light", ThemeMode.Light)

    @Test
    fun socialDark() = social("social-dark", ThemeMode.Dark)

    @Test
    fun chatLight() = chat("chat-light", ThemeMode.Light)

    @Test
    fun chatDark() = chat("chat-dark", ThemeMode.Dark)

    private fun friends() {
        lumiere.social.befriend("grace")
        lumiere.social.befriend("alan")
        lumiere.social.asks("mary")
        lumiere.social.says("grace", "Have you seen this yet?", title = "Dune")
    }

    private fun social(
        name: String,
        theme: ThemeMode,
    ) {
        friends()
        open(signedIn(theme), "Social")
        ui.waitForText("Grace Hopper")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("page")))
    }

    private fun chat(
        name: String,
        theme: ThemeMode,
    ) {
        friends()
        lumiere.social.says("grace", "It is even better on a big screen.")
        open(signedIn(theme), "Social")
        ui.waitForText("Grace Hopper")
        ui.onNodeWithText("Grace Hopper").performClick()
        ui.waitForText("Have you seen this yet?")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("chat")))
    }

    @Test
    fun assistantLight() = assistant("assistant-light", ThemeMode.Light)

    @Test
    fun assistantDark() = assistant("assistant-dark", ThemeMode.Dark)

    private fun assistant(
        name: String,
        theme: ThemeMode,
    ) {
        lumiere.assistant.answers +=
            listOf(
                listOf(
                    FakeAssistant.library(12),
                    FakeAssistant.search("Dune", "Arrival"),
                    FakeAssistant.text("You like **slow, serious science fiction**. Two to try next:"),
                    FakeAssistant.DONE,
                ),
            )
        open(signedIn(theme), "More")
        ui.waitForText("Assistant")
        ui.onNodeWithText("Assistant").performClick()
        ui.onNode(hasText("Message") and hasSetTextAction()).performTextReplacement("Recommend something like my library")
        ui.onNodeWithContentDescription("Send").performClick()
        ui.waitForText("Dune")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("assistant")))
    }

    @Test
    @Config(qualifiers = "w1000dp-h800dp-xhdpi")
    fun tabletDark() = app("tablet-dark", testGraph(AppMode.Local))

    @Test
    fun libraryLight() = shelf("library-light", ThemeMode.Light)

    @Test
    fun libraryDark() = shelf("library-dark", ThemeMode.Dark)

    @Test
    fun libraryFiltersLight() = shelf("library-filters-light", ThemeMode.Light) { holdMovies() }

    @Test
    fun libraryFiltersDark() = shelf("library-filters-dark", ThemeMode.Dark) { holdMovies() }

    private fun holdMovies() {
        ui.onNode(hasText("Movies") and isSelectable()).performSemanticsAction(SemanticsActions.OnLongClick)
    }

    @Test
    fun libraryListLight() = shelf("library-list-light", ThemeMode.Light) { press("Show as list") }

    @Test
    fun libraryListDark() = shelf("library-list-dark", ThemeMode.Dark) { press("Show as list") }

    @Test
    fun wishlistLight() = shelf("wishlist-light", ThemeMode.Light, tab = "Wishlist")

    @Test
    fun wishlistDark() = shelf("wishlist-dark", ThemeMode.Dark, tab = "Wishlist")

    @Test
    fun emptyShelfOfflineDark() = app("library-empty-offline-dark", testGraph(AppMode.Local, online = flowOf(false)), tab = "Library")

    @Test
    fun emptyShelfLight() = app("library-empty-light", testGraph(AppMode.Local, ThemeMode.Light), tab = "Library")

    @Test
    fun newTitleLight() = sheet("sheet-new-light", ThemeMode.Light) { press("Add") }

    @Test
    fun newTitleDark() = sheet("sheet-new-dark", ThemeMode.Dark) { press("Add") }

    @Test
    fun editTitleLight() = sheet("sheet-edit-light", ThemeMode.Light) { edit() }

    @Test
    fun editTitleDark() = sheet("sheet-edit-dark", ThemeMode.Dark) { edit() }

    @Test
    fun piecesLight() = pieces("pieces-light", ThemeMode.Light)

    @Test
    fun piecesDark() = pieces("pieces-dark", ThemeMode.Dark)

    private fun stocked(theme: ThemeMode): AppGraph {
        val graph = testGraph(AppMode.Local, theme)
        graph.seed(
            movie("Arrival", 2016),
            movie("Spirited Away", 2001),
            movie("Heat", 1995).copy(genres = listOf("Crime", "Thriller")),
            movie("Everything Everywhere All at Once", 2022).copy(favorite = true),
            movie("Dune: Part Two", 2024).copy(favorite = true, genres = listOf("Science Fiction"), runtime = 166, notes = "IMAX"),
            movie("Past Lives", 2023, Status.WATCHING),
            movie("Dune", 2021, Status.WATCHING).copy(genres = listOf("Science Fiction"), runtime = 155),
            movie("Ronin", 1998, Status.WISHLIST),
            movie("Perfect Days", 2023, Status.WISHLIST),
        )
        return graph
    }

    private fun home(
        name: String,
        theme: ThemeMode,
    ) {
        ui.setContent { LumiereApp(stocked(theme)) }
        ui.waitForText("you left off")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    private fun title(
        name: String,
        theme: ThemeMode,
    ) {
        open(stocked(theme), "Library")
        press("Dune: Part Two, 2024, favourite")
        ui.waitForDescription("Edit")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    private fun edit() {
        press("Dune: Part Two, 2024, favourite")
        press("Edit")
    }

    private fun press(description: String) {
        ui.waitForDescription(description)
        ui.onNodeWithContentDescription(description).performClick()
    }

    private fun shelf(
        name: String,
        theme: ThemeMode,
        tab: String = "Library",
        then: () -> Unit = {},
    ) {
        open(stocked(theme), tab)
        ui.waitForDescription(if (tab == "Library") "Dune: Part Two, 2024, favourite" else "Ronin, 1998")
        then()
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    /** The sheet is its own window, so it is captured by itself. */
    private fun sheet(
        name: String,
        theme: ThemeMode,
        then: () -> Unit,
    ) {
        open(stocked(theme), "Library")
        then()
        ui.waitUntil(
            10_000,
        ) { ui.onAllNodes(hasText("Watched") and hasAnyAncestor(hasTestTag("sheet"))).fetchSemanticsNodes().isNotEmpty() }
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name, ui.onNode(hasTestTag("sheet")))
    }

    private fun open(
        graph: AppGraph,
        tab: String,
    ) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForHome()
        ui.goTo(tab)
    }

    private fun app(
        name: String,
        graph: AppGraph,
        tab: String? = null,
    ) {
        ui.setContent { LumiereApp(graph) }
        ui.waitUntil(10_000) {
            ui.onAllNodes(hasTestTag("home")).fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodes(hasText("Use on this phone")).fetchSemanticsNodes().isNotEmpty()
        }
        if (tab != null) ui.goTo(tab)
        if (tab == "Library") ui.waitForText("No watched movies yet")
        ui.mainClock.advanceTimeBy(2_000)
        shoot(name)
    }

    private fun pieces(
        name: String,
        theme: ThemeMode,
    ) {
        ui.setContent {
            LumiereTheme(theme) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.statusBarsPadding().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Poster("Dune: Part Two", 2024, true)
                            Poster("Shōgun", 2024, false)
                            Poster("Frieren", 2023, false)
                        }
                        Segments(Status.entries, Status.WATCHING, { it.label }, {})
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillChip("All", true) {}
                            PillChip("Favourites", false) {}
                            RoundButton(R.drawable.ic_search, "Search", {})
                            RoundButton(R.drawable.ic_add, "Add", {}, solid = true)
                        }
                        OfflineBanner()
                        EmptyState(R.drawable.ic_movie, "Nothing here yet", "Add a film, series or anime to start.") {
                            PrimaryButton(onClick = {}) { Text("Add a title") }
                        }
                    }
                }
            }
        }
        shoot(name)
    }

    @Composable
    private fun Poster(
        title: String,
        year: Int,
        favorite: Boolean,
    ) = PosterCard(title, year, onClick = {}, modifier = Modifier.width(110.dp), favorite = favorite)

    private fun shoot(
        name: String,
        what: SemanticsNodeInteraction = ui.onRoot(),
    ) {
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use {
            what
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        assertTrue(file.length() > 0)
    }
}
