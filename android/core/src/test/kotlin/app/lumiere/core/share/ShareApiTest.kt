package app.lumiere.core.share

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.FakeServer
import app.lumiere.core.api.OFFLINE
import app.lumiere.core.api.SERVER_TROUBLE
import app.lumiere.core.api.detail
import app.lumiere.core.api.failure
import app.lumiere.core.api.json
import app.lumiere.core.api.value
import app.lumiere.core.auth.Tokens
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private fun linkJson(
    id: String = "l1",
    slug: String = "heat-fans",
    label: String? = "Heat fans",
    statuses: String = """["watched"]""",
    types: String = """["movie","tv"]""",
    hearts: Boolean = true,
) = """{"id":"$id","slug":"$slug","label":${label?.let { "\"$it\"" }},"statuses":$statuses,"mediaTypes":$types,
    "favoritesOnly":$hearts,"createdAt":"2026-12-01T10:00:00Z","updatedAt":"2026-12-02T10:00:00.5Z"}"""

private val heat =
    ShareLink(
        "l1",
        "heat-fans",
        "Heat fans",
        ShareFilter(setOf(Status.WATCHED), setOf(MediaType.MOVIE, MediaType.TV), true),
        1_796_119_200_000,
        1_796_205_600_500,
    )

class ShareApiTest {
    @get:Rule
    val server = FakeServer()

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1", server.address)
    }

    @Test
    fun yourLinksAreListed() =
        runTest {
            server.answer = { json("""{"links":[${linkJson()},${linkJson("l2", "all", null, "[]", "[]", false)}]}""") }
            val links = server.api().shareLinks().value()
            assertEquals(heat, links[0])
            assertEquals(ShareLink("l2", "all", null, ShareFilter(), 1_796_119_200_000, 1_796_205_600_500), links[1])
            assertEquals("a1", server.seen.single().bearer)
            assertEquals("GET /share", server.seen.single().let { "${it.method} ${it.path}" })
        }

    @Test
    fun aValueThisAppDoesNotKnowIsLeftOutOfTheFilter() =
        runTest {
            server.answer = { json("""{"links":[${linkJson(statuses = """["watched","later"]""", types = """["podcast"]""")}]}""") }
            assertEquals(
                ShareFilter(setOf(Status.WATCHED), emptySet(), true),
                server
                    .api()
                    .shareLinks()
                    .value()
                    .single()
                    .filter,
            )
        }

    @Test
    fun aLinkIsMadeWithItsFilters() =
        runTest {
            server.answer = { json(linkJson(), 201) }
            val made = server.api().createShareLink(ShareDraft(" Heat-Fans ", " Heat fans ", heat.filter)).value()
            assertEquals(heat, made)
            val sent = server.seen.single()
            assertEquals("POST", sent.method)
            assertEquals("/share", sent.path)
            assertEquals(
                """{"slug":"heat-fans","label":"Heat fans","statuses":["watched"],"mediaTypes":["movie","tv"],"favoritesOnly":true}""",
                sent.body,
            )
        }

    @Test
    fun aBlankLabelIsSentAsNone() =
        runTest {
            server.answer = { json(linkJson(label = null), 201) }
            server.api().createShareLink(ShareDraft("heat-fans", "  ", ShareFilter())).value()
            assertEquals(
                """{"slug":"heat-fans","label":null,"statuses":[],"mediaTypes":[],"favoritesOnly":false}""",
                server.seen.single().body,
            )
        }

    @Test
    fun aTakenHandleIsSaidSo() =
        runTest {
            server.answer = { detail(409, "That handle is already taken") }
            val failure = server.api().createShareLink(ShareDraft("heat-fans", "", ShareFilter())).failure()
            assertEquals(409, failure.status)
            assertEquals("That handle is already taken", failure.message)
        }

    @Test
    fun theLimitIsSaidSo() =
        runTest {
            server.answer = { detail(400, "You can have at most 20 share links. Revoke one first.") }
            assertEquals(
                "You can have at most 20 share links. Revoke one first.",
                server
                    .api()
                    .createShareLink(ShareDraft("heat-fans", "", ShareFilter()))
                    .failure()
                    .message,
            )
        }

    @Test
    fun aLinkIsChanged() =
        runTest {
            server.answer = { json(linkJson(slug = "heat-2")) }
            val changed = server.api().updateShareLink("l1", ShareDraft("heat-2", "Heat fans", heat.filter)).value()
            assertEquals("heat-2", changed.slug)
            val sent = server.seen.single()
            assertEquals("PATCH", sent.method)
            assertEquals("/share/l1", sent.path)
        }

    @Test
    fun aLinkIsRevoked() =
        runTest {
            server.answer = { json("""{"ok":true}""") }
            assertEquals(ApiResult.Ok(Unit), server.api().deleteShareLink("l1"))
            assertEquals("DELETE /share/l1", server.seen.single().let { "${it.method} ${it.path}" })
        }

    @Test
    fun aLinkAlreadyGoneIsNotFound() =
        runTest {
            server.answer = { detail(404, "Share link not found") }
            assertEquals(
                404,
                server
                    .api()
                    .deleteShareLink("l1")
                    .failure()
                    .status,
            )
        }

    @Test
    fun offlineIsSaid() =
        runTest {
            val api = server.deadApi()
            assertEquals(OFFLINE, api.shareLinks().let { (it as ApiResult.Problem).message })
        }

    private fun publicJson(
        items: String,
        more: Boolean = false,
        total: Int = 1,
        offset: Int = 0,
        label: String = "\"Heat fans\"",
        owner: String = """{"name":"Noor","image":"/uploads/n.png"}""",
    ) = """{"slug":"heat-fans","label":$label,"owner":$owner,
        "filters":{"statuses":["watched"],"mediaTypes":[],"favoritesOnly":false},"items":[$items],
        "total":$total,"limit":200,"offset":$offset,"has_more":$more}"""

    private fun publicItem(
        id: String = "w1",
        title: String = "Heat",
        extra: String = "",
    ) = """{"id":"$id","title":"$title","mediaType":"movie","status":"watched","favorite":true,"genres":["Crime"],
        "description":"A thief","year":1995,"endYear":null,"running":false,"coverUrl":"https://image.tmdb.org/p.jpg","runtime":170,
        "createdAt":"2026-12-01T10:00:00Z","updatedAt":"2026-12-02T10:00:00Z"$extra}"""

    @Test
    fun aSharedShowSaysHowFarItsOwnerIs() =
        runTest {
            val far = publicItem(extra = ""","episodesWatched":17,"lastEpisode":{"season":2,"number":5}""")
            val none = publicItem(id = "w2", extra = ""","episodesWatched":0,"lastEpisode":null""")
            server.answer = { json(publicJson("$far,$none")) }
            val items =
                server
                    .api()
                    .publicList("heat-fans")
                    .value()
                    .items
            assertEquals(listOf(EpisodeRef(2, 5), null), items.map { it.lastEpisode })
        }

    @Test
    fun aPublicListIsReadWithoutSigningIn() =
        runTest {
            server.tokens.held = null
            server.answer = { json(publicJson(publicItem())) }
            val list = server.api().publicList("Heat-Fans").value()
            assertEquals("heat-fans", list.slug)
            assertEquals("Heat fans", list.label)
            assertEquals("Noor", list.ownerName)
            assertEquals("/uploads/n.png", list.ownerImage)
            assertEquals(ShareFilter(setOf(Status.WATCHED)), list.filter)
            assertEquals(1, list.total)
            val item = list.items.single()
            assertEquals("Heat", item.title)
            assertEquals(MediaType.MOVIE, item.mediaType)
            assertEquals(Status.WATCHED, item.status)
            assertTrue(item.favorite)
            assertEquals(listOf("Crime"), item.genres)
            assertEquals("A thief", item.description)
            assertEquals(1995, item.year)
            assertNull(item.endYear)
            assertEquals(170, item.runtime)
            assertEquals("https://image.tmdb.org/p.jpg", item.coverUrl)
            val sent = server.seen.single()
            assertEquals("/public/watchlist/heat-fans", sent.path)
            assertEquals("limit=200&offset=0", sent.query)
            assertNull(sent.bearer)
        }

    @Test
    fun aPublicListNeverCarriesTheTokenEvenWhenSignedIn() =
        runTest {
            server.answer = { json(publicJson(publicItem())) }
            server.api().publicList("heat-fans").value()
            assertNull(server.seen.single().bearer)
        }

    @Test
    fun aPublicViewNeverShowsNotes() =
        runTest {
            server.answer = { json(publicJson(publicItem(extra = ""","notes":"my secret opinion","userId":"u1""""))) }
            val list = server.api().publicList("heat-fans").value()
            assertFalse(list.toString().contains("secret"))
            assertFalse(list.toString().contains("u1"))
        }

    @Test
    fun aLongListIsReadPageByPage() =
        runTest {
            server.answer = { seen ->
                if (seen.query == "limit=200&offset=0") {
                    json(publicJson(publicItem("a", "A"), more = true, total = 2))
                } else {
                    json(publicJson(publicItem("b", "B"), more = false, total = 2, offset = 1))
                }
            }
            val list = server.api().publicList("heat-fans").value()
            assertEquals(listOf("A", "B"), list.items.map { it.title })
            assertEquals(2, list.total)
            assertEquals(listOf("limit=200&offset=0", "limit=200&offset=1"), server.seen.map { it.query })
        }

    @Test
    fun aMissingRevokedOrSuspendedLinkIsNotAvailable() =
        runTest {
            server.answer = { detail(404, "This share link is not available") }
            val failure = server.api().publicList("gone").failure()
            assertEquals(404, failure.status)
            assertEquals(SHARE_GONE, failure.message)
        }

    @Test
    fun aPageWithoutAnOwnerNameStillReads() =
        runTest {
            server.answer = { json(publicJson(publicItem(), label = "null", owner = """{"name":null,"image":null}""")) }
            val list = server.api().publicList("heat-fans").value()
            assertNull(list.ownerName)
            assertNull(list.label)
            assertNull(list.ownerImage)
        }

    @Test
    fun aMalformedAnswerIsAServerProblem() =
        runTest {
            server.answer = { json("""{"nonsense":true}""") }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .publicList("heat-fans")
                    .failure()
                    .message,
            )
        }

    @Test
    fun offlineForAPublicListIsSaid() =
        runTest {
            assertEquals(OFFLINE, (server.api("http://127.0.0.1:1/api/v1").publicList("x") as ApiResult.Problem).message)
        }
}
