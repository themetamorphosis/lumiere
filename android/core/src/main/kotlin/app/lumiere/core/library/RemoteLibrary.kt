package app.lumiere.core.library

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.LumiereApi
import app.lumiere.core.api.SERVER_TROUBLE
import app.lumiere.core.api.batch
import app.lumiere.core.api.create
import app.lumiere.core.api.delete
import app.lumiere.core.api.markEpisodes
import app.lumiere.core.api.setStatus
import app.lumiere.core.api.setWatches
import app.lumiere.core.api.tickEpisode
import app.lumiere.core.api.toggleFavorite
import app.lumiere.core.api.update
import app.lumiere.core.api.watchlist
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.progress.ShowState
import app.lumiere.core.rules.cleaned
import app.lumiere.core.rules.problems
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val ACCOUNT_OFFLINE = "You're offline. Your library still opens, but changes need a connection."

const val SIGNED_OUT_MIDWAY = "You signed out before that finished, so it was dropped."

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

    // Counts the times the account was forgotten. An answer that arrives after that belongs to whoever was signed
    // in before, so it is dropped rather than written to the phone's copy for the next account to see.
    @Volatile
    private var epoch = 0
    private val writing = Mutex()

    // Runs [write] unless the account was forgotten since [started].
    private suspend fun <T> ifSame(
        started: Int,
        otherwise: T,
        write: suspend () -> T,
    ): T = writing.withLock { if (started == epoch) write() else otherwise }

    /** Brings the phone's copy up to date with the server; null when it is, or why it could not be. */
    suspend fun sync(): ApiResult.Problem? = syncFor(epoch)

    // Reads the server for whoever was signed in at [started]; if they are gone by the time it answers, it is dropped.
    private suspend fun syncFor(started: Int): ApiResult.Problem? {
        val answer = api.watchlist()
        if (answer !is ApiResult.Ok) return answer as ApiResult.Problem
        return ifSame<ApiResult.Problem?>(started, ApiResult.Failure(0, SIGNED_OUT_MIDWAY)) {
            cache.mirror(answer.value)
            null
        }
    }

    /** Takes the account's copy off the phone, as when signing out. */
    suspend fun forget() =
        writing.withLock {
            epoch++
            cache.mirror(emptyList())
        }

    override suspend fun shelf(
        query: LibraryQuery,
        limit: Int,
    ): Shelf = cache.shelf(query, limit)

    override suspend fun item(id: String): Item? = cache.item(id)

    override suspend fun recentActivity(limit: Int): List<Activity> = cache.recentActivity(limit)

    override suspend fun shows(): Map<String, ShowState> = cache.shows()

    override suspend fun show(id: String): ShowState = cache.show(id)

    override suspend fun tick(
        id: String,
        episode: EpisodeRef,
    ): SaveResult = onShow(id) { api.tickEpisode(id, episode) }

    override suspend fun setWatched(
        id: String,
        episodes: List<EpisodeRef>,
        watched: Boolean,
    ): SaveResult = onShow(id) { api.markEpisodes(id, episodes, watched) }

    override suspend fun watchedAgain(id: String): SaveResult = dated(id, ActivityKind.WATCHED) { it.watchedAt(now()) }

    override suspend fun forgetWatch(
        id: String,
        at: Long,
    ): SaveResult = dated(id, null) { it.withoutWatch(at, now()) }

    // A tick or an untick: the server answers with the title, its new status and its ticks.
    private suspend fun onShow(
        id: String,
        ask: suspend () -> ApiResult<Held>,
    ): SaveResult {
        val old = cache.item(id) ?: return SaveResult.Missing
        val started = epoch
        val answer = ask()
        val status = if (answer is ApiResult.Ok) answer.value.item.status else old.status
        val kind = if (status == old.status) null else status.reached()
        return saved(started, answer, kind, id)
    }

    // A change to when a film was watched.
    private suspend fun dated(
        id: String,
        kind: ActivityKind?,
        change: (Item) -> Item,
    ): SaveResult {
        val old = cache.item(id) ?: return SaveResult.Missing
        val changed = change(old)
        val started = epoch
        return saved(started, api.setWatches(id, changed.status, changed.watches), kind, id)
    }

    override suspend fun add(draft: ItemDraft): SaveResult {
        val clean = draft.cleaned()
        val problems = clean.problems()
        if (problems.isNotEmpty()) return SaveResult.Invalid(problems)
        cache.twin(clean)?.let { return SaveResult.Duplicate(it) }
        val started = epoch
        return saved(started, api.create(Upload(clean)), ActivityKind.ADDED)
    }

    override suspend fun addAll(drafts: List<ItemDraft>): List<SaveResult> = upload(drafts.map { Upload(it) })

    /**
     * Adds [drafts] a hundred at a time, telling [progress] how many have been
     * sent after each batch, then reads the library back to show them.
     */
    suspend fun upload(
        uploads: List<Upload>,
        progress: (Int) -> Unit = {},
    ): List<SaveResult> {
        val started = epoch
        val cleaned = uploads.map { it.copy(draft = it.draft.cleaned()) }
        val valid = cleaned.filter { it.draft.problems().isEmpty() }
        val clean = cleaned.map { it.draft }
        // What the server said of each valid draft: true if added, false if already there, or why it could not say.
        val said = mutableListOf<Any>()
        for (chunk in valid.chunked(BATCH)) {
            // Signed out meanwhile: nothing more goes to the server, which now belongs to someone else.
            val answer = if (started != epoch) ApiResult.Failure(0, SIGNED_OUT_MIDWAY) else api.batch(chunk)
            val each = if (answer is ApiResult.Ok) answer.value else List(chunk.size) { (answer as ApiResult.Problem).message }
            said.addAll(each)
            progress(said.size)
        }
        val unread = syncFor(started)?.message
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
        val started = epoch
        return saved(started, api.update(id, clean), if (clean.status == old.status) ActivityKind.EDITED else clean.status.reached(), id)
    }

    override suspend fun setStatus(
        id: String,
        status: Status,
    ): SaveResult {
        cache.item(id) ?: return SaveResult.Missing
        val started = epoch
        return saved(started, api.setStatus(id, status), status.reached(), id)
    }

    override suspend fun toggleFavorite(id: String): Item? {
        val item = cache.item(id) ?: return null
        val started = epoch
        val answer = api.toggleFavorite(id)
        if (answer !is ApiResult.Ok) return refused(started, answer, id)
        val on = answer.value
        val flipped = item.copy(draft = item.draft.copy(favorite = on), updatedAt = now())
        return ifSame(started, null) { cache.put(flipped, ActivityKind.FAVOURITED.takeIf { on }) }
    }

    override suspend fun delete(id: String): Item? {
        cache.item(id) ?: return null
        val started = epoch
        val answer = api.delete(id)
        if (answer !is ApiResult.Ok) return refused(started, answer, id)
        return ifSame(started, null) { cache.drop(id) }
    }

    // An undone delete is added again, so the server gives it a new id. The phone still has its ticks.
    override suspend fun restore(item: Item): SaveResult {
        cache.twin(item.draft)?.let { return SaveResult.Duplicate(it) }
        val ticks = cache.ticks()[item.id].orEmpty()
        val started = epoch
        return saved(started, api.create(Upload(item.draft, item.watches, ticks)), ActivityKind.ADDED)
    }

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
        started: Int,
        answer: ApiResult<Held>,
        kind: ActivityKind?,
        id: String? = null,
    ): SaveResult {
        val dropped = SaveResult.Refused(SIGNED_OUT_MIDWAY)
        if (answer is ApiResult.Ok) {
            return ifSame<SaveResult>(started, dropped) { SaveResult.Saved(cache.put(answer.value.item, kind, answer.value.episodes)) }
        }
        val problem = answer as ApiResult.Problem
        if (id != null && problem is ApiResult.Failure && problem.status == 404) {
            return ifSame<SaveResult>(started, dropped) {
                cache.drop(id)
                SaveResult.Missing
            }
        }
        return SaveResult.Refused(problem.messageHere())
    }

    // Says why, unless the server no longer has the title, which then goes from the phone too.
    private suspend fun refused(
        started: Int,
        answer: ApiResult<*>,
        id: String,
    ): Item? {
        val problem = answer as ApiResult.Problem
        ifSame(started, Unit) {
            if (problem is ApiResult.Failure && problem.status == 404) cache.drop(id) else onRefused(problem.messageHere())
        }
        return null
    }

    private fun ApiResult.Problem.messageHere() = if (this == ApiResult.Offline) ACCOUNT_OFFLINE else message
}
