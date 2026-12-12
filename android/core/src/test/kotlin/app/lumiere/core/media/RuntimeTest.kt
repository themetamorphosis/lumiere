package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class RuntimeTest {
    @Test
    fun animeIsTheLengthOfAnEpisodeTimesTheEpisodes() {
        assertEquals(24 * 12, animeRuntime("24 min per ep", 12))
        assertEquals(23, animeRuntime("23 min per ep", null))
        assertEquals(23, animeRuntime("23 min per ep", 0))
        assertEquals(90, animeRuntime("1 hr 30 min", 1))
        assertEquals(120, animeRuntime("2 hr", 1))
    }

    @Test
    fun animeWithNoReadableLengthCountsTwentyFourMinutes() {
        assertEquals(48, animeRuntime("Unknown", 2))
        assertEquals(24, animeRuntime("an hr or so", null))
    }

    @Test
    fun aSeriesAveragesItsEpisodeLengths() {
        assertEquals(500, totalTvRuntime(listOf(40, 60), lastEpisode = 90, episodes = 10))
    }

    @Test
    fun halvesRoundToTheEvenMinuteAsOnTheServer() {
        assertEquals(22, totalTvRuntime(listOf(22, 23), null, 1))
        assertEquals(24, totalTvRuntime(listOf(23, 24), null, 1))
    }

    @Test
    fun withoutEpisodeLengthsItTakesTheLastEpisodeThenAGuess() {
        assertEquals(500, totalTvRuntime(emptyList(), lastEpisode = 50, episodes = 10))
        assertEquals(250, totalTvRuntime(emptyList(), lastEpisode = 0, episodes = 10))
        assertEquals(25, totalTvRuntime(emptyList(), lastEpisode = null, episodes = null))
        assertEquals(25, totalTvRuntime(emptyList(), lastEpisode = null, episodes = 0))
    }

    @Test
    fun seriesAndAnimeShareTheSeriesGenres() {
        assertEquals("Science Fiction", genreName(MediaType.MOVIE, 878))
        assertEquals("Sci-Fi & Fantasy", genreName(MediaType.TV, 10765))
        assertEquals("Animation", genreName(MediaType.ANIME, 16))
        assertEquals(null, genreName(MediaType.MOVIE, 10765))
        assertEquals(listOf(878), genreIds(MediaType.MOVIE, "science fiction"))
        assertEquals(emptyList<Int>(), genreIds(MediaType.TV, "Horror"))
        assertEquals("Action & Adventure", genres(MediaType.TV).first())
        assertEquals("Action", genres(MediaType.MOVIE).first())
    }
}
