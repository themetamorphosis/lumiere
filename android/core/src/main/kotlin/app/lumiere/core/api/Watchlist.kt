package app.lumiere.core.api

import app.lumiere.core.backup.ticksFrom
import app.lumiere.core.backup.ticksJson
import app.lumiere.core.library.Held
import app.lumiere.core.library.Upload
import app.lumiere.core.media.field
import app.lumiere.core.media.int
import app.lumiere.core.media.list
import app.lumiere.core.media.long
import app.lumiere.core.media.strings
import app.lumiere.core.media.text
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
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
suspend fun LumiereApi.watchlist(): ApiResult<List<Held>> =
    call("GET", "watchlist", query = mapOf("limit" to "0")) { json -> json.list("items").map(::heldOf) }

suspend fun LumiereApi.create(upload: Upload): ApiResult<Held> = call("POST", "watchlist", upload.json().body(), read = ::heldOf)

/** Adds up to 100 titles at once; true for each that was added, false for one already there. */
suspend fun LumiereApi.batch(uploads: List<Upload>): ApiResult<List<Boolean>> =
    call("POST", "watchlist/batch", JsonArray(uploads.map { it.json() }).toString().toRequestBody(JSON_TYPE)) { json ->
        json.list("results").map { it.jsonPrimitive.content == "imported" }
    }

/** Saves an edit. The server keeps a title's kind and catalogue id. */
suspend fun LumiereApi.update(
    id: String,
    draft: ItemDraft,
): ApiResult<Held> = call("PATCH", "watchlist/$id", draft.json().body(), read = ::heldOf)

suspend fun LumiereApi.setStatus(
    id: String,
    status: Status,
): ApiResult<Held> = call("PATCH", "watchlist/$id", buildJsonObject { put("status", status.wire) }.body(), read = ::heldOf)

/** Says when a film was watched, and where that leaves it. */
suspend fun LumiereApi.setWatches(
    id: String,
    status: Status,
    watches: List<Long>,
): ApiResult<Held> {
    val body =
        buildJsonObject {
            put("status", status.wire)
            put("watchedAt", JsonArray(watches.map(::JsonPrimitive)))
        }
    return call("PATCH", "watchlist/$id", body.body(), read = ::heldOf)
}

/** One more watch of an episode. */
suspend fun LumiereApi.tickEpisode(
    id: String,
    episode: EpisodeRef,
): ApiResult<Held> = call("PUT", "watchlist/$id/episodes/${episode.season}/${episode.number}", buildJsonObject {}.body(), read = ::heldOf)

/** Ticks or unticks exactly these episodes, all of them or none. */
suspend fun LumiereApi.markEpisodes(
    id: String,
    episodes: List<EpisodeRef>,
    watched: Boolean,
): ApiResult<Held> {
    val body =
        buildJsonObject {
            put("episodes", JsonArray(episodes.map { JsonArray(listOf(JsonPrimitive(it.season), JsonPrimitive(it.number))) }))
            put("watched", watched)
        }
    return call("POST", "watchlist/$id/episodes/mark", body.body(), read = ::heldOf)
}

/** Flips the heart, and says whether it is now on. */
suspend fun LumiereApi.toggleFavorite(id: String): ApiResult<Boolean> =
    call("PATCH", "watchlist/$id/toggle-favorite", buildJsonObject {}.body()) {
        it.jsonObject
            .getValue("favorite")
            .jsonPrimitive.boolean
    }

suspend fun LumiereApi.delete(id: String): ApiResult<Unit> = call("DELETE", "watchlist/$id") {}

private fun Upload.json(): JsonObject =
    JsonObject(
        draft.json() +
            mapOf(
                "watchedAt" to JsonArray(watches.map(::JsonPrimitive)),
                "episodes" to ticksJson(episodes),
            ),
    )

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
        put("tvmazeId", tvmazeId)
        put("malId", malId)
        put("seasons", JsonArray(seasons.map(::JsonPrimitive)))
    }

private fun JsonObject.body(): RequestBody = toString().toRequestBody(JSON_TYPE)

internal fun heldOf(json: JsonElement): Held = Held(itemOf(json), json.field("episodes")?.let { ticksFrom(it.jsonArray) })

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
                tvmazeId = json.long("tvmazeId"),
                malId = json.long("malId"),
                seasons = json.list("seasons").map { it.jsonPrimitive.int },
            ),
        needsEnrich = false,
        createdAt = millis(json.required("createdAt")),
        updatedAt = millis(json.required("updatedAt")),
        watches = json.list("watchedAt").map { it.jsonPrimitive.long },
    )

private fun millis(time: String) = OffsetDateTime.parse(time).toInstant().toEpochMilli()
