package app.lumiere.core.library

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.LumiereApi
import app.lumiere.core.api.SERVER_TROUBLE
import app.lumiere.core.api.batch
import app.lumiere.core.api.create
import app.lumiere.core.api.delete
import app.lumiere.core.api.setStatus
import app.lumiere.core.api.toggleFavorite
import app.lumiere.core.api.update
import app.lumiere.core.api.watchlist
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.Status
import app.lumiere.core.rules.cleaned
import app.lumiere.core.rules.problems
import kotlinx.coroutines.flow.StateFlow

const val ACCOUNT_OFFLINE = "You're offline. Your library still opens, but changes need a connection."

// The server takes no more in one batch.
private const val BATCH = 100

/**
 * The library kept on a Lumière server. Every answer is written to [cache],
 * which the screens read, so the library opens offline. Offline, changes are
 * refused rather than queued, so nothing has to be reconciled later. A refused
 * change that has no result of its own to carry the reason is told to
 * [onRefused].
 */
class RemoteLibrary(
    private val api: LumiereApi,
    private val cache: LocalLibrary,
    private val now: () -> Long = System::currentTimeMillis,
    private val onRefused: (String) -> Unit = {},
) : Library {
    override val changes: StateFlow<Int> = cache.changes

    /** Brings the phone's copy up to date with the server; null when it is, or why it could not be. */
    suspend fun sync(): ApiResult.Problem? {
        val answer = api.watchlist()
        if (answer !is ApiResult.Ok) return answer as ApiResult.Problem
        cache.mirror(answer.value)
        return null
    }

    /** Takes the account's copy off the phone, as when signing out. */
    suspend fun forget() = cache.mirror(emptyList())

    override suspend fun shelf(
        query: LibraryQuery,
        limit: Int,
    ): Shelf = cache.shelf(query, limit)

    override suspend fun item(id: String): Item? = cache.item(id)

    override suspend fun recentActivity(limit: Int): List<Activity> = cache.recentActivity(limit)

    override suspend fun add(draft: ItemDraft): SaveResult {
        val clean = draft.cleaned()
        val problems = clean.problems()
        if (problems.isNotEmpty()) return SaveResult.Invalid(problems)
        cache.twin(clean)?.let { return SaveResult.Duplicate(it) }
        return saved(api.create(clean), ActivityKind.ADDED)
    }

    override suspend fun addAll(drafts: List<ItemDraft>): List<SaveResult> = upload(drafts)

    /**
     * Adds [drafts] a hundred at a time, telling [progress] how many have been
     * sent after each batch, then reads the library back to show them.
     */
    suspend fun upload(
        drafts: List<ItemDraft>,
        progress: (Int) -> Unit = {},
    ): List<SaveResult> {
        val clean = drafts.map { it.cleaned() }
        val valid = clean.filter { it.problems().isEmpty() }
        // What the server said of each valid draft: true if added, false if already there, or why it could not say.
        val said = mutableListOf<Any>()
        for (chunk in valid.chunked(BATCH)) {
            val answer = api.batch(chunk)
            val each = if (answer is ApiResult.Ok) answer.value else List(chunk.size) { (answer as ApiResult.Problem).message }
            said.addAll(each)
            progress(said.size)
        }
        val unread = sync()?.message
        val answers = said.iterator()
        return clean.map { draft ->
            val problems = draft.problems()
            if (problems.isNotEmpty()) return@map SaveResult.Invalid(problems)
            val added = answers.next()
            when {
                added is String -> SaveResult.Refused(added)
                unread != null -> SaveResult.Refused(unread)
                else -> found(draft, added == true)
            }
        }
    }

    override suspend fun update(
        id: String,
        draft: ItemDraft,
    ): SaveResult {
        val old = cache.item(id) ?: return SaveResult.Missing
        val clean = draft.copy(mediaType = old.mediaType, tmdbId = old.draft.tmdbId).cleaned()
        val problems = clean.problems()
        if (problems.isNotEmpty()) return SaveResult.Invalid(problems)
        cache.twin(clean, except = id)?.let { return SaveResult.Duplicate(it) }
        return saved(api.update(id, clean), if (clean.status == old.status) ActivityKind.EDITED else clean.status.reached(), id)
    }

    override suspend fun setStatus(
        id: String,
        status: Status,
    ): SaveResult {
        cache.item(id) ?: return SaveResult.Missing
        return saved(api.setStatus(id, status), status.reached(), id)
    }

    override suspend fun toggleFavorite(id: String): Item? {
        val item = cache.item(id) ?: return null
        val answer = api.toggleFavorite(id)
        if (answer !is ApiResult.Ok) return refused(answer, id)
        val on = answer.value
        val flipped = item.copy(draft = item.draft.copy(favorite = on), updatedAt = now())
        return cache.put(flipped, ActivityKind.FAVOURITED.takeIf { on })
    }

    override suspend fun delete(id: String): Item? {
        cache.item(id) ?: return null
        val answer = api.delete(id)
        if (answer !is ApiResult.Ok) return refused(answer, id)
        return cache.drop(id)
    }

    // An undone delete is added again, so the server gives it a new id.
    override suspend fun restore(item: Item): SaveResult = add(item.draft)

    // What a batch did to [draft], now that the phone has the server's list.
    private suspend fun found(
        draft: ItemDraft,
        added: Boolean,
    ): SaveResult {
        val there = cache.twin(draft) ?: return SaveResult.Refused(SERVER_TROUBLE)
        return if (added) SaveResult.Saved(there) else SaveResult.Duplicate(there)
    }

    // A title the server answered with, saved on the phone too. A title the server no longer has goes from the phone.
    private suspend fun saved(
        answer: ApiResult<Item>,
        kind: ActivityKind,
        id: String? = null,
    ): SaveResult {
        if (answer is ApiResult.Ok) return SaveResult.Saved(cache.put(answer.value, kind))
        val problem = answer as ApiResult.Problem
        if (id != null && problem is ApiResult.Failure && problem.status == 404) {
            cache.drop(id)
            return SaveResult.Missing
        }
        return SaveResult.Refused(problem.messageHere())
    }

    // Says why, unless the server no longer has the title, which then goes from the phone too.
    private suspend fun refused(
        answer: ApiResult<*>,
        id: String,
    ): Item? {
        val problem = answer as ApiResult.Problem
        if (problem is ApiResult.Failure && problem.status == 404) {
            cache.drop(id)
        } else {
            onRefused(problem.messageHere())
        }
        return null
    }

    private fun ApiResult.Problem.messageHere() = if (this == ApiResult.Offline) ACCOUNT_OFFLINE else message
}
