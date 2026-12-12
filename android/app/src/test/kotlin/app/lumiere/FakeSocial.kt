package app.lumiere

import mockwebserver3.MockResponse
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.Collections

/**
 * The friends and chats of [FakeLumiere]'s account (id "u1"), kept in memory, with the server's rules: a stranger's
 * thread is a 404, a request each way makes friends, and only what they sent you counts as unread.
 */
class FakeSocial {
    /** The address of the request being answered; set by [FakeLumiere]. */
    var url: HttpUrl? = null

    private class Person(
        val id: String,
        val handle: String,
        val name: String?,
    ) {
        var relation = "none"
        var request = ""
    }

    private val people =
        listOf(
            Person("u2", "grace", "Grace Hopper"),
            Person("u3", "alan", null),
            Person("u4", "mary", "Mary"),
            Person("u5", "unnamed", null),
        )

    /** How many messages a page of a thread holds. */
    var pageSize = 50

    private val messages: MutableList<JSONObject> = Collections.synchronizedList(mutableListOf())
    private var next = 1
    private var clock = Instant.parse("2026-06-02T10:00:00Z")

    /** Makes [handle] a friend, as if accepted on their phone. */
    fun befriend(handle: String) = person(handle).run { relation = "friends" }

    /** [handle] has asked to be your friend. */
    fun asks(handle: String) =
        person(handle).run {
            relation = "incoming"
            request = "r${next++}"
        }

    /** [handle] has accepted a request you sent. */
    fun accepts(handle: String) = person(handle).run { relation = "friends" }

    /** The state of [handle] towards you: none, friends, incoming or outgoing. */
    fun stateOf(handle: String) = person(handle).relation

    /** A friend writes to you; give [title] to send a title too. */
    fun says(
        handle: String,
        body: String?,
        title: String? = null,
    ) = put(person(handle).id, "u1", body, title)

    /** What you have sent to [handle], in order. */
    fun sentTo(handle: String): List<JSONObject> = messages.filter { it.getString("recipientId") == person(handle).id }

    private fun person(handle: String) = people.first { it.handle == handle }

    private fun byId(id: String) = people.firstOrNull { it.id == id }

    /** The reply to a request for a social path, or null if it is not one. */
    fun answer(
        method: String,
        path: String,
        body: String,
    ): MockResponse? {
        val parts = path.trim('/').split('/')
        return when {
            path == "/friends" -> overview()
            path == "/friends/search" -> search(url?.queryParameter("q").orEmpty())
            path == "/friends/requests" -> ask(JSONObject(body).getString("handle"))
            parts[0] == "friends" && parts.getOrNull(1) == "requests" && parts.getOrNull(3) == "accept" -> accept(parts[2])
            parts[0] == "friends" && parts.getOrNull(1) == "requests" -> decline(parts[2])
            parts[0] == "friends" && parts.size == 2 -> unfriend(parts[1])
            path == "/messages/unread" -> reply(JSONObject().put("unread", unread()))
            path == "/messages" -> conversations()
            parts[0] == "messages" && method == "GET" -> thread(parts[1])
            parts[0] == "messages" && parts.getOrNull(2) == "read" -> read(parts[1])
            parts[0] == "messages" -> send(parts[1], JSONObject(body))
            else -> null
        }
    }

    private fun userJson(p: Person) =
        JSONObject()
            .put("id", p.id)
            .put("handle", p.handle)
            .put("name", p.name ?: JSONObject.NULL)
            .put("image", if (p.handle == "grace") "/uploads/avatars/u2.png" else JSONObject.NULL)

    private fun unreadFrom(p: Person) = messages.count { it.getString("senderId") == p.id && it.isNull("readAt") }

    private fun unread() = people.sumOf(::unreadFrom)

    private fun overview(): MockResponse {
        val friends = people.filter { it.relation == "friends" }.sortedByDescending(::unreadFrom)
        return reply(
            JSONObject()
                .put(
                    "friends",
                    JSONArray(
                        friends.map {
                            JSONObject()
                                .put("user", userJson(it))
                                .put("friendshipId", "f-${it.id}")
                                .put("since", "2026-06-01T10:00:00Z")
                                .put("unread", unreadFrom(it))
                        },
                    ),
                ).put("incoming", requests("incoming"))
                .put("outgoing", requests("outgoing")),
        )
    }

    private fun requests(kind: String) =
        JSONArray(
            people.filter { it.relation == kind }.map {
                JSONObject().put("id", it.request).put("user", userJson(it)).put("createdAt", "2026-06-01T10:00:00Z")
            },
        )

    private fun search(q: String): MockResponse {
        if (q.length < 2) return validation()
        val hits = people.filter { it.handle.startsWith(q.trimStart('@').lowercase()) }
        return reply(JSONObject().put("results", JSONArray(hits.map { userJson(it).put("relationship", it.relation) })))
    }

