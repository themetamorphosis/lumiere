package app.lumiere.core.media

import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.Episode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class EpisodeSourcesTest {
    @get:Rule
    val web = FakeWeb()

    private val dark = ShowRef("Dark", MediaType.TV, 2017, tmdbId = 70523)
    private val frieren = ShowRef("Frieren", MediaType.ANIME, 2023)

    private fun tmdb(key: String = "k") = TmdbSource(web.http, { key }, web.base)

    private fun server(address: String = web.base) = ServerSource(web.http) { address }

    private fun tvmaze() = TvMazeSource(web.http, web.base)

    private var pauses = 0

    private fun jikan() = JikanSource(web.http, web.base) { pauses++ }

    @Test
    fun tmdbGivesEverySeasonAndWhetherMoreAreComing() =
        runTest {
            web.json(
                "/tv/70523",
                """{"in_production":true,"seasons":[{"season_number":0},{"season_number":1},{}],
                "season/0":{"episodes":[{"episode_number":1,"runtime":0},{"episode_number":2}]},
                "season/1":{"episodes":[{"episode_number":1,"name":"Secrets","air_date":"2017-12-01","runtime":51}]}}""",
            )
            val found = tmdb().episodes(dark).value()
            assertEquals(listOf(Episode(0, 1), Episode(0, 2), Episode(1, 1, "Secrets", "2017-12-01", 51)), found.episodes)
            assertEquals(true, found.running)
            assertEquals("season/0,season/1", web.question("/tv/70523").queryParameter("append_to_response"))
            web.json("/tv/70523", """{"seasons":[{"season_number":2}]}""")
            assertEquals(ShowEpisodes(emptyList(), running = false), tmdb().episodes(dark).value())
            web.status("/tv/70523", 429)
            assertEquals(Problem.BUSY, tmdb().episodes(dark).problem())
            assertNull(tmdb("").episodes(dark))
            assertNull(tmdb().episodes(dark.copy(tmdbId = null)))
        }

    @Test
    fun tmdbFailingPartWayIsAFailure() =
        runTest {
            web.json("/tv/1", """{"seasons":[${(1..21).joinToString { """{"season_number":$it}""" }}]}""")
            assertEquals(ShowEpisodes(emptyList(), running = false), tmdb().episodes(dark.copy(tmdbId = 1)).value())
            assertEquals(3, web.asked.size)
            web.json("/tv/2", """{"seasons":[{"season_number":1}],"season/1":{"episodes":[{}]}}""")
            assertEquals(Problem.MALFORMED, tmdb().episodes(dark.copy(tmdbId = 2)).problem())
        }

    @Test
    fun aServerIsAskedForOneSeasonAfterAnother() =
        runTest {
            web.json(
                "/media/tv/70523/seasons/1",
                """{"seasons":[1,2],"running":true,"episodes":[{"number":1,"name":"Secrets","airDate":"2017-12-01","runtime":51}]}""",
            )
            web.json("/media/tv/70523/seasons/2", """{"seasons":[1,2],"running":true,"episodes":[{"number":1}]}""")
            val found = server().episodes(dark).value()
            assertEquals(listOf(Episode(1, 1, "Secrets", "2017-12-01", 51), Episode(2, 1)), found.episodes)
            assertEquals(true, found.running)
            assertEquals("tv", web.question("/media/tv/70523/seasons/2").queryParameter("type"))
            web.status("/media/tv/70523/seasons/2", 503)
            assertEquals(Problem.UNAVAILABLE, server().episodes(dark).problem())
            web.json("/media/tv/70523/seasons/1", """{"seasons":[1],"episodes":[]}""")
            assertEquals(ShowEpisodes(emptyList(), running = false), server().episodes(dark).value())
            assertEquals(Problem.NOT_FOUND, server().episodes(dark.copy(tmdbId = 5)).problem())
            assertNull(server("").episodes(dark))
            assertNull(server().episodes(dark.copy(tmdbId = null)))
        }

    @Test
    fun tvmazeFindsTheShowByNameAndYear() =
        runTest {
            web.json(
                "/search/shows",
                """[{"show":{"id":1,"name":"Dark","premiered":"1990-01-01"}},{"show":{"id":2,"name":"DARK","premiered":"2017-12-01"}}]""",
            )
            web.json(
                "/shows/2",
                """{"status":"Ended","_embedded":{"episodes":[{"season":1,"number":1,"name":"Secrets",
                "airdate":"2017-12-01","runtime":51},{"season":1,"number":null}]}}""",
            )
            val found = tvmaze().episodes(dark).value()
            assertEquals(ShowEpisodes(listOf(Episode(1, 1, "Secrets", "2017-12-01", 51)), false, tvmazeId = 2), found)
            web.json("/shows/9", """{"status":"Running","_embedded":{}}""")
            assertEquals(ShowEpisodes(emptyList(), true, tvmazeId = 9), tvmaze().episodes(dark.copy(tvmazeId = 9)).value())
            assertEquals(Problem.NOT_FOUND, tvmaze().episodes(dark.copy(title = "Light")).problem())
            web.status("/search/shows", 500)
            assertEquals(Problem.UNAVAILABLE, tvmaze().episodes(dark).problem())
            assertNull(tvmaze().episodes(frieren))
        }

    @Test
    fun jikanCountsEpisodesItCannotName() =
        runTest {
            web.json(
                "/anime",
                """{"data":[{"mal_id":5,"title":"Frieren","year":null},{"mal_id":6,"title":"Other"}]}""",
            )
            web.json("/anime/5", """{"data":{"airing":true,"episodes":3,"duration":"23 min per ep"}}""")
            web.json(
                "/anime/5/episodes",
                """{"data":[{"mal_id":2,"title":"Two","aired":"2023-10-06T00:00:00+00:00"}],"pagination":{"has_next_page":false}}""",
            )
            val found = jikan().episodes(frieren).value()
            assertEquals(
                listOf(Episode(1, 1, runtime = 23), Episode(1, 2, "Two", "2023-10-06", 23), Episode(1, 3, runtime = 23)),
                found.episodes,
            )
            assertEquals(true, found.running)
            assertEquals(5L, found.malId)
            assertEquals(1, pauses)
        }

    @Test
    fun jikanReadsEveryPageAndSaysWhatWentWrong() =
        runTest {
            val show = frieren.copy(malId = 5)
            web.json("/anime/5", """{"data":{}}""")
            web.json("/anime/5/episodes", """{"data":[{"mal_id":1}],"pagination":{"has_next_page":true}}""")
            // Every page says there is another: it stops at the twentieth.
            assertEquals(
                1,
                jikan()
                    .episodes(show)
                    .value()
                    .episodes.size,
            )
            assertEquals(20, pauses)
            web.json("/anime/5/episodes", """{"data":[]}""")
            assertEquals(ShowEpisodes(emptyList(), false, malId = 5), jikan().episodes(show).value())
            web.status("/anime/5/episodes", 429)
            assertEquals(Problem.BUSY, jikan().episodes(show).problem())
            web.status("/anime/5", 500)
            assertEquals(Problem.UNAVAILABLE, jikan().episodes(show).problem())
            web.json("/anime", """{"data":[]}""")
            assertEquals(Problem.NOT_FOUND, jikan().episodes(frieren).problem())
            web.status("/anime", 500)
            assertEquals(Problem.UNAVAILABLE, jikan().episodes(frieren).problem())
            assertNull(jikan().episodes(dark))
        }

    @Test
    fun jikanSpacesItsPagesOnItsOwn() =
        runTest {
            web.json("/anime/5", """{"data":{}}""")
            web.json("/anime/5/episodes", """{"data":[]}""")
            assertEquals(
                0,
                JikanSource(web.http, web.base)
                    .episodes(frieren.copy(malId = 5))
                    .value()
                    .episodes.size,
            )
        }

    @Test
    fun aResultIsTheShowByNameAndByYearWhereBothSayOne() {
        fun found(year: Int?) = CatalogueTitle(1, "Dark", MediaType.TV, year)

        assertEquals(found(2017), listOf(found(1990), found(2017)).matching(dark))
        assertEquals(found(null), listOf(found(null)).matching(dark))
        assertEquals(found(1990), listOf(found(1990)).matching(dark.copy(year = null)))
        assertNull(listOf(found(1990)).matching(dark))
    }

    @Test
    fun aSourceWithNoEpisodesSaysSo() =
        runTest {
            assertNull(object : MetadataSource() {}.episodes(dark))
        }

    @Test
    fun theChainTakesTheFirstAnswer() =
        runTest {
            web.status("/tv/70523", 500)
            web.json("/media/tv/70523/seasons/1", """{"seasons":[1],"episodes":[{"number":1}]}""")
            val chain = SourceChain(listOf(tmdb(), server(), tvmaze()))
            assertEquals(
                1,
                chain
                    .episodes(dark)
                    .value()
                    .episodes.size,
            )
            assertEquals(Problem.NO_SOURCE, SourceChain(listOf(tmdb(""))).episodes(dark).problem())
        }

    private class Shelf : ShowStore {
        var listed: Long? = null
        val kept = mutableListOf<ShowEpisodes>()

        override suspend fun listedAt(id: String) = listed

        override suspend fun keepShow(
            id: String,
            show: ShowEpisodes,
        ) {
            kept += show
        }
    }

    private fun item(draft: ItemDraft) = Item("i", draft, false, 0, 0)

    @Test
    fun aListIsReadOnceAndAgainWhenItMayHaveGrown() =
        runTest {
            val shelf = Shelf()
            var time = 100L * 24 * 60 * 60_000
            var answer: Fetched<ShowEpisodes>? = Fetched.Ok(ShowEpisodes(listOf(Episode(1, 1)), true))
            var asked = 0
            val source =
                object : MetadataSource() {
                    override suspend fun episodes(show: ShowRef) = answer.also { asked++ }
                }
            val refresher = ShowRefresher(source, shelf) { time }
            val show = ItemDraft("Dark", MediaType.TV, Status.WATCHING, running = true)
            assertNull(refresher.refresh(item(show.copy(mediaType = MediaType.MOVIE))))
            assertNull(refresher.refresh(item(show.copy(seasons = listOf(1)))))
            assertEquals(0, asked)
            assertNull(refresher.refresh(item(show)))
            assertEquals(1, shelf.kept.size)
            shelf.listed = time
            time += 60_000
            assertNull(refresher.refresh(item(show)))
            assertEquals(1, asked)
            time += 24 * 60 * 60_000
            refresher.refresh(item(show))
            assertEquals(2, asked)
            // One that has ended is left alone for a month.
            refresher.refresh(item(show.copy(running = false)))
            assertEquals(2, asked)
            time += 30L * 24 * 60 * 60_000
            refresher.refresh(item(show.copy(running = false)))
            assertEquals(3, asked)
            answer = Fetched.Ok(ShowEpisodes(emptyList(), false))
            assertEquals(Problem.NOT_FOUND, refresher.refresh(item(show)))
            answer = Fetched.Failed(Problem.OFFLINE)
            assertEquals(Problem.OFFLINE, refresher.refresh(item(show)))
            answer = null
            assertEquals(Problem.NO_SOURCE, refresher.refresh(item(show)))
            assertEquals(3, shelf.kept.size)
        }

    @Test
    fun aResultsIdsAreKeptWithTheTitleAndInTheCache() {
        val found = CatalogueTitle(null, "Dark", MediaType.TV, tvmazeId = 2, malId = 3)
        assertEquals(2L to 3L, found.draft(Status.WISHLIST).let { it.tvmazeId to it.malId })
        assertEquals(listOf(found), titlesFrom(listOf(found).toJson(), MediaType.TV))
    }
}
