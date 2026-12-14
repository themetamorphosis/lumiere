package app.lumiere.core.share

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.LumiereApi
import app.lumiere.core.api.required
import app.lumiere.core.media.int
import app.lumiere.core.media.list
import app.lumiere.core.media.strings
import app.lumiere.core.media.text
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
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

/** What a public link says when it is missing, revoked, or its owner is suspended: the server does not tell them apart. */
const val SHARE_GONE = "This share link is not available."

// The most the server hands over in one page of a public list.
private const val PAGE = 200
private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

/** The signed-in person's links, newest first. */
suspend fun LumiereApi.shareLinks(): ApiResult<List<ShareLink>> = call("GET", "share") { json -> json.list("links").map(::linkOf) }

suspend fun LumiereApi.createShareLink(draft: ShareDraft): ApiResult<ShareLink> = call("POST", "share", draft.body(), read = ::linkOf)

/** Saves a change to a link; the server keeps what is not sent. */
suspend fun LumiereApi.updateShareLink(
    id: String,
    draft: ShareDraft,
): ApiResult<ShareLink> = call("PATCH", "share/$id", draft.body(), read = ::linkOf)

/** Revokes a link: anyone who has it sees it is gone. */
suspend fun LumiereApi.deleteShareLink(id: String): ApiResult<Unit> = call("DELETE", "share/$id") {}

/**
 * The list [slug] shares, read without signing in (the session is never sent),
 * whole, page by page. A link that is gone answers [SHARE_GONE].
 */
suspend fun LumiereApi.publicList(slug: String): ApiResult<PublicList> {
    var head: PublicList? = null
    val items = mutableListOf<PublicItem>()
    while (true) {
        val query = mapOf("limit" to "$PAGE", "offset" to "${items.size}")
        val page =
            call("GET", "public/watchlist/${normalSlug(slug)}", query = query, authed = false) { json ->
                publicPageOf(json) to
                    json.jsonObject
                        .getValue("has_more")
                        .jsonPrimitive.boolean
            }
        if (page is ApiResult.Failure && page.status == 404) return ApiResult.Failure(404, SHARE_GONE)
        if (page !is ApiResult.Ok) return page as ApiResult.Problem
        head = head ?: page.value.first
        items += page.value.first.items
        if (!page.value.second) return ApiResult.Ok(head.copy(items = items))
    }
}

private fun ShareDraft.body(): RequestBody =
    buildJsonObject {
        put("slug", normalSlug(slug))
        put("label", label.trim().ifEmpty { null })
        put("statuses", JsonArray(filter.statuses.sortedBy { it.ordinal }.map { JsonPrimitive(it.wire) }))
        put("mediaTypes", JsonArray(filter.mediaTypes.sortedBy { it.ordinal }.map { JsonPrimitive(it.wire) }))
        put("favoritesOnly", filter.favoritesOnly)
    }.toString().toRequestBody(JSON_TYPE)

// A kind or status this app does not know is left out of the filter rather than failing the list.
private fun filterOf(json: JsonElement) =
    ShareFilter(
        statuses = json.strings("statuses").mapNotNull(Status::fromWire).toSet(),
        mediaTypes = json.strings("mediaTypes").mapNotNull(MediaType::fromWire).toSet(),
        favoritesOnly =
            json.jsonObject
                .getValue("favoritesOnly")
                .jsonPrimitive.boolean,
    )

private fun linkOf(json: JsonElement) =
    ShareLink(
        id = json.required("id"),
        slug = json.required("slug"),
        label = json.text("label"),
        filter = filterOf(json),
        createdAt = millis(json.required("createdAt")),
        updatedAt = millis(json.required("updatedAt")),
    )

private fun publicPageOf(json: JsonElement): PublicList {
    val owner = json.jsonObject.getValue("owner")
    return PublicList(
        slug = json.required("slug"),
        label = json.text("label"),
        ownerName = owner.text("name"),
        ownerImage = owner.text("image"),
        filter = filterOf(json.jsonObject.getValue("filters")),
        items = json.list("items").map(::publicItemOf),
        total = json.required("total").toInt(),
    )
}

// The server's public items have no notes and no owner, and this type has no place for either.
private fun publicItemOf(json: JsonElement) =
    PublicItem(
        id = json.required("id"),
        title = json.required("title"),
        mediaType = MediaType.entries.first { it.wire == json.required("mediaType") },
        status = Status.entries.first { it.wire == json.required("status") },
        favorite =
            json.jsonObject
                .getValue("favorite")
                .jsonPrimitive.boolean,
        genres = json.strings("genres"),
        description = json.text("description"),
        year = json.int("year"),
        endYear = json.int("endYear"),
        runtime = json.int("runtime"),
        coverUrl = json.text("coverUrl"),
        // Null for a film and for a show nothing is ticked on; an older server sends neither.
        lastEpisode =
            (json.jsonObject["lastEpisode"] as? JsonObject)?.let(::refOf),
    )

private fun refOf(json: JsonElement) = EpisodeRef(json.required("season").toInt(), json.required("number").toInt())

private fun millis(time: String) = OffsetDateTime.parse(time).toInstant().toEpochMilli()
