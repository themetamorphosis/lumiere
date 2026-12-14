package app.lumiere.core.telegram

import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.isLocked
import app.lumiere.core.model.Status
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.time.ZoneId
import java.util.zip.ZipInputStream

/** What reaches the chat as the library changes. */
class TelegramSyncTest {
    @get:Rule
    val telegram = FakeTelegram()

    @get:Rule
    val dir = TemporaryFolder()

    private val phone by lazy { Phone(dir.root, "a", telegram) }

    @Before
    fun connected() {
        assertEquals(Linked.Done("my_library_bot"), phone.connect())
    }

    private fun library() = telegram.documents("lumiere-library").last()

    private fun list() = telegram.documents("lumiere-list").last()

    private fun entries(zip: ByteArray): Map<String, String> =
        ZipInputStream(ByteArrayInputStream(zip)).use { stream ->
            generateSequence { stream.nextEntry }.associate { it.name to stream.readBytes().decodeToString() }
        }

    private fun calls(method: String) = telegram.asked.count { it == method }

    @Test
    fun theFirstSendPinsTheListAndThenTheLibrary() {
        phone.add("Heat", 1995, notes = "Great\nfilm")
        assertEquals(SyncResult.Sent, phone.send())
        assertEquals(listOf(list().id, library().id), telegram.pinned)
        assertEquals("Lumière · 1 title · updated 14 Dec, 21:40", library().text)
        assertEquals("Lumière · the list · 1 title · updated 14 Dec, 21:40", list().text)
        assertTrue(list().bytes.decodeToString().contains("• Heat (1995): Great film"))
        assertEquals(setOf("library.json", "settings.json", "telegram.json"), entries(library().bytes).keys)
        assertEquals(1, phone.state.titles)
        assertNotNull(phone.state.sentAt)
        // The token is in nothing that was sent.
        telegram.messages.forEach { message ->
            val said = if (message.name?.endsWith(".lumiere") == true) entries(message.bytes).values.joinToString() else message.text
            assertFalse((said + message.bytes.decodeToString()).contains("secret-token"))
        }
        assertFalse(phone.state.text().contains("secret-token"))
    }

    @Test
    fun laterChangesEditTheSameMessagesInPlace() {
        phone.add("Heat")
        phone.send()
        val (at, listed) = library().id to list().id
        repeat(10) { phone.add("Film $it") }
        assertEquals(SyncResult.Sent, phone.send())
        assertEquals(2, telegram.messages.size)
        assertEquals(at, library().id)
        assertEquals(listed, list().id)
        assertTrue(library().text.startsWith("Lumière · 11 titles"))
        // Ten edits went as one.
        assertEquals(2, calls("editMessageMedia"))
    }

    @Test
    fun nothingNewSendsNothingUnlessAsked() {
        phone.add("Heat")
        phone.send()
        val asked = telegram.asked.size
        assertEquals(SyncResult.Idle, phone.send())
        assertEquals(asked, telegram.asked.size)
        assertEquals(SyncResult.Sent, phone.send(manual = true))
    }

    @Test
    fun offlineItWaitsAndThenSendsOnce() {
        phone.add("Heat")
        telegram.down = true
        assertTrue(phone.send() is SyncResult.Later)
        assertNotNull(phone.state.error)
        phone.add("Dune")
        telegram.down = false
        assertEquals(SyncResult.Sent, phone.send())
        assertNull(phone.state.error)
        assertEquals(1, telegram.documents("lumiere-library").size)
        assertEquals(1, telegram.documents("lumiere-list").size)
    }

    @Test
    fun aMuchSmallerLibraryIsHeldUntilThePersonSaysSo() {
        phone.add("Heat")
        val b = phone.add("Dune")
        val c = phone.add("Alien")
        phone.send()
        val good = library().bytes
        runBlocking { phone.library.delete(b.id) }
        runBlocking { phone.library.delete(c.id) }
        assertEquals(SyncResult.Held, phone.send())
        // Asking to send is not a yes to shrinking.
        assertEquals(SyncResult.Held, phone.send(manual = true))
        assertTrue(phone.state.held)
        assertTrue(library().bytes.contentEquals(good))
        assertEquals(SyncResult.Sent, phone.send(manual = true, anyway = true))
        assertFalse(phone.state.held)
        assertEquals(1, phone.state.titles)
    }

    @Test
    fun anEmptiedLibraryIsHeldAndHalfIsNot() {
        val a = phone.add("Heat")
        phone.send()
        runBlocking { phone.library.delete(a.id) }
        assertEquals(SyncResult.Held, phone.send())
        phone.add("Dune")
        assertEquals(SyncResult.Sent, phone.send())
        assertFalse(phone.state.held)
    }

    @Test
    fun aHeldLibraryPutBackAsItWasIsNoLongerHeld() {
        val a = phone.add("Heat")
        phone.send()
        val gone = runBlocking { phone.library.delete(a.id)!! }
        phone.send()
        runBlocking { phone.library.restore(gone) }
        assertEquals(SyncResult.Idle, phone.send())
        assertFalse(phone.state.held)
    }