    private fun validation() = FakeLumiere.detail(422, "String should have between 2 and 31 characters")

    private fun ask(handle: String): MockResponse {
        val p = people.firstOrNull { it.handle == handle } ?: return FakeLumiere.detail(404, "No user with the handle @$handle")
        when (p.relation) {
            "friends" -> {
                return FakeLumiere.detail(409, "You and @$handle are already friends")
            }

            "outgoing" -> {
                return FakeLumiere.detail(409, "You already have a request to @$handle")
            }

            "incoming" -> {
                p.relation = "friends"
            }

            else -> {
                p.relation = "outgoing"
                p.request = "r${next++}"
            }
        }
        return reply(JSONObject().put("id", p.request).put("user", userJson(p)).put("createdAt", "2026-06-01T10:00:00Z"), 201)
    }

    private fun accept(id: String): MockResponse {
        val p = people.firstOrNull { it.request == id && it.relation == "incoming" } ?: return FakeLumiere.detail(404, "Request not found")
        p.relation = "friends"
        return reply(
            JSONObject()
                .put("user", userJson(p))
                .put("friendshipId", "f-${p.id}")
                .put("since", "2026-06-02T10:00:00Z")
                .put("unread", 0),
        )
    }

    private fun decline(id: String): MockResponse {
        val p =
            people.firstOrNull { it.request == id && it.relation in setOf("incoming", "outgoing") }
                ?: return FakeLumiere.detail(404, "Request not found")
        p.relation = "none"
        return reply(JSONObject().put("ok", true))
    }

    private fun unfriend(id: String): MockResponse {
        val p = byId(id)?.takeIf { it.relation == "friends" } ?: return FakeLumiere.detail(404, "Friend not found")
        p.relation = "none"
        return reply(JSONObject().put("ok", true))
    }

    private fun friend(id: String) = byId(id)?.takeIf { it.relation == "friends" }

    private fun inThread(
        m: JSONObject,
        id: String,
    ) = setOf(m.getString("senderId"), m.getString("recipientId")) == setOf("u1", id)

    private fun conversations(): MockResponse =
        reply(
            JSONObject().put(
                "conversations",
                JSONArray(
                    people.filter { it.relation == "friends" }.map { p ->
                        JSONObject()
                            .put("user", userJson(p))
                            .put("lastMessage", messages.lastOrNull { inThread(it, p.id) } ?: JSONObject.NULL)
                            .put("unread", unreadFrom(p))
                    },
                ),
            ),
        )

    private fun thread(id: String): MockResponse {
        friend(id) ?: return FakeLumiere.detail(404, "Conversation not found")
        val all = messages.filter { inThread(it, id) }
        val since = url?.queryParameter("since")
        if (since != null) {
            return reply(
                JSONObject().put("messages", JSONArray(all.dropWhile { it.getString("id") != since }.drop(1))).put("has_more", false),
            )
        }
        val before = url?.queryParameter("before")
        val older = if (before == null) all else all.takeWhile { it.getString("id") != before }
        return reply(JSONObject().put("messages", JSONArray(older.takeLast(pageSize))).put("has_more", older.size > pageSize))
    }

    private fun read(id: String): MockResponse {
        friend(id) ?: return FakeLumiere.detail(404, "Conversation not found")
        val mine = messages.filter { it.getString("senderId") == id && it.isNull("readAt") }
        mine.forEach { it.put("readAt", stamp()) }
        return reply(JSONObject().put("ok", true).put("marked", mine.size))
    }

    private fun send(
        id: String,
        body: JSONObject,
    ): MockResponse {
        friend(id) ?: return FakeLumiere.detail(404, "Conversation not found")
        val title = if (body.isNull("attachment")) null else body.getJSONObject("attachment").getString("title")
        return reply(put("u1", id, if (body.isNull("body")) null else body.getString("body"), title), 201)
    }

    private fun put(
        from: String,
        to: String,
        body: String?,
        title: String?,
    ): JSONObject {
        val m =
            JSONObject()
                .put("id", "m${next++}")
                .put("senderId", from)
                .put("recipientId", to)
                .put("body", body ?: JSONObject.NULL)
                .put(
                    "attachment",
                    title?.let {
                        JSONObject()
                            .put(
                                "title",
                                it,
                            ).put("mediaType", "movie")
                            .put("year", 2021)
                            .put("coverUrl", JSONObject.NULL)
                    }
                        ?: JSONObject.NULL,
                ).put("readAt", JSONObject.NULL)
                .put("createdAt", stamp())
        messages += m
        return m
    }

    private fun stamp(): String {
        clock = clock.plusSeconds(1)
        return clock.toString()
    }

    private fun reply(
        json: JSONObject,
        code: Int = 200,
    ) = MockResponse(code = code, body = json.toString())
}
