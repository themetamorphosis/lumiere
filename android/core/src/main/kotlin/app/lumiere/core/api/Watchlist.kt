package app.lumiere.core.api

import app.lumiere.core.media.int
import app.lumiere.core.media.list
import app.lumiere.core.media.long
import app.lumiere.core.media.strings
import app.lumiere.core.media.text
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.OffsetDateTime

private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

/**
 * The signed-in person's whole watchlist, newest change first. It is asked for in one request (a limit
 * of 0 is everything), because pages by offset shift whenever a title changes meanwhile, and a title
 * that slips between two pages would silently be missing here.
 */
suspend fun LumiereApi.watchlist(): ApiResult<List<Item>> =
    call("GET", "watchlist", query = mapOf("limit" to "0")) { json -> json.list("items").map(::itemOf) }

suspend fun LumiereApi.create(draft: ItemDraft): ApiResult<Item> = call("POST", "watchlist", draft.json().body(), read = ::itemOf)

/** Adds up to 100 titles at once; true for each that was added, false for one already there. */
suspend fun LumiereApi.batch(drafts: List<ItemDraft>): ApiResult<List<Boolean>> =
    call("POST", "watchlist/batch", JsonArray(drafts.map { it.json() }).toString().toRequestBody(JSON_TYPE)) { json ->
        json.list("results").map { it.jsonPrimitive.content == "imported" }
    }

/** Saves an edit. The server keeps a title's kind and catalogue id. */
suspend fun LumiereApi.update(
    id: String,
    draft: ItemDraft,
): ApiResult<Item> = call("PATCH", "watchlist/$id", draft.json().body(), read = ::itemOf)

suspend fun LumiereApi.setStatus(
    id: String,
    status: Status,
): ApiResult<Item> = call("PATCH", "watchlist/$id", buildJsonObject { put("status", status.wire) }.body(), read = ::itemOf)

/** Flips the heart, and says whether it is now on. */
suspend fun LumiereApi.toggleFavorite(id: String): ApiResult<Boolean> =
    call("PATCH", "watchlist/$id/toggle-favorite", buildJsonObject {}.body()) {
        it.jsonObject
            .getValue("favorite")
            .jsonPrimitive.boolean
    }

suspend fun LumiereApi.delete(id: String): ApiResult<Unit> = call("DELETE", "watchlist/$id") {}

// The web's fields, in the order the server reads them.
private fun ItemDraft.json(): JsonObject =
    buildJsonObject {
        put("title", title)
        put("mediaType", mediaType.wire)
        put("status", status.wire)
        put("favorite", favorite)
        put("genres", JsonArray(genres.map(::JsonPrimitive)))
        put("notes", notes)
        put("description", description)
        put("year", year)
        put("endYear", endYear)
        put("running", running)
        put("tmdbId", tmdbId)
        put("runtime", runtime)
        put("coverUrl", coverUrl)
    }

private fun JsonObject.body(): RequestBody = toString().toRequestBody(JSON_TYPE)

// A kind or status this app does not know throws, which reads as a malformed answer.
internal fun itemOf(json: JsonElement): Item =
    Item(
        id = json.required("id"),
        draft =
            ItemDraft(
                title = json.required("title"),
                mediaType = MediaType.entries.first { it.wire == json.required("mediaType") },
                status = Status.entries.first { it.wire == json.required("status") },
                favorite =
                    json.jsonObject
                        .getValue("favorite")
                        .jsonPrimitive.boolean,
                genres = json.strings("genres"),
                notes = json.text("notes"),
                description = json.text("description"),
                year = json.int("year"),
                endYear = json.int("endYear"),
                running =
                    json.jsonObject
                        .getValue("running")
                        .jsonPrimitive.boolean,
                tmdbId = json.long("tmdbId"),
                runtime = json.int("runtime"),
                coverUrl = json.text("coverUrl"),
            ),
        needsEnrich = false,
        createdAt = millis(json.required("createdAt")),
        updatedAt = millis(json.required("updatedAt")),
    )

private fun millis(time: String) = OffsetDateTime.parse(time).toInstant().toEpochMilli()
