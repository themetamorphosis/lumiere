package app.lumiere.core.backup

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.ActivityKind
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.library.SaveResult
import app.lumiere.core.media.Metadata
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Putting a backup's titles into a library that has some already. */
class RestoreTest {
    @get:Rule
    val dir = TemporaryFolder()

    private var time = 1_000L
    private var broken = false

    private val library by lazy {
        LocalLibrary(BundledSQLiteDriver(), File(dir.root, "t.db").path, now = { if (broken) error("the disk is full") else time++ })
    }

    private fun draft(
        title: String,
        notes: String? = null,
    ) = ItemDraft(title, MediaType.MOVIE, Status.WATCHED, notes = notes)

    private fun add(title: String): Item = runBlocking { (library.add(draft(title)) as SaveResult.Saved).item }

    private fun saved(
        title: String,
        at: Long?,
        notes: String? = "theirs",
        poster: String? = null,
    ) = BackupItem(
        draft(title, notes),
        createdAt = at,
        updatedAt = at,
        needsEnrich = false,
        poster = poster,
        backdrop = poster?.let { "$it-wide" },
    )

    private fun all() = runBlocking { library.everything() }.sortedBy { it.title }

    private fun restore(
        mode: RestoreMode,
        vararg items: BackupItem,
    ) = runBlocking { library.restore(items.toList(), mode) { true } }

    private fun plan(vararg items: BackupItem) = runBlocking { library.plan(items.toList()) }

    @Test
    fun mergingAddsWhatIsNewAndTheNewerCopyWins() {
        add("Heat") // saved at 1000
        add("Ronin") // saved at 1001
        val incoming = arrayOf(saved("Heat", 5_000), saved("Ronin", 5), saved("Alien", 7))

        assertEquals(RestoreCounts(added = 1, overwritten = 1, kept = 1), restore(RestoreMode.MERGE, *incoming))

        assertEquals(listOf("Alien", "Heat", "Ronin"), all().map { it.title })
        assertEquals(listOf("theirs", "theirs", null), all().map { it.draft.notes })
        assertEquals(listOf(7L, 5_000L, 1_001L), all().map { it.updatedAt })
    }

    @Test
    fun replacingLeavesOnlyWhatTheBackupHolds() {
        add("Heat")
        add("Ronin")
        assertEquals(RestoreCounts(added = 2, removed = 2), restore(RestoreMode.REPLACE, saved("Heat", 5), saved("Alien", 7)))
        assertEquals(listOf("Alien", "Heat"), all().map { it.title })
        // The history is the restored library's.
        assertEquals(listOf(7L, 5L), runBlocking { library.recentActivity(10) }.map { it.at })
    }

    @Test
    fun aCopyThatDoesNotSayWhenItChangedDoesNotWin() {
        add("Heat")
        assertEquals(RestoreCounts(kept = 1), restore(RestoreMode.MERGE, saved("Heat", null)))
        assertNull(all().single().draft.notes)
    }

    @Test
    fun theSameTitleTwiceInAFileIsOneTitle() {
        assertEquals(
            RestoreCounts(added = 1, overwritten = 1, kept = 1),
            restore(RestoreMode.MERGE, saved("Heat", 5), saved("Heat", 9, notes = "later"), saved("Heat", 1)),
        )
        assertEquals("later", all().single().draft.notes)
    }

    @Test
    fun whatWouldHappenCanBeSeenWithoutItHappening() {
        add("Heat")
        add("Ronin")
        val before = all()
        val changes = library.changes.value
        val incoming = arrayOf(saved("Heat", 5_000), saved("Ronin", 5), saved("Alien", 7))

        assertEquals(
            RestorePlan(
                merge = RestoreCounts(added = 1, overwritten = 1, kept = 1),
                replace = RestoreCounts(added = 3, removed = 2),
            ),
            plan(*incoming),
        )

        assertEquals(before, all())
        assertEquals(changes, library.changes.value)
        assertEquals(2, runBlocking { library.recentActivity(10) }.size)
    }

    @Test
    fun aNewTitleJoinsTheHistoryWhenItWasFirstAdded() {
        restore(RestoreMode.MERGE, saved("Heat", 42), saved("Ronin", null))
        val history = runBlocking { library.recentActivity(10) }
        assertEquals(listOf(ActivityKind.ADDED, ActivityKind.ADDED), history.map { it.kind })
        assertEquals(42L, history.last().at)
        // A file that gives no time means now.
        assertTrue(all().last().createdAt >= 1_000)
        assertEquals(all().last().createdAt, all().last().updatedAt)
    }

    @Test
    fun anOverwrittenTitleKeepsItsPlaceInHistoryAndItsPicture() {
        val heat = add("Heat")
        runBlocking { library.enriched(heat, Metadata(), "mine", "wide", done = true) }
        restore(RestoreMode.MERGE, saved("Heat", 5_000))
        val now = all().single()
        assertEquals(heat.id, now.id)
        assertEquals("theirs", now.draft.notes)
        assertEquals("mine" to "wide", now.poster to now.backdrop)

        // The file's own pictures take their place when it has them.
        restore(RestoreMode.MERGE, saved("Heat", 5_500, poster = "theirs"))
        assertEquals("theirs" to "theirs-wide", all().single().poster to all().single().backdrop)

        // But not the picture of a cover it no longer has.
        restore(RestoreMode.MERGE, saved("Heat", 6_000).copy(draft = draft("Heat").copy(coverUrl = "https://x/new.jpg")))
        assertNull(all().single().poster)
    }

    @Test
    fun aPictureThatDidNotArriveIsNotPromised() {
        runBlocking { library.restore(listOf(saved("Heat", 5, poster = "gone")), RestoreMode.MERGE) { false } }
        assertNull(all().single().poster)
        assertNull(all().single().backdrop)
    }

    @Test
    fun aRestoreThatFailsPartWayChangesNothing() {
        add("Heat")
        add("Ronin")
        val before = all()
        val changes = library.changes.value
        broken = true
        // The third title has no time of its own, so the clock is asked, and fails.
        val incoming = arrayOf(saved("Heat", 5_000), saved("Alien", 7), saved("Dune", null))

        RestoreMode.entries.forEach { mode ->
            assertTrue(runCatching { restore(mode, *incoming) }.isFailure)
            assertEquals(before, all())
        }
        assertEquals(changes, library.changes.value)
    }

    @Test
    fun aRestoreIsAnnounced() {
        val changes = library.changes.value
        restore(RestoreMode.MERGE, saved("Heat", 5))
        assertTrue(library.changes.value > changes)
    }

    @Test
    fun manyTitlesCanBeAddedAtOnce() {
        add("Heat")
        val changes = library.changes.value
        val results = runBlocking { library.addAll(listOf(draft("Ronin"), draft("Heat"), draft(""))) }
        assertTrue(results[0] is SaveResult.Saved)
        assertTrue(results[1] is SaveResult.Duplicate)
        assertTrue(results[2] is SaveResult.Invalid)
        assertEquals(listOf("Heat", "Ronin"), all().map { it.title })
        assertEquals(changes + 1, library.changes.value)
        assertEquals(2, runBlocking { library.recentActivity(10) }.size)

        runBlocking { library.addAll(listOf(draft("Heat"))) }
        assertEquals(changes + 1, library.changes.value)
    }
}
