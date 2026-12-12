package app.lumiere.core.api

import app.lumiere.core.auth.TokenStore
import app.lumiere.core.auth.Tokens
import app.lumiere.core.media.field
import app.lumiere.core.media.list
import app.lumiere.core.media.text
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

// Long enough for an avatar to go up on a slow connection.
private const val TIMEOUT_SECONDS = 30L
private const val STREAM_SILENCE_SECONDS = 60L
private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

/** A signed-in person, as the server describes them. */
data class Account(
    val id: String,
    val email: String,
    val name: String?,
    /** The avatar's address, often on the server itself ("/uploads/…"). */
    val image: String?,
    val handle: String?,
    val admin: Boolean,
)

/** A new name and handle; blank clears either. */
data class ProfileChange(
    val name: String,
    val handle: String,
)

// What came back from one request.
private class Reply(
    val code: Int,
    val body: String,
    val retryAfter: String?,
)

private sealed interface Renewal {
    class Fresh(
        val tokens: Tokens,
    ) : Renewal

    class Not(
        val problem: ApiResult.Problem,
    ) : Renewal
}

/**
 * A Lumière server's API at [address] (".../api/v1"), with the session in
 * [tokens]. A call refused for an expired access token renews it once and
 * tries again; a session that cannot be renewed, or an account that has been
 * suspended, is forgotten and announced on [signedOut].
 */
