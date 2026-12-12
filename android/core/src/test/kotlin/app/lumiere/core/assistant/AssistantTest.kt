package app.lumiere.core.assistant

import app.lumiere.core.api.FakeServer
import app.lumiere.core.api.SESSION_ENDED
import app.lumiere.core.api.detail
import app.lumiere.core.api.json
import app.lumiere.core.api.sse
import app.lumiere.core.auth.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private fun text(piece: String) = """{"type":"text","text":"$piece"}"""

private const val DONE = """{"type":"done"}"""

class AssistantTest {
    @get:Rule
    val server = FakeServer()

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1", server.address)
    }

    private fun assistant() = Assistant(server.api())

    // The conversation the server was sent last, as "role: text".
    private fun lastSent(): List<String> =
        Json
            .parseToJsonElement(server.to("/ai/chat").last().body)
            .jsonObject
            .getValue("messages")
            .jsonArray
            .map {
                (it as JsonObject).let { m ->
                    "${m.getValue("role").jsonPrimitive.content}: ${m.getValue("content").jsonPrimitive.content}"
                }
            }

    @Test
    fun anAnswerStreamsIntoTheConversationWithItsToolCards() =
        runTest {
            server.answer = {
                sse(
                    """{"type":"tool","id":"c1","name":"searchMedia","arguments":{"query":"dune"},"result":{"results":[{"title":"Dune","mediaType":"movie"}]}}""",
                    text("Try "),
                    text("Dune."),
                    DONE,
                )
            }
            val assistant = assistant()
            assertNull(assistant.ask("  something with sand  "))
            val state = assistant.state.value
            assertFalse(state.busy)
            assertNull(state.failure)
            assertEquals(listOf("something with sand", "Try Dune."), state.turns.map { it.text })
            assertEquals(listOf(true, false), state.turns.map { it.mine })
            assertEquals(
                "Dune",
                (
                    state.turns
                        .last()
                        .cards
                        .single() as ToolCard.Search
                ).titles
                    .single()
                    .title,
            )
            assertEquals(listOf("user: something with sand"), lastSent())
        }

    @Test
    fun aQuestionTheServerWouldRefuseIsNotSent() =
        runTest {
            val assistant = assistant()
            assertEquals("Write a question first.", assistant.ask("   "))
            assertEquals("A question can be at most 4000 characters.", assistant.ask("x".repeat(4001)))
            assertTrue(server.seen.isEmpty())
            assertTrue(
                assistant.state.value.turns
                    .isEmpty(),
            )
            server.answer = { sse(text("ok"), DONE) }
            assertNull(assistant.ask("é".repeat(4000)))
        }

    @Test
    fun aSecondQuestionWaitsForTheAnswerBeingWritten() =
        runTest {
            server.answer = { sse(text("slow"), DONE).newBuilder().headersDelay(150, TimeUnit.MILLISECONDS).build() }
            val assistant = assistant()
            withContext(Dispatchers.IO) {
                coroutineScope {
                    val first = async { assistant.ask("one") }
                    while (!assistant.state.value.busy) Thread.sleep(2)
                    assertEquals("Wait for the answer first.", assistant.ask("two"))
                    assertNull(first.await())
                }
            }
            assertEquals(
                listOf("one", "slow"),
                assistant.state.value.turns
                    .map { it.text },
            )
        }

    @Test
    fun anErrorFromTheServerStopsTheAnswerAndRetryAsksAgain() =
        runTest {
            var calls = 0
            server.answer = {
                if (calls++ == 0) {
                    sse(text("Half an ans"), """{"type":"error","message":"The AI provider returned 502."}""")
                } else {
                    sse(text("Whole answer."), DONE)
                }
            }
            val assistant = assistant()
            assistant.ask("hello")
            assertEquals("The AI provider returned 502.", assistant.state.value.failure)
            assertEquals(
                "Half an ans",
                assistant.state.value.turns
                    .last()
                    .text,
            )

            assistant.retry()
            val state = assistant.state.value
            assertNull(state.failure)
            assertEquals(listOf("hello", "Whole answer."), state.turns.map { it.text })
            assertEquals(listOf("user: hello"), lastSent())
        }

    @Test
    fun aStreamCutShortIsFailedNotFinished() =
        runTest {
            server.answer = { sse(text("Half")) }
            val assistant = assistant()
            assistant.ask("hello")
            assertEquals("The answer was cut off.", assistant.state.value.failure)
            assertEquals(
                "Half",
                assistant.state.value.turns
                    .last()
                    .text,
            )
        }

    @Test
    fun aRefusalIsShownAndRetryDropsTheEmptyAnswer() =
        runTest {
            server.answer = { detail(429, "Too many requests. Try again in a minute.") }
            val assistant = assistant()
            assistant.ask("hello")
            assertEquals("Too many requests. Try again in a minute.", assistant.state.value.failure)
            server.answer = { sse(text("Now."), DONE) }
            assistant.retry()
            assertEquals(
                listOf("hello", "Now."),
                assistant.state.value.turns
                    .map { it.text },
            )
        }

    @Test
    fun retryDoesNothingUnlessAnAnswerFailed() =
        runTest {
            server.answer = { sse(text("ok"), DONE) }
            val assistant = assistant()
            assistant.retry()
            assertTrue(server.seen.isEmpty())
            assistant.ask("hi")
            assistant.retry()
            assertEquals(1, server.to("/ai/chat").size)
        }

    @Test
    fun retryWaitsWhileAnAnswerIsBeingWritten() =
        runTest {
            server.answer = { sse(text("x")).newBuilder().headersDelay(150, TimeUnit.MILLISECONDS).build() }
            val assistant = assistant()
            withContext(Dispatchers.IO) {
                coroutineScope {
                    val first = async { assistant.ask("one") }
                    while (!assistant.state.value.busy) Thread.sleep(2)
                    assistant.retry()
                    first.await()
                }
            }
            assertEquals(1, server.to("/ai/chat").size)
        }

    @Test
    fun onlyWhatTheServerTakesIsSent() =
        runTest {
            server.answer = { sse(text("a".repeat(5000)), DONE) }
            val assistant = assistant()
            assistant.ask("first")
            server.answer = { sse("""{"type":"tool","id":"c","name":"getUserLibrary","result":{"library":[]}}""", DONE) }
            assistant.ask("second")
            // The long answer is cut to 4000 characters.
            assertEquals(listOf("user: first", "assistant: ${"a".repeat(4000)}", "user: second"), lastSent())
            server.answer = { sse(text("ok"), DONE) }
            // An answer that was only a tool is not sent: it has nothing to say.
            assistant.ask("third")
            assertEquals(listOf("user: first", "assistant: ${"a".repeat(4000)}", "user: second", "user: third"), lastSent())
        }

    @Test
    fun aLongConversationSendsItsLatestTwentyTurnsStartingWithAQuestion() =
        runTest {
            server.answer = { sse(text("ok"), DONE) }
            val assistant = assistant()
            repeat(11) { assistant.ask("q$it") }
            val sent = lastSent()
            assertEquals(19, sent.size)
            assertEquals("user: q1", sent.first())
            assertEquals("user: q10", sent.last())
        }

    @Test
    fun clearingStartsOverButRemembersTheServerHasAnAssistant() =
        runTest {
            server.answer = { json("""{"enabled":true}""") }
            val assistant = assistant()
            assertNull(assistant.state.value.enabled)
            assistant.check()
            assertEquals(true, assistant.state.value.enabled)
            server.answer = { sse(text("ok"), DONE) }
            assistant.ask("hi")
            assistant.clear()
            assertEquals(AssistantState(enabled = true, chat = 1), assistant.state.value)
        }

    @Test
    fun aServerThatCannotBeAskedLeavesTheQuestionOpen() =
        runTest {
            server.answer = { MockResponse(code = 500, body = "") }
            val assistant = assistant()
            assistant.check()
            assertNull(assistant.state.value.enabled)
        }

    @Test
    fun anEndedSessionIsReportedAsTheFailure() =
        runTest {
            server.tokens.held = null
            val assistant = assistant()
            assistant.ask("hi")
            assertEquals(SESSION_ENDED, assistant.state.value.failure)
        }

    // Answers with [reply] only once [release] is called, so a test can act while an answer is under way.
    private inner class Waiting(
        reply: List<String>,
    ) {
        private val arrived = CountDownLatch(1)
        private val go = CountDownLatch(1)

        init {
            server.answer = {
                arrived.countDown()
                go.await(10, TimeUnit.SECONDS)
                sse(*reply.toTypedArray())
            }
        }

        suspend fun reached() = withContext(Dispatchers.IO) { assertTrue(arrived.await(10, TimeUnit.SECONDS)) }

        fun release() = go.countDown()
    }

    @Test
    fun startingANewChatDuringAnAnswerDropsTheRestOfThatAnswer() =
        runTest {
            val assistant = assistant()
            val waiting = Waiting(listOf(text("Try Dune."), DONE))
            val asking = async(Dispatchers.IO) { assistant.ask("something with sand") }
            waiting.reached()
            assistant.clear()
            waiting.release()
            assertNull(asking.await())
            // The new chat is empty and free, not written into by the old answer.
            val state = assistant.state.value
            assertEquals(emptyList<Turn>(), state.turns)
            assertFalse(state.busy)
            assertNull(state.failure)
            server.answer = { sse(text("Fresh."), DONE) }
            assertNull(assistant.ask("again"))
            assertEquals(
                listOf("again", "Fresh."),
                assistant.state.value.turns
                    .map { it.text },
            )
        }

    @Test
    fun leavingDuringAnAnswerDoesNotLeaveTheAssistantBusy() =
        runTest {
            val assistant = assistant()
            val waiting = Waiting(listOf(text("Try "), DONE))
            val asking = launch(Dispatchers.IO) { assistant.ask("something with sand") }
            waiting.reached()
            asking.cancel()
            waiting.release()
            asking.join()
            val state = assistant.state.value
            assertFalse(state.busy)
            assertEquals("The answer was cut off.", state.failure)
            // So it can be asked again, or retried.
            server.answer = { sse(text("Dune."), DONE) }
            assistant.retry()
            assertEquals(
                listOf("something with sand", "Dune."),
                assistant.state.value.turns
                    .map { it.text },
            )
        }
}
