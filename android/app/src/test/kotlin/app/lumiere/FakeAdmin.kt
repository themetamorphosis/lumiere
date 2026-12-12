package app.lumiere

import mockwebserver3.MockResponse
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

/**
 * The admin side of [FakeLumiere]: people, links, cache entries and the audit log in memory, with the
 * server's rules: a plain account gets 404, nobody acts on themselves, the last admin stays, and a
 * deletion needs the typed email.
 */
class FakeAdmin {
    /** The request being answered, for its query. */
    @Volatile
    var url: HttpUrl? = null

    val users: MutableList<JSONObject> = Collections.synchronizedList(mutableListOf())
    val links: MutableList<JSONObject> = Collections.synchronizedList(mutableListOf())
    val cache: MutableList<JSONObject> = Collections.synchronizedList(mutableListOf())
    val log: MutableList<JSONObject> = Collections.synchronizedList(mutableListOf())

    /** Keys the cache flush says it dropped. */
    var flushed = 12

    init {
        person("u1", "ada@example.com", "Ada", admin = true)
        person("u2", "bo@example.com", "Bo")
        person("u3", "cy@example.com", "Cy", admin = true)
        person("u4", "di@example.com", "Di", suspended = true)
        link("l1", "bo-picks", "Bo's picks", "u2")
        cache("m1", "Heat", "movie")
        cache("m2", "Cowboy Bebop", "anime")
        note("user.role", "u2", mapOf("email" to "bo@example.com", "from" to "user", "to" to "admin"))
    }

    fun person(
        id: String,
        email: String,
        name: String?,
        admin: Boolean = false,
        suspended: Boolean = false,
    ) = users.add(
        JSONObject()
            .put("id", id)
            .put("email", email)
            .put("name", name ?: JSONObject.NULL)
            .put("image", JSONObject.NULL)
            .put("handle", JSONObject.NULL)
            .put("role", if (admin) "admin" else "user")
            .put("createdAt", "2026-12-%02dT10:00:00Z".format(users.size % 28 + 1))
            .put("updatedAt", "2026-12-01T10:00:00Z")
            .put("disabledAt", if (suspended) "2026-12-05T10:00:00Z" else JSONObject.NULL)
            .put("lastLoginAt", JSONObject.NULL)
            .put("itemCount", 3),
    )

    fun link(
        id: String,
        slug: String,
        label: String?,
        owner: String,
    ) = links.add(
        JSONObject()
            .put("id", id)
            .put("slug", slug)
            .put("label", label ?: JSONObject.NULL)
            .put("statuses", JSONArray())
            .put("mediaTypes", JSONArray())
            .put("favoritesOnly", false)
            .put("createdAt", "2026-12-01T10:00:00Z")
            .put("ownerId", owner),
    )

    fun cache(
        id: String,
        title: String,
        type: String,
    ) = cache.add(
        JSONObject()
            .put("id", id)
            .put("title", title)
            .put("mediaType", type)
            .put("year", 2000)
            .put("coverUrl", JSONObject.NULL)
            .put("genres", JSONArray())
            .put("description", JSONObject.NULL)
            .put("runtime", JSONObject.NULL)
            .put("tmdbId", JSONObject.NULL)
            .put("updatedAt", "2026-12-02T10:00:00Z")
            .put("fresh", true),
    )

    private fun note(
        action: String,
        target: String?,
        details: Map<String, String> = emptyMap(),
    ) = log.add(
        JSONObject()
            .put("id", "a${log.size + 1}")
            .put("actorId", "u1")
            .put("actorEmail", "ada@example.com")
            .put("action", action)
            .put("targetType", action.substringBefore('.'))
            .put("targetId", target ?: JSONObject.NULL)
            .put("details", JSONObject(details))
            .put("createdAt", "2026-12-11T10:${log.size.toString().padStart(2, '0')}:00Z"),
    )

    /** The reply to an admin path, or null if it is not one. [admin] is whether the signed-in account is an admin. */
    fun answer(
        method: String,
        path: String,
        body: String,
        admin: Boolean,
    ): MockResponse? {
        if (!path.startsWith("/admin/")) return null
        if (!admin) return FakeLumiere.detail(404, "Not Found")
        val parts = path.removePrefix("/admin/").split('/')
        return when (parts[0]) {
            "stats" -> {
                stats()
            }

            "system" -> {
                system()
            }

            "users" -> {
                users(method, parts, body)
            }

            "share-links" -> {
                if (method ==
                    "GET"
                ) {
                    page("links", links.map(::linkRow).filter(::searched))
                } else {
                    revoke(links, parts[1], "share_link.delete", "Share link")
                }
            }

            "media-cache" -> {
                if (method ==
                    "GET"
                ) {
                    page("entries", cache.filter(::cached))
                } else {
                    revoke(cache, parts[1], "media_cache.delete", "Cache entry")
                }
            }

            "cache" -> {
                flush(JSONObject(body))
            }

            else -> {
                page("entries", log.filter(::logged).reversed())
            }
        }
    }

