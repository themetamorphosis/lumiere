package app.lumiere.core.library

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.FakeServer
import app.lumiere.core.api.FakeWatchlist
import app.lumiere.core.api.SERVER_TROUBLE
import app.lumiere.core.api.SESSION_ENDED
import app.lumiere.core.api.Seen
import app.lumiere.core.api.detail
import app.lumiere.core.api.json
import app.lumiere.core.auth.Tokens
import app.lumiere.core.media.Metadata
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.rules.Field
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RemoteLibraryTest {
    @get:Rule
    val server = FakeServer()

    @get:Rule
    val dir = TemporaryFolder()

    private lateinit var web: FakeWatchlist
    private val refused = mutableListOf<String>()
    private var time = 2_000_000_000_000L

    private val cache by lazy { LocalLibrary(BundledSQLiteDriver(), File(dir.root, "account.db").path, now = { time++ }) }
    private val library by lazy { RemoteLibrary(server.api(), cache, now = { time++ }) { refused += it } }

    private val watched = LibraryQuery(MediaType.MOVIE, Status.WATCHED)
    private val heat = ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED, year = 1995)

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1", server.address)
        web = FakeWatchlist(server)
    }

    // Holds the server's answer to the first request [on] picks out, until [release] is called.
    private inner class Held(
        on: (Seen) -> Boolean,
    ) {
        private val arrived = CountDownLatch(1)
        private val go = CountDownLatch(1)

        init {
            val real = server.answer
            server.answer = {
                val reply = real(it)
                if (on(it) && arrived.count > 0) {
                    arrived.countDown()
                    go.await(10, TimeUnit.SECONDS)
                }
                reply
            }
        }

        suspend fun reached() = withContext(Dispatchers.IO) { assertTrue(arrived.await(10, TimeUnit.SECONDS)) }

        fun release() = go.countDown()
    }

    private suspend fun titles(query: LibraryQuery = watched) = library.shelf(query, 100).items.map { it.title }

    private suspend fun saved(draft: ItemDraft) = (library.add(draft) as SaveResult.Saved).item

    @Test
    fun theLibraryIsTheServersAndOpensFromThePhone() =
        runTest {
            web.seed("Heat", year = 1995)
            web.seed("Dark", type = "tv", status = "pending")
            assertEquals(emptyList<String>(), titles())
            assertNull(library.sync())
            assertEquals(listOf("Heat"), titles())
            assertEquals(listOf("Dark"), titles(LibraryQuery(MediaType.TV, Status.WATCHING)))
            val heatId = web.items.keys.first()
            assertEquals("Heat", library.item(heatId)!!.title)
            // What came from the server shows on the dashboard's feed as added.
            assertEquals(listOf(ActivityKind.ADDED, ActivityKind.ADDED), library.recentActivity(10).map { it.kind })
            // Changed or removed on the web: the next sync shows it.
            web.change(heatId, "status", JsonPrimitive("wishlist"))
            web.items.remove(web.items.keys.last())
            val before = library.changes.value
            assertNull(library.sync())
            assertTrue(library.changes.value > before)
            assertEquals(listOf("Heat"), titles(LibraryQuery(MediaType.MOVIE, Status.WISHLIST)))
            assertEquals(emptyList<String>(), titles(LibraryQuery(MediaType.TV, Status.WATCHING)))
            assertEquals(ActivityKind.WISHLISTED, library.recentActivity(10).first().kind)
            // A sync that cannot be made leaves the phone's copy as it was.
            web.outage = detail(500, "Internal server error")
            assertEquals(SERVER_TROUBLE, library.sync()!!.message)
            assertEquals(listOf("Heat"), titles(LibraryQuery(MediaType.MOVIE, Status.WISHLIST)))
        }

    @Test
    fun aPosterStaysOnThePhoneWhileItsCoverDoes() =
        runTest {
            val a = web.seed("Heat", cover = "https://img/heat.jpg")
            val b = web.seed("Ronin", cover = "https://img/ronin.jpg")
            library.sync()
            for (item in cache.awaiting()) cache.enriched(item, Metadata(), "poster-${item.title}", "wide-${item.title}", done = true)
            web.change(b, "coverUrl", JsonPrimitive("https://img/ronin-2.jpg"))
            web.change(a, "notes", JsonPrimitive("IMAX"))
            library.sync()
            assertEquals("poster-Heat", library.item(a)!!.poster)
            assertEquals("wide-Heat", library.item(a)!!.backdrop)
            assertNull(library.item(b)!!.poster)
            // So the new cover is fetched.
            assertEquals(listOf(b), cache.awaiting().map { it.id })
        }

    @Test
    fun aNewTitleGoesToTheServerThenTheShelf() =
        runTest {
            val item = saved(heat)
            assertEquals(listOf("Heat"), web.titles())
            assertEquals(web.items.keys.single(), item.id)
            assertEquals(listOf("Heat"), titles())
            assertEquals(ActivityKind.ADDED, library.recentActivity(1).single().kind)
        }

    @Test
    fun aTitleThatCannotBeSavedIsRefusedBeforeAsking() =
        runTest {
            val invalid = library.add(heat.copy(title = " ")) as SaveResult.Invalid
            assertEquals(setOf(Field.TITLE), invalid.problems.keys)
            val first = saved(heat)
            assertEquals(SaveResult.Duplicate(first), library.add(heat.copy(title = "HEAT")))
            assertEquals(1, server.to("/watchlist").count { it.method == "POST" })
        }

    @Test
    fun aRefusalFromTheServerIsPassedOn() =
        runTest {
            // Added on the web since the last sync.
            web.seed("Heat", year = 1995)
            assertEquals(SaveResult.Refused("Item already exists in your watchlist"), library.add(heat))
        }

    @Test
    fun offlineTheLibraryStillOpensButChangesWait() =
        runTest {
            val item = saved(heat)
            val dead = RemoteLibrary(server.deadApi(), cache) { refused += it }
            assertEquals(listOf("Heat"), dead.shelf(watched, 10).items.map { it.title })
            assertEquals(SaveResult.Refused(ACCOUNT_OFFLINE), dead.add(heat.copy(title = "Ronin")))
            assertEquals(SaveResult.Refused(ACCOUNT_OFFLINE), dead.update(item.id, heat.copy(notes = "x")))
            assertEquals(SaveResult.Refused(ACCOUNT_OFFLINE), dead.setStatus(item.id, Status.WISHLIST))
            assertNull(dead.toggleFavorite(item.id))
            assertNull(dead.delete(item.id))
            assertEquals(listOf(ACCOUNT_OFFLINE, ACCOUNT_OFFLINE), refused)
            assertEquals(listOf("Heat"), titles())
            assertEquals(ApiResult.Offline, dead.sync())
            assertEquals(listOf("Heat"), titles())
        }

    @Test
    fun anEditKeepsTheTitlesKindAndCatalogueIdAndIsLogged() =
        runTest {
            val item = saved(heat.copy(tmdbId = 949))
            time += 10
            val edited = library.update(item.id, heat.copy(title = "Heat (1995)", mediaType = MediaType.TV, tmdbId = 1)) as SaveResult.Saved
            assertEquals("Heat (1995)", edited.item.title)
            assertEquals(MediaType.MOVIE, edited.item.mediaType)
            assertEquals(949L, edited.item.draft.tmdbId)
            assertEquals(listOf("Heat (1995)"), titles())
            assertEquals(ActivityKind.EDITED, library.recentActivity(1).single().kind)
            library.update(item.id, edited.item.draft.copy(status = Status.WATCHING))
            assertEquals(ActivityKind.STARTED, library.recentActivity(1).single().kind)
            assertEquals(SaveResult.Missing, library.update("nope", heat))
            assertEquals(setOf(Field.TITLE), (library.update(item.id, heat.copy(title = "")) as SaveResult.Invalid).problems.keys)
            val ronin = saved(heat.copy(title = "Ronin"))
            val thief = saved(heat.copy(title = "Thief"))
            assertEquals(SaveResult.Duplicate(ronin), library.update(thief.id, heat.copy(title = "ronin")))
        }

    @Test
    fun aStatusChangeIsSentAlone() =
        runTest {
            val item = saved(heat)
            val moved = library.setStatus(item.id, Status.WISHLIST) as SaveResult.Saved
            assertEquals(Status.WISHLIST, moved.item.status)
            assertEquals("""{"status":"wishlist"}""", server.to("/watchlist/${item.id}").single().body)
            assertEquals(ActivityKind.WISHLISTED, library.recentActivity(1).single().kind)
            assertEquals(SaveResult.Missing, library.setStatus("nope", Status.WATCHED))
            // Deleted on the web meanwhile: gone here too.
            web.items.clear()
            assertEquals(SaveResult.Missing, library.setStatus(item.id, Status.WATCHED))
            assertNull(library.item(item.id))
        }

    @Test
    fun theHeartIsFlippedOnTheServerAndLoggedWhenItGoesOn() =
        runTest {
            val item = saved(heat)
            val on = library.toggleFavorite(item.id)!!
            assertTrue(on.favorite)
            assertTrue(library.item(item.id)!!.favorite)
            assertEquals(ActivityKind.FAVOURITED, library.recentActivity(1).single().kind)
            assertEquals(false, library.toggleFavorite(item.id)!!.favorite)
            assertEquals(ActivityKind.FAVOURITED, library.recentActivity(1).single().kind)
            assertNull(library.toggleFavorite("nope"))
            web.items.clear()
            assertNull(library.toggleFavorite(item.id))
            assertNull(library.item(item.id))
            assertTrue(refused.isEmpty())
        }

    @Test
    fun aDeletedTitleCanBeBroughtBack() =
        runTest {
            val item = saved(heat)
            assertEquals(item, library.delete(item.id))
            assertEquals(emptyList<String>(), web.titles())
            assertEquals(emptyList<String>(), titles())
            val back = library.restore(item) as SaveResult.Saved
            assertEquals("Heat", back.item.title)
            assertEquals(listOf("Heat"), web.titles())
            assertNull(library.delete("nope"))
            // Already gone from the server: gone here too, with nothing to undo.
            web.items.clear()
            assertNull(library.delete(back.item.id))
            assertNull(library.item(back.item.id))
        }

    @Test
    fun manyTitlesGoUpAHundredAtATime() =
        runTest {
            web.seed("Film 7")
            val drafts = (1..250).map { ItemDraft("Film $it", MediaType.MOVIE, Status.WATCHED) } + heat.copy(title = "") + heat + heat
            val gone = mutableListOf<Int>()
            val results = library.upload(drafts.map { Upload(it) }) { gone += it }
            assertEquals(listOf(100, 200, 252), gone)
            assertEquals(listOf(100, 100, 52), server.to("/watchlist/batch").map { it.body.split("\"title\"").size - 1 })
            assertEquals(249 + 1, results.count { it is SaveResult.Saved })
            assertEquals(2, results.count { it is SaveResult.Duplicate })
            assertTrue(results[250] is SaveResult.Invalid)
            assertEquals(251, web.items.size)
            assertEquals(251, MediaType.entries.sumOf { library.shelf(LibraryQuery(it, Status.WATCHED), 1).total })
            // Sent again, every one is already there.
            assertEquals(252, library.addAll(drafts).count { it is SaveResult.Duplicate })
        }

    @Test
    fun aBatchThatFailsLeavesItsTitlesUnconfirmed() =
        runTest {
            web.outage = detail(503, "Unavailable")
            val results = library.addAll(listOf(heat))
            assertEquals(listOf(SaveResult.Refused("Unavailable")), results)
            // Added, but the list could not be read back to show it.
            var asked = 0
            server.answer = { seen ->
                if (seen.path.endsWith("batch")) {
                    json("""{"results":["imported"]}""")
                } else {
                    asked++
                    detail(500, "Internal server error")
                }
            }
            assertEquals(listOf(SaveResult.Refused(SERVER_TROUBLE)), library.addAll(listOf(heat)))
            assertEquals(1, asked)
            // Or the server said it was added, yet does not list it.
            server.answer = { seen ->
                if (seen.path.endsWith("batch")) json("""{"results":["imported"]}""") else json("""{"items":[],"has_more":false}""")
            }
            assertEquals(listOf(SaveResult.Refused(SERVER_TROUBLE)), library.addAll(listOf(heat)))
        }

    @Test
    fun aServerInTroubleRefusesChangesAndSaysSo() =
        runTest {
            val item = saved(heat)
            web.outage = detail(500, "Internal server error")
            assertEquals(SaveResult.Refused(SERVER_TROUBLE), library.update(item.id, heat.copy(notes = "x")))
            assertNull(library.toggleFavorite(item.id))
            assertNull(library.delete(item.id))
            assertEquals(listOf(SERVER_TROUBLE, SERVER_TROUBLE), refused)
            assertEquals(item, library.item(item.id))
        }

    @Test
    fun signingOutTakesTheCopyOffThePhone() =
        runTest {
            saved(heat)
            library.forget()
            assertEquals(emptyList<String>(), titles())
            assertEquals(listOf("Heat"), web.titles())
        }

    @Test
    fun aSessionThatHasEndedRefusesChanges() =
        runTest {
            server.tokens.held = null
            assertEquals(SaveResult.Refused(SESSION_ENDED), library.add(heat))
        }

    @Test
    fun aSyncThatFinishesAfterSigningOutLeavesNothingOfTheOldAccount() =
        runTest {
            web.seed("Heat", year = 1995)
            val held = Held { it.method == "GET" }
            val syncing = async(Dispatchers.IO) { library.sync() }
            held.reached()
            library.forget()
            held.release()
            assertEquals(SIGNED_OUT_MIDWAY, syncing.await()!!.message)
            assertEquals(emptyList<String>(), titles())
            // The next account's own sync is not affected.
            assertNull(library.sync())
            assertEquals(listOf("Heat"), titles())
        }

    @Test
    fun anUploadStopsWhenTheAccountSignsOut() =
        runTest {
            val drafts = List(150) { ItemDraft("Title $it", MediaType.MOVIE, Status.WATCHED, year = 1995) }
            val held = Held { it.path == "/watchlist/batch" }
            val sending = async(Dispatchers.IO) { library.upload(drafts.map { Upload(it) }) }
            held.reached()
            library.forget()
            held.release()
            val results = sending.await()
            assertEquals(150, results.size)
            assertTrue(results.all { it is SaveResult.Refused })
            // Only the batch already on its way was sent; none went under whoever signs in next.
            assertEquals(1, server.to("/watchlist/batch").size)
            assertEquals(emptyList<String>(), titles())
        }

    @Test
    fun aChangeThatFinishesAfterSigningOutIsNotKept() =
        runTest {
            val id = web.seed("Heat", year = 1995)
            library.sync()
            val held = Held { it.method != "GET" }
            val adding = async(Dispatchers.IO) { library.add(ItemDraft("Dark", MediaType.MOVIE, Status.WATCHED, year = 2015)) }
            held.reached()
            library.forget()
            held.release()
            assertEquals(SaveResult.Refused(SIGNED_OUT_MIDWAY), adding.await())
            assertEquals(emptyList<String>(), titles())
            library.sync()
            val toggling = Held { it.method == "PATCH" }
            val favouriting = async(Dispatchers.IO) { library.toggleFavorite(id) }
            toggling.reached()
            library.forget()
            toggling.release()
            assertNull(favouriting.await())
            assertEquals(emptyList<String>(), titles())
            library.sync()
            val removal = Held { it.method == "DELETE" }
            val deleting = async(Dispatchers.IO) { library.delete(id) }
            removal.reached()
            library.forget()
            removal.release()
            assertNull(deleting.await())
            assertEquals(emptyList<String>(), titles())
            // Nothing was said to the new account about the old one's change.
            assertEquals(emptyList<String>(), refused)
        }
}
