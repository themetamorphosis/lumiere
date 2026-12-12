package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class TmdbSourceTest {
    @get:Rule
    val web = FakeWeb()

    private var key = "k3y"

    private val tmdb by lazy { TmdbSource(web.http, { key }, web.base, "https://img/") }

    private fun list(request: ListRequest) = runBlocking { tmdb.list(request) }

    private val dune =
        """{"results":[{"id":693134,"title":"Dune: Part Two","release_date":"2024-02-27","poster_path":"/p.jpg",
        "backdrop_path":"/b.jpg","overview":"Sand.","genre_ids":[878,999],"vote_average":8.1}]}"""

    @Test
    fun aSearchReadsEveryFact() {
        web.json("/search/movie", dune)
        assertEquals(
            CatalogueTitle(
                tmdbId = 693134,
                title = "Dune: Part Two",
                mediaType = MediaType.MOVIE,
                year = 2024,
                posterUrl = "https://img/w342/p.jpg",
                backdropUrl = "https://img/w1280/b.jpg",
                overview = "Sand.",
                genres = listOf("Science Fiction"),
                rating = 8.1,
            ),
            list(ListRequest.Search(MediaType.MOVIE, "dune two")).value().single(),
        )
        val asked = web.question("/search/movie")
        assertEquals("dune two", asked.queryParameter("query"))
        assertEquals("k3y", asked.queryParameter("api_key"))
        assertEquals("false", asked.queryParameter("include_adult"))
    }

    @Test
    fun aSeriesGoesByItsNameAndFirstAirDateAndMayHaveLittleElse() {
        web.json("/search/tv", """{"results":[{"id":1,"name":"Dark","first_air_date":"","poster_path":null}]}""")
        assertEquals(
            CatalogueTitle(1, "Dark", MediaType.TV),
            list(ListRequest.Search(MediaType.TV, "dark")).value().single(),
        )
    }

    @Test
    fun anEmptySearchIsAnAnswer() {
        web.json("/search/movie", """{"results":[]}""")
        assertEquals(emptyList<CatalogueTitle>(), list(ListRequest.Search(MediaType.MOVIE, "zzz")).value())
    }

    @Test
    fun anAnimeSearchKeepsOnlyAnimationAndAtMostEight() {
        val drawn = (1..10).joinToString { """{"id":$it,"name":"A$it","genre_ids":[16]}""" }
        web.json("/search/tv", """{"results":[{"id":99,"name":"Live","genre_ids":[18]},{"id":98,"name":"Bare"},$drawn]}""")
        val found = list(ListRequest.Search(MediaType.ANIME, "a")).value()
        assertEquals((1L..8L).toList(), found.map { it.tmdbId })
    }

    @Test
    fun theShelvesAskWhatTheServerAsks() {
        listOf("/trending/movie/day", "/movie/popular", "/tv/top_rated", "/discover/tv").forEach { web.json(it, dune) }
        list(ListRequest.Trending(MediaType.MOVIE)).value()
        list(ListRequest.Popular(MediaType.MOVIE)).value()
        list(ListRequest.TopRated(MediaType.TV)).value()
        assertEquals(listOf("/trending/movie/day", "/movie/popular", "/tv/top_rated"), web.asked.map { it.encodedPath })

        list(ListRequest.Trending(MediaType.ANIME)).value()
        assertEquals("popularity.desc", web.question("/discover/tv").queryParameter("sort_by"))
        assertEquals("16", web.question("/discover/tv").queryParameter("with_genres"))
        assertEquals("ja", web.question("/discover/tv").queryParameter("with_original_language"))
        list(ListRequest.Popular(MediaType.ANIME)).value()
        assertEquals("popularity.desc", web.question("/discover/tv").queryParameter("sort_by"))
        list(ListRequest.TopRated(MediaType.ANIME)).value()
        assertEquals("vote_average.desc", web.question("/discover/tv").queryParameter("sort_by"))
        assertEquals("100", web.question("/discover/tv").queryParameter("vote_count.gte"))
    }

    @Test
    fun theExplorerFiltersByGenreDecadeAndSort() {
        web.json("/discover/movie", dune)
        web.json("/discover/tv", dune)
        list(ListRequest.Discover(MediaType.MOVIE, "Horror", 1990, DiscoverSort.NEWEST)).value()
        val movies = web.question("/discover/movie")
        assertEquals("27", movies.queryParameter("with_genres"))
        assertEquals("1990-01-01", movies.queryParameter("primary_release_date.gte"))
        assertEquals("1999-12-31", movies.queryParameter("primary_release_date.lte"))
        assertEquals("primary_release_date.desc", movies.queryParameter("sort_by"))

        list(ListRequest.Discover(MediaType.TV, null, 2010, DiscoverSort.NEWEST)).value()
        assertEquals("2010-01-01", web.question("/discover/tv").queryParameter("first_air_date.gte"))
        assertEquals("first_air_date.desc", web.question("/discover/tv").queryParameter("sort_by"))
        assertNull(web.question("/discover/tv").queryParameter("with_genres"))

        // Anime with a genre must be both.
        list(ListRequest.Discover(MediaType.ANIME, "Comedy", null, DiscoverSort.RATING)).value()
        assertEquals("35,16", web.question("/discover/tv").queryParameter("with_genres"))
        assertNull(web.question("/discover/tv").queryParameter("first_air_date.gte"))
    }

    @Test
    fun detailsBringTheCrewTheCastAndTheTrailer() {
        val cast = (1..9).joinToString { """{"name":"N$it","character":"C$it","profile_path":${if (it == 1) "\"/f.jpg\"" else "null"}}""" }
        web.json(
            "/movie/7",
            """{"title":"Heat","release_date":"1995-12-15","overview":"Cops.","runtime":170,"poster_path":"/p.jpg",
            "genres":[{"name":"Crime"}],"vote_average":7.9,
            "credits":{"cast":[$cast],"crew":[{"name":"Mann","job":"Director"},{"name":"Mann","job":"Screenplay"},
            {"name":"Goldenthal","job":"Original Music Composer"},{"name":"Someone","job":"Grip"}]},
            "videos":{"results":[{"site":"Vimeo","type":"Trailer","key":"v"},{"site":"YouTube","type":"Clip","key":"clip"},
            {"site":"YouTube","type":"Trailer","key":"trail"}]}}""",
        )
        val details = runBlocking { tmdb.details(7, MediaType.MOVIE) }.value()
        assertEquals("Heat", details.about.title)
        assertEquals(1995, details.about.year)
        assertEquals("https://img/w500/p.jpg", details.about.posterUrl)
        assertEquals(listOf("Crime"), details.about.genres)
        assertEquals(170, details.runtime)
        assertEquals(listOf("Mann"), details.directors)
        assertEquals(listOf("Mann"), details.writers)
        assertEquals(listOf("Goldenthal"), details.composers)
        assertEquals(8, details.cast.size)
        assertEquals(CastMember("N1", "C1", "https://img/w185/f.jpg"), details.cast.first())
        assertEquals("trail", details.trailerKey)
        assertEquals("credits,videos", web.question("/movie/7").queryParameter("append_to_response"))
    }

    @Test
    fun aSeriesWithNoTrailerOffersAnotherVideoAndOneEpisodesLength() {
        web.json(
            "/tv/7",
            """{"name":"Dark","episode_run_time":[53],"videos":{"results":[{"site":"YouTube","type":"Clip","key":"clip"}]}}""",
        )
        val details = runBlocking { tmdb.details(7, MediaType.TV) }.value()
        assertEquals(53, details.runtime)
        assertEquals("clip", details.trailerKey)
        assertEquals(emptyList<CastMember>(), details.cast)
    }

    @Test
    fun detailsWithNothingInThemAreStillDetails() {
        web.json("/tv/8", """{"runtime":0}""")
        val details = runBlocking { tmdb.details(8, MediaType.TV) }.value()
        assertEquals("", details.about.title)
        assertNull(details.runtime)
        assertNull(details.trailerKey)
    }

    @Test
    fun aNamelessCastMemberAndAZeroRuntimeAreCopedWith() {
        web.json("/movie/5", """{"runtime":0,"credits":{"cast":[{}],"crew":[]}}""")
        val details = runBlocking { tmdb.details(5, MediaType.MOVIE) }.value()
        assertEquals(listOf(CastMember("", "", null)), details.cast)
        assertNull(details.runtime)
        assertNull(runBlocking { tmdb.metadata(Wanted("a", MediaType.MOVIE, null, 5)) }.value().runtime)
    }

    @Test
    fun metadataForAKnownFilm() {
        web.json(
            "/movie/7",
            """{"runtime":170,"poster_path":"/p.jpg","backdrop_path":"/b.jpg","overview":"Cops.","genres":[{"name":"Crime"}]}""",
        )
        assertEquals(
            Metadata("https://img/w780/p.jpg", "https://img/w1280/b.jpg", listOf("Crime"), "Cops.", 170),
            runBlocking { tmdb.metadata(Wanted("Heat", MediaType.MOVIE, 1995, 7)) }.value(),
        )
    }

    @Test
    fun metadataForATypedTitleSearchesForItFirstAndTotalsASeries() {
        web.json("/search/tv", """{"results":[{"id":9}]}""")
        web.json("/tv/9", """{"episode_run_time":[],"last_episode_to_air":{"runtime":50},"number_of_episodes":10}""")
        assertEquals(500, runBlocking { tmdb.metadata(Wanted("Dark", MediaType.TV, 2017, null)) }.value().runtime)
        assertEquals("2017", web.question("/search/tv").queryParameter("first_air_date_year"))

        web.json("/search/movie", """{"results":[{"id":7}]}""")
        web.json("/movie/7", """{}""")
        assertNull(runBlocking { tmdb.metadata(Wanted("Heat", MediaType.MOVIE, 1995, null)) }.value().runtime)
        assertEquals("1995", web.question("/search/movie").queryParameter("year"))
        runBlocking { tmdb.metadata(Wanted("Heat", MediaType.MOVIE, null, null)) }.value()
        assertNull(web.question("/search/movie").queryParameter("year"))
        // A series with nothing known about its episodes still has a length.
        web.json("/tv/9", """{}""")
        assertEquals(25, runBlocking { tmdb.metadata(Wanted("Dark", MediaType.TV, null, null)) }.value().runtime)
    }

    @Test
    fun aTitleNobodyKnowsHasNoMetadata() {
        web.json("/search/movie", """{"results":[]}""")
        assertEquals(Metadata(), runBlocking { tmdb.metadata(Wanted("Zzz", MediaType.MOVIE, null, null)) }.value())
    }

    @Test
    fun aRefusedKeyIsSaidAsSuch() {
        web.status("/search/movie", 401)
        web.status("/movie/7", 401)
        assertEquals(Problem.BAD_KEY, list(ListRequest.Search(MediaType.MOVIE, "a")).problem())
        assertEquals(Problem.BAD_KEY, runBlocking { tmdb.details(7, MediaType.MOVIE) }.problem())
        assertEquals(Problem.BAD_KEY, runBlocking { tmdb.metadata(Wanted("a", MediaType.MOVIE, null, null)) }.problem())
    }

    @Test
    fun withNoKeyItStaysOutOfIt() {
        key = " "
        assertNull(list(ListRequest.Popular(MediaType.MOVIE)))
        assertNull(runBlocking { tmdb.details(7, MediaType.MOVIE) })
        assertNull(runBlocking { tmdb.metadata(Wanted("a", MediaType.MOVIE, null, null)) })
        assertEquals(0, web.asked.size)
    }
}
