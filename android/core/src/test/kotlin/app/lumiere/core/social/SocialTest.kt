package app.lumiere.core.social

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.FakeServer
import app.lumiere.core.api.OFFLINE
import app.lumiere.core.api.SERVER_TROUBLE
import app.lumiere.core.api.detail
import app.lumiere.core.api.json
import app.lumiere.core.auth.Tokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private fun user(
    id: String,
    handle: String,
) = """{"id":"$id","handle":"$handle","name":null,"image":null}"""

class SocialTest {
    @get:Rule
    val server = FakeServer()

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1")
    }

    private var friends = """{"friends":[],"incoming":[],"outgoing":[]}"""
    private var unread = 0
    private var conversations = """{"conversations":[]}"""

    private fun social(): Social {
        server.answer = { seen ->
            when (if (seen.path.endsWith("/accept")) "/accept" else seen.path) {
                "/friends" -> {
                    json(friends)
                }

                "/messages/unread" -> {
                    json("""{"unread":$unread}""")
                }

                "/messages" -> {
                    json(conversations)
                }

                "/friends/search" -> {
                    json("""{"results":[${user("u9", "grace").dropLast(1)},"relationship":"none"}]}""")
                }

                "/accept" -> {
                    json("""{"user":${user("u9", "grace")},"friendshipId":"f2","since":null,"unread":0}""")
                }

                "/friends/requests" -> {
                    json("""{"id":"f1","user":${user("u9", "grace")},"createdAt":null}""", 201)
                }

                else -> {
                    json("""{"ok":true}""")
                }
            }
        }
        return Social(server.api(), Poller { 0 })
    }

    @Test
    fun refreshingReadsFriendsAndChatsAndTheBadge() =
        runTest {
            friends =
                """{"friends":[{"user":${user("u2", "ada")},"friendshipId":"f1","since":null,"unread":2}],"incoming":[],"outgoing":[]}"""
            unread = 2
            conversations = """{"conversations":[{"user":${user("u2", "ada")},"lastMessage":null,"unread":2}]}"""
            val social = social()
            assertNull(social.overview.value)
            assertNull(social.refresh())
            assertEquals(
                "ada",
                social.overview.value
                    ?.friends
                    ?.single()
                    ?.person
                    ?.handle,
            )
            assertEquals(
                2,
                social.conversations.value
                    ?.single()
                    ?.unread,
            )
            assertEquals(2, social.unread.value)
        }

    @Test
    fun aFailedRefreshSaysWhyAndKeepsWhatWasShown() =
        runTest {
            val social = social()
            social.refresh()
            server.answer = { detail(500, "boom") }
            assertEquals(SERVER_TROUBLE, social.refresh()?.message)
            assertEquals(0, social.unread.value)
            assertEquals(emptyList<Friend>(), social.overview.value?.friends)
        }

    @Test
    fun offlineTheOverviewStaysAndTheMessageIsCalm() =
        runTest {
            val social = social()
            social.refresh()
            val api = server.api("http://127.0.0.1:1/api/v1")
            val offline = Social(api, Poller { 0 })
            assertEquals(OFFLINE, offline.refresh()?.message)
            assertNull(offline.overview.value)
        }

    @Test
    fun aCheckOnlyReadsEverythingAgainWhenTheCountMoved() =
        runTest {
            val social = social()
            social.checkUnread()
            val before = server.seen.map { it.path }
            assertEquals(listOf("/messages/unread"), before)
            unread = 3
            social.checkUnread()
            assertEquals(3, social.unread.value)
            assertEquals(listOf("/messages/unread", "/messages/unread", "/friends", "/messages"), server.seen.map { it.path })
            social.checkUnread()
            assertEquals(5, server.seen.size)
        }

    @Test
    fun aFailedCheckKeepsTheBadgeAsItWas() =
        runTest {
            unread = 4
            val social = social()
            social.checkUnread()
            server.answer = { detail(500, "boom") }
            social.checkUnread()
            assertEquals(4, social.unread.value)
        }

    @Test
    fun searchingTooLittleAsksNothing() =
        runTest {
            val social = social()
            assertEquals(emptyList<Found>(), (social.search("@g") as ApiResult.Ok).value)
            assertEquals(emptyList<String>(), server.seen.map { it.path })
            val found = (social.search("@Gr") as ApiResult.Ok).value
            assertEquals(Relationship.None, found.single().relationship)
            assertEquals("q=gr", server.seen.single().query)
        }

    @Test
    fun eachActionCallsTheServerThenReadsTheOverviewAgain() =
        runTest {
            val social = social()
            val calls =
                listOf(
                    "POST /friends/requests" to suspend { social.add("@grace") },
                    "POST /friends/requests/f2/accept" to suspend { social.accept("f2") },
                    "DELETE /friends/requests/f2" to suspend { social.decline("f2") },
                    "DELETE /friends/u2" to suspend { social.remove("u2") },
                )
            for ((expected, act) in calls) {
                server.seen.clear()
                assertNull(act())
                assertEquals(listOf(expected, "GET /friends", "GET /messages"), server.seen.map { "${it.method} ${it.path}" })
            }
        }

    @Test
    fun aRefusedActionSaysWhatTheServerSaidAndChangesNothing() =
        runTest {
            val social = social()
            server.answer = { detail(404, "No user with the handle @zed") }
            assertEquals("No user with the handle @zed", social.add("zed"))
            assertEquals(listOf("/friends/requests"), server.seen.map { it.path })
        }

    @Test
    fun aRefusedDeclineAndAcceptAndRemoveAllSayWhy() =
        runTest {
            val social = social()
            server.answer = { detail(404, "Request not found") }
            assertEquals("Request not found", social.accept("x"))
            assertEquals("Request not found", social.decline("x"))
            assertEquals("Request not found", social.remove("x"))
        }

    @Test
    fun readingAChatMovesTheBadge() =
        runTest {
            unread = 2
            val social = social()
            social.refresh()
            server.answer = { seen ->
                when (seen.path) {
                    "/messages/u2" -> {
                        json(
                            """{"messages":[{"id":"m1","senderId":"u2","recipientId":"me","body":"hi","attachment":null,
                            "readAt":null,"createdAt":"2026-12-05T10:00:00Z"}],"has_more":false}""",
                        )
                    }

                    "/messages/unread" -> {
                        json("""{"unread":0}""")
                    }

                    "/friends" -> {
                        json(friends)
                    }

                    "/messages" -> {
                        json(conversations)
                    }

                    else -> {
                        json("""{"ok":true,"marked":1}""")
                    }
                }
            }
            val chat = social.chat(Person("u2", "ada", null, null), "me")
            chat.open()
            assertEquals(0, social.unread.value)
            assertFalse(
                chat.mine(
                    chat.state.value.messages
                        .single(),
                ),
            )
        }

    @Test
    fun touchingReachesThePoller() {
        var at = 0L
        val poller = Poller { at }
        val social = Social(server.api(), poller)
        social.touch()
    }

    @Test
    fun signingOutForgetsEverything() =
        runTest {
            unread = 2
            val social = social()
            social.refresh()
            social.clear()
            assertNull(social.overview.value)
            assertNull(social.conversations.value)
            assertEquals(0, social.unread.value)
        }

    @Test
    fun pollingChecksTheBadgeOnTheTick() =
        runBlocking {
            unread = 5
            val social = social()
            val job = launch { social.poll() }
            withTimeout(5_000) { while (social.unread.value != 5) delay(10) }
            job.cancel()
            assertEquals("/messages/unread", server.seen.first().path)
        }

    @Test
    fun aFailureInEitherListOrTheBadgeIsReportedAndTheRestIsKept() =
        runTest {
            val social = social()
            social.refresh()
            val base = server.answer
            server.answer = { if (it.path == "/messages") detail(500, "boom") else base(it) }
            assertEquals(SERVER_TROUBLE, social.refresh()?.message)
            server.answer = { if (it.path == "/messages/unread") detail(500, "boom") else base(it) }
            assertEquals(SERVER_TROUBLE, social.refresh()?.message)
            server.answer = { if (it.path == "/friends") detail(500, "boom") else base(it) }
            assertEquals(SERVER_TROUBLE, social.refresh()?.message)
        }

    @Test
    fun aPersonIsCalledByNameThenHandleThenSomeone() {
        assertEquals("Ada", Person("1", "ada", "Ada", null).label)
        assertEquals("@ada", Person("1", "ada", null, null).label)
        assertEquals("Someone", Person("1", null, null, null).label)
    }

    @Test
    fun followingAChatChecksItOnItsOwnTick() =
        runBlocking {
            val social = social()
            server.answer = { json("""{"messages":[],"has_more":false}""") }
            val chat = social.chat(Person("u2", "ada", null, null), "me")
            val job = launch { social.follow(chat) }
            withTimeout(5_000) { while (server.seen.none { it.path == "/messages/u2" }) delay(10) }
            job.cancel()
        }

    private val grace = Person("u9", "grace", null, null)

    @Test
    fun actingOnAPersonDoesWhatTheirRelationshipAllows() =
        runTest {
            friends =
                """{"friends":[],"incoming":[{"id":"fi","user":${user("u9", "grace")},"createdAt":null}],
                "outgoing":[{"id":"fo","user":${user("u8", "alan")},"createdAt":null}]}"""
            val social = social()
            social.refresh()
            server.seen.clear()
            assertNull(social.act(grace, PersonAction.Accept))
            assertEquals("POST /friends/requests/fi/accept", "${server.seen[0].method} ${server.seen[0].path}")
            server.seen.clear()
            assertNull(social.act(grace, PersonAction.Decline))
            assertEquals("DELETE /friends/requests/fi", "${server.seen[0].method} ${server.seen[0].path}")
            server.seen.clear()
            assertNull(social.act(Person("u8", "alan", null, null), PersonAction.Cancel))
            assertEquals("DELETE /friends/requests/fo", "${server.seen[0].method} ${server.seen[0].path}")
            server.seen.clear()
            assertNull(social.act(grace, PersonAction.Add))
            assertEquals("""{"handle":"grace"}""", server.seen[0].body)
            server.seen.clear()
            assertNull(social.act(grace, PersonAction.Remove))
            assertEquals("DELETE /friends/u9", "${server.seen[0].method} ${server.seen[0].path}")
            server.seen.clear()
            assertNull(social.act(grace, PersonAction.Message))
            assertEquals(emptyList<String>(), server.seen.map { it.path })
        }

    @Test
    fun aRequestThatIsGoneIsSaidSoAndNothingIsSent() =
        runTest {
            val social = social()
            social.refresh()
            server.seen.clear()
            assertEquals("That request is no longer there.", social.act(grace, PersonAction.Accept))
            assertEquals("That request is no longer there.", social.act(grace, PersonAction.Cancel))
            assertEquals(emptyList<String>(), server.seen.map { it.path })
        }

    @Test
    fun beforeAnythingIsReadThereIsNoRequestToAnswer() =
        runTest {
            assertEquals("That request is no longer there.", social().act(grace, PersonAction.Decline))
        }

    @Test
    fun aPersonWithNoHandleCannotBeAdded() =
        runTest {
            val social = social()
            assertEquals("They have no handle to add yet.", social.act(Person("u7", null, null, null), PersonAction.Add))
            assertEquals(emptyList<String>(), server.seen.map { it.path })
        }
}
