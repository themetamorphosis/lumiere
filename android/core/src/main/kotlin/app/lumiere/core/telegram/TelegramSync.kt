package app.lumiere.core.telegram

import app.lumiere.core.api.ApiResult
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.BackupKind
import app.lumiere.core.backup.BackupSettings
import app.lumiere.core.backup.locked
import app.lumiere.core.backup.writeBackup
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.media.PosterStore
import app.lumiere.core.model.Item
import app.lumiere.core.progress.Watch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

const val TOKEN_REFUSED = "Telegram no longer accepts this bot's token. Disconnect, then connect again."
const val BOT_BLOCKED = "You blocked the bot. Unblock it in Telegram, then tap Send now."

internal const val INDEX = "telegram.json"

// A year of weekly copies.
private const val SNAPSHOTS = 52

// Far more changes than a burst of edits makes.
private const val RECENT = 100

/** How a try at sending ended. */
sealed interface SyncResult {
    /** The chat holds the library as it is now. */
    data object Sent : SyncResult

    /** There was nothing to send, or nowhere to send it. */
    data object Idle : SyncResult

    /** The library is so much smaller than what the chat holds that the person is asked first. */
    data object Held : SyncResult

    /** Telegram will not have it, and trying again will not help. */
    data class Stopped(
        val reason: String,
    ) : SyncResult

    /** It could not be done now; try again, after [retryAfter] seconds if Telegram said. */
    data class Later(
        val reason: String,
        val retryAfter: Int? = null,
    ) : SyncResult
}

private class Failed(
    val problem: ApiResult.Problem,
) : Exception()

private fun <T> ApiResult<T>.must(): T = if (this is ApiResult.Ok) value else throw Failed(this as ApiResult.Problem)

private fun ApiResult<*>.gone() = this is ApiResult.Failure && "message to edit not found" in message

// A wiped phone never overwrites the good copy.
private fun shrinks(
    now: Int,
    before: Int?,
) = before != null && (now * 2 < before)

/**
 * Sends the library to the chat: the pinned file is edited in place, with the
 * readable list beside it, a dated copy now and then, and, if asked, a line for
 * each change. One send runs at a time.
 */
