package app.lumiere.core.telegram

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.failure
import app.lumiere.core.api.value
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Every Bot API call the backup makes, over a server answering as Telegram does. */
class TelegramApiTest {
    @get:Rule
    val telegram = FakeTelegram()

    private val waited = mutableListOf<Long>()

    private fun api(token: String = telegram.token) = TelegramApi(token, telegram.base, wait = { waited += it })

    @Test
    fun aTokenNamesItsBot() =
        runBlocking {
            assertEquals("my_library_bot", api().botName().value())
            assertEquals(401, api("999:wrong").botName().failure().status)
        }

    @Test
    fun theChatIsTheLastOneThatWroteToTheBot() =
        runBlocking {
            assertEquals(4242L, api().chat().value())
            telegram.started = false
            assertNull(api().chat().value())
            // A group is not the person, and an update need not be a message.
            telegram.answer(
                "getUpdates",
                MockResponse(
                    body =
                        """{"ok":true,"result":[{"update_id":1,"message":{"chat":{"id":1,"type":"private"}}},""" +
                            """{"update_id":2,"message":{"chat":{"id":2,"type":"private"}}},""" +
                            """{"update_id":3,"message":{"chat":{"id":-5,"type":"group"}}},{"update_id":4,"my_chat_member":{}}]}""",
                ),
            )
            assertEquals(2L, api().chat().value())
        }

    @Test
    fun aDocumentIsSentPinnedEditedAndFetchedBack() =
        runBlocking {
            val bytes = byteArrayOf(80, 75, 0, -1, 13, 10, 45, 45)
            val sent = api().sendDocument(4242, "lumiere-library.lumiere", bytes, "Lumière · 1 title").value()
            api().pin(4242, sent.messageId).value()
            val pinned = api().pinned(4242).value()!!
            assertEquals(sent.messageId, pinned.messageId)
            assertEquals("lumiere-library.lumiere", pinned.fileName)
            assertEquals("Lumière · 1 title", pinned.caption)
            assertArrayEquals(bytes, api().download(pinned.fileId!!).value())

            api().editDocument(4242, sent.messageId, "lumiere-library.lumiere", byteArrayOf(1, 2), "Now 2").value()
            val after = api().pinned(4242).value()!!
            assertEquals("Now 2", after.caption)
            assertArrayEquals(byteArrayOf(1, 2), api().download(after.fileId!!).value())

            api().unpin(4242, sent.messageId).value()
            assertNull(api().pinned(4242).value())
        }

    @Test
    fun anEditThatChangesNothingIsFine() =
        runBlocking {
            telegram.refuse("editMessageMedia", 400, "Bad Request: message is not modified: specified new message content")
            assertEquals(ApiResult.Ok(Unit), api().editDocument(4242, 1, "a", byteArrayOf(1), "c"))
        }

    @Test
    fun aMessageIsPosted() =
        runBlocking {
            api().post(4242, "Added <i>Dune</i>").value()
            assertEquals(listOf("Added <i>Dune</i>"), telegram.posts())
        }

    @Test
    fun aPinnedMessageWithNoDocumentHasNoFile() =
        runBlocking {
            telegram.answer("getChat", MockResponse(body = """{"ok":true,"result":{"pinned_message":{"message_id":7,"text":"hi"}}}"""))
            val pinned = api().pinned(4242).value()!!
            assertNull(pinned.fileName)
            assertNull(pinned.fileId)
            assertEquals("", pinned.caption)
        }

    @Test
    fun refusalsSayWhichTheyAre() =
        runBlocking {
            telegram.refuse("editMessageMedia", 400, "Bad Request: message to edit not found")
            val gone = api().editDocument(4242, 9, "a", byteArrayOf(1), "c").failure()
            assertEquals(400, gone.status)
            assertEquals("Bad Request: message to edit not found", gone.message)
            telegram.refuse("sendMessage", 403, "Forbidden: bot was blocked by the user")
            assertEquals(403, api().post(4242, "x").failure().status)
        }

    @Test
    fun tooManyRequestsWaitsAsToldAndAsksAgain() =
        runBlocking {
            telegram.refuse("sendMessage", 429, "Too Many Requests: retry after 3", retryAfter = 3)
            api().post(4242, "x").value()
            assertEquals(listOf(3_000L), waited)
            // Once only, and never for a long wait, which is left to the caller.
            telegram.refuse("sendMessage", 429, "Too Many Requests", retryAfter = 1)
            telegram.refuse("sendMessage", 429, "Too Many Requests", retryAfter = 2)
            assertEquals(2, api().post(4242, "x").failure().retryAfter)
            telegram.refuse("sendMessage", 429, "Too Many Requests", retryAfter = 600)
            assertEquals(600, api().post(4242, "x").failure().retryAfter)
            telegram.refuse("sendMessage", 429, "Too Many Requests")
            assertNull(api().post(4242, "x").failure().retryAfter)
            assertEquals(listOf(3_000L, 1_000L), waited)
        }

    @Test
    fun leftToItselfItWaitsForReal() =
        runBlocking {
            telegram.refuse("sendMessage", 429, "Too Many Requests", retryAfter = 0)
            TelegramApi(telegram.token, telegram.base).post(4242, "x").value()
            assertEquals(1, telegram.posts().size)
        }

    @Test
    fun noAnswerIsOfflineAndNonsenseIsAFailure() =
        runBlocking {
            telegram.answer("getMe", MockResponse(code = 502, body = "<html>Bad gateway</html>"))
            assertEquals(502, api().botName().failure().status)
            telegram.answer("getMe", MockResponse(body = """{"ok":true,"result":{"id":1}}"""))
            assertEquals(TELEGRAM_TROUBLE, api().botName().failure().message)
            telegram.answer("getMe", MockResponse(code = 400, body = """{"ok":false}"""))
            assertEquals(TELEGRAM_TROUBLE, api().botName().failure().message)
            telegram.down = true
            assertEquals(ApiResult.Offline, api().botName())
            assertEquals(ApiResult.Offline, api().download("x"))
        }

    @Test
    fun aFileThatCannotBeFetchedSaysSo() =
        runBlocking {
            assertEquals(400, api().download("nothing").failure().status)
            telegram.answer("getFile", MockResponse(body = """{"ok":true,"result":{"file_path":"documents/gone"}}"""))
            assertEquals(404, api().download("x").failure().status)
        }

    @Test
    fun aFileTooBigToBeALibraryIsRefused() =
        runBlocking {
            val sent = api().sendDocument(4242, "a", ByteArray(100), "").value()
            val small = TelegramApi(telegram.token, telegram.base, biggest = 99)
            assertEquals(TELEGRAM_TOO_BIG, small.download(telegram.message(sent.messageId)!!.fileId).failure().message)
        }

    @Test
    fun aTokenCannotLeadAnywhereElse() =
        runBlocking {
            assertEquals(401, api("../../other").botName().failure().status)
        }
}
