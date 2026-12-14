package app.lumiere.core.telegram

import app.lumiere.core.api.OFFLINE
import app.lumiere.core.backup.WRONG_PASSPHRASE
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Connecting a chat, and fetching the library back from it. */
class TelegramLinkTest {
    @get:Rule
    val telegram = FakeTelegram()

    @get:Rule
    val dir = TemporaryFolder()

    private val old by lazy { Phone(dir.root, "old", telegram) }
    private val new by lazy { Phone(dir.root, "new", telegram) }

    private fun filled(passphrase: String? = null): Phone {
        old.connect(passphrase)
        old.add("Heat", 1995)
        old.add("Dune")
        old.add("Alien")
        assertEquals(SyncResult.Sent, old.send())
        return old
    }

    private fun into() = File(dir.root, "fetched.lumiere")

    private fun refusal(linked: Linked) = (linked as Linked.Refused).reason

    @Test
    fun aTokenThatIsNotOneIsRefusedWithoutAsking() {
        for (typed in listOf("", "abc", "123:", "123:a/b")) {
            assertEquals(Linked.Refused(BAD_TOKEN), runBlocking { new.link.connect(typed) })
        }
        assertEquals(emptyList<String>(), telegram.asked)
        assertNull(new.store.secretToken)
    }

    @Test
    fun theTokenIsFoundInAWholePastedMessage() {
        val message = "Done! Sent 21:45\nUse this token to access the HTTP API:\n${telegram.token}\nKeep your token secure."
        assertEquals(Linked.Done("my_library_bot"), runBlocking { new.link.connect(message) })
        assertEquals(telegram.token, new.store.secretToken)
    }

    @Test
    fun aWrongTokenIsRefused() {
        assertEquals(Linked.Refused(BAD_TOKEN), runBlocking { new.link.connect("1:wrong") })
        telegram.refuse("getMe", 404, "Not Found")
        assertEquals(Linked.Refused(BAD_TOKEN), new.connect())
        telegram.refuse("getMe", 500, "Internal Server Error")
        assertEquals("Internal Server Error", refusal(new.connect()))
        assertNull(new.store.kept)
    }

    @Test
    fun untilStartIsPressedThereIsNoChat() {
        telegram.started = false
        assertEquals(Linked.PressStart("my_library_bot"), new.connect())
        assertNull(new.store.secretToken)
    }

    @Test
    fun whatGoesWrongOnTheWayIsSaid() {
        filled()
        for (method in listOf("getMe", "getUpdates", "getChat", "getFile")) {
            telegram.refuse(method, 409, "Conflict: $method")
            assertEquals("Conflict: $method", refusal(new.connect()))
        }
        telegram.down = true
        assertEquals(OFFLINE, refusal(new.connect()))
        assertNull(new.store.kept)
    }

    @Test
    fun aNewPhoneTakesUpTheLibraryAlreadyThereAndKeepsOffIt() {
        filled()
        old.later(8)
        old.add("Ran")
        old.send()
        assertEquals(Linked.Done("my_library_bot"), runBlocking { new.link.connect("  ${telegram.token}\n", "") })
        assertEquals(telegram.token, new.store.secretToken)
        assertNull(new.store.secretPassphrase)
        assertEquals(old.state.library, new.state.library)
        assertEquals(old.state.index, new.state.index)
        assertEquals(4, new.state.titles)
        // The empty phone does not write over it.
        val pinned = telegram.message(old.state.library!!)!!.bytes
        assertEquals(SyncResult.Held, new.send(manual = true))
        assertTrue(telegram.message(old.state.library!!)!!.bytes.contentEquals(pinned))
    }

    @Test
    fun whatIsPinnedButNotALibraryIsLeftAlone() {
        val other = TelegramApi(telegram.token, telegram.base)
        runBlocking {
            val sent =
                other
                    .sendDocument(
                        telegram.chatId,
                        "notes.txt",
                        byteArrayOf(1),
                        "",
                    ).let { (it as app.lumiere.core.api.ApiResult.Ok).value }
            other.pin(telegram.chatId, sent.messageId)
        }
        new.connect()
        assertNull(new.state.library)
        assertNull(new.state.titles)
        assertEquals(Versions.Refused(NO_LIBRARY), runBlocking { new.restore.versions() })
    }

