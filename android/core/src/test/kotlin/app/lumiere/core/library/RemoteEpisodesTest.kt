package app.lumiere.core.library

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.api.FakeServer
import app.lumiere.core.api.FakeWatchlist
import app.lumiere.core.auth.Tokens
import app.lumiere.core.media.PosterStore
import app.lumiere.core.media.ShowEpisodes
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Ticks in Account mode: the server first, then the phone's copy. */
class RemoteEpisodesTest {
    @get:Rule
    val dir = TemporaryFolder()

    @get:Rule
    val server = FakeServer()

    private lateinit var web: FakeWatchlist
    private var time = 1_000L
    private val cache by lazy { LocalLibrary(BundledSQLiteDriver(), File(dir.root, "account.db").path, now = { time++ }) }
    private val library by lazy { RemoteLibrary(server.api(), cache, now = { time++ }) {} }
    private val first = EpisodeRef(1, 1)
    private val second = EpisodeRef(1, 2)

    @Before
    fun start() {
        server.tokens.held = Tokens("a1", "r1", server.address)
        web = FakeWatchlist(server)
    }

    private suspend fun saved(draft: ItemDraft): Item {
        val result = library.add(draft)
        check(result is SaveResult.Saved) { result.toString() }
        return result.item
    }

    private suspend fun episodesLogged() = library.recentActivity(50).count { it.kind == ActivityKind.EPISODE }

    private suspend fun ticked(id: String) = library.show(id).watches.map { it.ref to it.plays }

    @Test
    fun aTickGoesToTheServerAndThenToThePhone() =
        runTest {
            val item = saved(ItemDraft("Dark", MediaType.TV, Status.WISHLIST))
            val after = (library.tick(item.id, first) as SaveResult.Saved).item
            assertEquals(Status.WATCHING, after.status)
            assertEquals(1, web.ticks(item.id).size)
            assertEquals(listOf(first to 1), ticked(item.id))
            assertEquals(setOf(item.id), library.shows().keys)
            library.setWatched(item.id, listOf(second), true)
            library.setWatched(item.id, listOf(first), false)
            assertEquals(listOf(second to 1), ticked(item.id))
            assertEquals(1, episodesLogged())
        }

    @Test
    fun ticksMadeElsewhereArriveWithTheNextRead() =
        runTest {
            val id = web.seed("Dark", type = "tv")
            web.change(id, "episodes", JsonArray(listOf(JsonArray(listOf(1, 1, 2, 77).map(::JsonPrimitive)))))
            library.sync()
            assertEquals(listOf(first to 2), ticked(id))
            assertEquals(1, episodesLogged())
            library.sync()
            assertEquals(1, episodesLogged())
        }

    @Test
    fun idsThePhoneLearntStayAndAnswersWithoutTicksLeaveThem() =
        runTest {
            val id = web.seed("Dark", type = "tv")
            library.sync()
            library.tick(id, first)
            cache.keepShow(id, ShowEpisodes(emptyList(), running = false, tvmazeId = 3, malId = 4))
            // An older server says nothing of ticks or ids.
            web.items[id] = JsonObject(web.items.getValue(id) - "episodes" - "tvmazeId" - "malId")
            library.sync()
            assertEquals(listOf(first to 1), ticked(id))
            assertEquals(3L, library.item(id)!!.draft.tvmazeId)
            web.change(id, "tvmazeId", JsonPrimitive(5))
            web.change(id, "malId", JsonPrimitive(6))
            library.sync()
            assertEquals(5L to 6L, library.item(id)!!.draft.let { it.tvmazeId to it.malId })
        }

    @Test
    fun aRefusedTickChangesNothing() =
        runTest {
            val item = saved(ItemDraft("Dark", MediaType.TV, Status.WISHLIST))
            web.items.clear()
            assertEquals(SaveResult.Missing, library.tick(item.id, first))
            assertEquals(SaveResult.Missing, library.tick(item.id, first))
            assertEquals(SaveResult.Missing, library.watchedAgain(item.id))
            assertEquals(SaveResult.Missing, library.forgetWatch(item.id, 1))
        }

    @Test
    fun anUndoneDeleteSendsTheTicksAgain() =
        runTest {
            val item = saved(ItemDraft("Dark", MediaType.TV, Status.WISHLIST))
            library.tick(item.id, first)
            val gone = library.delete(item.id)!!
            val back = (library.restore(gone) as SaveResult.Saved).item
            assertEquals(1, web.ticks(back.id).size)
            assertEquals(listOf(first to 1), ticked(back.id))
            assertEquals(SaveResult.Duplicate(back), library.restore(gone))
        }

    @Test
    fun aFilmsDaysAreSavedOnTheServer() =
        runTest {
            val item = saved(ItemDraft("Heat", MediaType.MOVIE, Status.WISHLIST))
            val once = (library.watchedAgain(item.id) as SaveResult.Saved).item
            assertEquals(1, once.watches.size)
            assertEquals(
                1,
                web.items
                    .getValue(item.id)
                    .getValue("watchedAt")
                    .jsonArray.size,
            )
            val none = (library.forgetWatch(item.id, once.watches.single()) as SaveResult.Saved).item
            assertEquals(Status.WATCHING, none.status)
            assertEquals(
                "pending",
                web.items
                    .getValue(item.id)
                    .getValue("status")
                    .jsonPrimitive.content,
            )
        }

    @Test
    fun movingEitherWayTakesTheTicks() =
        runTest {
            val phone = LocalLibrary(BundledSQLiteDriver(), File(dir.root, "phone.db").path, now = { time++ })
            val dark = (phone.add(ItemDraft("Dark", MediaType.TV, Status.WISHLIST)) as SaveResult.Saved).item
            phone.tick(dark.id, first)
            val heat = (phone.add(ItemDraft("Heat", MediaType.MOVIE, Status.WISHLIST)) as SaveResult.Saved).item
            phone.watchedAgain(heat.id)
            val posters = PosterStore(dir.newFolder())
            val move = ModeSwitch(phone, posters, library, cache, PosterStore(dir.newFolder()))
            assertEquals(MoveCounts(imported = 2, duplicate = 0, unconfirmed = 0), move.toAccount())
            val there = cache.everything().associateBy { it.title }
            assertEquals(listOf(first to 1), ticked(there.getValue("Dark").id))
            assertEquals(1, there.getValue("Heat").watches.size)
            phone.delete(dark.id)
            move.toPhone()
            val back = phone.everything().single { it.title == "Dark" }
            assertEquals(1, phone.show(back.id).watches.size)
        }
}
