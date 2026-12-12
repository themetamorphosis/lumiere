package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class ServerSourceTest {
    @get:Rule
    val web = FakeWeb()

    private var address: String? = null

    private val server = ServerSource(web.http) { address ?: "${web.base}/api/v1/" }

    private val results =
        """{"results":[{"tmdbId":7,"title":"Heat","year":1995,"posterUrl":"u","backdropUrl":"b","overview":"o",
        "mediaType":"movie","genres":["Crime"],"voteAverage":7.9},{"tmdbId":8,"title":"Bare","year":null,"genres":null}]}"""

    private fun list(request: ListRequest) = runBlocking { server.list(request) }

    @Test
    fun itsListsAreRead() {
        web.json("/api/v1/media/search", results)
        assertEquals(
            listOf(
                CatalogueTitle(7, "Heat", MediaType.MOVIE, 1995, "u", "b", "o", listOf("Crime"), 7.9),
                CatalogueTitle(8, "Bare", MediaType.MOVIE),
            ),
            list(ListRequest.Search(MediaType.MOVIE, "heat")).value(),
        )
        assertEquals("heat", web.question("/api/v1/media/search").queryParameter("query"))
        assertEquals("movie", web.question("/api/v1/media/search").queryParameter("type"))
    }

    @Test
    fun eachShelfHasItsAddress() {
        listOf("trending", "popular", "top-rated", "discover").forEach { web.json("/api/v1/media/$it", results) }
        list(ListRequest.Trending(MediaType.TV)).value()
        list(ListRequest.Popular(MediaType.TV)).value()
        list(ListRequest.TopRated(MediaType.TV)).value()
        list(ListRequest.Discover(MediaType.TV, "Drama", 2000, DiscoverSort.RATING)).value()
        val explore = web.question("/api/v1/media/discover")
        assertEquals("Drama", explore.queryParameter("genre"))
        assertEquals("2000", explore.queryParameter("decade"))
        assertEquals("vote_average.desc", explore.queryParameter("sort_by"))
        list(ListRequest.Discover(MediaType.TV, null, null, DiscoverSort.POPULAR)).value()
        assertNull(web.question("/api/v1/media/discover").queryParameter("genre"))
        assertNull(web.question("/api/v1/media/discover").queryParameter("decade"))
    }

    private val details =
        """{"tmdbId":7,"title":"Heat","year":1995,"overview":"o","genres":["Crime"],"posterUrl":"u","backdropUrl":"b",
        "runtime":170,"directors":["Mann"],"writers":[],"composers":["G"],
        "cast":[{"name":"Al","character":"Vincent","profileUrl":null}],"trailerKey":"t"}"""

    @Test
    fun itsDetailsAreRead() {
        web.json("/api/v1/media/details", details)
        val found = runBlocking { server.details(7, MediaType.MOVIE) }.value()
        assertEquals(170, found.runtime)
        assertEquals(listOf(CastMember("Al", "Vincent", null)), found.cast)
        assertEquals("t", found.trailerKey)
        assertEquals("7", web.question("/api/v1/media/details").queryParameter("tmdb_id"))
    }

    @Test
    fun detailsWithNamesMissingAreStillRead() {
        web.json("/api/v1/media/details", """{"cast":[{}]}""")
        val found = runBlocking { server.details(7, MediaType.MOVIE) }.value()
        assertEquals("", found.about.title)
        assertEquals(listOf(CastMember("", "", null)), found.cast)
    }

    @Test
    fun aKnownTitlesMetadataComesFromItsDetails() {
        web.json("/api/v1/media/details", details)
        assertEquals(
            Metadata("u", "b", listOf("Crime"), "o", 170),
            runBlocking { server.metadata(Wanted("Heat", MediaType.MOVIE, 1995, 7)) }.value(),
        )
    }

    @Test
    fun aTypedTitleIsLookedUpByName() {
        web.json("/api/v1/media/poster", """{"ok":true,"coverUrl":"u","genres":["Crime"],"description":"d"}""")
        web.json("/api/v1/media/runtime", """{"runtime":170}""")
        assertEquals(
            Metadata("u", null, listOf("Crime"), "d", 170),
            runBlocking { server.metadata(Wanted("Heat", MediaType.MOVIE, 1995, null)) }.value(),
        )
        assertEquals("1995", web.question("/api/v1/media/poster").queryParameter("year"))
    }

    @Test
    fun aRuntimeThatCannotBeHadIsLeftOut() {
        web.json("/api/v1/media/poster", """{"coverUrl":"u"}""")
        web.status("/api/v1/media/runtime", 429)
        assertEquals(Metadata("u"), runBlocking { server.metadata(Wanted("Heat", MediaType.MOVIE, null, null)) }.value())
        assertNull(web.question("/api/v1/media/poster").queryParameter("year"))
    }

    @Test
    fun itsFailuresAreHandedOn() {
        web.status("/api/v1/media/poster", 503)
        assertEquals(Problem.UNAVAILABLE, runBlocking { server.metadata(Wanted("a", MediaType.MOVIE, null, null)) }.problem())
        assertEquals(Problem.NOT_FOUND, runBlocking { server.metadata(Wanted("a", MediaType.MOVIE, null, 1)) }.problem())
    }

    @Test
    fun withNoAddressItStaysOutOfIt() {
        listOf("", "not an address").forEach {
            address = it
            assertNull(list(ListRequest.Popular(MediaType.MOVIE)))
            assertNull(runBlocking { server.details(7, MediaType.MOVIE) })
            assertNull(runBlocking { server.metadata(Wanted("a", MediaType.MOVIE, null, null)) })
        }
    }
}