    private fun users(
        method: String,
        parts: List<String>,
        body: String,
    ): MockResponse {
        if (parts.size == 1) return page("users", listed())
        val target = users.firstOrNull { it.getString("id") == parts[1] } ?: return FakeLumiere.detail(404, "User not found")
        return when {
            method == "GET" -> {
                detail(target)
            }

            parts.size == 3 -> {
                note("user.revoke_sessions", target.getString("id"))
                ok()
            }

            method == "PATCH" -> {
                change(target, JSONObject(body))
            }

            else -> {
                delete(target, JSONObject(body))
            }
        }
    }

    private fun others(id: String) = users.count { it.getString("id") != id && it.getString("role") == "admin" && it.isNull("disabledAt") }

    private fun change(
        target: JSONObject,
        body: JSONObject,
    ): MockResponse {
        val id = target.getString("id")
        if (id == "u1") return FakeLumiere.detail(400, "You cannot change your own role or suspend yourself")
        val losing = target.getString("role") == "admin" && (body.optString("role") == "user" || body.optBoolean("disabled"))
        if (losing && others(id) == 0) return FakeLumiere.detail(400, "At least one active admin must remain")
        if (body.has("role")) {
            note("user.role", id, mapOf("from" to target.getString("role"), "to" to body.getString("role")))
            target.put("role", body.getString("role"))
        }
        if (body.has("disabled")) {
            note(if (body.getBoolean("disabled")) "user.suspend" else "user.restore", id)
            target.put("disabledAt", if (body.getBoolean("disabled")) "2026-12-06T10:00:00Z" else JSONObject.NULL)
        }
        return MockResponse(body = target.toString())
    }

    private fun delete(
        target: JSONObject,
        body: JSONObject,
    ): MockResponse {
        val id = target.getString("id")
        if (id == "u1") return FakeLumiere.detail(400, "You cannot delete your own account from the admin panel")
        if (!body.optString("confirmEmail").equals(target.getString("email"), ignoreCase = true)) {
            return FakeLumiere.detail(400, "Type the account's email address to confirm deletion")
        }
        if (target.getString("role") == "admin" && others(id) == 0) return FakeLumiere.detail(400, "At least one active admin must remain")
        note("user.delete", id, mapOf("email" to target.getString("email")))
        users.remove(target)
        return ok()
    }

    private fun revoke(
        rows: MutableList<JSONObject>,
        id: String,
        action: String,
        what: String,
    ): MockResponse {
        if (!rows.removeIf { it.getString("id") == id }) return FakeLumiere.detail(404, "$what not found")
        note(action, id)
        return ok()
    }

    private fun flush(body: JSONObject): MockResponse {
        note("cache.flush", body.getString("scope"), mapOf("deleted" to "$flushed"))
        return MockResponse(body = JSONObject().put("ok", true).put("deleted", flushed).toString())
    }

    private fun query(name: String) = url?.queryParameter(name)

    private fun listed(): List<JSONObject> {
        val text = query("q")?.lowercase()?.trimStart('@')
        val rows =
            users.filter {
                (text == null || it.getString("email").contains(text) || it.optString("name").lowercase().contains(text)) &&
                    (query("role") == null || it.getString("role") == query("role")) &&
                    (query("status") == null || (query("status") == "suspended") == !it.isNull("disabledAt"))
            }
        return when (query("sort")) {
            "oldest" -> rows.sortedBy { it.getString("createdAt") }
            "email" -> rows.sortedBy { it.getString("email") }
            else -> rows.sortedByDescending { it.getString("createdAt") }
        }
    }

    private fun linkRow(link: JSONObject): JSONObject {
        val owner = users.first { it.getString("id") == link.getString("ownerId") }
        return JSONObject(link.toString()).apply {
            remove("ownerId")
            put(
                "owner",
                JSONObject()
                    .put("id", owner.getString("id"))
                    .put("email", owner.getString("email"))
                    .put("handle", JSONObject.NULL)
                    .put("name", owner.opt("name"))
                    .put("suspended", !owner.isNull("disabledAt")),
            )
        }
    }

