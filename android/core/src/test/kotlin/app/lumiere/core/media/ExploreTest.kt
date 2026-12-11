package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExploreTest {
    @Test
    fun theExplorerStartsWithEverythingPopular() {
        assertEquals(ListRequest.Discover(MediaType.MOVIE, null, null, DiscoverSort.POPULAR), Explore().request())
    }

    @Test
    fun aChoiceMadeTwiceIsTakenBack() {
        val chosen = Explore().genre("Crime").decade(1990)
        assertEquals("Crime", chosen.genre)
        assertEquals(1990, chosen.decade)
        assertNull(chosen.genre("Crime").genre)
        assertNull(chosen.decade(1990).decade)
        assertEquals("Drama", chosen.genre("Drama").genre)
        assertEquals(2000, chosen.decade(2000).decade)
    }

    @Test
    fun changingTheKindDropsAGenreItDoesNotHave() {
        assertNull(Explore().genre("Horror").of(MediaType.TV).genre)
        assertEquals("Drama", Explore().genre("Drama").of(MediaType.TV).genre)
        assertNull(Explore().of(MediaType.ANIME).genre)
    }

    @Test
    fun anAgeIsSaidInItsLargestUnit() {
        val minute = 60_000L
        val hour = 60 * minute
        val day = 24 * hour
        mapOf(
            0L to "just now",
            minute - 1 to "just now",
            minute to "1 minute ago",
            59 * minute to "59 minutes ago",
            hour to "1 hour ago",
            23 * hour to "23 hours ago",
            day to "1 day ago",
            40 * day to "40 days ago",
        ).forEach { (age, said) -> assertEquals(said, agoText(1_000, 1_000 + age)) }
    }
}
