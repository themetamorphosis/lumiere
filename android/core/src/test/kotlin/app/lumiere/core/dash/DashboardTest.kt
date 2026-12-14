package app.lumiere.core.dash

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.ActivityKind
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.library.SaveResult
import app.lumiere.core.library.ShelfView
import app.lumiere.core.media.ShowEpisodes
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.Episode
import app.lumiere.core.progress.EpisodeRef
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class DashboardTest {
    @get:Rule
    val dir = TemporaryFolder()

    private var time = at("2026-12-11")

    private val library by lazy { LocalLibrary(BundledSQLiteDriver(), File(dir.root, "t.db").path, now = { time++ }) }

    private fun at(
        date: String,
        zone: ZoneId = ZoneOffset.UTC,
    ) = LocalDate
        .parse(date)
        .atTime(12, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()

    private suspend fun save(
        title: String,
        status: Status = Status.WATCHED,
        type: MediaType = MediaType.MOVIE,
        runtime: Int? = null,
        genres: List<String> = emptyList(),
        favorite: Boolean = false,
    ): Item =
        (
            library.add(
                ItemDraft(title, type, status, runtime = runtime, genres = genres, favorite = favorite),
            ) as SaveResult.Saved
        ).item

    private suspend fun dashboard(
        now: Long = time,
        zone: ZoneId = ZoneOffset.UTC,
    ) = library.dashboard(now, zone)

    @Test
    fun anEmptyLibraryCountsNothing() =
        runTest {
            val d = dashboard()
            assertEquals(0, d.total)
            assertEquals(0, d.hoursWatched)
            assertEquals(0, d.addedThisWeek)
            assertEquals(Status.entries.map { it to 0 }, d.statuses.map { it.of to it.count })
            assertEquals(MediaType.entries.map { it to 0 }, d.types.map { it.of to it.count })
            assertEquals(emptyList<Slice<String>>(), d.genres)
            assertEquals(0, d.favorites.count)
            assertEquals(emptyList<Item>(), d.favoriteTitles)
            assertEquals(emptyList<Item>(), d.continueWatching)
            assertEquals(emptyList<Happening>(), d.recent)
            assertEquals(0, d.heatmap.activeDays)
        }

    @Test
    fun titlesAreCountedByStatusAndKind() =
        runTest {
            save("Heat")
            save("Ran")
            save("Dark", Status.WATCHING, MediaType.TV)
            save("Frieren", Status.WISHLIST, MediaType.ANIME)
            val d = dashboard()
            assertEquals(4, d.total)
            assertEquals(listOf(2, 1, 1), d.statuses.map { it.count })
            assertEquals(listOf(2, 1, 1), d.types.map { it.count })
        }

    @Test
    fun hoursComeFromWhatWasWatchedRoundedToTheNearest() =
        runTest {
            save("Heat", runtime = 170)
            save("No runtime")
            save("Later", Status.WISHLIST, runtime = 600)
            save("Now", Status.WATCHING, runtime = 600)
            // 170 minutes is nearer three hours than two.
            assertEquals(3, dashboard().hoursWatched)
        }

    @Test
    fun genresAreThoseOfWatchedTitlesMostCommonFirstAndTiesByName() =
        runTest {
            save("A", genres = listOf("Drama", "Crime"))
            save("B", genres = listOf("Drama", "Action"))
            save("C", Status.WISHLIST, genres = listOf("Horror"))
            save("D", genres = listOf("Western", "Comedy", "Music", "Mystery"))
            assertEquals(
                listOf("Drama" to 2, "Action" to 1, "Comedy" to 1, "Crime" to 1, "Music" to 1),
                dashboard().genres.map { it.of to it.count },
            )
        }

    @Test
    fun aCountOpensTheShelfHoldingMostOfIt() =
        runTest {
            save("Heat")
            save("Dark", Status.WATCHED, MediaType.TV, genres = listOf("Drama"))
            save("Lost", Status.WATCHED, MediaType.TV)
            save("Frieren", Status.WATCHING, MediaType.ANIME, favorite = true)
            val d = dashboard()
            assertEquals(ShelfView(Status.WATCHED, MediaType.TV), d.statuses[0].shelf)
            assertEquals(ShelfView(Status.WATCHING, MediaType.ANIME), d.statuses[1].shelf)
            // Nothing on the wishlist: its first shelf.
            assertEquals(ShelfView(Status.WISHLIST, MediaType.MOVIE), d.statuses[2].shelf)
            assertEquals(ShelfView(Status.WATCHED, MediaType.TV), d.types[1].shelf)
            assertEquals(ShelfView(Status.WATCHING, MediaType.ANIME), d.types[2].shelf)
            assertEquals(ShelfView(Status.WATCHED, MediaType.TV, search = "Drama"), d.genres.single().shelf)
            assertEquals(ShelfView(Status.WATCHING, MediaType.ANIME, favoritesOnly = true), d.favorites.shelf)
        }

    @Test
    fun aKindWithNothingOpensItsWatchedShelf() =
        runTest {
            assertEquals(ShelfView(Status.WATCHED, MediaType.TV), dashboard().types[1].shelf)
            assertEquals(ShelfView(Status.WATCHED, favoritesOnly = true), dashboard().favorites.shelf)
        }

    @Test
    fun favouritesAreTheLatestTouchedFirstAndOnlyAFew() =
        runTest {
            repeat(14) { save("F$it", favorite = true) }
            save("Not one")
            val d = dashboard()
            assertEquals(14, d.favorites.count)
            assertEquals((13 downTo 2).map { "F$it" }, d.favoriteTitles.map { it.title })
        }

    @Test
    fun whatIsUnderWayIsOrderedByWhatHappenedLast() =
        runTest {
            val heat = save("Heat", Status.WATCHING)
            save("Dark", Status.WATCHING, MediaType.TV)
            save("Ran")
            library.toggleFavorite(heat.id)
            assertEquals(listOf("Heat", "Dark"), dashboard().continueWatching.map { it.title })
        }

    @Test
    fun aTitleWithNoHistoryIsPlacedByWhenItChanged() =
        runTest {
            val old = save("Old", Status.WATCHING)
            library.delete(old.id)
            save("Newer", Status.WATCHING)
            // Put back as a restore would, changed since, with nothing new in the log.
            library.restore(old.copy(id = "other", updatedAt = time + 1_000))
            assertEquals(listOf("Old", "Newer"), dashboard().continueWatching.map { it.title })
        }

    @Test
    fun recentActivityNamesTheTitleAndSkipsDeletedOnes() =
        runTest {
            val heat = save("Heat", Status.WISHLIST)
            val gone = save("Gone")
            library.setStatus(heat.id, Status.WATCHING)
            library.delete(gone.id)
            assertEquals(
                listOf("Heat" to ActivityKind.STARTED, "Heat" to ActivityKind.ADDED),
                dashboard().recent.map { it.item.title to it.kind },
            )
        }

    @Test
    fun theSameThingTwiceInADayIsSaidOnce() =
        runTest {
            val heat = save("Heat")
            repeat(3) { library.update(heat.id, heat.draft.copy(notes = "$it")) }
            time = at("2026-12-12")
            library.update(heat.id, heat.draft.copy(notes = "again"))
            assertEquals(
                listOf(ActivityKind.EDITED to "Today", ActivityKind.EDITED to "Yesterday", ActivityKind.ADDED to "Yesterday"),
                dashboard().recent.map { it.kind to it.day },
            )
        }

    @Test
    fun onlyTheLatestFewAreListed() =
        runTest {
            repeat(10) { save("T$it") }
            assertEquals((9 downTo 4).map { "T$it" }, dashboard().recent.map { it.item.title })
        }

    @Test
    fun daysAreSaidAsAPersonWould() =
        runTest {
            listOf("2025-12-31", "2026-11-30", "2026-12-05", "2026-12-09", "2026-12-10", "2026-12-11").forEach {
                time = at(it)
                save(it)
            }
            assertEquals(
                listOf("Today", "Yesterday", "2 days ago", "6 days ago", "30 Nov", "31 Dec 2025"),
                dashboard(at("2026-12-11")).recent.map { it.day },
            )
        }

    @Test
    fun theWeeksAdditionsAreThoseOfTheLastSevenDays() =
        runTest {
            time = at("2026-12-01")
            save("Old")
            time = at("2026-12-06")
            save("New")
            assertEquals(1, dashboard(at("2026-12-11")).addedThisWeek)
        }

    @Test
    fun theHeatmapCoversTheLast365DaysEndingToday() =
        runTest {
            time = at("2025-12-11")
            save("A year and a day ago")
            time = at("2025-12-12")
            save("First day")
            time = at("2026-12-11")
            repeat(5) { save("Today $it") }
            val map = dashboard(at("2026-12-11")).heatmap
            assertEquals(365, map.days.size)
            assertEquals(LocalDate.parse("2025-12-12"), map.days.first().date)
            assertEquals(LocalDate.parse("2026-12-11"), map.days.last().date)
            assertEquals(1, map.days.first().count)
            assertEquals(5, map.days.last().count)
            assertEquals(2, map.activeDays)
        }

    @Test
    fun aLeapDayHasItsOwnSquare() =
        runTest {
            time = at("2028-02-29")
            save("Leap")
            val map = dashboard(at("2028-03-01")).heatmap
            assertEquals(365, map.days.size)
            // 366 days lie between these dates a year apart, so the window starts a day later.
            assertEquals(LocalDate.parse("2027-03-03"), map.days.first().date)
            assertEquals(1, map.days.single { it.date == LocalDate.parse("2028-02-29") }.count)
        }

    @Test
    fun daysAreThoseOfThePhonesTimeZone() =
        runTest {
            val tokyo = ZoneId.of("Asia/Tokyo")
            // 20:00 UTC on the 10th is already the 11th in Tokyo.
            time =
                LocalDate
                    .parse("2026-12-10")
                    .atTime(20, 0)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            save("Late")
            assertEquals(
                1,
                dashboard(at("2026-12-11"), tokyo)
                    .heatmap.days
                    .last()
                    .count,
            )
        }

    @Test
    fun theHeatmapIsLaidOutInWeeksFromMonday() =
        runTest {
            // 12 December 2025 was a Friday, so four blanks come before it.
            val weeks = dashboard(at("2026-12-11")).heatmap.weeks
            assertEquals(List(4) { null }, weeks.first().take(4))
            assertEquals(LocalDate.parse("2025-12-12"), weeks.first()[4]!!.date)
            assertTrue(weeks.dropLast(1).all { it.size == 7 })
            assertEquals(LocalDate.parse("2026-12-11"), weeks.last().last()!!.date)
        }

    @Test
    fun busierDaysAreDarker() {
        val date = LocalDate.parse("2026-12-11")
        assertEquals(listOf(0, 1, 2, 2, 3, 3), listOf(0, 1, 2, 3, 4, 40).map { Day(date, it).level })
    }

    @Test
    fun aBigLibraryIsAllCounted() =
        runTest {
            repeat(5_000) { save("T$it", runtime = 60) }
            val d = dashboard()
            assertEquals(5_000, d.total)
            assertEquals(5_000, d.hoursWatched)
        }

    @Test
    fun hoursCountEveryEpisodeAndEveryRewatch() =
        runTest {
            val film = save("Heat", runtime = 90)
            library.watchedAgain(film.id)
            // Half a show counts its half: 2 of 4 at 60 minutes, one of them twice, and a special.
            val show = save("Dark", Status.WATCHING, MediaType.TV, runtime = 240)
            library.keepShow(
                show.id,
                ShowEpisodes(listOf(Episode(0, 1, runtime = 60)) + (1..4).map { Episode(1, it, runtime = 60) }, running = false),
            )
            library.setWatched(show.id, listOf(EpisodeRef(0, 1), EpisodeRef(1, 1), EpisodeRef(1, 2)), true)
            library.tick(show.id, EpisodeRef(1, 1))
            val d = dashboard()
            assertEquals(7, d.hoursWatched)
            assertEquals(2, d.episodesWatched)
            assertEquals(2, d.progress.getValue(show.id).watched)
            assertEquals(ActivityKind.EPISODE, d.recent.first().kind)
        }

    @Test
    fun episodesWithNoLengthShareTheSeriesLength() =
        runTest {
            val listed = save("A", Status.WATCHING, MediaType.TV, runtime = 240)
            library.keepShow(listed.id, ShowEpisodes((1..4).map { Episode(1, it) }, running = false))
            library.tick(listed.id, EpisodeRef(1, 1))
            val mixed = save("B", Status.WATCHING, MediaType.TV)
            library.keepShow(mixed.id, ShowEpisodes(listOf(Episode(1, 1, runtime = 30), Episode(1, 2)), running = false))
            library.tick(mixed.id, EpisodeRef(1, 2))
            val unlisted = save("C", Status.WATCHING, MediaType.TV, runtime = 600)
            library.tick(unlisted.id, EpisodeRef(1, 1))
            // 60 + 30 + nothing known.
            assertEquals(2, dashboard().hoursWatched)
            // Marked watched with no tick for every one: the whole series counts.
            library.setStatus(unlisted.id, Status.WATCHED)
            assertEquals(12, dashboard().hoursWatched)
        }
}