class TelegramSync(
    private val store: TelegramStore,
    /** The library that is in use, if one is. */
    private val source: suspend () -> LocalLibrary?,
    private val posters: PosterStore,
    private val settings: suspend () -> BackupSettings,
    /** Which app and version the file says wrote it. */
    private val app: String,
    private val api: (String) -> TelegramApi,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val seal: (ByteArray, String) -> ByteArray = { bytes, passphrase -> locked(bytes, passphrase) },
) {
    private val sending = Mutex()

    /**
     * Sends what has changed. [manual] is the person asking, which sends even
     * an unchanged library and tries again after Telegram has refused;
     * [anyway] is their yes to a library much smaller than the chat's.
     */
    suspend fun send(
        manual: Boolean = false,
        anyway: Boolean = false,
    ): SyncResult =
        sending.withLock {
            try {
                attempt(manual, anyway)
            } catch (failed: Failed) {
                failure(failed.problem)
            }
        }

    private suspend fun failure(problem: ApiResult.Problem): SyncResult {
        val refused = (problem as? ApiResult.Failure)?.status
        val stop =
            when (refused) {
                401 -> TOKEN_REFUSED
                403 -> BOT_BLOCKED
                else -> null
            }
        set { it.copy(error = stop ?: problem.message, stopped = stop != null) }
        return if (stop !=
            null
        ) {
            SyncResult.Stopped(stop)
        } else {
            SyncResult.Later(problem.message, (problem as? ApiResult.Failure)?.retryAfter)
        }
    }

    private suspend fun set(change: (TelegramState) -> TelegramState) = store.update { it?.let(change) }

    private suspend fun attempt(
        manual: Boolean,
        anyway: Boolean,
    ): SyncResult {
        var state = store.state() ?: return SyncResult.Idle
        val token = store.token() ?: return SyncResult.Idle
        if (state.stopped && !manual) return SyncResult.Stopped("${state.error}")
        val library = source() ?: return SyncResult.Idle
        val items = library.everything()
        val ticks = library.ticks()
        if (!anyway && shrinks(items.size, state.titles)) {
            set { it.copy(held = true, error = null) }
            return SyncResult.Held
        }
        val passphrase = store.passphrase()
        val listed = state.readableList && passphrase == null
        val fingerprint = fingerprint(items, ticks, listed, passphrase != null)
        if (!manual && !anyway && fingerprint == state.sent) {
            set { it.copy(held = false, error = null) }
            return SyncResult.Idle
        }
        val bot = api(token)
        val chat = state.chatId

        // The list first: Telegram hands back the pinned message sent last, which has to be the library.
        val wanted = if (listed) readableList(items, now(), zone(), ticks = ticks) else emptyList()
        for (file in wanted) {
            val bytes = file.text.toByteArray()
            val count = "Lumière · the list · ${caption(items.size, now(), zone()).substringAfter("Lumière · ")}"
            val at = state.index.lists[file.name]
            val edited = at?.let { bot.editDocument(chat, it, file.name, bytes, count) }
            if (edited != null && !edited.gone()) {
                edited.must()
            } else {
                val sent = bot.sendDocument(chat, file.name, bytes, count).must()
                bot.pin(chat, sent.messageId).must()
                state = state.copy(index = state.index.copy(lists = state.index.lists + (file.name to sent.messageId)))
                set { it.copy(index = state.index) }
            }
        }
        for ((name, at) in state.index.lists - wanted.map { it.name }.toSet()) {
            val edited = bot.editDocument(chat, at, name, LIST_OFF.toByteArray(), LIST_OFF)
            if (!edited.gone()) {
                edited.must()
                bot.unpin(chat, at).must()
            }
            state = state.copy(index = state.index.copy(lists = state.index.lists - name))
            set { it.copy(index = state.index) }
        }

        val today = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()
        val line = caption(items.size, now(), zone())
        if (state.every != BackupEvery.OFF && ChronoUnit.DAYS.between(LocalDate.parse(state.snapshotDay), today) >= state.every.days) {
            val copy = bot.sendDocument(chat, "lumiere-$today.lumiere", file(items, ticks, state.index, passphrase), line).must()
            val snapshots = (state.index.snapshots + Snapshot("$today", copy.fileId, items.size)).takeLast(SNAPSHOTS)
            state = state.copy(snapshotDay = "$today", index = state.index.copy(snapshots = snapshots))
            set { it.copy(snapshotDay = state.snapshotDay, index = state.index) }
        }

        pinLibrary(bot, state, file(items, ticks, state.index, passphrase), line)
        post(bot, state, library, items)
        set {
            it.copy(titles = items.size, sent = fingerprint, sentAt = now(), error = null, stopped = false, held = false)
        }
        return SyncResult.Sent
    }

    private suspend fun pinLibrary(
        bot: TelegramApi,
        state: TelegramState,
        bytes: ByteArray,
        line: String,
    ) {
        val chat = state.chatId
        val at = state.library
        val edited = at?.let { bot.editDocument(chat, it, LIBRARY_FILE, bytes, line) }
        var buried = false
        if (edited != null && !edited.gone()) {
            edited.must()
            val top = bot.pinned(chat).must()
            if (top?.messageId == at) return
            // A newer list is on top, so the library has to be sent again; else pinning it again will do.
            buried = top?.fileName?.startsWith(LIST_FILE) == true
            if (!buried) {
                bot.pin(chat, at).must()
                return
            }
        }
        val sent = bot.sendDocument(chat, LIBRARY_FILE, bytes, line).must()
        bot.pin(chat, sent.messageId).must()
        set { it.copy(library = sent.messageId) }
        // The old one stays in the chat, but is no longer the library.
        if (buried) bot.unpin(chat, at!!).must()
    }

    private suspend fun post(
        bot: TelegramApi,
        state: TelegramState,
        library: LocalLibrary,
        items: List<Item>,
    ) {
        val changes = library.recentActivity(RECENT).filter { it.at > state.postedUpTo && isPosted(it) }.reversed()
        if (changes.isEmpty()) return
        if (state.postChanges) changeMessages(changes, items).forEach { bot.post(state.chatId, it).must() }
        set { it.copy(postedUpTo = changes.last().at) }
    }

    // Posters never go: a bot cannot hand back more than 20 MB, and the catalogue has them.
    private suspend fun file(
        items: List<Item>,
        ticks: Map<String, List<Watch>>,
        index: ChatIndex,
        passphrase: String?,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        writeBackup(out, items, posters, settings(), BackupKind.NO_POSTERS, app, now(), ticks, mapOf(INDEX to index.json().toString()))
        return if (passphrase == null) out.toByteArray() else seal(out.toByteArray(), passphrase)
    }

    // The same titles, sent the same way, need not be sent again.
    private suspend fun fingerprint(
        items: List<Item>,
        ticks: Map<String, List<Watch>>,
        listed: Boolean,
        sealed: Boolean,
    ): String {
        val out = ByteArrayOutputStream()
        writeBackup(out, items, posters, settings(), BackupKind.JSON, app, 0, ticks)
        out.write("$listed $sealed".toByteArray())
        return MessageDigest.getInstance("SHA-256").digest(out.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
