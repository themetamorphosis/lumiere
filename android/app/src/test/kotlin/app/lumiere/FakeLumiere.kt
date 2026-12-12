package app.lumiere

import android.graphics.Bitmap
import android.graphics.Color
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.rules.ExternalResource
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.Collections

/**
 * A Lumière server on this machine with one account, its watchlist kept in
 * memory, and the server's rule that a title is there once per kind and name.
 */
class FakeLumiere : ExternalResource() {
    private val server = MockWebServer()

    /** The address to sign in to, as typed under More. */
    val address: String get() = server.url("/api/v1").toString()

    /** "METHOD /path" of every request, in order. */
    val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** Replies given instead of the usual one, by "METHOD /path". */
    val instead: MutableMap<String, MockResponse> = Collections.synchronizedMap(mutableMapOf())

    val email = "ada@example.com"
    val password = "correct horse"
    var name: String? = "Ada"
    var handle: String? = null
    var image: String? = null

    /** The account's share links, and the public lists they open. */
    val shares = FakeShares { items }

    /** The people, links, cache and audit log an admin account manages. */
    val admin = FakeAdmin()

    /** "user" or "admin"; admin shows the Admin section. */
    var role = "user"

    /** The account's friends and chats, and the people it can find. */
    val social = FakeSocial()

    /** The server's assistant. */
    val assistant = FakeAssistant()

    /** The watchlist, oldest first. */
    val items: MutableList<JSONObject> = Collections.synchronizedList(mutableListOf())
    private var next = 1
    private var clock = Instant.parse("2026-06-01T10:00:00Z")

    // The live session; a token not in it is turned away.
    @Volatile
    private var access: String? = null

    @Volatile
    private var refresh: String? = null

    /** Ends the session on the server, as signing out everywhere from the web would. */
    fun revoke() {
        access = null
        refresh = null
    }

    fun titles() = items.map { it.getString("title") }

    /** Puts a title straight on the server, as if added from the web. */
    fun seed(
        title: String,
        type: String = "movie",
        status: String = "watched",
    ) {
        insert(JSONObject().put("title", title).put("mediaType", type).put("status", status))
    }

