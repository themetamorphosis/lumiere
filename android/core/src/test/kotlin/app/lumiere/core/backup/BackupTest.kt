package app.lumiere.core.backup

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.library.SaveResult
import app.lumiere.core.media.FakeWeb
import app.lumiere.core.media.JPEG
import app.lumiere.core.media.Metadata
import app.lumiere.core.media.PNG
import app.lumiere.core.media.PosterStore
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Backup files written by one phone and read by another, over real databases and files. */
class BackupTest {
    @get:Rule
    val web = FakeWeb()

    @get:Rule
    val dir = TemporaryFolder()

    private class Phone(
        val library: LocalLibrary,
        val posters: PosterStore,
        val backups: Backups,
    )

    private var time = 1_000L

    private fun phone(name: String): Phone {
        val library = LocalLibrary(BundledSQLiteDriver(), File(dir.root, "$name.db").path, now = { time++ })
        val posters = PosterStore(File(dir.root, "$name-posters"))
        return Phone(library, posters, Backups(library, posters, "android 0.1.0") { 1_765_447_200_000 })
    }

    private val old by lazy { phone("old") }
    private val new by lazy { phone("new") }
    private val settings = BackupSettings(ThemeMode.Light, "https://films.example/api/v1")

    private fun Phone.add(draft: ItemDraft): Item = runBlocking { (library.add(draft) as SaveResult.Saved).item }

    private fun Phone.all() = runBlocking { library.everything() }.map { it.copy(id = "") }.sortedBy { it.title }

    /** Three titles, one with its pictures on the phone. */
    private fun fill() {
        web.bytes("/p.jpg", JPEG)
        web.bytes("/b.png", PNG)
        val heat =
            old.add(
                ItemDraft(
                    "Heat",
                    MediaType.MOVIE,
                    Status.WATCHED,
                    favorite = true,
                    genres = listOf("Crime", "Drama"),
                    notes = "Line one\n\"two\", 🎬",
                    description = "Cops.",
                    year = 1995,
                    tmdbId = 949,
                    runtime = 170,
                    coverUrl = "${web.base}/p.jpg",
                ),
            )
        runBlocking {
            val poster = old.posters.fetch("${web.base}/p.jpg").ok()
            val backdrop = old.posters.fetch("${web.base}/b.png").ok()
            old.library.enriched(heat, Metadata(), poster, backdrop, done = true)
        }
        old.add(ItemDraft("Dark", MediaType.TV, Status.WATCHING, year = 2017, endYear = 2020))
        old.add(ItemDraft("One Piece", MediaType.ANIME, Status.WISHLIST, year = 1999, running = true))
    }

    private fun app.lumiere.core.media.Fetched<String>.ok() = (this as app.lumiere.core.media.Fetched.Ok).value

    private fun write(kind: BackupKind = BackupKind.FULL): File {
        val file = dir.newFile()
        runBlocking { file.outputStream().use { old.backups.write(it, kind, settings) } }
        return file
    }

    private fun file(text: String) = dir.newFile().apply { writeText(text) }