    @Test
    fun aDeletedLibraryMessageIsSentAndPinnedAgain() {
        phone.add("Heat")
        phone.send()
        val old = library().id
        telegram.delete(old)
        phone.add("Dune")
        assertEquals(SyncResult.Sent, phone.send())
        assertTrue(library().id != old)
        assertEquals(library().id, telegram.pinned.max())
        assertEquals(library().id, phone.state.library)
    }

    @Test
    fun anUnpinnedLibraryIsSentAgainSoItIsTheOneFound() {
        phone.add("Heat")
        phone.send()
        val old = library().id
        telegram.pinned.remove(old)
        phone.add("Dune")
        phone.send()
        assertEquals(library().id, telegram.pinned.max())
        assertFalse(old in telegram.pinned)
    }

    @Test
    fun withoutAListAnUnpinnedLibraryIsJustPinnedAgain() {
        phone.change { copy(readableList = false) }
        phone.add("Heat")
        phone.send()
        telegram.pinned.clear()
        phone.add("Dune")
        phone.send()
        assertEquals(1, telegram.messages.size)
        assertEquals(listOf(library().id), telegram.pinned)
    }

    @Test
    fun aDeletedListIsSentAgainAndTheLibraryStaysTheOneFound() {
        phone.add("Heat")
        phone.send()
        telegram.delete(list().id)
        phone.add("Dune")
        assertEquals(SyncResult.Sent, phone.send())
        assertEquals(library().id, telegram.pinned.max())
        assertEquals(1, telegram.pinned.count { it == phone.state.library })
        assertEquals(2, telegram.pinned.size)
    }

    @Test
    fun switchingTheListOffEmptiesItAndOnSendsItAfresh() {
        phone.add("Heat")
        phone.send()
        phone.change { copy(readableList = false) }
        assertEquals(SyncResult.Sent, phone.send())
        assertEquals(LIST_OFF, list().bytes.decodeToString())
        assertEquals(listOf(library().id), telegram.pinned)
        assertEquals(emptyMap<String, Long>(), phone.state.index.lists)
        phone.change { copy(readableList = true) }
        assertEquals(SyncResult.Sent, phone.send())
        assertEquals(library().id, telegram.pinned.max())
        assertEquals(2, telegram.pinned.size)
    }

    @Test
    fun switchingOffAListAlreadyDeletedJustForgetsIt() {
        phone.add("Heat")
        phone.send()
        telegram.delete(list().id)
        phone.change { copy(readableList = false) }
        assertEquals(SyncResult.Sent, phone.send())
        assertEquals(emptyMap<String, Long>(), phone.state.index.lists)
    }

    @Test
    fun aPassphraseLocksTheFileAndDropsTheList() {
        phone.add("Heat")
        phone.send()
        phone.store.secretPassphrase = "open sesame"
        assertEquals(SyncResult.Sent, phone.send())
        assertTrue(isLocked(library().bytes))
        assertEquals(LIST_OFF, list().bytes.decodeToString())
    }

    @Test
    fun aWeeklyCopyIsLeftAndNeverEdited() {
        phone.add("Heat")
        phone.send()
        phone.later(6)
        phone.add("Dune")
        phone.send()
        assertEquals(emptyList<Snapshot>(), phone.state.index.snapshots)
        phone.later(1)
        phone.add("Alien")
        phone.send()
        val copy = telegram.documents("lumiere-2026-12-21").single()
        assertEquals(listOf(Snapshot("2026-12-21", copy.fileId, 3)), phone.state.index.snapshots)
        assertFalse(copy.id in telegram.pinned)
        assertTrue(entries(library().bytes).getValue("telegram.json").contains("2026-12-21"))
        val kept = copy.bytes
        phone.add("Ran")
        phone.send()
        assertTrue(copy.bytes.contentEquals(kept))
        assertEquals(1, phone.state.index.snapshots.size)
    }

    @Test
    fun theDayOfACopyIsTheDayWhereThePhoneIs() {
        phone.change { copy(every = BackupEvery.DAILY) }
        phone.add("Heat")
        phone.send()
        // 21:40 in London is already tomorrow in Tokyo, and two hours back still today in New York.
        phone.zone = ZoneId.of("America/New_York")
        phone.add("Dune")
        phone.send()
        assertEquals(0, phone.state.index.snapshots.size)
        phone.zone = ZoneId.of("Asia/Tokyo")
        phone.add("Alien")
        phone.send()
        assertEquals(
            listOf("2026-12-15"),
            phone.state.index.snapshots
                .map { it.day },
        )
        // Flying back west does not make another.
        phone.zone = ZoneId.of("America/New_York")
        phone.add("Ran")
        phone.send()
        assertEquals(1, phone.state.index.snapshots.size)
    }

