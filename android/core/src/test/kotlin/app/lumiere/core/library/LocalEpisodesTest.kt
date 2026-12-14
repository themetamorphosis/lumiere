package app.lumiere.core.library

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.backup.BackupItem
import app.lumiere.core.backup.RestoreMode
import app.lumiere.core.media.ShowEpisodes
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.Episode
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.progress.ShowState
import app.lumiere.core.progress.Watch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

/** Ticks, watches and episode lists, against a real SQLite file. */
class LocalEpisodesTest {
    @get:Rule
    val dir = TemporaryFolder()

    // Noon on 14 December 2026.
    private var time = 1_797_249_600_000L
    private val library by lazy {
        LocalLibrary(BundledSQLiteDriver(), File(dir.root, "t.db").path, now = { time++ }, zone = ZoneOffset.UTC)
    }
    private val today = LocalDate.parse("2026-12-14")
    private val dark = ItemDraft("Dark", MediaType.TV, Status.WISHLIST)
    private val heat = ItemDraft("Heat", MediaType.MOVIE, Status.WISHLIST)
    private val first = EpisodeRef(1, 1)
    private val second = EpisodeRef(1, 2)
    private val later = EpisodeRef(1, 3)
    private val list =
        listOf(
            Episode(0, 1, "Extras", "2026-01-01", 10),
            Episode(1, 1, "One", "2026-01-01", 50),
            Episode(1, 2, "Two", "2026-01-08", 50),
            Episode(1, 3, airDate = "2027-01-01"),
        )

    private suspend fun saved(draft: ItemDraft): Item = (library.add(draft) as SaveResult.Saved).item

    private suspend fun listed(
        draft: ItemDraft = dark,
        running: Boolean = false,
    ): Item = saved(draft).also { library.keepShow(it.id, ShowEpisodes(list, running, tvmazeId = 7)) }

    private fun SaveResult.item() = (this as SaveResult.Saved).item

    private suspend fun log() = library.recentActivity(50).map { it.kind }.reversed()

    private suspend fun status(id: String) = library.item(id)!!.status

    @Test
    fun aCatalogueListIsKeptWithWhatItSaysOfTheShow() =
        runTest {
            val item = saved(dark.copy(endYear = 2020))
            assertNull(library.listedAt(item.id))
            assertEquals(ShowState(), library.show(item.id))
            assertEquals(emptyMap<String, ShowState>(), library.shows())
            val before = library.changes.value
            library.keepShow(item.id, ShowEpisodes(list, running = true, tvmazeId = 7, malId = 8))
            assertEquals(before + 1, library.changes.value)
            assertEquals(list, library.show(item.id).episodes)
            assertEquals(mapOf(item.id to ShowState(list)), library.shows())
            val filled = library.item(item.id)!!
            assertEquals(item.updatedAt, filled.updatedAt)
            assertEquals(dark.copy(running = true, tvmazeId = 7, malId = 8), filled.draft)
            val asked = library.listedAt(item.id)!!
            // The same again changes nothing, but is remembered as read.
            library.keepShow(item.id, ShowEpisodes(list, running = true, tvmazeId = 9))
            assertEquals(before + 1, library.changes.value)
            assertEquals(asked + 1, library.listedAt(item.id))
            // A new season appears.
            library.keepShow(item.id, ShowEpisodes(list + Episode(2, 1), running = true))
            assertEquals(5, library.show(item.id).episodes.size)
            library.keepShow("gone", ShowEpisodes(list, running = false))
            assertNull(library.show("gone").episodes.firstOrNull())
        }

