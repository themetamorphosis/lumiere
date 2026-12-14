package app.lumiere.core.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import java.time.Instant

/**
 * A server's watchlist kept in memory, with the server's identity rules: one
 * catalogue title per kind, and one typed title per kind, name and year.
 */
class FakeWatchlist(
    private val server: FakeServer,
) {
    /** By id, oldest first. */
    val items = linkedMapOf<String, JsonObject>()
    private var next = 1
    private var clock = 1_796_983_200_000L

    /** When set, every request is answered with this instead. */
    var outage: MockResponse? = null

    init {
        server.answer = ::answer
    }

    /** Puts a title straight on the server, as if added from the web. */
    fun seed(
        title: String,
        type: String = "movie",
        status: String = "watched",
        tmdbId: Long? = null,
        year: Int? = null,
        cover: String? = null,
    ): String {
        val body =
            buildJsonObject {
                put("title", title)
                put("mediaType", type)
                put("status", status)
                put("tmdbId", tmdbId)
                put("year", year)
                put("coverUrl", cover)
            }
        return insert(body)!!
    }

    /** Changes a field on the server, as the web would. */
    fun change(
        id: String,
        field: String,
        value: JsonElement,
    ) {
        items[id] = JsonObject(items.getValue(id) + (field to value) + ("updatedAt" to stamp()))
    }

    fun titles() = items.values.map { it.getValue("title").jsonPrimitive.content }

    private fun answer(seen: Seen): MockResponse {
        outage?.let { return it }
        val parts =
            seen.path
                .removePrefix("/watchlist")
                .trim('/')
                .split('/')
                .filter { it.isNotEmpty() }
        return when {
            seen.method == "GET" && parts.isEmpty() -> page(seen.query.orEmpty())

            seen.method == "POST" && parts.isEmpty() -> created(Json.parseToJsonElement(seen.body).jsonObject)

            seen.method == "POST" && parts == listOf("batch") -> batch(Json.parseToJsonElement(seen.body).jsonArray)

            seen.method == "PUT" -> tick(parts[0], parts[2].toInt(), parts[3].toInt())

            seen.method == "POST" && parts.drop(
                1,
            ) == listOf("episodes", "mark") -> mark(parts[0], Json.parseToJsonElement(seen.body).jsonObject)

            seen.method == "PATCH" && parts.size == 2 -> toggle(parts[0])

            seen.method == "PATCH" -> patch(parts[0], Json.parseToJsonElement(seen.body).jsonObject)

            seen.method == "DELETE" -> delete(parts[0])

            else -> detail(404, "Not Found")
        }
    }

    private fun page(query: String): MockResponse {
        val params = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
        val limit = params.getValue("limit").toInt()
        val offset = params["offset"]?.toInt() ?: 0
        val sorted = items.values.sortedByDescending { Instant.parse(it.getValue("updatedAt").jsonPrimitive.content) }
        // As the server does: a limit of 0 is everything.
        val slice = sorted.drop(offset).let { if (limit == 0) it else it.take(limit) }
        return json(
            buildJsonObject {
                put("items", JsonArray(slice))
                put("total", sorted.size)
                put("has_more", limit > 0 && offset + limit < sorted.size)
            }.toString(),
        )
    }

    private fun created(body: JsonObject): MockResponse {
        val id = insert(body) ?: return detail(400, "Item already exists in your watchlist")
        return json(items.getValue(id).toString())
    }

    private fun batch(rows: JsonArray): MockResponse {
        val results = rows.map { if (insert(it.jsonObject) != null) "imported" else "duplicate" }
        return json(
            buildJsonObject {
                put("success", true)
                put("results", JsonArray(results.map(::JsonPrimitive)))
            }.toString(),
        )
    }

    private fun toggle(id: String): MockResponse {
        val item = items[id] ?: return detail(404, "Watchlist item not found")
        val on = !item.getValue("favorite").jsonPrimitive.boolean
        change(id, "favorite", JsonPrimitive(on))
        return json("""{"id":"$id","favorite":$on}""")
    }

    private fun patch(
        id: String,
        body: JsonObject,
    ): MockResponse {
        val item = items[id] ?: return detail(404, "Watchlist item not found")
        // The server keeps a title's kind and catalogue id.
        val changed = JsonObject(item + (body - "mediaType" - "tmdbId") + ("updatedAt" to stamp()))
        if (items.any { (other, it) -> other != id && it.sameAs(changed) }) return detail(400, "Item already exists in your watchlist")
        items[id] = changed
        return json(changed.toString())
    }

    /** Ticks as the server keeps them: `[season, number, plays, lastAt]`. */
    fun ticks(id: String): List<List<Long>> =
        items
            .getValue(id)["episodes"]
            ?.jsonArray
            .orEmpty()
            .map { row -> row.jsonArray.map { it.jsonPrimitive.long } }

    private fun tick(
        id: String,
        season: Int,
        number: Int,
    ): MockResponse {
        if (items[id] == null) return detail(404, "Watchlist item not found")
        val old = ticks(id).firstOrNull { it[0] == season.toLong() && it[1] == number.toLong() }
        put(id, ticks(id) - listOfNotNull(old).toSet() + listOf(listOf(season.toLong(), number.toLong(), (old?.get(2) ?: 0) + 1, clock++)))
        return json(items.getValue(id).toString())
    }

    private fun mark(
        id: String,
        body: JsonObject,
    ): MockResponse {
        if (items[id] == null) return detail(404, "Watchlist item not found")
        val named = body.getValue("episodes").jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive.long } }
        val rest = ticks(id).filterNot { it.take(2) in named }
        val added = if (body.getValue("watched").jsonPrimitive.boolean) named.map { it + listOf(1L, clock++) } else emptyList()
        put(id, rest + added)
        return json(items.getValue(id).toString())
    }

    // A tick moves a title on, as the real server's rule does.
    private fun put(
        id: String,
        ticks: List<List<Long>>,
    ) {
        change(id, "episodes", JsonArray(ticks.map { row -> JsonArray(row.map(::JsonPrimitive)) }))
        change(id, "status", JsonPrimitive("pending"))
    }

    private fun delete(id: String): MockResponse {
        items.remove(id) ?: return detail(404, "Watchlist item not found")
        return json("""{"ok":true}""")
    }

    // The new title's id, or null if it is already there.
    private fun insert(body: JsonObject): String? {
        val at = stamp()
        val item =
            buildJsonObject {
                put("id", "w$next")
                put("userId", "u1")
                put("title", body.getValue("title"))
                put("mediaType", body.getValue("mediaType"))
                put("tmdbId", body["tmdbId"] ?: JsonNull)
                put("status", body.getValue("status"))
                put("favorite", body["favorite"] ?: JsonPrimitive(false))
                put("genres", body["genres"] ?: JsonArray(emptyList()))
                put("notes", body["notes"] ?: JsonNull)
                put("description", body["description"] ?: JsonNull)
                put("year", body["year"] ?: JsonNull)
                put("endYear", body["endYear"] ?: JsonNull)
                put("running", body["running"] ?: JsonPrimitive(false))
                put("coverUrl", body["coverUrl"] ?: JsonNull)
                put("runtime", body["runtime"] ?: JsonNull)
                put("tvmazeId", body["tvmazeId"] ?: JsonNull)
                put("malId", body["malId"] ?: JsonNull)
                put("seasons", body["seasons"] ?: JsonArray(emptyList()))
                put("watchedAt", body["watchedAt"] ?: JsonArray(emptyList()))
                put("episodes", body["episodes"] ?: JsonArray(emptyList()))
                put("createdAt", at)
                put("updatedAt", at)
            }
        if (items.values.any { it.sameAs(item) }) return null
        items["w$next"] = item
        return "w${next++}"
    }

    private fun stamp() = JsonPrimitive(Instant.ofEpochMilli(clock++ * 1).plusSeconds(next.toLong()).toString())

    private fun JsonObject.sameAs(other: JsonObject): Boolean {
        fun JsonObject.key(name: String) = getValue(name).let { if (it is JsonNull) null else it.jsonPrimitive.content }
        if (key("mediaType") != other.key("mediaType")) return false
        val catalogue = key("tmdbId")
        if (catalogue != null || other.key("tmdbId") != null) return catalogue == other.key("tmdbId")
        return key("title")!!.lowercase() == other.key("title")!!.lowercase() && key("year") == other.key("year")
    }
}
