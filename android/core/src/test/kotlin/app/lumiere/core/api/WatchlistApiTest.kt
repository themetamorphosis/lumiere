package app.lumiere.core.api

import app.lumiere.core.auth.Tokens
import app.lumiere.core.model.Item
import app.lumiere.core.library.Held
import app.lumiere.core.library.Upload
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** A watchlist item as the server writes it. */
fun itemJson(
    id: String,
    title: String,
    status: String = "watched",
    type: String = "movie",
    tmdbId: Long? = null,
    year: Int? = null,
    favorite: Boolean = false,
    cover: String? = null,
    updated: String = "2026-12-11T10:00:00.5Z",
) = """{"id":"$id","userId":"u1","title":"$title","mediaType":"$type","tmdbId":$tmdbId,"status":"$status",
    "favorite":$favorite,"genres":["Crime"],"notes":null,"description":null,"year":$year,"endYear":null,
    "running":false,"coverUrl":${cover?.let { "\"$it\"" }},"runtime":170,
    "createdAt":"2026-12-01T10:00:00Z","updatedAt":"$updated"}"""

class WatchlistApiTest {
    @get:Rule
    val server = FakeServer()

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1", server.address)
    }

    private val heat =
        Item(
            id = "w1",
            draft =
                ItemDraft(
                    "Heat",
                    MediaType.MOVIE,
                    Status.WATCHED,
                    genres = listOf("Crime"),
                    year = 1995,
                    tmdbId = 949,
                    runtime = 170,
                    coverUrl = "https://image.tmdb.org/p.jpg",
                ),
            needsEnrich = false,
            createdAt = 1_796_119_200_000,
            updatedAt = 1_796_983_200_500,
        )

    private val heatJson = itemJson("w1", "Heat", tmdbId = 949, year = 1995, cover = "https://image.tmdb.org/p.jpg")

    @Test
    fun theWholeWatchlistIsReadInOneRequest() =
        runTest {
            server.answer = {
                json(
                    """{"items":[$heatJson,${itemJson("w2", "Dark", "pending", "tv", updated = "2026-12-11T11:00:00+01:00")}],
                    "total":2,"limit":0,"offset":0,"has_more":false}""",
                )
            }
            val items = server.api().watchlist().value()
            assertEquals(listOf(Held(heat), items[1]), items)
            assertEquals(ItemDraft("Dark", MediaType.TV, Status.WATCHING, genres = listOf("Crime"), runtime = 170), items[1].item.draft)
            assertEquals(heat.updatedAt - 500, items[1].item.updatedAt)
            // One request is one snapshot: titles changing between pages cannot slip through.
            assertEquals(listOf("limit=0"), server.to("/watchlist").map { it.query })
            assertEquals(listOf("a1"), server.to("/watchlist").map { it.bearer })
        }

    @Test
    fun aLibraryPastOnePageIsStillReadWhole() =
        runTest {
            val fake = FakeWatchlist(server)
            repeat(501) { fake.seed("Title $it", tmdbId = it + 1L) }
            assertEquals(
                501,
                server
                    .api()
                    .watchlist()
                    .value()
                    .size,
            )
        }

    @Test
    fun aPageThatFailsFailsTheWhole() =
        runTest {
            server.answer = { detail(500, "Internal server error") }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .watchlist()
                    .failure()
                    .message,
            )
            // A type the phone does not know is not the shape promised.
            server.answer = { json("""{"items":[${itemJson("w9", "X", type = "book")}],"has_more":false}""") }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .watchlist()
                    .failure()
                    .message,
            )
            server.answer = { json("""{"items":[${itemJson("w9", "X", status = "dropped")}],"has_more":false}""") }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .watchlist()
                    .failure()
                    .message,
            )
        }

    @Test
    fun aNewTitleIsSentWithEveryField() =
        runTest {
            server.answer = { json(heatJson) }
            val draft =
                ItemDraft(
                    "Heat",
                    MediaType.MOVIE,
                    Status.WATCHED,
                    favorite = true,
                    genres = listOf("Crime"),
                    notes = "IMAX",
                    description = "Cops.",
                    year = 1995,
                    endYear = null,
                    tmdbId = 949,
                    runtime = 170,
                    coverUrl = "https://image.tmdb.org/p.jpg",
                )
            assertEquals(Held(heat), server.api().create(Upload(draft)).value())
            val sent = server.to("/watchlist").single()
            assertEquals("POST", sent.method)
            assertEquals(
                """{"title":"Heat","mediaType":"movie","status":"watched","favorite":true,"genres":["Crime"],"notes":"IMAX",""" +
                    """"description":"Cops.","year":1995,"endYear":null,"running":false,"tmdbId":949,"runtime":170,""" +
                    """"coverUrl":"https://image.tmdb.org/p.jpg","tvmazeId":null,"malId":null,"seasons":[],"watchedAt":[],"episodes":[]}""",
                sent.body,
            )
            server.answer = { detail(400, "Item already exists in your watchlist") }
            assertEquals(
                "Item already exists in your watchlist",
                server
                    .api()
                    .create(Upload(draft))
                    .failure()
                    .message,
            )
        }

    @Test
    fun manyTitlesGoInOneBatchThatSaysWhatBecameOfEach() =
        runTest {
            server.answer = { json("""{"success":true,"imported":1,"skipped":1,"results":["imported","duplicate"]}""") }
            val drafts = listOf(heat.draft, heat.draft.copy(title = "Ronin", tmdbId = null))
            assertEquals(listOf(true, false), server.api().batch(drafts.map { Upload(it) }).value())
            val sent = server.to("/watchlist/batch").single()
            assertEquals('[', sent.body.first())
            assertEquals(2, Regex("\"title\"").findAll(sent.body).count())
        }

    @Test
    fun anEditSendsTheTitleAgainAndAStatusAlone() =
        runTest {
            server.answer = { json(heatJson) }
            assertEquals(Held(heat), server.api().update("w1", heat.draft).value())
            val edit = server.to("/watchlist/w1").single()
            assertEquals("PATCH", edit.method)
            assertEquals(true, edit.body.contains(""""title":"Heat""""))
            assertEquals(Held(heat), server.api().setStatus("w1", Status.WISHLIST).value())
            assertEquals("""{"status":"wishlist"}""", server.to("/watchlist/w1").last().body)
            server.answer = { detail(404, "Watchlist item not found") }
            assertEquals(
                404,
                server
                    .api()
                    .update("w1", heat.draft)
                    .failure()
                    .status,
            )
        }

    @Test
    fun theHeartIsFlippedOnTheServer() =
        runTest {
            server.answer = { json("""{"id":"w1","favorite":true}""") }
            assertEquals(true, server.api().toggleFavorite("w1").value())
            assertEquals("PATCH", server.to("/watchlist/w1/toggle-favorite").single().method)
        }

    @Test
    fun aTitleIsDeleted() =
        runTest {
            server.answer = { json("""{"ok":true}""") }
            assertEquals(ApiResult.Ok(Unit), server.api().delete("w 1"))
            val sent = server.seen.single()
            assertEquals("DELETE", sent.method)
            assertEquals("/watchlist/w%201", sent.path)
        }
}
