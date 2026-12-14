package app.lumiere.core.telegram

import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.media.field
import app.lumiere.core.media.int
import app.lumiere.core.media.list
import app.lumiere.core.media.long
import app.lumiere.core.media.text
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** A dated copy left in the chat, and never edited since. [day] is "2026-12-14". */
data class Snapshot(
    val day: String,
    val fileId: String,
    val titles: Int,
)

/** What the pinned library says about the chat, so another phone can carry on where this one was. */
data class ChatIndex(
    /** The readable list's messages, by file name. */
    val lists: Map<String, Long> = emptyMap(),
    /** Oldest first. */
    val snapshots: List<Snapshot> = emptyList(),
)

/** The connection to a chat: where things are in it, what was last sent, and how to send. */
data class TelegramState(
    val chatId: Long,
    val bot: String,
    /** The day the last snapshot was left, or the connection made: "2026-12-14". */
    val snapshotDay: String,
    /** Changes up to this time have been posted, or were never to be. */
    val postedUpTo: Long,
    /** The pinned message holding the library, once there is one. */
    val library: Long? = null,
    val index: ChatIndex = ChatIndex(),
    /** How many titles the pinned library holds. */
    val titles: Int? = null,
    val sentAt: Long? = null,
    /** Tells whether the library has changed since it was sent. */
    val sent: String? = null,
    /** Why the last try failed. */
    val error: String? = null,
    /** Telegram refused, and nothing more is tried until the person asks. */
    val stopped: Boolean = false,
    /** Sending would shrink the pinned library badly, so the person is asked first. */
    val held: Boolean = false,
    val every: BackupEvery = BackupEvery.WEEKLY,
    val readableList: Boolean = true,
    val postChanges: Boolean = false,
)

/** Where the connection is kept. The token and passphrase are secrets, and are kept sealed. */
interface TelegramStore {
    suspend fun state(): TelegramState?

    /** Changes the state in one step, so that nothing written meanwhile is lost. */
    suspend fun update(change: (TelegramState?) -> TelegramState?)

    suspend fun token(): String?

    suspend fun passphrase(): String?

    suspend fun keep(
        token: String?,
        passphrase: String?,
    )
}

internal fun ChatIndex.json(): JsonObject =
    buildJsonObject {
        putJsonObject("lists") { lists.forEach { (name, id) -> put(name, id) } }
        put(
            "snapshots",
            buildJsonArray {
                snapshots.forEach {
                    add(
                        buildJsonObject {
                            put("day", it.day)
                            put("fileId", it.fileId)
                            put("titles", it.titles)
                        },
                    )
                }
            },
        )
    }

internal fun chatIndex(json: JsonElement): ChatIndex =
    ChatIndex(
        lists =
            json
                .field("lists")
                .let { it!!.jsonObject }
                .mapValues { it.value.jsonPrimitive.long },
        snapshots = json.list("snapshots").map { Snapshot(it.text("day")!!, it.text("fileId")!!, it.int("titles")!!) },
    )

/** The state as one line of text, for wherever settings are kept. */
fun TelegramState.text(): String =
    buildJsonObject {
        put("chatId", chatId)
        put("bot", bot)
        put("snapshotDay", snapshotDay)
        put("postedUpTo", postedUpTo)
        library?.let { put("library", it) }
        put("index", index.json())
        titles?.let { put("titles", it) }
        sentAt?.let { put("sentAt", it) }
        sent?.let { put("sent", it) }
        error?.let { put("error", it) }
        put("stopped", stopped)
        put("held", held)
        put("every", every.name)
        put("readableList", readableList)
        put("postChanges", postChanges)
    }.toString()

/** The state [text] holds, or null if it holds none. */
fun telegramState(text: String): TelegramState? =
    runCatching {
        val json = Json.parseToJsonElement(text)
        TelegramState(
            chatId = json.long("chatId")!!,
            bot = json.text("bot")!!,
            snapshotDay = json.text("snapshotDay")!!,
            postedUpTo = json.long("postedUpTo")!!,
            library = json.long("library"),
            index = chatIndex(json.field("index")!!),
            titles = json.int("titles"),
            sentAt = json.long("sentAt"),
            sent = json.text("sent"),
            error = json.text("error"),
            stopped = json.text("stopped") == "true",
            held = json.text("held") == "true",
            every = BackupEvery.of(json.text("every")),
            readableList = json.text("readableList") == "true",
            postChanges = json.text("postChanges") == "true",
        )
    }.getOrNull()
