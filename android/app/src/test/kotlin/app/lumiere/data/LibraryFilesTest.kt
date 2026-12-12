package app.lumiere.data

import app.lumiere.AppGraph
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.BackupKind
import app.lumiere.core.backup.DAMAGED
import app.lumiere.core.backup.Opened
import app.lumiere.core.backup.RestoreCounts
import app.lumiere.core.backup.RestoreMode
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.ThemeMode
import app.lumiere.fakeDocuments
import app.lumiere.movie
import app.lumiere.seed
import app.lumiere.testGraph
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Backups going to and from files the system picker hands out. */
@RunWith(RobolectricTestRunner::class)
class LibraryFilesTest {
    private val documents = fakeDocuments()
    private val scheduled = mutableListOf<BackupEvery>()

    private fun graph() = testGraph(scheduleBackups = { scheduled += it })

    private fun AppGraph.count() = runBlocking { library.shelf(LibraryQuery(MediaType.MOVIE, Status.WATCHED), 100).total }

    @Test
    fun aBackupWrittenToAPickedFileRestoresIntoAnotherLibrary() =
        runBlocking {
            val old = graph()
            old.seed(movie("Heat", 1995), movie("Ronin", 1998))
            old.prefs.setTheme(ThemeMode.Light)
            old.prefs.setServer("https://films.example/api/v1")
            val file = documents.document("lumiere-backup.lumiere")
            assertNull(old.prefs.lastBackup.first())

            assertEquals(2, old.files.backUp(file, BackupKind.FULL))
            assertNotNull(old.prefs.lastBackup.first())
            assertEquals("lumiere-backup.lumiere", old.files.name(file))

            val new = graph()
            val backup = (new.files.open(file) as Opened.Ok).backup
            assertEquals(
                2,
                new.files
                    .preview(backup)
                    .merge.added,
            )
            // Adding to a library leaves how the app looks alone.
            assertEquals(RestoreCounts(added = 2), new.files.restore(backup, RestoreMode.MERGE))
            assertEquals(2, new.count())
            assertEquals(ThemeMode.Dark, new.prefs.theme.first())
        }

    @Test
    fun replacingBringsTheSettingsToo() =
        runBlocking {
            val old = graph()
            old.prefs.setTheme(ThemeMode.Light)
            old.prefs.setServer("https://films.example/api/v1")
            val file = documents.document("a.lumiere")
            old.files.backUp(file, BackupKind.FULL)

            val new = graph()
            new.files.restore((new.files.open(file) as Opened.Ok).backup, RestoreMode.REPLACE)
            assertEquals(ThemeMode.Light, new.prefs.theme.first())
            assertEquals("https://films.example/api/v1", new.prefs.server.first())

            // A server already typed in on this phone is kept.
            new.prefs.setServer("https://mine.example/api/v1")
            new.files.restore((new.files.open(file) as Opened.Ok).backup, RestoreMode.REPLACE)
            assertEquals("https://mine.example/api/v1", new.prefs.server.first())
        }

    @Test
    fun aFileThatCannotBeWrittenOrReadSaysSo() =
        runBlocking {
            val graph = graph()
            val file = documents.document("a.lumiere")
            documents.broken = true
            assertNull(graph.files.backUp(file, BackupKind.FULL))
            assertNull(graph.prefs.lastBackup.first())
            assertEquals(Opened.Refused(DAMAGED), graph.files.open(file))
            assertNull(graph.files.text(file))
        }

    @Test
    fun aListToImportIsReadAsTextUnlessItIsEnormous() =
        runBlocking {
            val graph = graph()
            val list = documents.document("films.txt")
            File(documents.folder, "films.txt").writeText("Heat\nRonin")
            assertEquals("Heat\nRonin", graph.files.text(list))
            File(documents.folder, "films.txt").writeText("x".repeat(5_000_001))
            assertNull(graph.files.text(list))
        }

    @Test
    fun choosingAFolderStartsDailyBackupsThere() =
        runBlocking {
            val graph = graph()
            graph.seed(movie("Heat"))
            // Nothing chosen: nothing to do.
            assertTrue(graph.files.backUpToFolder())
            assertEquals(emptyList<String>(), documents.names())

            graph.files.chooseFolder(documents.tree)
            assertEquals(BackupEvery.DAILY, graph.prefs.backupEvery.first())
            assertEquals(listOf(BackupEvery.DAILY), scheduled)
            assertEquals("My backups", graph.files.folderName(documents.tree.toString()))

            assertTrue(graph.files.backUpToFolder())
            assertTrue(documents.names().single().startsWith("lumiere-auto-"))
            assertNotNull(graph.prefs.lastBackup.first())

            graph.files.backUpEvery(BackupEvery.WEEKLY)
            // Choosing another folder keeps how often.
            graph.files.chooseFolder(documents.tree)
            assertEquals(listOf(BackupEvery.DAILY, BackupEvery.WEEKLY, BackupEvery.WEEKLY), scheduled)
        }

    @Test
    fun aFolderThatStopsWorkingIsReportedUntilABackupWorksAgain() =
        runBlocking {
            val graph = graph()
            graph.files.chooseFolder(documents.tree)
            documents.broken = true
            assertFalse(graph.files.backUpToFolder())
            assertTrue(graph.prefs.backupFailed.first())

            documents.broken = false
            assertTrue(graph.files.backUpToFolder())
            assertFalse(graph.prefs.backupFailed.first())
        }

    @Test
    fun onlyTheNewestAutomaticBackupsStayInTheFolder() =
        runBlocking {
            val graph = graph()
            graph.files.chooseFolder(documents.tree)
            (1..6).forEach { File(documents.folder, "lumiere-auto-2020-01-0$it-000000.lumiere").writeText("old") }
            graph.files.backUpToFolder()
            assertEquals(5, documents.names().size)
            assertFalse("lumiere-auto-2020-01-01-000000.lumiere" in documents.names())
        }

    @Test
    fun aFolderThatIsGoneHasNoName() {
        assertEquals("", graph().files.folderName("content://nowhere/tree/x"))
    }
}