    @Test
    fun theFirstTickStartsAShowAndTheLastFinishesOneThatHasEnded() =
        runTest {
            val item = listed()
            val started = library.tick(item.id, first).item()
            assertEquals(Status.WATCHING, started.status)
            assertEquals(listOf(Watch(1, 1, 1, started.updatedAt)), library.show(item.id).watches)
            assertEquals(Status.WATCHED, library.tick(item.id, second).item().status)
            assertEquals(
                listOf(ActivityKind.ADDED, ActivityKind.EPISODE, ActivityKind.STARTED, ActivityKind.EPISODE, ActivityKind.WATCHED),
                log(),
            )
            // Again is a rewatch.
            library.tick(item.id, second)
            assertEquals(listOf(1, 2), library.show(item.id).watches.map { it.plays })
            assertEquals(Status.WATCHED, status(item.id))
        }

    @Test
    fun aRunningShowStaysWatchingWhenItIsUpToDate() =
        runTest {
            val item = listed(running = true)
            library.setWatched(item.id, listOf(first, second), true)
            assertEquals(Status.WATCHING, status(item.id))
            assertEquals(true, library.show(item.id).progress(true, today).upToDate)
        }

    @Test
    fun manyAreMarkedAtOnceOrNotAtAll() =
        runTest {
            val item = listed()
            assertEquals(SaveResult.Refused(UNAIRED), library.setWatched(item.id, listOf(first, later), true))
            assertEquals(SaveResult.Refused(UNAIRED), library.tick(item.id, later))
            assertEquals(emptyList<Watch>(), library.show(item.id).watches)
            library.tick(item.id, first)
            // What is already ticked is not counted again, nor is one named twice.
            library.setWatched(item.id, listOf(first, second, second), true)
            assertEquals(listOf(1, 1), library.show(item.id).watches.map { it.plays })
            assertEquals(Status.WATCHED, status(item.id))
            val changed = library.item(item.id)!!.updatedAt
            assertEquals(changed, library.setWatched(item.id, listOf(first), true).item().updatedAt)
            assertEquals(Status.WATCHING, library.setWatched(item.id, listOf(second, later), false).item().status)
            assertEquals(listOf(first), library.show(item.id).watches.map { it.ref })
            // Its entry went from the history with it.
            assertEquals(1, log().count { it == ActivityKind.EPISODE })
        }

    @Test
    fun anEpisodeNoListKnowsCanStillBeTicked() =
        runTest {
            val item = saved(dark)
            library.tick(item.id, EpisodeRef(4, 2))
            assertEquals(listOf(EpisodeRef(4, 2)), library.show(item.id).watches.map { it.ref })
            assertEquals(Status.WATCHING, status(item.id))
            assertEquals(setOf(item.id), library.shows().keys)
        }

    @Test
    fun aShowTypedByHandHasTheEpisodesItWasSaidToHave() =
        runTest {
            val item = saved(dark.copy(seasons = listOf(2, 1)))
            assertEquals(listOf(first, second, EpisodeRef(2, 1)), library.show(item.id).episodes.map { it.ref })
            assertEquals(listOf(2, 1), library.item(item.id)!!.draft.seasons)
            library.setWatched(item.id, listOf(first, second, EpisodeRef(2, 1)), true)
            assertEquals(Status.WATCHED, status(item.id))
        }

    @Test
    fun nothingIsTickedOnATitleThatIsGone() =
        runTest {
            assertEquals(SaveResult.Missing, library.tick("x", first))
            assertEquals(SaveResult.Missing, library.setWatched("x", listOf(first), true))
            assertEquals(SaveResult.Missing, library.watchedAgain("x"))
            assertEquals(SaveResult.Missing, library.forgetWatch("x", 1))
        }

    @Test
    fun aDeletedShowBringsItsTicksBack() =
        runTest {
            val item = listed()
            library.tick(item.id, first)
            val gone = library.delete(item.id)!!
            assertEquals(emptyMap<String, ShowState>(), library.shows())
            library.restore(gone)
            assertEquals(1, library.show(item.id).watches.size)
        }