    private fun zip(vararg entries: Pair<String, ByteArray>): File {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
            }
        }
        return dir.newFile().apply { writeBytes(bytes.toByteArray()) }
    }

    private fun open(file: File) = (runBlocking { new.backups.open(file) } as Opened.Ok).backup

    private fun refusal(file: File) = (runBlocking { new.backups.open(file) } as Opened.Refused).reason

    private fun restore(backup: Backup) = runBlocking { new.backups.restore(backup, RestoreMode.MERGE) }

    @Test
    fun everyTitleAndPictureComesBackAsItWas() {
        fill()
        val backup = open(write())
        assertEquals(emptyList<Any>(), backup.invalid)
        assertEquals(settings, backup.settings)
        assertEquals(RestoreCounts(added = 3), restore(backup))

        assertEquals(old.all(), new.all())
        val heat = new.all().single { it.title == "Heat" }
        assertTrue(new.posters.intact(heat.poster!!))
        assertTrue(new.posters.intact(heat.backdrop!!))
    }

    @Test
    fun theFileIsAZipOfTheLibraryItsSettingsAndPictures() {
        fill()
        ZipFile(write()).use { zip ->
            val names = zip.entries().toList().map { it.name }
            assertEquals(listOf("library.json", "settings.json"), names.take(2))
            assertEquals(2, names.count { it.startsWith("posters/") })
            val library = zip.getInputStream(zip.getEntry("library.json")).readBytes().decodeToString()
            assertTrue(
                library.startsWith("""{"format":"lumiere-backup","version":2,"exportedAt":"2025-12-11T10:00:00Z","app":"android 0.1.0""""),
            )
        }
    }

    @Test
    fun withoutPicturesTheyAreFetchedAgainLater() {
        fill()
        val file = write(BackupKind.NO_POSTERS)
        assertEquals(emptyList<String>(), ZipFile(file).use { zip -> zip.entries().toList().map { it.name } }.filter { "posters" in it })
        restore(open(file))
        val heat = new.all().single { it.title == "Heat" }
        assertNull(heat.poster)
        assertNull(heat.backdrop)
        assertTrue(runBlocking { new.library.awaiting() }.any { it.title == "Heat" })
    }

    @Test
    fun aPlainJsonExportHoldsTheTitlesOnly() {
        fill()
        val file = write(BackupKind.JSON)
        assertTrue(file.readText().startsWith("{\"format\":\"lumiere-backup\""))
        val backup = open(file)
        assertNull(backup.settings)
        assertEquals(3, backup.items.size)
        restore(backup)
        assertEquals(old.all().map { it.draft }, new.all().map { it.draft })
    }

    @Test
    fun aTitleWhosePictureIsMissingOrDamagedIsStillBackedUp() {
        fill()
        val heat = old.all().single { it.title == "Heat" }
        old.posters.file(heat.poster!!)!!.writeBytes(byteArrayOf(1))
        old.posters.file(heat.backdrop!!)!!.delete()
        restore(open(write()))
        assertNull(new.all().single { it.title == "Heat" }.poster)
    }

    @Test
    fun theWebsPlainListIsRestoredToo() {
        val web =
            """[{"id":"x","title":"Heat","mediaType":"movie","status":"watched","favorite":false,"createdAt":5,"updatedAt":6},
            {"title":"Ronin","createdAt":"2026-01-02T03:04:05Z","updatedAt":"yesterday"},
            {"title":""}, {"title":"Dune","year":2}]"""
        val backup = open(file(web))
        assertEquals(listOf(5L, 1_767_323_045_000), backup.items.map { it.createdAt })
        assertEquals(listOf(6L, null), backup.items.map { it.updatedAt })
        assertEquals(listOf(3, 4), backup.invalid.map { it.row })
        assertEquals("Check the year value.", backup.invalid[1].reason)
        restore(backup)
        // Nothing says whether these were looked up, so they are, being blank.
        assertTrue(new.all().all { it.needsEnrich })
    }

    @Test
    fun aTitleAlreadyLookedUpIsNotLookedUpAgain() {
        val backup =
            open(
                file(
                    """[{"title":"Heat","needsEnrich":false},{"title":"Ronin","needsEnrich":true},"Alien",{"title":"Dune","needsEnrich":"?"}]""",
                ),
            )
        assertEquals(listOf(false, true, true, true), backup.items.map { it.needsEnrich })
    }

    @Test
    fun settingsThatCannotBeReadAreLeftOut() {
        val library = """{"format":"lumiere-backup","version":1,"items":[]}""".toByteArray()
        assertNull(open(zip("library.json" to library)).settings)
        assertNull(open(zip("library.json" to library, "settings.json" to "[".toByteArray())).settings)
        assertNull(open(zip("library.json" to library, "settings.json" to "[]".toByteArray())).settings)
        assertEquals(
            BackupSettings(ThemeMode.DEFAULT, ""),
            open(zip("library.json" to library, "settings.json" to "{}".toByteArray())).settings,
        )
    }

    @Test
    fun aDamagedFileIsRefused() {
        fill()
        val whole = write().readBytes()
        val cut = dir.newFile().apply { writeBytes(whole.copyOf(whole.size / 2)) }
        assertEquals(DAMAGED, refusal(cut))

        // A flipped byte inside the compressed library.
        val flipped = whole.copyOf()
        flipped[60] = (flipped[60] + 1).toByte()
        assertEquals(DAMAGED, refusal(dir.newFile().apply { writeBytes(flipped) }))

        assertEquals(DAMAGED, refusal(zip("library.json" to "{\"form".toByteArray())))
        assertEquals(DAMAGED, refusal(File(dir.root, "no-such-file")))
    }

    @Test
    fun aFileThatIsNoBackupIsRefused() {
        listOf("", "P", "hello", "{}", "7", "{\"format\":\"other\",\"items\":[]}", "{\"format\":\"lumiere-backup\"}").forEach {
            assertEquals(it, NOT_A_BACKUP, refusal(file(it)))
        }
        assertEquals(NOT_A_BACKUP, refusal(zip("other.txt" to "x".toByteArray())))
    }

    @Test
    fun aBackupFromANewerAppIsRefused() {
        val newer = """{"format":"lumiere-backup","version":3,"items":[]}"""
        assertEquals(NEWER_BACKUP, refusal(file(newer)))
        assertEquals(NEWER_BACKUP, refusal(zip("library.json" to newer.toByteArray())))
    }

    @Test
    fun anAbsurdlyBigLibraryIsNotReadIntoMemory() {
        fill()
        assertEquals(DAMAGED, (readBackup(write(), biggest = 10) as Opened.Refused).reason)
        assertEquals(NOT_A_BACKUP, (readBackup(write(BackupKind.JSON), biggest = 10) as Opened.Refused).reason)
    }

    @Test
    fun aPictureThatIsNotWhatItsNameSaysIsNotSaved() {
        fill()
        val name = old.all().single { it.title == "Heat" }.poster!!
        val library =
            """{"format":"lumiere-backup","version":1,"items":[
            {"title":"Wrong","poster":"posters/$name"},
            {"title":"Absent","poster":"posters/${"0".repeat(32)}-${"0".repeat(32)}"},
            {"title":"Sneaky","poster":"posters/../../evil","backdrop":7},
            {"title":"Elsewhere","poster":"$name"}]}"""
        val backup = open(zip("library.json" to library.toByteArray(), "posters/$name" to PNG))
        assertEquals(listOf(true, true, false, false), backup.items.map { it.poster != null })
        restore(backup)
        assertTrue(new.all().all { it.poster == null })
        assertNull(new.posters.file(name))
    }

    @Test
    fun restoringOnTheSamePhoneFindsThePicturesAlreadyThere() {
        fill()
        val file = write(BackupKind.NO_POSTERS)
        val name = old.all().single { it.title == "Heat" }.poster!!
        runBlocking {
            old.library.delete(
                old.library
                    .everything()
                    .single { it.title == "Heat" }
                    .id,
            )
        }
        val backup = (runBlocking { old.backups.open(file) } as Opened.Ok).backup
        runBlocking { old.backups.restore(backup, RestoreMode.MERGE) }
        // A file without pictures does not name them, so it is fetched again.
        assertNull(old.all().single { it.title == "Heat" }.poster)
        assertNotNull(old.posters.file(name))
    }

    @Test
    fun onlyAWholePictureOfAReasonableSizeIsAccepted() {
        fill()
        val name = old.all().single { it.title == "Heat" }.poster!!
        val bytes = old.posters.file(name)!!.readBytes()
        val small = PosterStore(File(dir.root, "small"), biggest = 3)
        assertEquals(false, small.add(name, bytes))
        assertEquals(false, new.posters.add(name, "<html>".toByteArray()))
        assertEquals(false, new.posters.add(name, PNG))
        assertEquals(true, new.posters.add(name, bytes))
        assertTrue(new.posters.intact(name))
    }

    @Test
    fun whatARestoreWouldDoCanBeAskedFirst() {
        fill()
        val plan = runBlocking { new.backups.preview(open(write())) }
        assertEquals(RestorePlan(RestoreCounts(added = 3), RestoreCounts(added = 3)), plan)
        assertEquals(emptyList<Item>(), new.all())
    }

    @Test
    fun picturesBeingRestoredAreNotSweptAway() {
        fill()
        val name = old.all().single { it.title == "Heat" }.poster!!
        runBlocking {
            old.posters.holding(setOf(name)) {
                old.posters.sweep(emptySet())
                assertNotNull(old.posters.file(name))
            }
        }
        old.posters.sweep(emptySet())
        assertNull(old.posters.file(name))
    }

    @Test
    fun aBackupIsNamedForItsDay() {
        val day = LocalDate.of(2026, 12, 11)
        assertEquals("lumiere-backup-2026-12-11.lumiere", backupName(BackupKind.FULL, day))
        assertEquals("lumiere-backup-2026-12-11.lumiere", backupName(BackupKind.NO_POSTERS, day))
        assertEquals("lumiere-backup-2026-12-11.json", backupName(BackupKind.JSON, day))
    }
}
