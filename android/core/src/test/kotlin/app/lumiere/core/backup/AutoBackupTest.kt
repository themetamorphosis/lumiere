package app.lumiere.core.backup

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.media.PosterStore
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDateTime

class AutoBackupTest {
    @get:Rule
    val dir = TemporaryFolder()

    /** A real directory standing for the one picked on the phone. */
    private class Directory(
        val dir: File,
    ) : BackupFolder {
        var full = false

        override fun names() = dir.list().orEmpty().toList()

        override suspend fun create(
            name: String,
            write: suspend (OutputStream) -> Unit,
        ) {
            File(dir, name).outputStream().use {
                if (full) throw IOException("No space left")
                write(it)
            }
        }

        override fun delete(name: String) {
            File(dir, name).delete()
        }
    }

    private val library by lazy { LocalLibrary(BundledSQLiteDriver(), File(dir.root, "t.db").path) }
    private val backups by lazy { Backups(library, PosterStore(File(dir.root, "posters")), "test") { 0 } }
    private val folder by lazy { Directory(dir.newFolder("backups")) }
    private val settings = BackupSettings(ThemeMode.Dark, "")

    private fun leave(day: Int) = runBlocking { backups.leaveIn(folder, settings, LocalDateTime.of(2026, 12, day, 9, 5, 7)) }

    @Test
    fun aBackupIsLeftInTheFolderNamedForWhenItWasMade() {
        runBlocking { library.add(ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED)) }
        leave(11)
        assertEquals(listOf("lumiere-auto-2026-12-11-090507.lumiere"), folder.names())
        val saved = readBackup(File(folder.dir, folder.names().single())) as Opened.Ok
        assertEquals(listOf("Heat"), saved.backup.items.map { it.draft.title })
    }

    @Test
    fun onlyTheNewestFiveAreKeptAndNothingElseIsTouched() {
        File(folder.dir, "lumiere-backup-2020-01-01.lumiere").writeText("made by hand")
        File(folder.dir, "holiday.jpg").writeText("not ours")
        (1..7).forEach(::leave)
        val names = folder.names().sorted()
        assertEquals(
            listOf("holiday.jpg", "lumiere-auto-2026-12-03-090507.lumiere"),
            names.take(2),
        )
        assertEquals(5, names.count { it.startsWith("lumiere-auto-") })
        assertTrue("lumiere-backup-2020-01-01.lumiere" in names)
    }

    @Test
    fun aBackupThatFailsLeavesNoHalfFileAndThrowsNothingAway() {
        (1..5).forEach(::leave)
        val before = folder.names().sorted()
        folder.full = true
        assertTrue(runCatching { leave(6) }.isFailure)
        assertEquals(before, folder.names().sorted())
    }

    @Test
    fun howOftenIsRemembered() {
        assertEquals(BackupEvery.WEEKLY, BackupEvery.of("WEEKLY"))
        assertEquals(BackupEvery.OFF, BackupEvery.of(null))
        assertEquals(BackupEvery.OFF, BackupEvery.of("HOURLY"))
        assertEquals(listOf("Off" to 0L, "Daily" to 1L, "Weekly" to 7L), BackupEvery.entries.map { it.label to it.days })
    }
}
