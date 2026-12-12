package app.lumiere

import mockwebserver3.MockResponse
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

/**
 * The share links of [FakeLumiere]'s account, kept in memory, and the public lists they open,
 * built from the watchlist the way the server does: an empty filter shows everything, and notes never leave.
 */
class FakeShares(
    private val watchlist: () -> List<JSONObject>,
) {
    val links: MutableList<JSONObject> = Collections.synchronizedList(mutableListOf())

    /** The owner is suspended: every public link answers "not available". */
    var suspended = false
    var owner: String? = "Ada"
    private var next = 1

    /** Makes a link as if on the web. */
    fun add(
        slug: String,
        label: String? = null,
        statuses: List<String> = emptyList(),
        types: List<String> = emptyList(),
        favorites: Boolean = false,
    ) = links.add(
        JSONObject()
            .put("id", "l${next++}")
            .put("slug", slug)
            .put("label", label ?: JSONObject.NULL)
            .put("statuses", JSONArray(statuses))
            .put("mediaTypes", JSONArray(types))
            .put("favoritesOnly", favorites)
            .put("createdAt", "2026-06-01T10:00:00Z")
            .put("updatedAt", "2026-06-01T10:00:00Z"),
    )

    /** The reply to a request for a share path, or null if it is not one. [signedIn] is whether the bearer token is good. */
    fun answer(
        method: String,
        path: String,
        body: String,
        signedIn: Boolean,
    ): MockResponse? {
        if (path.startsWith("/public/watchlist/")) return public(path.substringAfterLast('/'))
        if (path != "/share" && !path.startsWith("/share/")) return null
        if (!signedIn) return FakeLumiere.detail(401, "Not authenticated")
        val id = path.removePrefix("/share").removePrefix("/")
        return when (method) {
            "GET" -> ok(JSONObject().put("links", JSONArray(links.reversed())))
            "POST" -> create(JSONObject(body))
            "PATCH" -> change(id, JSONObject(body))
            else -> revoke(id)
        }
    }

    private fun ok(
        json: JSONObject,
        code: Int = 200,
    ) = MockResponse(code = code, body = json.toString())

    private fun taken(
        slug: String,
        except: String? = null,
    ) = links.any { it.getString("slug") == slug && it.getString("id") != except }

    private fun create(body: JSONObject): MockResponse {
        if (links.size >= 20) return FakeLumiere.detail(400, "You can have at most 20 share links. Revoke one first.")
        if (taken(body.getString("slug"))) return FakeLumiere.detail(409, "That handle is already taken")
        add(body.getString("slug"))
        return ok(fill(links.last(), body), 201)
    }

    private fun change(
        id: String,
        body: JSONObject,
    ): MockResponse {
        val link = links.firstOrNull { it.getString("id") == id } ?: return FakeLumiere.detail(404, "Share link not found")
        if (taken(body.getString("slug"), id)) return FakeLumiere.detail(409, "That handle is already taken")
        return ok(fill(link, body))
    }

    private fun fill(
        link: JSONObject,
        body: JSONObject,
    ): JSONObject {
        for (field in listOf("slug", "label", "statuses", "mediaTypes", "favoritesOnly")) link.put(field, body.get(field))
        return link
    }

    private fun revoke(id: String): MockResponse {
        if (!links.removeIf { it.getString("id") == id }) return FakeLumiere.detail(404, "Share link not found")
        return ok(JSONObject().put("ok", true))
    }

    private fun public(slug: String): MockResponse {
        val link = links.firstOrNull { it.getString("slug") == slug }
        if (link == null || suspended) return FakeLumiere.detail(404, "This share link is not available")
        val statuses = link.getJSONArray("statuses").let { a -> (0 until a.length()).map { a.getString(it) } }
        val types = link.getJSONArray("mediaTypes").let { a -> (0 until a.length()).map { a.getString(it) } }
        val shown =
            watchlist().filter {
                (statuses.isEmpty() || it.getString("status") in statuses) &&
                    (types.isEmpty() || it.getString("mediaType") in types) &&
                    (!link.getBoolean("favoritesOnly") || it.getBoolean("favorite"))
            }
        // The server's public items: no notes, no owner id.
        val items =
            shown.map {
                JSONObject(it.toString()).apply {
                    remove("notes")
                    remove("userId")
                }
            }
        return ok(
            JSONObject()
                .put("slug", slug)
                .put("label", link.get("label"))
                .put("owner", JSONObject().put("name", owner ?: JSONObject.NULL).put("image", JSONObject.NULL))
                .put(
                    "filters",
                    JSONObject()
                        .put("statuses", link.get("statuses"))
                        .put("mediaTypes", link.get("mediaTypes"))
                        .put("favoritesOnly", link.get("favoritesOnly")),
                ).put("items", JSONArray(items))
                .put("total", items.size)
                .put("limit", 200)
                .put("offset", 0)
                .put("has_more", false),
        )
    }
}
