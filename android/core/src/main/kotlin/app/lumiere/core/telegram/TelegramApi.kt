package app.lumiere.core.telegram

import app.lumiere.core.api.ApiResult
import app.lumiere.core.media.field
import app.lumiere.core.media.int
import app.lumiere.core.media.list
import app.lumiere.core.media.long
import app.lumiere.core.media.text
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

const val TELEGRAM = "https://api.telegram.org"
const val TELEGRAM_TROUBLE = "Telegram had a problem. Try again in a moment."
const val TELEGRAM_TOO_BIG = "That file is too big to be a library."

// Bots cannot download more than this.
private const val BIGGEST_DOWNLOAD = 20L * 1024 * 1024

// Longer waits than this are left to whoever is asking.
private const val LONGEST_WAIT_SECONDS = 60
private const val TIMEOUT_SECONDS = 60L
private const val TOO_MANY = 429
private val OCTETS = "application/octet-stream".toMediaType()

/** A message in the chat, as far as the backup cares. */
data class Pinned(
    val messageId: Long,
    val fileName: String?,
    val fileId: String?,
    val caption: String,
)

/** A document as Telegram took it. */
data class Sent(
    val messageId: Long,
    val fileId: String,
)

/**
 * The parts of Telegram's Bot API the backup uses, for the bot [token] belongs
 * to. The token is part of every address, so no address is ever logged or shown.
 */
class TelegramApi(
    private val token: String,
    private val base: String = TELEGRAM,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val biggest: Long = BIGGEST_DOWNLOAD,
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun botName(): ApiResult<String> = call("getMe") { it.text("username")!! }

    /** The private chat that last wrote to the bot; null if none has (Start has not been pressed). */
    suspend fun chat(): ApiResult<Long?> =
        call("getUpdates") { result ->
            result
                .jsonArray
                .mapNotNull { it.field("message")?.field("chat") }
                .lastOrNull { it.text("type") == "private" }
                ?.long("id")
        }

    /** The pinned message sent last, if anything is pinned. */
    suspend fun pinned(chatId: Long): ApiResult<Pinned?> =
        call("getChat", form("chat_id" to "$chatId")) { result ->
            result.field("pinned_message")?.let { message ->
                val document = message.field("document")
                Pinned(
                    messageId = message.long("message_id")!!,
                    fileName = document?.text("file_name"),
                    fileId = document?.text("file_id"),
                    caption = message.text("caption").orEmpty(),
                )
            }
        }

    suspend fun sendDocument(
        chatId: Long,
        name: String,
        bytes: ByteArray,
        caption: String,
    ): ApiResult<Sent> {
        val body =
            multipart("chat_id" to "$chatId", "caption" to caption, "disable_notification" to "true")
                .addFormDataPart("document", name, bytes.toRequestBody(OCTETS))
                .build()
        return call("sendDocument", body, ::sent)
    }

    /** Replaces the document of a message already in the chat. */
    suspend fun editDocument(
        chatId: Long,
        messageId: Long,
        name: String,
        bytes: ByteArray,
        caption: String,
    ): ApiResult<Unit> {
        val media =
            buildJsonObject {
                put("type", "document")
                put("media", "attach://file")
                put("caption", caption)
            }
        val body =
            multipart("chat_id" to "$chatId", "message_id" to "$messageId", "media" to media.toString())
                .addFormDataPart("file", name, bytes.toRequestBody(OCTETS))
                .build()
        val done = call("editMessageMedia", body) {}
        // The same file again is as good as an edit.
        val same = done is ApiResult.Failure && "message is not modified" in done.message
        return if (same) ApiResult.Ok(Unit) else done
    }

    suspend fun pin(
        chatId: Long,
        messageId: Long,
    ): ApiResult<Unit> =
        call("pinChatMessage", form("chat_id" to "$chatId", "message_id" to "$messageId", "disable_notification" to "true")) {}

    suspend fun unpin(
        chatId: Long,
        messageId: Long,
    ): ApiResult<Unit> = call("unpinChatMessage", form("chat_id" to "$chatId", "message_id" to "$messageId")) {}

    /** Posts a line, in which `<i>` and `<b>` are honoured. */
    suspend fun post(
        chatId: Long,
        html: String,
    ): ApiResult<Unit> =
        call("sendMessage", form("chat_id" to "$chatId", "text" to html, "parse_mode" to "HTML", "disable_notification" to "true")) {}

    suspend fun download(fileId: String): ApiResult<ByteArray> {
        val found = call("getFile", form("file_id" to fileId)) { it.text("file_path")!! }
        if (found !is ApiResult.Ok) return found as ApiResult.Problem
        val url =
            base
                .toHttpUrl()
                .newBuilder()
                .addPathSegment("file")
                .addPathSegment("bot$token")
                .addPathSegments(found.value)
                .build()
        return withContext(io) {
            try {
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        ApiResult.Failure(response.code, TELEGRAM_TROUBLE)
                    } else {
                        val source = response.body.source()
                        if (source.request(biggest + 1)) ApiResult.Failure(0, TELEGRAM_TOO_BIG) else ApiResult.Ok(source.readByteArray())
                    }
                }
            } catch (_: IOException) {
                ApiResult.Offline
            }
        }
    }

    private fun sent(result: JsonElement) = Sent(result.long("message_id")!!, result.field("document")!!.text("file_id")!!)

    private fun form(vararg fields: Pair<String, String>): RequestBody =
        FormBody.Builder().apply { fields.forEach { add(it.first, it.second) } }.build()

    private fun multipart(vararg fields: Pair<String, String>): MultipartBody.Builder =
        MultipartBody.Builder().setType(MultipartBody.FORM).apply { fields.forEach { addFormDataPart(it.first, it.second) } }

    // Telegram says to wait when it is asked too much; once, for a short wait, is done here.
    private suspend fun <T> call(
        method: String,
        body: RequestBody? = null,
        read: (JsonElement) -> T,
    ): ApiResult<T> {
        val first = once(method, body, read)
        val seconds = (first as? ApiResult.Failure)?.retryAfter
        if (seconds == null || seconds > LONGEST_WAIT_SECONDS) return first
        wait(seconds * 1000L)
        return once(method, body, read)
    }

    private suspend fun <T> once(
        method: String,
        body: RequestBody?,
        read: (JsonElement) -> T,
    ): ApiResult<T> =
        withContext(io) {
            // A segment of its own, so nothing typed as a token can change where this goes.
            val url =
                base
                    .toHttpUrl()
                    .newBuilder()
                    .addPathSegment("bot$token")
                    .addPathSegment(method)
                    .build()
            val request = Request.Builder().url(url)
            if (body != null) request.post(body)
            try {
                client.newCall(request.build()).execute().use { response -> answer(response.code, response.body.string(), read) }
            } catch (_: IOException) {
                ApiResult.Offline
            }
        }

    // Anything that is not the shape promised fails somewhere in here.
    private fun <T> answer(
        code: Int,
        body: String,
        read: (JsonElement) -> T,
    ): ApiResult<T> =
        runCatching {
            val json = Json.parseToJsonElement(body)
            if (json.text("ok") == "true") {
                ApiResult.Ok(read(json.field("result")!!))
            } else {
                ApiResult.Failure(
                    code,
                    json.text("description") ?: TELEGRAM_TROUBLE,
                    retryAfter = json.field("parameters")?.int("retry_after").takeIf { code == TOO_MANY },
                )
            }
        }.getOrElse { ApiResult.Failure(code, TELEGRAM_TROUBLE) }
}
