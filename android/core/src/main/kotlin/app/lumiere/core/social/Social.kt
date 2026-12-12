package app.lumiere.core.social

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.LumiereApi
import app.lumiere.core.api.accept
import app.lumiere.core.api.conversations
import app.lumiere.core.api.decline
import app.lumiere.core.api.friends
import app.lumiere.core.api.removeFriend
import app.lumiere.core.api.searchPeople
import app.lumiere.core.api.sendRequest
import app.lumiere.core.api.unread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Friends, requests, chats and the unread count for the signed-in account. What
 * it holds is the last thing the server said (null before the first answer), and
 * a call that fails leaves it as it was and says why.
 */
class Social(
    private val api: LumiereApi,
    private val poller: Poller,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val overviewNow = MutableStateFlow<Overview?>(null)
    private val chatsNow = MutableStateFlow<List<Conversation>?>(null)
    private val unreadNow = MutableStateFlow(0)

    val overview: StateFlow<Overview?> = overviewNow.asStateFlow()
    val conversations: StateFlow<List<Conversation>?> = chatsNow.asStateFlow()

    /** Messages waiting for you, for the badge on the bar. */
    val unread: StateFlow<Int> = unreadNow.asStateFlow()

    /** Tells the poller someone is using the app. */
    fun touch() = poller.touch()

    /** Reads everything again; null when it worked, else why not. */
    suspend fun refresh(): ApiResult.Problem? {
        val read = reload()
        val count = api.unread()
        count.ifOk { unreadNow.value = it }
        return read ?: count as? ApiResult.Problem
    }

    // Friends and chats: the first problem, if any.
    private suspend fun reload(): ApiResult.Problem? {
        val friends = api.friends()
        val chats = api.conversations()
        friends.ifOk { overviewNow.value = it }
        chats.ifOk { chatsNow.value = it }
        return friends as? ApiResult.Problem ?: chats as? ApiResult.Problem
    }

    /** The poller's check: only when the count moved is anything else read again. */
    suspend fun checkUnread() {
        api.unread().ifOk {
            if (it != unreadNow.value) {
                unreadNow.value = it
                reload()
            }
        }
    }

    /** Checks the badge now and every 15 seconds while the app is in front (see [Poller]). */
    suspend fun poll() = poller.poll { checkUnread() }

    /** Checks [chat] for new messages on a rhythm of its own, for as long as it is not cancelled. */
    suspend fun follow(chat: Chat) = poller.another().poll { chat.check() }

    /** People whose handle starts with [typed]; nothing is asked until it is long enough. */
    suspend fun search(typed: String): ApiResult<List<Found>> {
        val term = searchTerm(typed) ?: return ApiResult.Ok(emptyList())
        return api.searchPeople(term)
    }

    suspend fun add(handle: String): String? = changed(api.sendRequest(handle))

    suspend fun accept(requestId: String): String? = changed(api.accept(requestId))

    /** Declines a request to you, or takes back one of yours. */
    suspend fun decline(requestId: String): String? = changed(api.decline(requestId))

    suspend fun remove(userId: String): String? = changed(api.removeFriend(userId))

    /** Does [action] to [person]; null when it worked, else why not. [PersonAction.Message] is the screen's to open. */
    suspend fun act(
        person: Person,
        action: PersonAction,
    ): String? =
        when (action) {
            PersonAction.Add -> if (person.handle == null) "They have no handle to add yet." else add(person.handle)
            PersonAction.Remove -> remove(person.id)
            PersonAction.Accept -> requestFrom(person, incoming = true, ::accept)
            PersonAction.Decline -> requestFrom(person, incoming = true, ::decline)
            PersonAction.Cancel -> requestFrom(person, incoming = false, ::decline)
            PersonAction.Message -> null
        }

    // The open request with [person], from them (incoming) or to them, handed to [then].
    private suspend fun requestFrom(
        person: Person,
        incoming: Boolean,
        then: suspend (String) -> String?,
    ): String? {
        val gone = "That request is no longer there."
        val held = overviewNow.value ?: return gone
        val request = (if (incoming) held.incoming else held.outgoing).firstOrNull { it.person.id == person.id } ?: return gone
        return then(request.id)
    }

    /** The conversation with [person], as [me]. */
    fun chat(
        person: Person,
        me: String,
    ): Chat = Chat(api, person, me, now) { checkUnread() }

    /** Forgets all of it, as when signing out. */
    fun clear() {
        overviewNow.value = null
        chatsNow.value = null
        unreadNow.value = 0
    }

    // Null when it worked (and the lists are read again), else the server's words.
    private suspend fun changed(result: ApiResult<*>): String? {
        if (result is ApiResult.Problem) return result.message
        reload()
        return null
    }

    private inline fun <T> ApiResult<T>.ifOk(use: (T) -> Unit) {
        if (this is ApiResult.Ok) use(value)
    }
}