    @Test
    fun noCopiesAreLeftWhenOff() {
        phone.change { copy(every = BackupEvery.OFF) }
        phone.add("Heat")
        phone.send()
        phone.later(30)
        phone.add("Dune")
        phone.send()
        assertEquals(2, telegram.messages.size)
    }

    @Test
    fun changesArePostedWhenAskedFor() {
        phone.add("Old news")
        phone.send()
        assertEquals(emptyList<String>(), telegram.posts())
        phone.change { copy(postChanges = true) }
        val dune = phone.add("Dune <2> & more", 2024, status = Status.WISHLIST)
        runBlocking { phone.library.setStatus(dune.id, Status.WATCHED) }
        val heat = phone.add("Heat")
        phone.send()
        assertEquals(
            listOf("Added <i>Dune &lt;2&gt; &amp; more</i> (2024) · Movie · Watched", "Added <i>Heat</i> · Movie · Watched"),
            telegram.posts(),
        )
        runBlocking { phone.library.setStatus(heat.id, Status.WATCHING) }
        // A heart is not news.
        runBlocking { phone.library.toggleFavorite(dune.id) }
        phone.send()
        assertEquals("Updated <i>Heat</i> · Movie · Watching", telegram.posts().last())
        assertEquals(3, telegram.posts().size)
    }

    @Test
    fun manyChangesAtOnceAreOneLine() {
        phone.change { copy(postChanges = true) }
        repeat(6) { phone.add("Film $it") }
        phone.send()
        assertEquals(listOf("6 titles added or updated"), telegram.posts())
    }

    @Test
    fun aMessageThatDidNotGoIsPostedNextTime() {
        phone.change { copy(postChanges = true) }
        phone.add("Heat")
        telegram.refuse("sendMessage", 500, "Internal Server Error")
        assertTrue(phone.send() is SyncResult.Later)
        assertEquals(SyncResult.Sent, phone.send())
        assertEquals(1, telegram.posts().size)
    }

    @Test
    fun aRevokedTokenStopsUntilThePersonActs() {
        phone.add("Heat")
        telegram.token = "123456:new-token"
        assertEquals(SyncResult.Stopped(TOKEN_REFUSED), phone.send())
        val asked = telegram.asked.size
        assertEquals(SyncResult.Stopped(TOKEN_REFUSED), phone.send())
        assertEquals(asked, telegram.asked.size)
        assertTrue(phone.state.stopped)
    }

    @Test
    fun aBlockedBotStopsAndSendNowTriesAgain() {
        phone.add("Heat")
        telegram.refuse("sendDocument", 403, "Forbidden: bot was blocked by the user")
        assertEquals(SyncResult.Stopped(BOT_BLOCKED), phone.send())
        assertEquals(SyncResult.Sent, phone.send(manual = true))
        assertFalse(phone.state.stopped)
    }

    @Test
    fun aLongWaitIsHandedBack() {
        phone.add("Heat")
        telegram.refuse("sendDocument", 429, "Too Many Requests", retryAfter = 900)
        assertEquals(900, (phone.send() as SyncResult.Later).retryAfter)
    }

    @Test
    fun withNowhereToSendNothingHappens() {
        phone.signedIn = false
        assertEquals(SyncResult.Idle, phone.send())
        phone.signedIn = true
        phone.store.secretToken = null
        assertEquals(SyncResult.Idle, phone.send())
        runBlocking { phone.link.disconnect() }
        assertEquals(SyncResult.Idle, phone.send())
        assertNull(phone.store.kept)
        assertNull(phone.store.secretToken)
    }

    @Test
    fun aPlainSendIsNotTheirs() {
        phone.add("Heat")
        assertEquals(SyncResult.Sent, runBlocking { phone.sync.send() })
    }

    @Test
    fun aYesToAShrunkLibraryNeedsNothingElse() {
        val a = phone.add("Heat")
        phone.send()
        runBlocking { phone.library.delete(a.id) }
        assertEquals(SyncResult.Sent, phone.send(anyway = true))
    }

    @Test
    fun disconnectingWhileSendingLeavesNothingBehind() {
        phone.add("Heat")
        phone.onSource = { phone.link.disconnect() }
        phone.send()
        assertNull(phone.store.kept)
    }

    @Test
    fun somethingElsePinnedOnTopDoesNotMakeItSendAgain() {
        phone.add("Heat")
        phone.send()
        val other = TelegramApi(telegram.token, telegram.base)
        val mine = library().id
        for (name in listOf(null, "photo.jpg")) {
            runBlocking {
                if (name == null) {
                    other.post(telegram.chatId, "note to self")
                } else {
                    other.sendDocument(telegram.chatId, name, byteArrayOf(1), "")
                }
                other.pin(telegram.chatId, telegram.messages.last().id)
            }
            phone.add("Film $name")
            assertEquals(SyncResult.Sent, phone.send())
            assertEquals(mine, library().id)
            assertEquals(1, telegram.documents("lumiere-library").size)
        }
    }
}
