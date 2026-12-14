package app.lumiere.core.progress

import app.lumiere.core.model.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ProgressTest {
    private val today = LocalDate.parse("2026-12-14")

    private fun episode(
        season: Int,
        number: Int,
        airDate: String? = "2026-01-01",
    ) = Episode(season, number, airDate = airDate)

    private fun watch(
        season: Int,
        number: Int,
        plays: Int = 1,
    ) = Watch(season, number, plays, lastAt = 5)

    private val two = listOf(episode(0, 1), episode(1, 1), episode(1, 2), episode(2, 1), episode(2, 2, "2027-01-01"))

    private fun progress(
        watches: List<Watch>,
        episodes: List<Episode> = two,
        running: Boolean = false,
    ) = ShowState(episodes, watches).progress(running, today)

    @Test
    fun anEpisodeHasAiredByItsDate() {
        assertEquals(two.dropLast(1), ShowState(two).aired(running = false, today))
        val onTheDay = listOf(episode(1, 1, "2026-12-14"), episode(1, 2, "not a date"))
        assertEquals(onTheDay, ShowState(onTheDay).aired(running = false, today))
    }

    @Test
    fun anUndatedEpisodeHasAiredUnlessTheShowMayStillBeMakingIt() {
        val list = listOf(episode(1, 1, null), episode(1, 2), episode(1, 3, null))
        assertEquals(list, ShowState(list).aired(running = false, today))
        // Something later has aired, so the first one must have too.
        assertEquals(list.take(2), ShowState(list).aired(running = true, today))
        // Nothing has aired yet, so an undated one has not either.
        assertEquals(emptyList<Episode>(), ShowState(listOf(episode(1, 1, null), episode(1, 2, "2027-01-01"))).aired(true, today))
        assertEquals(emptyList<Episode>(), typedEpisodes(listOf(0)))
        assertEquals(emptyList<Episode>(), typedEpisodes(emptyList()))
        // A show typed by hand has no dates at all.
        val typed = typedEpisodes(listOf(2, 1))
        assertEquals(typed, ShowState(typed).aired(running = true, today))
        assertEquals(listOf(EpisodeRef(1, 1), EpisodeRef(1, 2), EpisodeRef(2, 1)), typed.map { it.ref })
    }

    @Test
    fun progressCountsAiredEpisodesAndNeverSpecials() {
        val none = progress(emptyList())
        assertEquals(3, none.aired)
        assertEquals(4, none.total)
        assertEquals(0, none.watched)
        assertEquals(EpisodeRef(1, 1), none.next?.ref)
        assertNull(none.last)
        assertEquals(0f, none.fraction)
        val some = progress(listOf(watch(0, 1), watch(1, 1), watch(1, 2)))
        assertEquals(2, some.watched)
        assertEquals(EpisodeRef(1, 2), some.last)
        assertEquals(EpisodeRef(2, 1), some.next?.ref)
        assertEquals("S1 · E2", some.last?.label)
        assertEquals("2 of 3 episodes", some.counted)
    }

    @Test
    fun theNextEpisodeFollowsTheFurthestWatchedOrIsTheFirstLeft() {
        assertEquals(EpisodeRef(2, 1), progress(listOf(watch(1, 2))).next?.ref)
        assertEquals(EpisodeRef(1, 1), progress(listOf(watch(2, 1))).next?.ref)
        assertNull(progress(listOf(watch(1, 1), watch(1, 2), watch(2, 1))).next)
    }

    @Test
    fun upToDateMeansEverythingAiredOfAShowStillRunning() {
        val all = listOf(watch(1, 1), watch(1, 2), watch(2, 1))
        assertTrue(progress(all, running = true).upToDate)
        assertTrue(progress(all, running = true).complete)
        assertTrue(!progress(all, running = false).upToDate)
        assertTrue(!progress(emptyList(), running = true).upToDate)
        assertTrue(!progress(emptyList(), emptyList()).complete)
    }

    @Test
    fun withNoListOnlyTheTicksAreKnown() {
        val ticks = progress(listOf(watch(2, 3), watch(1, 9), watch(0, 2)), emptyList())
        assertEquals(2, ticks.watched)
        assertEquals(0, ticks.aired)
        assertEquals(EpisodeRef(2, 3), ticks.last)
        assertEquals("2 episodes", ticks.counted)
        assertEquals(0f, ticks.fraction)
        assertEquals("1 episode", progress(listOf(watch(1, 1)), emptyList()).counted)
        assertEquals(1f, progress(listOf(watch(1, 1)), listOf(episode(1, 1))).fraction)
    }

    @Test
    fun markingGoesUpToAnEpisodeAcrossSeasonsOrThroughOne() {
        val aired = ShowState(two).aired(running = false, today)
        assertEquals(listOf(EpisodeRef(1, 1), EpisodeRef(1, 2), EpisodeRef(2, 1)), upTo(aired, EpisodeRef(2, 1)))
        assertEquals(listOf(EpisodeRef(1, 1), EpisodeRef(1, 2)), ofSeason(aired, 1))
        // Up to a special means the specials up to it, and nothing else.
        assertEquals(listOf(EpisodeRef(0, 1)), upTo(aired, EpisodeRef(0, 1)))
        assertEquals(listOf(EpisodeRef(0, 1)), ofSeason(aired, 0))
    }

    @Test
    fun theStatusFollowsTheTicks() {
        fun after(
            status: Status,
            ticked: Boolean,
            complete: Boolean = false,
            running: Boolean = false,
        ) = statusAfter(status, ticked, complete, running)

        assertEquals(Status.WATCHING, after(Status.WISHLIST, ticked = true))
        assertEquals(Status.WATCHING, after(Status.WATCHING, ticked = true))
        assertEquals(Status.WATCHED, after(Status.WATCHING, ticked = true, complete = true))
        assertEquals(Status.WATCHED, after(Status.WISHLIST, ticked = true, complete = true))
        assertEquals(Status.WATCHING, after(Status.WATCHING, ticked = true, complete = true, running = true))
        assertEquals(Status.WATCHING, after(Status.WISHLIST, ticked = true, complete = true, running = true))
        assertEquals(Status.WATCHED, after(Status.WATCHED, ticked = true))
        assertEquals(Status.WATCHING, after(Status.WATCHED, ticked = false))
        assertEquals(Status.WATCHING, after(Status.WATCHING, ticked = false))
        assertEquals(Status.WISHLIST, after(Status.WISHLIST, ticked = false))
    }
}
