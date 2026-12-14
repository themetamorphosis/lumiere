package app.lumiere.core.telegram

import app.lumiere.core.api.ApiResult
import app.lumiere.core.backup.WRONG_PASSPHRASE
import app.lumiere.core.backup.isLocked
import app.lumiere.core.backup.unlocked
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipInputStream

const val BAD_TOKEN = "That token isn't right. Copy the whole of it from @BotFather."
const val NEEDS_PASSPHRASE =
    "The backup in this chat is locked. Type its passphrase, or unpin it in Telegram to start afresh."

// A number, a colon and a key, as BotFather writes it, standing as a word of its own.
private val TOKEN = Regex("(?<!\\S)[0-9]+:[A-Za-z0-9_-]+(?!\\S)")

/** How connecting went. */
sealed interface Linked {
    data class Done(
        val bot: String,
    ) : Linked

    /** The bot has heard from nobody yet. */
    data class PressStart(
        val bot: String,
    ) : Linked

    data class Refused(
        val reason: String,
    ) : Linked
}

/** Connecting a bot's chat, and letting it go. */
class TelegramLink(
    private val store: TelegramStore,
    private val api: (String) -> TelegramApi,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    /**
     * Finds the chat of the bot [token] belongs to. A library already pinned
     * there is taken up rather than written over; if it is locked,
     * [passphrase] has to open it.
     */
    suspend fun connect(
        token: String,
        passphrase: String? = null,
    ): Linked {
        // The whole of BotFather's message may be pasted; a time in it looks alike, but is shorter.
        val typed = TOKEN.findAll(token).map { it.value }.maxByOrNull { it.length } ?: return Linked.Refused(BAD_TOKEN)
        val bot = api(typed)
        val name =
            when (val answer = bot.botName()) {
                is ApiResult.Ok -> {
                    answer.value
                }

                is ApiResult.Failure -> {
                    return Linked.Refused(if (answer.status == 401 || answer.status == 404) BAD_TOKEN else answer.message)
                }

                else -> {
                    return Linked.Refused((answer as ApiResult.Problem).message)
                }
            }
        val chat =
            when (val answer = bot.chat()) {
                is ApiResult.Ok -> answer.value ?: return Linked.PressStart(name)
                else -> return Linked.Refused((answer as ApiResult.Problem).message)
            }
        val pinned =
            when (val answer = bot.pinned(chat)) {
                is ApiResult.Ok -> answer.value?.takeIf { it.fileName == LIBRARY_FILE }
                else -> return Linked.Refused((answer as ApiResult.Problem).message)
            }
        val secret = passphrase?.ifEmpty { null }
        var index = ChatIndex()
        if (pinned != null) {
            val bytes =
                when (val answer = bot.download(pinned.fileId!!)) {
                    is ApiResult.Ok -> answer.value
                    else -> return Linked.Refused((answer as ApiResult.Problem).message)
                }
            val plain =
                if (!isLocked(bytes)) {
                    bytes
                } else {
                    if (secret == null) return Linked.Refused(NEEDS_PASSPHRASE)
                    unlocked(bytes, secret) ?: return Linked.Refused(WRONG_PASSPHRASE)
                }
            index = indexIn(plain)
        }
        store.keep(typed, secret)
        store.update {
            TelegramState(
                chatId = chat,
                bot = name,
                snapshotDay = "${Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()}",
                postedUpTo = now(),
                library = pinned?.messageId,
                index = index,
                titles = pinned?.let { countIn(it.caption) },
            )
        }
        return Linked.Done(name)
    }

    /** Forgets the chat and the token. What is in the chat stays there. */
    suspend fun disconnect() {
        store.update { null }
        store.keep(null, null)
    }
}

/** What a library file says about its chat; nothing, if it says nothing that makes sense. */
internal fun indexIn(zip: ByteArray): ChatIndex =
    runCatching {
        // Read from memory, so there is nothing to close.
        val entries = ZipInputStream(ByteArrayInputStream(zip))
        val found = generateSequence { entries.nextEntry }.firstOrNull { it.name == INDEX }
        if (found == null) ChatIndex() else chatIndex(Json.parseToJsonElement(entries.readBytes().decodeToString()))
    }.getOrDefault(ChatIndex())