class LumiereApi(
    private val address: suspend () -> String,
    private val tokens: TokenStore,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    // An answer can take minutes to finish, so the whole-call limit is lifted; a silence still ends it.
    private val streaming: OkHttpClient =
        client
            .newBuilder()
            .callTimeout(0, TimeUnit.SECONDS)
            .readTimeout(STREAM_SILENCE_SECONDS, TimeUnit.SECONDS)
            .build(),
) {
    private val renewing = Mutex()
    private val ended = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** Says why, whenever the session ends without the person signing out. */
    val signedOut: SharedFlow<String> = ended.asSharedFlow()

    /** Signs in with the server's password form, and keeps the session. */
    suspend fun login(
        email: String,
        password: String,
    ): ApiResult<Tokens> {
        val form =
            FormBody
                .Builder()
                .add("username", email.trim())
                .add("password", password)
                .build()
        val base = base() ?: return ApiResult.Failure(0, NO_SERVER)
        val result = callAt(base, "POST", "auth/login", form, authed = false) { tokensOf(it, base) }
        if (result is ApiResult.Ok) tokens.write(result.value)
        return result
    }

    /** Creates an account and signs straight in. */
    suspend fun register(
        email: String,
        password: String,
        name: String?,
    ): ApiResult<Account> {
        val body =
            buildJsonObject {
                put("email", email.trim())
                put("password", password)
                val named = name.orEmpty().trim()
                if (named.isNotEmpty()) put("name", named)
            }
        val base = base() ?: return ApiResult.Failure(0, NO_SERVER)
        val result =
            callAt(base, "POST", "auth/register", body.request(), mapOf("create_session" to "true"), authed = false) {
                tokensOf(it.jsonObject.getValue("session"), base) to accountOf(it.jsonObject.getValue("user"))
            }
        if (result !is ApiResult.Ok) return result as ApiResult.Problem
        tokens.write(result.value.first)
        return ApiResult.Ok(result.value.second)
    }

    /** Ends the session on the server if it can be reached, and forgets it here either way. */
    suspend fun logout() {
        val held = tokens.read() ?: return
        val body = buildJsonObject { put("refresh_token", held.refresh) }.request()
        // Only the server that issued the session is told; any other must not see its refresh token.
        base()?.takeIf { it.toString() == held.server }?.let { exchange(it.at("auth/logout"), "POST", body, held.access) }
        forget()
    }

    /** Asks for a reset link by email. The server says yes even to an address it does not know. */
    suspend fun requestReset(email: String): ApiResult<Unit> =
        call("POST", "auth/password-reset/request", buildJsonObject { put("email", email.trim()) }.request(), authed = false) {}

    /** Sets a new password with the token from a reset link. */
    suspend fun confirmReset(
        token: String,
        password: String,
    ): ApiResult<Unit> {
        val body =
            buildJsonObject {
                put("token", token)
                put("password", password)
            }
        return call("POST", "auth/password-reset/confirm", body.request(), authed = false) {}
    }

    suspend fun me(): ApiResult<Account> = call("GET", "auth/me", read = ::accountOf)

    suspend fun updateMe(change: ProfileChange): ApiResult<Account> {
        val body =
            buildJsonObject {
                put("name", change.name.trim().ifEmpty { null })
                put("handle", change.handle.trim().ifEmpty { null })
            }
        return call("PATCH", "auth/me", body.request(), read = ::accountOf)
    }

    /** Replaces the avatar with a picture of type [mime], and says its new address. */
    suspend fun uploadAvatar(
        bytes: ByteArray,
        mime: String,
    ): ApiResult<String> {
        val body =
            MultipartBody
                .Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", "avatar", bytes.toRequestBody(mime.toMediaType()))
                .build()
        return call("POST", "upload", body) { it.required("imageUrl") }
    }

    /** One request to [path] (under the API's address), read by [read] when it succeeds. */
    internal suspend fun <T> call(
        method: String,
        path: String,
        body: RequestBody? = null,
        query: Map<String, String> = emptyMap(),
        authed: Boolean = true,
        read: (JsonElement) -> T,
    ): ApiResult<T> {
        val base = base() ?: return ApiResult.Failure(0, NO_SERVER)
        return callAt(base, method, path, body, query, authed, read)
    }

    private suspend fun <T> callAt(
        base: HttpUrl,
        method: String,
        path: String,
        body: RequestBody? = null,
        query: Map<String, String> = emptyMap(),
        authed: Boolean = true,
        read: (JsonElement) -> T,
    ): ApiResult<T> {
        val url = base.at(path, query)
        if (!authed) return answer(exchange(url, method, body, null) ?: return ApiResult.Offline, read)
        return withSession(base, { exchange(url, method, body, it) }) { answer(it, read) }
    }

    /**
     * POSTs [body] to [path] and hands every `data:` line of the Server-Sent Events it answers
     * with to [onData] as it arrives. Ok once the stream ends, cut short or not: the caller
     * decides whether what it got was complete.
     */
    internal suspend fun stream(
        path: String,
        body: RequestBody,
        onData: (String) -> Unit,
    ): ApiResult<Unit> {
        val base = base() ?: return ApiResult.Failure(0, NO_SERVER)
        val url = base.at(path)
        return withSession(base, { open(url, body, it, onData) }) { if (it.code / 100 == 2) ApiResult.Ok(Unit) else problemOf(it) }
    }

    // Sends with the session's token, renewing it once if the server says it has expired.
    private suspend fun <T> withSession(
        base: HttpUrl,
        send: suspend (String) -> Reply?,
        finish: (Reply) -> ApiResult<T>,
    ): ApiResult<T> {
        val held = tokens.read() ?: return end(SESSION_ENDED)
        if (held.server != base.toString()) return ApiResult.Failure(0, OTHER_SERVER)
        var reply = send(held.access) ?: return ApiResult.Offline
        if (reply.code == 401) {
            val renewal = renew(held, base)
            if (renewal is Renewal.Not) return renewal.problem
            reply = send((renewal as Renewal.Fresh).tokens.access) ?: return ApiResult.Offline
            if (reply.code == 401) return end(SESSION_ENDED)
        }
        // Only a suspended account is refused outright once signed in.
        if (reply.code == 403) {
            val said = detailOf(reply)
            return end(if (said is JsonPrimitive) said.content else SUSPENDED)
        }
        return finish(reply)
    }

    // Renews [stale] unless another call already has; one renewal at a time.
    private suspend fun renew(
        stale: Tokens,
        base: HttpUrl,
    ): Renewal =
        renewing.withLock {
            val now = tokens.read()
            if (now != stale) return@withLock if (now == null) Renewal.Not(end(SESSION_ENDED)) else Renewal.Fresh(now)
            val body = buildJsonObject { put("refresh_token", stale.refresh) }.request()
            val reply = exchange(base.at("auth/refresh"), "POST", body, null) ?: return@withLock Renewal.Not(ApiResult.Offline)
            when (val answered = answer(reply) { tokensOf(it, base) }) {
                is ApiResult.Ok -> {
                    tokens.write(answered.value)
                    Renewal.Fresh(answered.value)
                }

                // Revoked or expired: the session is over.
                else -> {
                    if (reply.code == 400 ||
                        reply.code == 401
                    ) {
                        Renewal.Not(end(SESSION_ENDED))
                    } else {
                        Renewal.Not(answered as ApiResult.Problem)
                    }
                }
            }
        }

    private suspend fun end(message: String): ApiResult.SignedOut {
        forget()
        ended.tryEmit(message)
        return ApiResult.SignedOut(message)
    }

    private suspend fun forget() {
        tokens.write(null)
        tokens.writeProfile(null)
    }

    private suspend fun base(): HttpUrl? =
        address()
            .trim()
            .trimEnd('/')
            .toHttpUrlOrNull()

    private fun HttpUrl.at(
        path: String,
        query: Map<String, String> = emptyMap(),
    ): HttpUrl {
        val url = newBuilder().addPathSegments(path)
        query.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return url.build()
    }

    private suspend fun exchange(
        url: HttpUrl,
        method: String,
        body: RequestBody?,
        access: String?,
    ): Reply? =
        withContext(io) {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .method(method, body)
                    .header("Accept", "application/json")
            if (access != null) request.header("Authorization", "Bearer $access")
            try {
                client.newCall(request.build()).execute().use { Reply(it.code, it.body.string(), it.header("Retry-After")) }
            } catch (_: IOException) {
                null
            }
        }

    // One streamed request. A failure answer is read whole; a good one is read line by line, and a
    // connection that drops part-way just ends the lines (null only when nothing was answered).
    private suspend fun open(
        url: HttpUrl,
        body: RequestBody,
        access: String,
        onData: (String) -> Unit,
    ): Reply? =
        withContext(io) {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .post(body)
                    .header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer $access")
                    .build()
            try {
                streaming.newCall(request).execute().use { res ->
                    if (res.code / 100 != 2) return@use Reply(res.code, res.body.string(), res.header("Retry-After"))
                    try {
                        val source = res.body.source()
                        while (true) {
                            val line = source.readUtf8Line() ?: break
                            if (line.startsWith("data: ")) onData(line.removePrefix("data: "))
                        }
                    } catch (_: IOException) {
                        // Cut short: the lines so far stand.
                    }
                    Reply(res.code, "", null)
                }
            } catch (_: IOException) {
                null
            }
        }

    private fun <T> answer(
        reply: Reply,
        read: (JsonElement) -> T,
    ): ApiResult<T> {
        if (reply.code / 100 != 2) return problemOf(reply)
        return runCatching { ApiResult.Ok(read(Json.parseToJsonElement(reply.body))) }
            .getOrElse { ApiResult.Failure(reply.code, SERVER_TROUBLE) }
    }

    // The server's errors are FastAPI's: {"detail": "..."}, or a list of field errors.
    private fun problemOf(reply: Reply): ApiResult.Failure {
        val detail = detailOf(reply)
        val fields = runCatching { (detail as JsonArray).associate(::fieldError) }.getOrDefault(emptyMap())
        val message =
            when {
                reply.code == 500 -> SERVER_TROUBLE
                detail is JsonPrimitive -> detail.content
                fields.isNotEmpty() -> fields.values.first()
                reply.code > 500 -> SERVER_TROUBLE
                else -> "The server said no (${reply.code})."
            }
        return ApiResult.Failure(reply.code, message, fields, reply.retryAfter?.toIntOrNull())
    }
}

private fun detailOf(reply: Reply): JsonElement? = runCatching { Json.parseToJsonElement(reply.body).field("detail") }.getOrNull()

// {"loc": ["body", "email"], "msg": "..."}: named by the last part of where.
private fun fieldError(error: JsonElement): Pair<String, String> {
    val loc = error.list("loc")
    val name = if (loc.isEmpty()) "body" else loc.last().jsonPrimitive.content
    return name to error.required("msg")
}

private fun JsonObject.request(): RequestBody = toString().toRequestBody(JSON_TYPE)

internal fun JsonElement.required(name: String): String = jsonObject.getValue(name).jsonPrimitive.content

private fun tokensOf(
    json: JsonElement,
    base: HttpUrl,
) = Tokens(json.required("access_token"), json.required("refresh_token"), base.toString())

internal fun accountOf(json: JsonElement) =
    Account(
        id = json.required("id"),
        email = json.required("email"),
        name = json.text("name"),
        image = json.text("image"),
        handle = json.text("handle"),
        admin = json.text("role") == "admin",
    )