    @Test
    fun aFilmFinishedIsDatedAndCanBeWatchedAgain() =
        runTest {
            val item = saved(heat)
            assertEquals(0, item.timesWatched)
            val watched = library.setStatus(item.id, Status.WATCHED).item()
            assertEquals(listOf(watched.updatedAt), watched.watches)
            assertEquals(1, watched.timesWatched)
            val again = library.watchedAgain(item.id).item()
            assertEquals(2, again.timesWatched)
            assertEquals(again, library.item(item.id))
            val one = library.forgetWatch(item.id, watched.watches.single()).item()
            assertEquals(listOf(again.watches.last()), one.watches)
            assertEquals(Status.WATCHED, one.status)
            val none = library.forgetWatch(item.id, one.watches.single()).item()
            assertEquals(Status.WATCHING, none.status)
            assertEquals(0, none.timesWatched)
            // Finished again: a new day, and going back and forth adds no more.
            val once = library.setStatus(item.id, Status.WATCHED).item()
            library.setStatus(item.id, Status.WATCHING)
            assertEquals(once.watches, library.setStatus(item.id, Status.WATCHED).item().watches)
        }

    @Test
    fun aDayTakenBackLeavesAnUnfinishedFilmAsItWas() =
        runTest {
            val item = saved(heat)
            val watched = library.setStatus(item.id, Status.WATCHED).item()
            library.setStatus(item.id, Status.WISHLIST)
            assertEquals(Status.WISHLIST, library.forgetWatch(item.id, watched.watches.single()).item().status)
        }

    @Test
    fun aShowSetWatchedKeepsNoDayAndFilmsAreNotShows() =
        runTest {
            val show = listed()
            assertEquals(emptyList<Long>(), library.setStatus(show.id, Status.WATCHED).item().watches)
            saved(heat)
            assertEquals(setOf(show.id), library.shows().keys)
        }

    @Test
    fun aFilmWatchedBeforeDaysWereKeptCountsThatOnce() =
        runTest {
            val item = saved(heat.copy(status = Status.WATCHED))
            assertEquals(1, item.timesWatched)
            assertEquals(listOf(item.updatedAt, time), library.watchedAgain(item.id).item().watches)
            val wished = saved(heat.copy(title = "Ronin"))
            assertEquals(
                1,
                library
                    .watchedAgain(wished.id)
                    .item()
                    .watches.size,
            )
            assertEquals(Status.WATCHED, status(wished.id))
        }

    private fun entry(
        draft: ItemDraft,
        at: Long,
        episodes: List<Watch>?,
    ) = BackupItem(draft, at, at, false, null, null, episodes)

    @Test
    fun theNewerOfTwoCopiesBringsItsWholeSetOfTicks() =
        runTest {
            val item = listed()
            library.tick(item.id, first)
            val theirs = listOf(Watch(1, 2, 3, 500))
            val known = dark.copy(status = Status.WATCHING, tvmazeId = null)
            // Older, or from a file that says nothing of ticks: what is here stays.
            library.restore(listOf(entry(known, 1, theirs)), RestoreMode.MERGE) { false }
            assertEquals(listOf(first), library.show(item.id).watches.map { it.ref })
            library.restore(listOf(entry(known, time + 10, null)), RestoreMode.MERGE) { false }
            assertEquals(listOf(first), library.show(item.id).watches.map { it.ref })
            library.restore(listOf(entry(known, time + 20, theirs)), RestoreMode.MERGE) { false }
            assertEquals(theirs, library.show(item.id).watches)
            assertEquals(7L, library.item(item.id)!!.draft.tvmazeId)
            assertEquals(theirs, library.ticks()[item.id])
        }

    @Test
    fun aRestoredShowBringsItsTicksIntoTheHistory() =
        runTest {
            saved(dark).also { library.tick(it.id, first) }
            library.restore(listOf(entry(dark.copy(title = "1899"), 5, listOf(Watch(1, 1, 1, 9)))), RestoreMode.REPLACE) { false }
            assertEquals(
                listOf(9L),
                library
                    .ticks()
                    .values
                    .flatten()
                    .map { it.lastAt },
            )
            assertEquals(listOf(ActivityKind.EPISODE, ActivityKind.ADDED), log().sortedBy { it != ActivityKind.EPISODE })
        }
}