    override fun before() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.url.encodedPath.removePrefix("/api/v1")
                    val key = "${request.method} $path"
                    asked += key
                    instead[key]?.let { return it }
                    val body = request.body?.utf8().orEmpty()
                    val bearer = request.headers["Authorization"]?.removePrefix("Bearer ")
                    social.url = request.url
                    admin.url = request.url
                    return answer(request.method, path, body, bearer, request.url.queryParameter("offset"))
                }
            }
        server.start()
    }

    override fun after() = server.close()

    private fun answer(
        method: String,
        path: String,
        body: String,
        bearer: String?,
        offset: String?,
    ): MockResponse {
        if (path.startsWith("/uploads/")) return MockResponse.Builder().body(Buffer().write(picture())).build()
        when (path) {
            "/auth/login" -> return login(body)
            "/auth/register" -> return register(JSONObject(body))
            "/auth/refresh" -> return renew(JSONObject(body))
            "/auth/logout" -> return ok()
            "/auth/password-reset/request" -> return MockResponse(code = 202, body = "{}")
            "/auth/password-reset/confirm" -> return ok()
        }
        shares.answer(method, path, body, bearer != null && bearer == access)?.let { return it }
        if (bearer == null || bearer != access) return detail(401, "Not authenticated")
        social.answer(method, path, body)?.let { return it }
        assistant.answer(method, path, body)?.let { return it }
        admin.answer(method, path, body, role == "admin")?.let { return it }
        return when {
            path == "/auth/me" && method == "GET" -> json(me())
            path == "/auth/me" -> profile(JSONObject(body))
            path == "/upload" -> uploaded()
            path == "/watchlist" && method == "GET" -> page(offset?.toInt() ?: 0)
            path == "/watchlist" -> created(JSONObject(body))
            path == "/watchlist/batch" -> batch(JSONArray(body))
            path.endsWith("/toggle-favorite") -> toggle(path.split('/')[2])
            method == "PATCH" -> patch(path.split('/')[2], JSONObject(body))
            else -> delete(path.split('/')[2])
        }
    }

    private fun login(form: String): MockResponse {
        val fields = form.split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        if (fields["username"] != email || fields["password"] != password) return detail(401, "Incorrect email or password")
        return json(session(1))
    }

    private fun register(body: JSONObject): MockResponse {
        name = body.optString("name").ifEmpty { null }
        return json(JSONObject().put("user", me()).put("session", session(1)))
    }

    private fun renew(body: JSONObject): MockResponse {
        val held = refresh
        if (held == null || body.getString("refresh_token") != held) return detail(401, "Invalid refresh token")
        return json(session(held.removePrefix("r").toInt() + 1))
    }

    private fun session(n: Int): JSONObject {
        access = "a$n"
        refresh = "r$n"
        return JSONObject().put("access_token", "a$n").put("refresh_token", "r$n")
    }

    private fun me() =
        JSONObject()
            .put("id", "u1")
            .put("email", email)
            .put("name", name ?: JSONObject.NULL)
            .put("handle", handle ?: JSONObject.NULL)
            .put("image", image ?: JSONObject.NULL)
            .put("role", role)

    private fun profile(body: JSONObject): MockResponse {
        val wanted = if (body.isNull("handle")) null else body.getString("handle")
        if (wanted == "taken") return detail(409, "That handle is taken.")
        name = if (body.isNull("name")) null else body.getString("name")
        handle = wanted
        return json(me())
    }

    private fun uploaded(): MockResponse {
        image = "/uploads/avatars/u1.png"
        return json(JSONObject().put("imageUrl", image))
    }

    private fun page(offset: Int): MockResponse {
        val sorted = items.sortedByDescending { it.getString("updatedAt") }
        // As the server does: a limit of 0 is everything from the offset.
        val slice = sorted.drop(offset)
        return json(JSONObject().put("items", JSONArray(slice)).put("total", sorted.size).put("has_more", false))
    }

    private fun created(body: JSONObject): MockResponse {
        val item = insert(body) ?: return detail(400, "Item already exists in your watchlist")
        return json(item)
    }

    private fun batch(rows: JSONArray): MockResponse {
        val results = JSONArray()
        for (i in 0 until rows.length()) results.put(if (insert(rows.getJSONObject(i)) != null) "imported" else "duplicate")
        return json(JSONObject().put("success", true).put("results", results))
    }

    private fun find(id: String) = items.firstOrNull { it.getString("id") == id }

    private fun toggle(id: String): MockResponse {
        val item = find(id) ?: return detail(404, "Watchlist item not found")
        val on = !item.getBoolean("favorite")
        item.put("favorite", on).put("updatedAt", stamp())
        return json(JSONObject().put("id", id).put("favorite", on))
    }

    private fun patch(
        id: String,
        body: JSONObject,
    ): MockResponse {
        val item = find(id) ?: return detail(404, "Watchlist item not found")
        body.keys().forEach { if (it != "mediaType" && it != "tmdbId") item.put(it, body.get(it)) }
        item.put("updatedAt", stamp())
        return json(item)
    }

    private fun delete(id: String): MockResponse {
        val item = find(id) ?: return detail(404, "Watchlist item not found")
        items.remove(item)
        return ok()
    }

    // The new title, or null if one of its kind and name is already there.
    private fun insert(body: JSONObject): JSONObject? {
        val title = body.getString("title")
        val type = body.getString("mediaType")
        if (items.any { it.getString("title").equals(title, ignoreCase = true) && it.getString("mediaType") == type }) return null
        val at = stamp()
        val item =
            JSONObject()
                .put("id", "w${next++}")
                .put("title", title)
                .put("mediaType", type)
                .put("status", body.getString("status"))
                .put("favorite", body.optBoolean("favorite"))
                .put("genres", body.optJSONArray("genres") ?: JSONArray())
                .put("running", body.optBoolean("running"))
                .put("createdAt", at)
                .put("updatedAt", at)
        listOf("notes", "description", "year", "endYear", "tmdbId", "runtime", "coverUrl").forEach {
            item.put(it, if (body.isNull(it)) JSONObject.NULL else body.get(it))
        }
        items += item
        return item
    }

    private fun stamp(): String {
        clock = clock.plusSeconds(60)
        return clock.toString()
    }

    private fun ok() = MockResponse(body = "{}")

    private fun json(body: JSONObject) = MockResponse(body = body.toString())

    private fun picture(): ByteArray {
        val bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(90, 120, 200)) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    companion object {
        fun ok(body: String) = MockResponse(body = body)

        fun detail(
            code: Int,
            text: String,
        ) = MockResponse(code = code, body = JSONObject().put("detail", text).toString())
    }
}
