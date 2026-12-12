package app.lumiere.core.api

import app.lumiere.core.assistant.AssistantEvent
import app.lumiere.core.assistant.ToolCard
import app.lumiere.core.auth.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

/** An answer streamed as Server-Sent Events. */
fun sse(vararg data: String): MockResponse =
    MockResponse
        .Builder()
        .addHeader("Content-Type", "text/event-stream")
        .body(data.joinToString("") { "data: $it\n\n" })
        .build()

class AssistantApiTest {
    @get:Rule
    val server = FakeServer()

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1", server.address)
    }

    @Test
    fun theServerSaysWhetherItHasAnAssistant() =
        runTest {
            server.answer = { json("""{"enabled":true}""") }
            assertEquals(true, server.api().assistantEnabled().value())
            server.answer = { json("""{"enabled":false}""") }
            assertEquals(false, server.api().assistantEnabled().value())
            server.answer = { json("""{}""") }
            assertEquals(false, server.api().assistantEnabled().value())
            assertEquals("/ai/status", server.seen.first().path)
        }

    @Test
    fun theConversationGoesUpAndTheEventsComeBackInOrder() =
        runTest {
            server.answer = {
                sse(
                    """{"type":"text","text":"Hi"}""",
                    "not an event",
                    """{"type":"tool","id":"c","name":"getUserLibrary","arguments":{},"result":{"library":[]}}""",
                    """{"type":"done"}""",
                )
            }
            val events = mutableListOf<AssistantEvent>()
            val sent = listOf(Said(true, "hello"), Said(false, "hi"), Said(true, "what next?"))
            assertEquals(Unit, server.api().chat(sent) { events += it }.value())
            assertEquals(
                listOf(AssistantEvent.Text("Hi"), AssistantEvent.ToolRan("c", ToolCard.Library(0, null)), AssistantEvent.Done),
                events,
            )
            val seen = server.seen.single()
            assertEquals("POST", seen.method)
            assertEquals("/ai/chat", seen.path)
            assertEquals("a1", seen.bearer)
            assertTrue(seen.contentType!!.startsWith("application/json"))
            assertEquals(
                """{"messages":[{"role":"user","content":"hello"},{"role":"assistant","content":"hi"},{"role":"user","content":"what next?"}]}""",
                seen.body,
            )
        }

    @Test
    fun anExpiredTokenIsRenewedOnce() =
        runTest {
            server.answer = { seen ->
                when {
                    seen.path == "/auth/refresh" -> json("""{"access_token":"a2","refresh_token":"r2"}""")
                    seen.bearer == "a2" -> sse("""{"type":"done"}""")
                    else -> detail(401, "Expired")
                }
            }
            val events = mutableListOf<AssistantEvent>()
            server.api().chat(listOf(Said(true, "x"))) { events += it }.value()
            assertEquals(listOf<AssistantEvent>(AssistantEvent.Done), events)
            assertEquals(Tokens("a2", "r2", server.address), server.tokens.held)
        }

    @Test
    fun theServersRefusalsAreShownInItsWords() =
        runTest {
            server.answer = { detail(503, "AI assistant is unavailable") }
            assertEquals(
                "AI assistant is unavailable",
                server
                    .api()
                    .chat(listOf(Said(true, "x"))) {}
                    .failure()
                    .message,
            )
            server.answer =
                {
                    MockResponse
                        .Builder()
                        .code(
                            429,
                        ).addHeader("Retry-After", "42")
                        .body("""{"detail":"Too many requests. Try again in a minute."}""")
                        .build()
                }
            val limited = server.api().chat(listOf(Said(true, "x"))) {}.failure()
            assertEquals(42, limited.retryAfter)
            assertEquals("Too many requests. Try again in a minute.", limited.message)
            server.answer = { detail(422, "bad") }
            assertEquals(
                422,
                server
                    .api()
                    .chat(listOf(Said(true, "x"))) {}
                    .failure()
                    .status,
            )
        }

    @Test
    fun aSuspendedAccountOrAnEndedSessionLeavesTheApp() =
        runTest {
            server.answer = { detail(403, "This account has been suspended.") }
            assertEquals(ApiResult.SignedOut("This account has been suspended."), server.api().chat(listOf(Said(true, "x"))) {})
            server.tokens.held = null
            assertEquals(ApiResult.SignedOut(SESSION_ENDED), server.api().chat(listOf(Said(true, "x"))) {})
        }

    @Test
    fun withoutAServerOrAConnectionItIsSaidSo() =
        runTest {
            assertEquals(
                NO_SERVER,
                server
                    .api("")
                    .chat(listOf(Said(true, "x"))) {}
                    .failure()
                    .message,
            )
            assertEquals(
                ApiResult.Offline,
                withContext(Dispatchers.IO) { server.deadApi().chat(listOf(Said(true, "x"))) {} },
            )
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { MockResponse.Builder().headersDelay(2, TimeUnit.SECONDS).build() }
            assertEquals(ApiResult.Offline, withContext(Dispatchers.IO) { server.api().chat(listOf(Said(true, "x"))) {} })
        }

    @Test
    fun aStreamThatStopsPartWayKeepsWhatArrived() =
        runTest {
            val first = """{"type":"text","text":"Half"}"""
            server.answer = {
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/event-stream")
                    .body("data: $first\n\ndata: ${"x".repeat(400)}\n\n")
                    .throttleBody("data: $first\n\n".length.toLong() + 2, 5, TimeUnit.SECONDS)
                    .build()
            }
            val events = mutableListOf<AssistantEvent>()
            val result = withContext(Dispatchers.IO) { server.api().chat(listOf(Said(true, "x"))) { events += it } }
            assertEquals(Unit, result.value())
            assertEquals(listOf<AssistantEvent>(AssistantEvent.Text("Half")), events)
        }
}
