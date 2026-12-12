package app.lumiere.core.api

import app.lumiere.core.media.field
import app.lumiere.core.media.int
import app.lumiere.core.media.list
import app.lumiere.core.media.text
import app.lumiere.core.model.MediaType
import app.lumiere.core.social.Attachment
import app.lumiere.core.social.Conversation
import app.lumiere.core.social.Found
import app.lumiere.core.social.Friend
import app.lumiere.core.social.FriendRequest
import app.lumiere.core.social.Message
import app.lumiere.core.social.Overview
import app.lumiere.core.social.Person
import app.lumiere.core.social.Relationship
import app.lumiere.core.social.Thread
import kotlinx.serialization.json.JsonElement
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

suspend fun LumiereApi.friends(): ApiResult<Overview> =
    call("GET", "friends") { json ->
        Overview(json.list("friends").map(::friendOf), json.list("incoming").map(::requestOf), json.list("outgoing").map(::requestOf))
    }

/** People whose handle starts with [text] (two characters at least), each with how they stand to you. */
suspend fun LumiereApi.searchPeople(text: String): ApiResult<List<Found>> =
    call("GET", "friends/search", query = mapOf("q" to text.trim())) { json ->
        json.list("results").map { Found(personOf(it), relationshipOf(it.required("relationship"))) }
    }

suspend fun LumiereApi.sendRequest(handle: String): ApiResult<FriendRequest> {
    val body = buildJsonObject { put("handle", handle.trim().trimStart('@').lowercase()) }
    return call("POST", "friends/requests", body.body(), read = ::requestOf)
}

suspend fun LumiereApi.accept(requestId: String): ApiResult<Friend> =
    call("POST", "friends/requests/$requestId/accept", buildJsonObject {}.body(), read = ::friendOf)

/** Declines a request to you, or takes back one of yours. */
suspend fun LumiereApi.decline(requestId: String): ApiResult<Unit> = call("DELETE", "friends/requests/$requestId") {}

suspend fun LumiereApi.removeFriend(userId: String): ApiResult<Unit> = call("DELETE", "friends/$userId") {}

suspend fun LumiereApi.conversations(): ApiResult<List<Conversation>> =
    call("GET", "messages") { json ->
        json.list("conversations").map {
            Conversation(personOf(it.jsonObject.getValue("user")), it.field("lastMessage")?.let(::messageOf), it.required("unread").toInt())
        }
    }

/** The latest page of a conversation, or the page [before] a message, or what came [since] one. */
suspend fun LumiereApi.thread(
    friendId: String,
    before: String? = null,
    since: String? = null,
): ApiResult<Thread> {
    val query = listOfNotNull(before?.let { "before" to it }, since?.let { "since" to it }).toMap()
    return call("GET", "messages/$friendId", query = query) { json ->
        Thread(
            json.list("messages").map(::messageOf),
            json.jsonObject
                .getValue("has_more")
                .jsonPrimitive.boolean,
        )
    }
}

/** Sends [text] (blank for none) and, when given, a title. */
suspend fun LumiereApi.send(
    friendId: String,
    text: String,
    attachment: Attachment? = null,
): ApiResult<Message> {
    val body =
        buildJsonObject {
            put("body", text.trim().ifEmpty { null })
            if (attachment != null) {
                put(
                    "attachment",
                    buildJsonObject {
                        put("title", attachment.title)
                        put("mediaType", attachment.mediaType.wire)
                        put("year", attachment.year)
                        put("coverUrl", attachment.coverUrl)
                    },
                )
            }
        }
    return call("POST", "messages/$friendId", body.body(), read = ::messageOf)
}

/** Marks everything they sent you as read, and says how many were new. */
suspend fun LumiereApi.markRead(friendId: String): ApiResult<Int> =
    call("POST", "messages/$friendId/read", buildJsonObject {}.body()) { it.required("marked").toInt() }

/** How many messages wait for you, for the badge. */
suspend fun LumiereApi.unread(): ApiResult<Int> = call("GET", "messages/unread") { it.required("unread").toInt() }

private fun kotlinx.serialization.json.JsonObject.body(): RequestBody = toString().toRequestBody(JSON_TYPE)

private fun personOf(json: JsonElement) = Person(json.required("id"), json.text("handle"), json.text("name"), json.text("image"))

private fun relationshipOf(wire: String) = Relationship.entries.first { it.wire == wire }

private fun friendOf(json: JsonElement) =
    Friend(
        personOf(json.jsonObject.getValue("user")),
        json.required("friendshipId"),
        json.text("since")?.let(::millis),
        json.required("unread").toInt(),
    )

private fun requestOf(json: JsonElement) =
    FriendRequest(json.required("id"), personOf(json.jsonObject.getValue("user")), json.text("createdAt")?.let(::millis))

private fun messageOf(json: JsonElement) =
    Message(
        id = json.required("id"),
        from = json.required("senderId"),
        to = json.required("recipientId"),
        body = json.text("body"),
        attachment = json.field("attachment")?.let(::attachmentOf),
        readAt = json.text("readAt")?.let(::millis),
        createdAt = millis(json.required("createdAt")),
    )

private fun attachmentOf(json: JsonElement) =
    Attachment(
        json.required("title"),
        MediaType.entries.first {
            it.wire == json.required("mediaType")
        },
        json.int("year"),
        json.text("coverUrl"),
    )

private fun millis(time: String) = OffsetDateTime.parse(time).toInstant().toEpochMilli()
