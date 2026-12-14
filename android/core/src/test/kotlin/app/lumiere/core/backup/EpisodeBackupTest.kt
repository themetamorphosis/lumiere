package app.lumiere.core.backup

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.library.SaveResult
import app.lumiere.core.media.PosterStore
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.progress.Watch
import app.lumiere.core.settings.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EpisodeBackupTest {
    @get:Rule
    val dir = TemporaryFolder()

    private var time = 100L

    private fun library(name: String) = LocalLibrary(BundledSQLiteDriver(), File(dir.root, name).path, now = { time++ })

    private fun backups(library: LocalLibrary) = Backups(library, PosterStore(dir.newFolder()), "android") { 1 }

    private fun read(json: String): Opened.Ok = readBackup(dir.newFile().apply { writeText(json) }) as Opened.Ok

    private fun write(library: LocalLibrary): File =
        dir.newFile().apply {
            outputStream().use { runBlocking { backups(library).write(it, BackupKind.JSON, BackupSettings(ThemeMode.System, "")) } }
        }

    @Test
    fun ticksDatesAndIdsGoRoundTheFile() =
        runBlocking {
            val from = library("a.db")
            val show = ItemDraft("Dark", MediaType.TV, Status.WISHLIST, tvmazeId = 3, malId = 4, seasons = listOf(2))
            val dark = (from.add(show) as SaveResult.Saved).item
            from.tick(dark.id, EpisodeRef(1, 1))
            from.tick(dark.id, EpisodeRef(1, 1))
            val heat = (from.add(ItemDraft("Heat", MediaType.MOVIE, Status.WISHLIST)) as SaveResult.Saved).item
            val watched = (from.watchedAgain(heat.id) as SaveResult.Saved).item
            val to = library("b.db")
            val backup = readBackup(write(from)) as Opened.Ok
            backups(to).restore(backup.backup, RestoreMode.MERGE)
            val items = to.everything().associateBy { it.title }
            assertEquals(from.item(dark.id)!!.draft, items.getValue("Dark").draft)
            assertEquals(watched.watches, items.getValue("Heat").watches)
            assertEquals(listOf(listOf(2)), to.ticks().values.map { ticks -> ticks.map { it.plays } })
        }

    @Test
    fun rowsThatAreNotTicksAreLeftOut() {
        val opened =
            read(
                """[{"title":"Dark","mediaType":"tv","seasons":[3,-1,9999999],"watchedAt":["x",5,{}],
                "episodes":[[1,1,2,9],[1,2,0,9],[1,3],"no",[1,"a",1,9]]},{"title":"Heat"}]""",
            )
        val dark = opened.backup.items.first()
        assertEquals(listOf(Watch(1, 1, 2, 9)), dark.episodes)
        assertEquals(listOf(3), dark.draft.seasons)
        assertEquals(listOf(5L), dark.watches)
        assertNull(
            opened.backup.items
                .last()
                .episodes,
        )
    }

    @Test
    fun aFirstVersionBackupStillRestores() {
        val opened = read("""{"format":"lumiere-backup","version":1,"items":[{"title":"Heat"}]}""")
        assertTrue(
            opened.backup.items
                .single()
                .episodes == null,
        )
    }
}
