package app.lumiere.core.library

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.api.FakeServer
import app.lumiere.core.api.FakeWatchlist
import app.lumiere.core.auth.Tokens
import app.lumiere.core.backup.RestoreCounts
import app.lumiere.core.media.FakeWeb
import app.lumiere.core.media.Metadata
import app.lumiere.core.media.PosterStore
import app.lumiere.core.media.value
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ModeSwitchTest {
    @get:Rule
    val server = FakeServer()

    @get:Rule
    val pictures = FakeWeb()

    @get:Rule
    val dir = TemporaryFolder()

    private lateinit var web: FakeWatchlist

    // Before anything the server stamps.
    private var time = 1_700_000_000_000L

    private val phone by lazy { LocalLibrary(BundledSQLiteDriver(), File(dir.root, "lumiere.db").path, now = { time++ }) }
    private val copy by lazy { LocalLibrary(BundledSQLiteDriver(), File(dir.root, "account.db").path, now = { time++ }) }
    private val account by lazy { RemoteLibrary(server.api(), copy) }
    private val phonePosters by lazy { PosterStore(File(dir.root, "posters")) }
    private val accountPosters by lazy { PosterStore(File(dir.root, "account-posters")) }
    private val switch by lazy { ModeSwitch(phone, phonePosters, account, copy, accountPosters) }

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1", server.address)
        web = FakeWatchlist(server)
    }

    private fun film(n: Int) = ItemDraft("Film $n", MediaType.MOVIE, Status.WATCHED)

    @Test
    fun aPhonesLibraryMovesToTheAccountAHundredAtATime() =
        runTest {
            phone.addAll((1..250).map(::film))
            web.seed("Film 7")
            web.seed("Film 9")
            val progress = mutableListOf<Pair<Int, Int>>()
            assertEquals(
                MoveCounts(imported = 248, duplicate = 2, unconfirmed = 0),
                switch.toAccount {
                    sent,
                    of,
                    ->
                    progress += sent to of
                },
            )
            assertEquals(listOf(100 to 250, 200 to 250, 250 to 250), progress)
            assertEquals(3, server.to("/watchlist/batch").size)
            assertEquals(250, web.items.size)
            assertEquals(250, account.shelf(LibraryQuery(MediaType.MOVIE, Status.WATCHED), 1).total)
            // The phone keeps its own copy.
            assertEquals(250, phone.everything().size)
        }

    @Test
    fun whatCouldNotBeSentIsCountedAsUnconfirmed() =
        runTest {
            phone.addAll((1..3).map(::film))
            web.outage =
                app.lumiere.core.api
                    .detail(503, "Unavailable")
            assertEquals(MoveCounts(imported = 0, duplicate = 0, unconfirmed = 3), switch.toAccount())
        }

    @Test
    fun anAccountsLibraryComesToThePhoneWithItsPictures() =
        runTest {
            pictures.bytes("/heat.jpg", byteArrayOf(-1, -40, -1, 7))
            val cover = "${pictures.base}/heat.jpg"
            val heat = web.seed("Heat", year = 1995, cover = cover)
            web.seed("Ronin", cover = "${pictures.base}/gone.jpg")
            web.seed("Dark", type = "tv", status = "pending")
            account.sync()
            val name = accountPosters.fetch(cover).value()
            copy.enriched(copy.item(heat)!!, Metadata(), name, null, done = true)
            // A picture the cache names but no longer has is left behind.
            val ronin = copy.everything().single { it.title == "Ronin" }
            copy.enriched(ronin, Metadata(), "0".repeat(32) + "-" + "0".repeat(32), null, done = true)
            // The phone already has Dark, changed before the account's copy was.
            phone.add(ItemDraft("Dark", MediaType.TV, Status.WISHLIST))
            web.change(web.items.keys.last(), "notes", JsonPrimitive("Season 2"))
            assertEquals(RestoreCounts(added = 2, overwritten = 1), switch.toPhone())
            val onPhone = phone.everything().associateBy { it.title }
            assertEquals(name, onPhone.getValue("Heat").poster)
            assertNotNull(phonePosters.file(name))
            assertNull(onPhone.getValue("Ronin").poster)
            assertEquals("Season 2", onPhone.getValue("Dark").draft.notes)
            assertEquals(Status.WATCHING, onPhone.getValue("Dark").status)
        }

    @Test
    fun offlineTheAccountsLastCopyComesToThePhone() =
        runTest {
            web.seed("Heat")
            account.sync()
            web.outage =
                app.lumiere.core.api
                    .detail(503, "Unavailable")
            assertEquals(RestoreCounts(added = 1), switch.toPhone())
        }
}
