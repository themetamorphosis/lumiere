package app.lumiere.core.telegram

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.rules.ExternalResource
import java.util.Collections

/**
 * Telegram's Bot API on this machine, for one bot and the chat with it: it keeps
 * what was sent, edited and pinned, and answers in the shapes Telegram does.
 */
class FakeTelegram : ExternalResource() {
    private val server = MockWebServer()

    /** One message in the chat: a document, or, with no [name], a line of text. */
    class Message(
        val id: Long,
        var name: String?,
        var bytes: ByteArray,
        /** The caption of a document, or the words of a message. */
        var text: String,
        var fileId: String,
    )

    var token = "123456:secret-token"
    var botName = "my_library_bot"
    var chatId = 4242L

    /** Whether the person has pressed Start, so that the bot has heard from a chat. */
    var started = true

    val messages: MutableList<Message> = Collections.synchronizedList(mutableListOf())
    val pinned: MutableList<Long> = Collections.synchronizedList(mutableListOf())

    /** The methods asked for, in order. */
    val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** Answers given, once each, instead of the real one to a method. */
    private val scripted = mutableMapOf<String, ArrayDeque<MockResponse>>()
    private val files = mutableMapOf<String, ByteArray>()
    private var next = 100L

    /** Whether Telegram can be reached at all. */
    var down = false

    val base: String get() = server.url("/").toString().removeSuffix("/")

    override fun before() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = reply(request)
            }
        server.start()
    }

    override fun after() = server.close()

    fun close() = after()

    fun start() = before()

    /** The next call to [method] is refused. */
    fun refuse(
        method: String,
        code: Int,
        description: String,
        retryAfter: Int? = null,
    ) {
        val wait = retryAfter?.let { ""","parameters":{"retry_after":$it}""" }.orEmpty()
        answer(method, MockResponse(code = code, body = """{"ok":false,"error_code":$code,"description":"$description"$wait}"""))
    }

    fun answer(
        method: String,
        response: MockResponse,
    ) {
        scripted.getOrPut(method) { ArrayDeque() }.add(response)
    }

    fun message(id: Long): Message? = messages.firstOrNull { it.id == id }

    /** The messages that are documents whose name starts with [prefix]. */
    fun documents(prefix: String = ""): List<Message> = messages.filter { it.name?.startsWith(prefix) == true }

    /** The lines of text posted. */
    fun posts(): List<String> = messages.filter { it.name == null }.map { it.text }

    /** As if the person deleted it in Telegram. */
    fun delete(id: Long) {
        messages.removeAll { it.id == id }
        pinned.remove(id)
    }

    @Synchronized
    private fun reply(request: RecordedRequest): MockResponse {
        if (down) return MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        val path = request.url.encodedPath
        if (path.startsWith("/file/bot$token/")) {
            val id = path.substringAfterLast('/')
            val bytes = messages.firstOrNull { it.fileId == id }?.bytes ?: files[id] ?: return MockResponse(code = 404)
            return MockResponse.Builder().body(Buffer().write(bytes)).build()
        }
        val method = path.substringAfterLast('/')
        asked += method
        scripted[method]?.removeFirstOrNull()?.let { return it }
        if (path != "/bot$token/$method") return error(401, "Unauthorized")
        val sent = parts(request)

        fun said(name: String) = sent[name]?.second?.decodeToString()

        return when (method) {
            "getMe" -> {
                ok("""{"id":1,"is_bot":true,"username":"$botName"}""")
            }

            "getUpdates" -> {
                if (started) {
                    ok("""[{"update_id":1,"message":{"message_id":1,"text":"/start","chat":{"id":$chatId,"type":"private"}}}]""")
                } else {
                    ok("[]")
                }
            }

            "getChat" -> {
                // The one Telegram gives is the pinned message sent last.
                val top = pinned.maxOrNull()?.let { message(it) }
                val told = top?.let { ""","pinned_message":${shown(it)}""" }.orEmpty()
                ok("""{"id":$chatId,"type":"private"$told}""")
            }

            "sendDocument" -> {
                val (name, bytes) = sent.getValue("document")
                val message = Message(next++, name, bytes, said("caption").orEmpty(), "")
                keep(message, bytes)
                messages += message
                ok(shown(message))
            }

            "editMessageMedia" -> {
                val message = message(said("message_id")!!.toLong()) ?: return error(400, "Bad Request: message to edit not found")
                val (name, bytes) = sent.getValue("file")
                message.name = name
                message.bytes = bytes
                message.text =
                    CAPTION
                        .find(said("media")!!)
                        ?.groupValues
                        ?.get(1)
                        .orEmpty()
                keep(message, bytes)
                ok(shown(message))
            }

            "pinChatMessage" -> {
                val id = said("message_id")!!.toLong()
                message(id) ?: return error(400, "Bad Request: message to pin not found")
                if (id !in pinned) pinned += id
                ok("true")
            }

            "unpinChatMessage" -> {
                pinned.remove(said("message_id")!!.toLong())
                ok("true")
            }

            "sendMessage" -> {
                val message = Message(next++, null, ByteArray(0), said("text").orEmpty(), "")
                messages += message
                ok(shown(message))
            }

            "getFile" -> {
                val id = said("file_id")!!
                if (id in files) ok("""{"file_id":"$id","file_path":"documents/$id"}""") else error(400, "Bad Request: invalid file_id")
            }

            else -> {
                error(404, "Not Found")
            }
        }
    }

    private fun keep(
        message: Message,
        bytes: ByteArray,
    ) {
        message.fileId = "file-${message.id}-${files.size}"
        files[message.fileId] = bytes
    }

    private fun shown(message: Message): String {
        val document =
            message.name?.let {
                ""","document":{"file_name":"$it","file_id":"${message.fileId}"},"caption":"${message.text}""""
            }
        return """{"message_id":${message.id},"chat":{"id":$chatId,"type":"private"}${document.orEmpty()}}"""
    }

    private fun ok(result: String) = MockResponse(body = """{"ok":true,"result":$result}""")

    private fun error(
        code: Int,
        description: String,
    ) = MockResponse(code = code, body = """{"ok":false,"error_code":$code,"description":"$description"}""")

    // The fields of a form or multipart body, each with its file name if it has one.
    private fun parts(request: RecordedRequest): Map<String, Pair<String?, ByteArray>> {
        val type = request.headers["Content-Type"].orEmpty()
        val body = request.body?.toByteArray() ?: return emptyMap()
        val text = String(body, Charsets.ISO_8859_1)
        if (!type.startsWith("multipart/")) {
            return request.url
                .newBuilder()
                .encodedQuery(text)
                .build()
                .let { form ->
                    form.queryParameterNames.associateWith { null to form.queryParameter(it)!!.toByteArray() }
                }
        }
        return text
            .split("--" + type.substringAfter("boundary="))
            .mapNotNull { part ->
                val head = part.substringBefore("\r\n\r\n", "")
                val name = NAME.find(head)?.groupValues?.get(1) ?: return@mapNotNull null
                val content = part.substringAfter("\r\n\r\n").removeSuffix("\r\n")
                name to (FILENAME.find(head)?.groupValues?.get(1) to content.toByteArray(Charsets.ISO_8859_1))
            }.toMap()
    }

    private companion object {
        val NAME = Regex("""[ ;]name="([^"]*)"""")
        val FILENAME = Regex("""filename="([^"]*)"""")
        val CAPTION = Regex(""""caption":"([^"]*)"""")
    }
}
