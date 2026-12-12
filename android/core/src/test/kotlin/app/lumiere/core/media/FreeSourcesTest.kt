package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Jikan (anime) and TVMaze (series): the two that need no key. */
class FreeSourcesTest {
    @get:Rule
    val web = FakeWeb()

    private val jikan by lazy { JikanSource(web.http, web.base) }
    private val tvMaze by lazy { TvMazeSource(web.http, web.base) }

    private val frieren =
        """{"data":[{"title":"Sousou no Frieren","title_english":"Frieren","year":2023,"synopsis":"An elf.","score":9.3,
        "duration":"24 min per ep","episodes":28,"genres":[{"name":"Fantasy"}],
        "images":{"jpg":{"image_url":"small","large_image_url":"large"}}}]}"""

    @Test
    fun jikanSearchesAnime() {
        web.json("/anime", frieren)
        assertEquals(
            listOf(
                CatalogueTitle(null, "Frieren", MediaType.ANIME, 2023, "large", null, "An elf.", listOf("Fantasy"), 9.3),
            ),
            runBlocking { jikan.list(ListRequest.Search(MediaType.ANIME, "frieren")) }.value(),
        )
        assertEquals("8", web.question("/anime").queryParameter("limit"))
    }

    @Test
    fun jikanGivesAnAnimeItsDetailsAndTotalLength() {
        web.json("/anime", frieren)
        assertEquals(
            Metadata("large", null, listOf("Fantasy"), "An elf.", 24 * 28),
            runBlocking { jikan.metadata(Wanted("Frieren", MediaType.ANIME, null, null)) }.value(),
        )
        assertEquals("1", web.question("/anime").queryParameter("limit"))
    }

    @Test
    fun jikanCopesWithABareEntryAndWithNone() {
        web.json("/anime", """{"data":[{"title":"Bare","images":{"jpg":{"image_url":"small"}}}]}""")
        val bare = runBlocking { jikan.list(ListRequest.Search(MediaType.ANIME, "b")) }.value().single()
        assertEquals(CatalogueTitle(null, "Bare", MediaType.ANIME, posterUrl = "small"), bare)
        assertEquals(24, runBlocking { jikan.metadata(Wanted("Bare", MediaType.ANIME, null, null)) }.value().runtime)
        web.json("/anime", """{"data":[{}]}""")
        assertEquals("", runBlocking { jikan.list(ListRequest.Search(MediaType.ANIME, "b")) }.value().single().title)
        web.json("/anime", """{"data":[]}""")
        assertEquals(Metadata(), runBlocking { jikan.metadata(Wanted("None", MediaType.ANIME, null, null)) }.value())
    }

    @Test
    fun jikanOnlyKnowsAnime() {
        assertNull(runBlocking { jikan.list(ListRequest.Search(MediaType.TV, "a")) })
        assertNull(runBlocking { jikan.list(ListRequest.Popular(MediaType.ANIME)) })
        assertNull(runBlocking { jikan.metadata(Wanted("a", MediaType.MOVIE, null, null)) })
        assertNull(runBlocking { jikan.details(1, MediaType.ANIME) })
    }

    private val dark =
        """[{"show":{"name":"Dark","premiered":"2017-12-01","genres":["Drama"],"summary":"<p>Four <b>families</b>.</p>",
        "rating":{"average":8.2},"image":{"original":"big","medium":"mid"}}}]"""

    @Test
    fun tvMazeSearchesSeriesAndDropsTheMarkup() {
        web.json("/search/shows", dark)
        assertEquals(
            listOf(CatalogueTitle(null, "Dark", MediaType.TV, 2017, "big", null, "Four families.", listOf("Drama"), 8.2)),
            runBlocking { tvMaze.list(ListRequest.Search(MediaType.TV, "dark")) }.value(),
        )
        assertEquals(
            Metadata("big", null, listOf("Drama"), "Four families.", null),
            runBlocking { tvMaze.metadata(Wanted("Dark", MediaType.TV, null, null)) }.value(),
        )
    }

    @Test
    fun tvMazeCopesWithABareShowAndWithNone() {
        web.json("/search/shows", """[{"show":{"name":"Bare","image":{"medium":"mid"},"summary":"<p></p>","rating":{}}},{"show":{}}]""")
        val found = runBlocking { tvMaze.list(ListRequest.Search(MediaType.TV, "b")) }.value()
        assertEquals(CatalogueTitle(null, "Bare", MediaType.TV, posterUrl = "mid"), found.first())
        assertEquals("", found.last().title)
        web.json("/search/shows", "[]")
        assertEquals(Metadata(), runBlocking { tvMaze.metadata(Wanted("None", MediaType.TV, null, null)) }.value())
    }

    @Test
    fun tvMazeOnlyKnowsSeries() {
        assertNull(runBlocking { tvMaze.list(ListRequest.Search(MediaType.ANIME, "a")) })
        assertNull(runBlocking { tvMaze.list(ListRequest.Popular(MediaType.TV)) })
        assertNull(runBlocking { tvMaze.metadata(Wanted("a", MediaType.ANIME, null, null)) })
    }

    @Test
    fun whenTheyAreBusyOrBrokenTheySaySo() {
        web.status("/anime", 429)
        web.status("/search/shows", 500)
        assertEquals(Problem.BUSY, runBlocking { jikan.list(ListRequest.Search(MediaType.ANIME, "a")) }.problem())
        assertEquals(Problem.BUSY, runBlocking { jikan.metadata(Wanted("a", MediaType.ANIME, null, null)) }.problem())
        assertEquals(Problem.UNAVAILABLE, runBlocking { tvMaze.list(ListRequest.Search(MediaType.TV, "a")) }.problem())
        assertEquals(Problem.UNAVAILABLE, runBlocking { tvMaze.metadata(Wanted("a", MediaType.TV, null, null)) }.problem())
    }
}
