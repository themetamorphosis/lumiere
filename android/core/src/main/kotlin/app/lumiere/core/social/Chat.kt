package app.lumiere.core.social

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.LumiereApi
import app.lumiere.core.api.markRead
import app.lumiere.core.api.send
import app.lumiere.core.api.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val MESSAGE_MAX = 2000

/** What a conversation shows: [loaded] once it has been asked for, so an empty one is not said too soon; [problem] is the last thing that went wrong, shown calmly above the messages. */
data class ChatState(
    val messages: List<Message> = emptyList(),
    val hasMore: Boolean = false,
    val problem: String? = null,
    val loaded: Boolean = false,
)

/**
 * One conversation with a friend. Messages are kept oldest first; opening it, and
 * every [check] after, marks what they sent as read and calls [onRead].
 */
class Chat(
    private val api: LumiereApi,
    val friend: Person,
    private val me: String,
    private val now: () -> Long,
    private val onRead: suspend () -> Unit,
) {
    private val held = Messages()
    private val lock = Mutex()
    private val current = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = current.asStateFlow()
    private var more = false

    private fun publish(problem: String?) {
        current.value = ChatState(held.all, more, problem, loaded = true)
    }

    /** Loads the latest page. A person who is not your friend is a 404, shown as the server words it. */
    suspend fun open() {
        when (val page = api.thread(friend.id)) {
            is ApiResult.Ok -> {
                lock.withLock {
                    more = page.value.hasMore
                    held.merge(page.value.messages)
                    publish(null)
                }
                markRead()
            }

            else -> {
                lock.withLock { publish((page as ApiResult.Problem).message) }
            }
        }
    }

    /** What the poller calls: what is new since the newest message, or the latest page if none is loaded yet. */
    suspend fun check() {
        val newest = held.newest ?: return open()
        when (val page = api.thread(friend.id, since = newest.id)) {
            is ApiResult.Ok -> {
                lock.withLock {
                    held.merge(page.value.messages)
                    publish(null)
                }
                markRead()
            }

            else -> {
                lock.withLock { publish((page as ApiResult.Problem).message) }
            }
        }
    }

    /** Loads the page before the oldest message, when there is one. */
    suspend fun older() {
        val oldest = held.oldest ?: return
        if (!more) return
        when (val page = api.thread(friend.id, before = oldest.id)) {
            is ApiResult.Ok -> {
                lock.withLock {
                    more = page.value.hasMore
                    held.merge(page.value.messages)
                    publish(null)
                }
            }

            else -> {
                lock.withLock { publish((page as ApiResult.Problem).message) }
            }
        }
    }

    /** Sends [text] and/or a title; null when it went, else why not. */
    suspend fun send(
        text: String,
        attachment: Attachment?,
    ): String? {
        if (text.isBlank() && attachment == null) return "Write something or pick a title."
        if (text.codePointCount(0, text.length) > MESSAGE_MAX) return "A message can be at most $MESSAGE_MAX characters."
        return when (val sent = api.send(friend.id, text, attachment)) {
            is ApiResult.Ok -> {
                lock.withLock {
                    held.merge(listOf(sent.value))
                    publish(null)
                }
                null
            }

            else -> {
                (sent as ApiResult.Problem).message
            }
        }
    }

    // Their unread messages are marked on the server first; a failure leaves them unread, to be tried at the next check.
    private suspend fun markRead() {
        if (!lock.withLock { held.hasUnread(friend.id) }) return
        if (api.markRead(friend.id) is ApiResult.Ok) {
            lock.withLock {
                held.markRead(friend.id, now())
                publish(current.value.problem)
            }
            onRead()
        }
    }

    /** Whether [message] is yours, to be drawn on your side. */
    fun mine(message: Message): Boolean = message.isFrom(me)
}
