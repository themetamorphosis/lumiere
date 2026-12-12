package app.lumiere.core.social

import app.lumiere.core.api.FakeServer
import app.lumiere.core.api.Seen
import app.lumiere.core.api.detail
import app.lumiere.core.api.json
import app.lumiere.core.auth.Tokens
import app.lumiere.core.model.MediaType
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private fun message(
    id: String,
    from: String,
    body: String?,
    at: String,
    read: String? = null,
) = """{"id":"$id","senderId":"$from","recipientId":"${if (from == "me") "u2" else "me"}","body":${body?.let { "\"$it\"" }},
    "attachment":null,"readAt":${read?.let { "\"$it\"" }},"createdAt":"$at"}"""

private fun page(
    vararg messages: String,
    more: Boolean = false,
) = json("""{"messages":[${messages.joinToString()}],"has_more":$more}""")

class ChatTest {
    @get:Rule
    val server = FakeServer()

    private val ada = Person("u2", "ada", "Ada", null)
    private var readAt = 0
    private var cleared = 0

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1", server.address)
    }

    private fun chat(answer: (Seen) -> MockResponse): Chat {
        server.answer = { seen ->
            if (seen.path == "/messages/u2/read") {
                readAt++
                json("""{"ok":true,"marked":1}""")
            } else {
                answer(seen)
            }
        }
        return Chat(server.api(), ada, "me", { 5_000 }) { cleared++ }
    }

    @Test
    fun openingReadsTheLatestPageOldestFirstAndMarksTheirMessagesRead() =
        runTest {
            val chat =
                chat {
                    page(
                        message("m1", "me", "hi", "2026-12-05T10:00:00Z"),
                        message("m2", "u2", "hello", "2026-12-05T10:01:00Z"),
                        more = true,
                    )
                }
            chat.open()
            val state = chat.state.value
            assertEquals(listOf("m1", "m2"), state.messages.map { it.id })
            assertTrue(state.hasMore)
            assertNull(state.problem)
            assertEquals(1, readAt)
            assertEquals(5_000L, state.messages[1].readAt)
            assertNull(state.messages[0].readAt)
            assertEquals(1, cleared)
        }

    @Test
    fun nothingNewFromThemMeansNothingToMark() =
        runTest {
            val chat = chat { page(message("m1", "me", "hi", "2026-12-05T10:00:00Z")) }
            chat.open()
            assertEquals(0, readAt)
            assertEquals(0, cleared)
            assertFalse(chat.state.value.hasMore)
        }

    @Test
    fun aMessageAlreadyReadIsNotMarkedAgain() =
        runTest {
            val chat = chat { page(message("m1", "u2", "hi", "2026-12-05T10:00:00Z", read = "2026-12-05T10:05:00Z")) }
            chat.open()
            assertEquals(0, readAt)
        }

    @Test
    fun aFailedMarkLeavesThemUnreadToTryAgain() =
        runTest {
            val chat =
                chat { seen ->
                    if (seen.path == "/messages/u2") page(message("m1", "u2", "hi", "2026-12-05T10:00:00Z")) else detail(500, "boom")
                }
            server.answer = { seen ->
                if (seen.path == "/messages/u2") page(message("m1", "u2", "hi", "2026-12-05T10:00:00Z")) else detail(500, "boom")
            }
            chat.open()
            assertNull(
                chat.state.value.messages
                    .single()
                    .readAt,
            )
            assertEquals(0, cleared)
        }

    @Test
    fun aStrangerIsA404WithNoMessagesAndNothingElseIsAsked() =
        runTest {
            val chat = chat { detail(404, "Conversation not found") }
            chat.open()
            assertEquals("Conversation not found", chat.state.value.problem)
            assertTrue(
                chat.state.value.messages
                    .isEmpty(),
            )
            assertEquals(listOf("/messages/u2"), server.seen.map { it.path })
        }

    @Test
    fun pollingAsksOnlyForWhatCameAfterTheNewestMessage() =
        runTest {
            val chat =
                chat { seen ->
                    if (seen.query == "since=m1") {
                        page(message("m2", "u2", "new", "2026-12-05T10:01:00Z"))
                    } else {
                        page(message("m1", "me", "hi", "2026-12-05T10:00:00Z"))
                    }
                }
            chat.open()
            chat.check()
            assertEquals(
                listOf("m1", "m2"),
                chat.state.value.messages
                    .map { it.id },
            )
            assertEquals("since=m1", server.seen.first { it.path == "/messages/u2" && it.query != null }.query)
            assertEquals(1, readAt)
        }

    @Test
    fun pollingBeforeAnythingIsLoadedLoadsTheLatestPage() =
        runTest {
            val chat = chat { page(message("m1", "me", "hi", "2026-12-05T10:00:00Z")) }
            chat.check()
            assertEquals(
                listOf("m1"),
                chat.state.value.messages
                    .map { it.id },
            )
            assertNull(server.seen.first().query)
        }

    @Test
    fun aFailedPollKeepsTheMessagesAndSaysWhy() =
        runTest {
            val chat = chat { page(message("m1", "me", "hi", "2026-12-05T10:00:00Z")) }
            chat.open()
            server.answer = { detail(500, "boom") }
            chat.check()
            assertEquals(1, chat.state.value.messages.size)
            assertTrue(chat.state.value.problem != null)
        }

    @Test
    fun scrollingBackAsksForThePageBeforeTheOldestAndStopsAtTheStart() =
        runTest {
            val chat =
                chat { seen ->
                    if (seen.query == "before=m2") {
                        page(message("m1", "me", "old", "2026-12-05T09:00:00Z"))
                    } else {
                        page(message("m2", "me", "hi", "2026-12-05T10:00:00Z"), more = true)
                    }
                }
            chat.open()
            chat.older()
            assertEquals(
                listOf("m1", "m2"),
                chat.state.value.messages
                    .map { it.id },
            )
            assertFalse(chat.state.value.hasMore)
            chat.older()
            assertEquals(2, server.seen.count { it.path == "/messages/u2" })
        }

    @Test
    fun scrollingBackWithNothingLoadedAsksNothing() =
        runTest {
            val chat = chat { page(more = true) }
            chat.open()
            chat.older()
            assertEquals(1, server.seen.count { it.path == "/messages/u2" })
        }

    @Test
    fun aFailedPageBackSaysWhy() =
        runTest {
            val chat = chat { page(message("m2", "me", "hi", "2026-12-05T10:00:00Z"), more = true) }
            chat.open()
            server.answer = { detail(500, "boom") }
            chat.older()
            assertTrue(chat.state.value.problem != null)
            assertEquals(1, chat.state.value.messages.size)
        }

    @Test
    fun sendingAddsTheMessageAtTheEndAndSaysNothing() =
        runTest {
            val chat =
                chat { seen ->
                    if (seen.method == "POST") {
                        json(message("m9", "me", "later", "2026-12-05T11:00:00Z"), 201)
                    } else {
                        page(message("m1", "u2", "hi", "2026-12-05T10:00:00Z"))
                    }
                }
            chat.open()
            assertNull(chat.send("later", null))
            assertEquals(
                listOf("m1", "m9"),
                chat.state.value.messages
                    .map { it.id },
            )
        }

    @Test
    fun aTitleCanGoAlone() =
        runTest {
            val chat = chat { json(message("m9", "me", null, "2026-12-05T11:00:00Z"), 201) }
            assertNull(chat.send("", Attachment("Dune", MediaType.MOVIE, 2021, null)))
            assertTrue(
                server.seen
                    .single()
                    .body
                    .contains("\"title\":\"Dune\""),
            )
        }

    @Test
    fun anEmptyMessageIsNotSent() =
        runTest {
            val chat = chat { json("{}") }
            assertEquals("Write something or pick a title.", chat.send("   ", null))
            assertTrue(server.seen.isEmpty())
        }

    @Test
    fun aTooLongMessageIsNotSent() =
        runTest {
            val chat = chat { json("{}") }
            assertEquals("A message can be at most 2000 characters.", chat.send("a".repeat(2001), null))
            assertTrue(server.seen.isEmpty())
        }

    @Test
    fun aRefusedSendSaysWhyAndAddsNothing() =
        runTest {
            val chat = chat { detail(404, "Conversation not found") }
            assertEquals("Conversation not found", chat.send("hi", null))
            assertTrue(
                chat.state.value.messages
                    .isEmpty(),
            )
        }
}