    private fun searched(link: JSONObject) =
        query("q")?.lowercase().let { q ->
            q == null || link.getString("slug").contains(q) || link.optString("label").lowercase().contains(q) ||
                link.getJSONObject("owner").getString("email").contains(q)
        }

    private fun cached(entry: JSONObject) =
        (query("q") == null || entry.getString("title").lowercase().contains(query("q")!!.lowercase())) &&
            (query("mediaType") == null || entry.getString("mediaType") == query("mediaType"))

    private fun logged(entry: JSONObject) =
        (query("action") == null || entry.getString("action").startsWith(query("action")!!)) &&
            (query("targetId") == null || entry.optString("targetId") == query("targetId"))

    private fun page(
        key: String,
        rows: List<JSONObject>,
    ): MockResponse {
        val limit = query("limit")!!.toInt()
        val offset = query("offset")!!.toInt()
        return MockResponse(
            body =
                JSONObject()
                    .put(key, JSONArray(rows.drop(offset).take(limit)))
                    .put("total", rows.size)
                    .put("limit", limit)
                    .put("offset", offset)
                    .put("has_more", offset + limit < rows.size)
                    .toString(),
        )
    }

    private fun detail(user: JSONObject): MockResponse {
        val id = user.getString("id")
        val counts = JSONObject()
        listOf(
            "items",
            "favorites",
            "friends",
            "pendingRequests",
            "messagesSent",
            "messagesReceived",
            "shareLinks",
        ).forEach { counts.put(it, 1) }
        return MockResponse(
            body =
                JSONObject()
                    .put("user", user)
                    .put("counts", counts.put("items", user.getInt("itemCount")))
                    .put("itemsByMediaType", JSONObject().put("movie", 2).put("tv", 1))
                    .put("shareLinks", JSONArray(links.filter { it.getString("ownerId") == id }.map(::linkRow)))
                    .put(
                        "recentItems",
                        JSONArray().put(
                            JSONObject()
                                .put("id", "w1")
                                .put("title", "Heat")
                                .put("mediaType", "movie")
                                .put("status", "watched")
                                .put("year", 1995)
                                .put("coverUrl", JSONObject.NULL)
                                .put("favorite", true)
                                .put("updatedAt", "2026-12-02T10:00:00Z"),
                        ),
                    ).toString(),
        )
    }

    private fun series() = JSONArray((1..30).map { JSONObject().put("day", "2026-11-%02d".format(it)).put("count", it % 4) })

    private fun count(
        key: String,
        n: Int,
    ) = JSONObject().put("key", key).put("count", n)

    private fun stats() =
        MockResponse(
            body =
                JSONObject()
                    .put(
                        "users",
                        JSONObject()
                            .put("total", users.size)
                            .put("admins", users.count { it.getString("role") == "admin" })
                            .put("suspended", users.count { !it.isNull("disabledAt") })
                            .put("new7d", 2)
                            .put("new30d", 4)
                            .put("active7d", 3)
                            .put("withHandle", 1),
                    ).put(
                        "items",
                        JSONObject()
                            .put("total", 90)
                            .put("byMediaType", JSONArray().put(count("movie", 60)).put(count("tv", 30)))
                            .put("byStatus", JSONArray().put(count("watched", 70)))
                            .put("new7d", 9),
                    ).put(
                        "social",
                        JSONObject()
                            .put("friendships", 4)
                            .put("pendingRequests", 1)
                            .put("messages", 30)
                            .put("messages7d", 8),
                    ).put("shareLinks", links.size)
                    .put("mediaCache", cache.size)
                    .put("signups30d", series())
                    .put("items30d", series())
                    .put("topGenres", JSONArray().put(count("Drama", 12)))
                    .put("generatedAt", "2026-12-11T10:00:00Z")
                    .toString(),
        )

    private fun system() =
        MockResponse(
            body =
                JSONObject(
                    """{"version":"1.4.0","environment":"production","goVersion":"go1.25","startedAt":"2026-12-10T10:00:00Z",
                    "uptimeSeconds":93784,"goroutines":18,"memoryMB":42,"queue":{"pending":1,"capacity":64},
                    "catalogue":{"configured":true},"mail":{"configured":false},
                    "database":{"ok":true,"version":"17.2","size":"12 MB","migrations":["0001_baseline","0002_social"],
                        "pool":{"total":4,"idle":3,"inUse":1,"max":10}},
                    "redis":{"ok":true,"info":{"redis_version":"8.0"}}}""",
                ).toString(),
        )

    private fun ok() = MockResponse(body = """{"ok":true}""")
}