    @Test
    fun aLibraryWithNoIndexOrNoSenseInItStillConnects() {
        filled()
        telegram.message(old.state.library!!)!!.bytes = "not a zip".toByteArray()
        new.connect()
        assertEquals(ChatIndex(), new.state.index)
        // A zip that says nothing of the chat, and one that says it badly.
        for (entry in listOf("other", "telegram.json")) {
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry(entry))
                zip.write("""{"lists":1}""".toByteArray())
            }
            telegram.message(old.state.library!!)!!.bytes = out.toByteArray()
            new.connect()
            assertEquals(ChatIndex(), new.state.index)
        }
    }

    @Test
    fun aLockedLibraryNeedsItsPassphrase() {
        filled("right")
        assertEquals(Linked.Refused(NEEDS_PASSPHRASE), new.connect())
        assertEquals(Linked.Refused(WRONG_PASSPHRASE), new.connect("wrong"))
        assertNull(new.store.kept)
        assertNull(new.store.secretToken)
        assertTrue(new.connect("right") is Linked.Done)
        assertEquals("right", new.store.secretPassphrase)
    }

    @Test
    fun theLibraryComesBackAsItWas() {
        filled()
        new.connect()
        assertEquals(listOf("Alien", "Dune", "Heat"), new.restoreLatest(into()))
        // Restored, it is as big as the chat's, and goes.
        assertEquals(SyncResult.Sent, new.send())
    }

    @Test
    fun aLockedLibraryComesBackToo() {
        filled("right")
        new.connect("right")
        assertEquals(listOf("Alien", "Dune", "Heat"), new.restoreLatest(into()))
    }

    @Test
    fun olderCopiesAreOfferedNewestFirst() {
        filled()
        old.later(7)
        old.add("Ran")
        old.send()
        old.later(7)
        old.add("Up")
        old.send()
        new.connect()
        val versions = runBlocking { (new.restore.versions() as Versions.Found).versions }
        assertEquals(listOf("Latest · 5 titles", "28 December 2026 · 5 titles", "21 December 2026 · 4 titles"), versions.map { it.label })
        val older = runBlocking { new.restore.fetch(versions.last(), into()) as Download.Ready }
        assertEquals(4, runBlocking { (new.backups.open(older.file) as app.lumiere.core.backup.Opened.Ok).backup.items.size })
    }

    @Test
    fun fetchingSaysWhatWentWrong() {
        assertEquals(Versions.Refused(NOT_CONNECTED), runBlocking { new.restore.versions() })
        assertEquals(Download.Refused(NOT_CONNECTED), runBlocking { new.restore.fetch(Version("x", "y"), into()) })
        filled()
        new.connect()
        new.store.secretToken = null
        assertEquals(Versions.Refused(NOT_CONNECTED), runBlocking { new.restore.versions() })
        new.store.secretToken = telegram.token
        for (method in listOf("getChat", "getFile")) {
            telegram.refuse(method, 500, "trouble $method")
            assertEquals(Versions.Refused("trouble $method"), runBlocking { new.restore.versions() })
        }
        assertEquals(Download.Refused("Bad Request: invalid file_id"), runBlocking { new.restore.fetch(Version("x", "gone"), into()) })
        telegram.answer("getChat", MockResponse(body = """{"ok":true,"result":{}}"""))
        assertEquals(Versions.Refused(NO_LIBRARY), runBlocking { new.restore.versions() })
    }

    @Test
    fun aLockThisPhoneCannotOpenHidesOnlyTheOlderCopies() {
        filled()
        old.later(7)
        old.add("Ran")
        old.send()
        new.connect()
        old.store.secretPassphrase = "secret"
        old.send()

        fun labels() = runBlocking { (new.restore.versions() as Versions.Found).versions.map { it.label } }
        assertEquals(listOf("Latest · 4 titles"), labels())
        new.store.secretPassphrase = "guess"
        assertEquals(listOf("Latest · 4 titles"), labels())
        val latest = runBlocking { (new.restore.versions() as Versions.Found).versions.first() }
        assertEquals(Download.Refused(WRONG_PASSPHRASE), runBlocking { new.restore.fetch(latest, into()) })
        // A caption that does not count is shown without a number.
        telegram.message(new.state.library!!)!!.text = "Lumière"
        assertEquals(listOf("Latest"), labels())
    }
}
