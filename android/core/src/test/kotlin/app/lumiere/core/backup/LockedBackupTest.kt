package app.lumiere.core.backup

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.media.PosterStore
import app.lumiere.core.settings.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

private const val FEW = 1_000

/** A backup sealed with a passphrase, for places others can read. */
class LockedBackupTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val plain = "a library".toByteArray()

    @Test
    fun onlyThePassphraseOpensIt() {
        val sealed = locked(plain, "pâss 🎬", FEW)
        assertTrue(isLocked(sealed))
        assertFalse(isLocked(plain))
        assertFalse(String(sealed, Charsets.ISO_8859_1).contains("a library"))
        assertArrayEquals(plain, unlocked(sealed, "pâss 🎬"))
        assertNull(unlocked(sealed, "pass"))
        // Salt and nonce are new each time.
        assertFalse(sealed.contentEquals(locked(plain, "pâss 🎬", FEW)))
    }

    @Test
    fun aLockTakesTheFullRoundsUnlessToldOtherwise() {
        assertEquals(600_000, ByteBuffer.wrap(locked(plain, "p")).getInt(8))
    }

    @Test
    fun aChangedOrCutFileDoesNotOpen() {
        val sealed = locked(plain, "p", FEW)
        assertNull(unlocked(sealed.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }, "p"))
        assertNull(unlocked(sealed.copyOf(20), "p"))
        assertNull(unlocked(sealed.copyOf(45), "p"))
        // A header asking for absurd work is not obeyed.
        for (rounds in listOf(0, -1, Int.MAX_VALUE)) {
            assertNull(unlocked(sealed.copyOf().also { ByteBuffer.wrap(it).putInt(8, rounds) }, "p"))
        }
    }

    @Test
    fun backupsOpenALockedFileOnlyWithItsPassphrase() =
        runBlocking {
            val library = LocalLibrary(BundledSQLiteDriver(), File(dir.root, "l.db").path, now = { 1 })
            val posters = PosterStore(File(dir.root, "posters"))
            val backups = Backups(library, posters, "android 1") { 0 }
            val out = ByteArrayOutputStream()
            backups.write(out, BackupKind.NO_POSTERS, BackupSettings(ThemeMode.Dark, ""))
            val file = dir.newFile("locked.lumiere").apply { writeBytes(locked(out.toByteArray(), "secret", FEW)) }

            assertEquals(LOCKED_BACKUP, (backups.open(file) as Opened.Refused).reason)
            assertEquals(WRONG_PASSPHRASE, (backups.open(file, "guess") as Opened.Refused).reason)
            assertEquals(0, (backups.open(file, "secret") as Opened.Ok).backup.items.size)

            // A passphrase given for a file that has no lock changes nothing.
            file.writeBytes(out.toByteArray())
            assertTrue(backups.open(file, "secret") is Opened.Ok)
        }
}
