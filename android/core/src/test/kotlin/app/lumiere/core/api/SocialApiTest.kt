package app.lumiere.core.api

import app.lumiere.core.auth.Tokens
import app.lumiere.core.model.MediaType
import app.lumiere.core.social.Attachment
import app.lumiere.core.social.Person
import app.lumiere.core.social.Relationship
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private fun user(
    id: String,
    handle: String?,
    name: String? = null,
) = """{"id":"$id","handle":${handle?.let { "\"$it\"" }},"name":${name?.let { "\"$it\"" }},"image":null}"""

private fun message(
    id: String,
    from: String,
    to: String,
    body: String?,
    at: String,
    attachment: String = "null",
    read: String? = null,
) = """{"id":"$id","senderId":"$from","recipientId":"$to","body":${body?.let { "\"$it\"" }},"attachment":$attachment,
    "readAt":${read?.let { "\"$it\"" }},"createdAt":"$at"}"""

class SocialApiTest {
    @get:Rule
    val server = FakeServer()

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1", server.address)
    }

    @Test
    fun theOverviewSortsFriendsAndBothKindsOfRequest() =
        runTest {
            server.answer = {
                json(
                    """{"friends":[{"user":${user("u2", "grace", "Grace")},"friendshipId":"f1","since":"2026-12-01T10:00:00Z","unread":2}],
                    "incoming":[{"id":"f2","user":${user("u3", "alan")},"createdAt":"2026-12-02T10:00:00.5Z"}],
                    "outgoing":[{"id":"f3","user":${user("u4", null)},"createdAt":null}]}""",
                )
            }
            val overview = server.api().friends().value()
            val grace = overview.friends.single()
            assertEquals(Person("u2", "grace", "Grace", null), grace.person)
            assertEquals(2, grace.unread)
            assertEquals("f1", grace.friendshipId)
            assertEquals(1_796_119_200_000, grace.since)
            assertEquals("f2", overview.incoming.single().id)
            assertEquals(1_796_205_600_500, overview.incoming.single().createdAt)
            assertNull(overview.outgoing.single().createdAt)
            assertEquals("GET", server.seen.single().method)
            assertEquals("/friends", server.seen.single().path)
        }

    @Test
    fun searchingGivesEachPersonTheirRelationshipToYou() =
        runTest {
            val states = listOf("none", "friends", "incoming", "outgoing", "self")
            server.answer = {
                json(
                    """{"results":[${states.mapIndexed {
                        i,
                        s,
                        ->
                        user("u$i", "h$i").dropLast(1) + ""","relationship":"$s"}"""
                    }.joinToString()}]}""",
                )
            }
            val found = server.api().searchPeople("@gr").value()
            assertEquals(
                listOf(Relationship.None, Relationship.Friends, Relationship.Incoming, Relationship.Outgoing, Relationship.Self),
                found.map { it.relationship },
            )
            assertEquals("/friends/search", server.seen.single().path)
            assertEquals("q=%40gr", server.seen.single().query)
        }

    @Test
    fun anUnknownRelationshipIsAMalformedAnswer() =
        runTest {
            server.answer = { json("""{"results":[${user("u1", "x").dropLast(1)},"relationship":"blocked"}]}""") }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .searchPeople("xx")
                    .failure()
                    .message,
            )
        }

    @Test
    fun sendingARequestNamesTheHandleAndAnswersWithTheRequest() =
        runTest {
            server.answer = { json("""{"id":"f9","user":${user("u5", "ada")},"createdAt":"2026-12-03T10:00:00Z"}""", 201) }
            val sent = server.api().sendRequest("@Ada ").value()
            assertEquals("f9", sent.id)
            assertEquals("""{"handle":"ada"}""", server.seen.single().body)
            assertEquals("/friends/requests", server.seen.single().path)
        }

    @Test
    fun aStrangerIsAlwaysA404AndTheServersWordsAreShown() =
        runTest {
            server.answer = { detail(404, "No user with the handle @nobody") }
            val failure = server.api().sendRequest("nobody").failure()
            assertEquals(404, failure.status)
            assertEquals("No user with the handle @nobody", failure.message)
        }

    @Test
    fun acceptingGivesTheNewFriend() =
        runTest {
            server.answer = { json("""{"user":${user("u3", "alan")},"friendshipId":"f2","since":"2026-12-04T10:00:00Z","unread":0}""") }
            val friend = server.api().accept("f2").value()
            assertEquals("alan", friend.person.handle)
            assertEquals("POST", server.seen.single().method)
            assertEquals("/friends/requests/f2/accept", server.seen.single().path)
        }

    @Test
    fun decliningCancellingAndRemovingAreDeletes() =
        runTest {
            server.answer = { json("""{"ok":true}""") }
            val api = server.api()
            api.decline("f2").value()
            api.removeFriend("u2").value()
            assertEquals(listOf("DELETE /friends/requests/f2", "DELETE /friends/u2"), server.seen.map { "${it.method} ${it.path}" })
        }

    @Test
    fun conversationsCarryTheLastMessageAndWhatIsUnread() =
        runTest {
            val photo = """{"title":"Heat","mediaType":"movie","year":1995,"coverUrl":"https://image.tmdb.org/h.jpg"}"""
            server.answer = {
                json(
                    """{"conversations":[
                    {"user":${user(
                        "u2",
                        "grace",
                    )},"lastMessage":${message("m1", "u2", "me", null, "2026-12-05T10:00:00Z", photo)},"unread":1},
                    {"user":${user("u3", "alan")},"lastMessage":null,"unread":0}]}""",
                )
            }
            val list = server.api().conversations().value()
            val last = checkNotNull(list[0].last)
            assertEquals(Attachment("Heat", MediaType.MOVIE, 1995, "https://image.tmdb.org/h.jpg"), last.attachment)
            assertNull(last.body)
            assertEquals(1, list[0].unread)
            assertNull(list[1].last)
        }

    @Test
    fun aThreadIsReadOldestFirstWithAPageBackAndAPollForNew() =
        runTest {
            server.answer = {
                json(
                    """{"messages":[${message("m1", "me", "u2", "hi", "2026-12-05T10:00:00Z")},
                    ${message("m2", "u2", "me", "hello", "2026-12-05T10:01:00Z", read = "2026-12-05T10:02:00Z")}],"has_more":true}""",
                )
            }
            val api = server.api()
            val page = api.thread("u2").value()
            assertTrue(page.hasMore)
            assertEquals(listOf("m1", "m2"), page.messages.map { it.id })
            assertEquals(1_796_464_920_000, page.messages[1].readAt)
            assertNull(page.messages[0].readAt)
            api.thread("u2", before = "m1")
            api.thread("u2", since = "m2")
            assertEquals(listOf(null, "before=m1", "since=m2"), server.seen.map { it.query })
        }

    @Test
    fun sendingAMessageCanCarryATitle() =
        runTest {
            server.answer = { json(message("m3", "me", "u2", "watch this", "2026-12-05T10:03:00Z"), 201) }
            val sent = server.api().send("u2", "watch this", Attachment("Dune", MediaType.MOVIE, null, null)).value()
            assertEquals("m3", sent.id)
            val body = server.seen.single().body
            assertTrue(body.contains(""""body":"watch this""""))
            assertTrue(body.contains(""""attachment":{"title":"Dune","mediaType":"movie","year":null,"coverUrl":null}"""))
        }

    @Test
    fun aTitleAloneNeedsNoText() =
        runTest {
            server.answer = { json(message("m4", "me", "u2", null, "2026-12-05T10:03:00Z"), 201) }
            server.api().send("u2", "  ", Attachment("Dune", MediaType.MOVIE, 2021, "u")).value()
            assertTrue(
                server.seen
                    .single()
                    .body
                    .contains(""""body":null"""),
            )
        }

    @Test
    fun readingAThreadIsMarkedAndTheBadgeIsCounted() =
        runTest {
            server.answer =
                { seen -> if (seen.path == "/messages/unread") json("""{"unread":7}""") else json("""{"ok":true,"marked":2}""") }
            val api = server.api()
            assertEquals(2, api.markRead("u2").value())
            assertEquals(7, api.unread().value())
            assertEquals(listOf("POST /messages/u2/read", "GET /messages/unread"), server.seen.map { "${it.method} ${it.path}" })
        }

    @Test
    fun aPlainMessageHasNoAttachmentField() =
        runTest {
            server.answer = { json(message("m5", "me", "u2", "hi", "2026-12-05T10:03:00Z"), 201) }
            server.api().send("u2", " hi ").value()
            assertEquals("""{"body":"hi"}""", server.seen.single().body)
        }
}
