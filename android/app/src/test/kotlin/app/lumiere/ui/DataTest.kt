package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import app.lumiere.AppGraph
import app.lumiere.FakePicker
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.BackupKind
import app.lumiere.core.settings.AppMode
import app.lumiere.fakeDocuments
import app.lumiere.goTo
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.testGraph
import app.lumiere.waitForHome
import app.lumiere.waitForNoText
import app.lumiere.waitForSelected
import app.lumiere.waitForText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Your data: backing up, restoring and importing, through the screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class DataTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private val documents = fakeDocuments()
    private val picker = FakePicker()

    private fun graph() = testGraph(AppMode.Local)

    private fun open(graph: AppGraph) {
        ui.setContent { picker.Around { LumiereApp(graph) } }
        openPage()
    }

    private fun openPage() {
        ui.waitForHome()
        ui.goTo("More")
        ui.onNodeWithText("Your data").performClick()
        ui.waitForText("Back up everything")
    }

    private fun scrollTo(
        text: String,
        within: String = "page",
    ) {
        ui.waitUntil(10_000) {
            runCatching { ui.onNode(hasTestTag(within) and hasScrollToNodeAction()).performScrollToNode(hasText(text)) }.isSuccess
        }
    }

    // Activated rather than touched: scrolled only just into view, a row is still under the tab bar.
    private fun tap(text: String) {
        scrollTo(text)
        ui.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
    }

    private val inSheet = hasAnyAncestor(hasTestTag("restore-sheet")) or hasAnyAncestor(hasTestTag("import-sheet"))

    private fun tapInSheet(
        text: String,
        sheet: String,
    ) {
        scrollTo(text, sheet)
        ui.onNode(hasText(text) and inSheet).performClick()
    }

    private fun titles(graph: AppGraph) =
        runBlocking {
            graph.library
                .shelf(movies, 100)
                .items
                .map { it.title }
                .sorted()
        }

    private val movies =
        app.lumiere.core.library
            .LibraryQuery(app.lumiere.core.model.MediaType.MOVIE, app.lumiere.core.model.Status.WATCHED)

    /** A backup of these films, as another phone would have written it. */
    private fun backupOf(vararg films: String) =
        documents.document("theirs.lumiere").also { file ->
            val other = graph()
            other.seed(*films.map { movie(it) }.toTypedArray())
            runBlocking { other.files.backUp(file, BackupKind.FULL) }
        }

    private fun file(
        name: String,
        text: String,
    ) = documents.document(name).also { File(documents.folder, name).writeText(text) }

    @Test
    fun theLibraryCanBeBackedUpThreeWays() {
        val graph = graph()
        graph.seed(movie("Heat"))
        open(graph)
        ui.onNodeWithText("Not backed up yet.").assertIsDisplayed()

        listOf("Back up everything" to "all.lumiere", "Back up without posters" to "small.lumiere", "Export titles as JSON" to "t.json")
            .forEach { (button, name) ->
                picker.next = documents.document(name)
                tap(button)
                ui.waitUntil(10_000) { File(documents.folder, name).length() > 0 }
                ui.waitForText("Backed up 1 title")
            }
        ui.waitForText("Last backup: just now.")
        // The picker is offered a name with today's date.
        assertTrue(
            picker.asked
                .first()
                .toString()
                .startsWith("lumiere-backup-"),
        )
        assertTrue(
            picker.asked
                .last()
                .toString()
                .endsWith(".json"),
        )
        assertTrue(File(documents.folder, "t.json").readText().startsWith("{\"format\":\"lumiere-backup\""))
    }

    @Test
    fun backingOutOfThePickerDoesNothing() {
        open(graph())
        listOf("Back up everything", "Export titles as JSON", "Choose a folder", "Restore a backup").forEach { tap(it) }
        ui.waitForIdle()
        assertEquals(emptyList<String>(), documents.names())
        ui.onNodeWithText("Restore a backup").assertIsDisplayed()
    }

    @Test
    fun aFileThatCannotBeWrittenIsReported() {
        open(graph())
        picker.next = documents.document("a.lumiere")
        documents.broken = true
        tap("Back up everything")
        ui.waitForText("Couldn't write that file")
    }

    @Test
    fun aBackupIsShownBeforeItIsRestored() {
        val file = backupOf("Heat", "Ronin")
        val graph = graph()
        graph.seed(movie("Alien"))
        open(graph)
        picker.next = file
        tap("Restore a backup")

        ui.waitForText("This file holds 2 titles.")
        ui.onNodeWithText("2 new").assertIsDisplayed()
        assertEquals(listOf("Alien"), titles(graph))
        tapInSheet("Restore", "restore-sheet")

        ui.waitForText("Restored 2 titles")
        assertEquals(listOf("Alien", "Heat", "Ronin"), titles(graph))
    }

    @Test
    fun replacingAsksAgainFirst() {
        val file = backupOf("Heat")
        val graph = graph()
        graph.seed(movie("Alien"))
        open(graph)
        picker.next = file
        tap("Restore a backup")
        ui.waitForText("This file holds 1 title.")
        tapInSheet("Replace", "restore-sheet")
        ui.waitForText("Removes 1 title from this phone, then adds 1 title from the file.")
        tapInSheet("Restore", "restore-sheet")
        ui.waitForText("Replace your library?")
        ui.onNodeWithText("Cancel").performClick()
        ui.waitForNoText("Replace your library?")
        assertEquals(listOf("Alien"), titles(graph))

        tapInSheet("Restore", "restore-sheet")
        ui.onNode(hasText("Replace") and hasAnyAncestor(isDialog()) and !inSheet).performClick()
        ui.waitForText("Restored 1 title")
        assertEquals(listOf("Heat"), titles(graph))
    }

    @Test
    fun aFileThatCannotBeRestoredSaysWhyAndChangesNothing() {
        open(graph())
        picker.next = file("notes.txt", "hello")
        tap("Restore a backup")
        ui.waitForText("That isn't a Lumière backup.")
        ui.onNodeWithText("Nothing was changed.").assertIsDisplayed()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForNoText("Nothing was changed.")
    }

    @Test
    fun rowsThatCannotBeRestoredAreListed() {
        open(graph())
        val bad = (1..8).joinToString(",") { """{"title":"Bad $it","year":1}""" }
        picker.next = file("web.json", "[$bad]")
        tap("Restore a backup")
        ui.waitForText("This file holds 0 titles.")
        scrollTo("8 rows can't be restored:", "restore-sheet")
        scrollTo("Row 1 · Bad 1: Check the year value.", "restore-sheet")
        scrollTo("And 3 more.", "restore-sheet")
        scrollTo("Restore", "restore-sheet")
        ui.onNode(hasText("Restore") and inSheet).assertIsNotEnabled()
    }

    @Test
    fun aRestoreThatFailsIsReported() {
        val file = backupOf("Heat")
        val graph = graph()
        open(graph)
        picker.next = file
        tap("Restore a backup")
        ui.waitForText("This file holds 1 title.")
        // The copy being restored from is gone.
        File(ui.activity.cacheDir, "restore.backup").delete()
        tapInSheet("Restore", "restore-sheet")
        ui.waitForText("Couldn't restore that file. Nothing was changed.")
        assertEquals(emptyList<String>(), titles(graph))
    }

    @Test
    fun aPastedListIsPreviewedThenImported() {
        val graph = graph()
        graph.seed(movie("Ronin"))
        open(graph)
        tap("Import a list")
        ui.waitForText("Paste titles")
        ui.onNode(hasSetTextAction() and inSheet).performTextReplacement("Heat (1995)\nRonin\n" + "x".repeat(501))
        ui.waitForText("2 ready to import · 1 can't be read")
        scrollTo("1995 · Movies · Watched", "import-sheet")
        scrollTo("Skipped: Provide a title of 1–500 characters.", "import-sheet")

        tapInSheet("Import 2 titles", "import-sheet")
        ui.waitForText("1 imported · 1 already there · 1 skipped")
        scrollTo("Movies · Watched · Already there", "import-sheet")
        assertEquals(listOf("Heat", "Ronin"), titles(graph))
    }

    @Test
    fun whatRowsDoNotSayCanBeChosen() {
        open(graph())
        tap("Import a list")
        ui.waitForText("Paste titles")
        ui.onNode(hasSetTextAction() and inSheet).performTextReplacement("Dark")
        tapInSheet("TV", "import-sheet")
        tapInSheet("Wishlist", "import-sheet")
        scrollTo("TV · Wishlist", "import-sheet")
        scrollTo("Import 1 title", "import-sheet")
        ui.onNode(hasText("Import 1 title") and inSheet).assertIsEnabled()
    }

    @Test
    fun aListCanComeFromAFile() {
        val graph = graph()
        open(graph)
        tap("Import a list")
        picker.next = file("films.csv", "Title,Year\nHeat,1995")
        tapInSheet("Choose a file", "import-sheet")
        ui.waitForText("films.csv")
        ui.waitForText("1 ready to import · 0 can't be read")
        // Taking the file away brings the box back.
        tapInSheet("Remove", "import-sheet")
        ui.waitForText("Paste titles")

        picker.next = null
        tapInSheet("Choose a file", "import-sheet")
        ui.onNodeWithText("Paste titles").assertIsDisplayed()

        picker.next = file("broken.csv", "Title")
        documents.broken = true
        tapInSheet("Choose a file", "import-sheet")
        ui.waitForText("Couldn't read that file.")
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForNoText("Couldn't read that file.")
    }

    @Test
    fun anOpenImportAndWhatWasTypedSurviveTheAppBeingPutAway() {
        val graph = graph()
        val restoration = StateRestorationTester(ui)
        restoration.setContent { picker.Around { LumiereApp(graph) } }
        openPage()
        tap("Import a list")
        ui.waitForText("Paste titles")
        ui.onNode(hasSetTextAction() and inSheet).performTextReplacement("Heat")
        restoration.emulateSavedInstanceStateRestore()
        ui.waitForText("1 ready to import · 0 can't be read")
    }

    @Test
    fun aListTooBigToKeepIsForgottenRatherThanCrashing() {
        val graph = graph()
        val restoration = StateRestorationTester(ui)
        restoration.setContent { picker.Around { LumiereApp(graph) } }
        openPage()
        tap("Import a list")
        ui.waitForText("Paste titles")
        ui.onNode(hasSetTextAction() and inSheet).performTextReplacement(("a".repeat(100) + "\n").repeat(1_100))
        ui.waitForText("1100 ready to import · 0 can't be read")
        restoration.emulateSavedInstanceStateRestore()
        ui.waitForText("Paste titles")
        ui.waitForNoText("1100 ready to import · 0 can't be read")
    }

    @Test
    fun choosingAFolderTurnsOnDailyBackups() {
        val graph = graph()
        open(graph)
        picker.next = documents.tree
        tap("Choose a folder")
        ui.waitForText("My backups")
        scrollTo("Daily")
        ui.waitForSelected("Daily")
        tap("Weekly")
        ui.waitForSelected("Weekly")
        assertEquals(BackupEvery.WEEKLY, runBlocking { graph.prefs.backupEvery.first() })
    }

    @Test
    fun aJobStillRunningIsShownAndNothingElseCanStart() {
        val graph = graph()
        graph.working.value = "Restoring…"
        open(graph)
        ui.onNodeWithText("Restoring…").assertIsDisplayed()
        ui.onNodeWithText("Back up everything").assertIsNotEnabled()
    }

    @Test
    fun anAutomaticBackupThatFailedSaysSo() {
        val graph = graph()
        runBlocking { graph.prefs.setBackupFailed() }
        open(graph)
        scrollTo("The last automatic backup couldn't be written. Choose the folder again.")
    }
}
