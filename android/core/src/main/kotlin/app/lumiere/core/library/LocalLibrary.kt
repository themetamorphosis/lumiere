package app.lumiere.core.library

import androidx.sqlite.SQLiteDriver
import app.lumiere.core.backup.Archive
import app.lumiere.core.backup.BackupItem
import app.lumiere.core.backup.RestoreCounts
import app.lumiere.core.backup.RestoreMode
import app.lumiere.core.backup.RestorePlan
import app.lumiere.core.media.EnrichStore
import app.lumiere.core.media.Kept
import app.lumiere.core.media.Metadata
import app.lumiere.core.media.ResponseCache
import app.lumiere.core.media.ShowEpisodes
import app.lumiere.core.media.ShowStore
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.Episode
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.progress.ShowState
import app.lumiere.core.progress.Watch
import app.lumiere.core.progress.statusAfter
import app.lumiere.core.progress.typedEpisodes
import app.lumiere.core.rules.DESCRIPTION_MAX
import app.lumiere.core.store.ActivityStore
import app.lumiere.core.store.CacheStore
import app.lumiere.core.store.Db
import app.lumiere.core.store.EpisodeStore
import app.lumiere.core.store.ItemStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// How often fetching a title's details may fail before it is left alone.
private const val TRIES = 5

const val UNAIRED = "That episode hasn't aired yet."

/**
 * The library kept on this phone, in the SQLite database at [path]. The
 * database is opened on first use, and everything runs on [io], one at a time.
 */
class LocalLibrary(
    private val driver: SQLiteDriver,
    private val path: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Where the day an episode airs begins. */
    private val zone: ZoneId = ZoneId.systemDefault(),
) : Library,
    ShowStore,
    ResponseCache,
    EnrichStore,
    Archive {
    private val db by lazy {
        File(path).absoluteFile.parentFile!!.mkdirs()
        Db.open(driver, path)
    }
    private val items by lazy { ItemStore(db, now) { UUID.randomUUID().toString() } }
    private val log by lazy { ActivityStore(db) }
    private val answers by lazy { CacheStore(db) }
    private val episodes by lazy { EpisodeStore(db) }
    private val lock = Mutex()
    private val revision = MutableStateFlow(0)
    override val changes: StateFlow<Int> = revision.asStateFlow()

    override suspend fun shelf(
        query: LibraryQuery,
        limit: Int,
    ): Shelf =
        locked {
            Shelf(
                items = items.list(query, limit),
                matching = items.count(query),
                total = items.count(query.copy(search = "", favoritesOnly = false)),
            )
        }

    override suspend fun item(id: String): Item? = locked { items.get(id) }

    override suspend fun add(draft: ItemDraft): SaveResult = saving { create(draft) }

    override suspend fun addAll(drafts: List<ItemDraft>): List<SaveResult> =
        locked {
            val results = db.transaction { drafts.map(::create) }
            if (results.any { it is SaveResult.Saved }) revision.value++
            results
        }

    override suspend fun everything(): List<Item> = locked { items.all() }

    override suspend fun plan(incoming: List<BackupItem>): RestorePlan =
        locked {
            fun would(mode: RestoreMode) = db.rehearsal { bringIn(incoming, mode) { false } }
            RestorePlan(would(RestoreMode.MERGE), would(RestoreMode.REPLACE))
        }

    override suspend fun restore(
        incoming: List<BackupItem>,
        mode: RestoreMode,
        saved: (String) -> Boolean,
    ): RestoreCounts =
        locked {
            val done = db.transaction { bringIn(incoming, mode, saved) }
            revision.value++
            done
        }

    override suspend fun ticks(): Map<String, List<Watch>> = locked { episodes.allWatches() }

    override suspend fun shows(): Map<String, ShowState> =
        locked {
            val lists = episodes.lists()
            val watches = episodes.allWatches()
            items
                .all()
                .filter { it.mediaType != MediaType.MOVIE }
                .associate { it.id to state(it, lists[it.id].orEmpty(), watches[it.id].orEmpty()) }
                .filterValues { it.episodes.isNotEmpty() || it.watches.isNotEmpty() }
        }

    override suspend fun show(id: String): ShowState =
        locked {
            val item = items.get(id)
            if (item == null) ShowState() else stateOf(item)
        }

    override suspend fun tick(
        id: String,
        episode: EpisodeRef,
    ): SaveResult =
        saving {
            val item = items.get(id) ?: return@saving SaveResult.Missing
            val state = stateOf(item)
            if (unaired(item, state, listOf(episode))) return@saving SaveResult.Refused(UNAIRED)
            val at = now()
            val plays = state.watches.firstOrNull { it.ref == episode }?.plays ?: 0
            episodes.put(id, Watch(episode.season, episode.number, plays + 1, at))
            log.add(id, ActivityKind.EPISODE, at)
            followed(item, ticked = true, at)
        }

    override suspend fun setWatched(
        id: String,
        episodes: List<EpisodeRef>,
        watched: Boolean,
    ): SaveResult =
        saving {
            val item = items.get(id) ?: return@saving SaveResult.Missing
            val state = stateOf(item)
            val ticked = state.watches.associateBy { it.ref }
            val changing = episodes.distinct().filter { (it in ticked) != watched }
            if (changing.isEmpty()) return@saving SaveResult.Saved(item)
            if (watched && unaired(item, state, changing)) return@saving SaveResult.Refused(UNAIRED)
            val at = now()
            for (episode in changing) {
                if (watched) {
                    this.episodes.put(id, Watch(episode.season, episode.number, 1, at))
                    log.add(id, ActivityKind.EPISODE, at)
                } else {
                    this.episodes.remove(id, episode)
                    log.remove(id, ActivityKind.EPISODE, ticked.getValue(episode).lastAt)
                }
            }
            followed(item, watched, at)
        }

    override suspend fun watchedAgain(id: String): SaveResult =
        saving {
            val item = items.get(id) ?: return@saving SaveResult.Missing
            val again = item.watchedAt(now())
            items.rewrite(again)
            log.add(id, ActivityKind.WATCHED, again.updatedAt)
            SaveResult.Saved(again)
        }

    override suspend fun forgetWatch(
        id: String,
        at: Long,
    ): SaveResult =
        saving {
            val item = items.get(id) ?: return@saving SaveResult.Missing
            val without = item.withoutWatch(at, now())
            items.rewrite(without)
            SaveResult.Saved(without)
        }

    override suspend fun listedAt(id: String): Long? = locked { answers.get(listed(id))?.at }

    override suspend fun keepShow(
        id: String,
        show: ShowEpisodes,
    ) = locked {
        val changed =
            db.transaction {
                val item = items.get(id) ?: return@transaction false
                val old = episodes.list(id)
                episodes.replaceList(id, show.episodes)
                answers.put(listed(id), "{}", now())
                val d = item.draft
                // What the catalogue knows of a show is not an edit.
                val filled =
                    item.copy(
                        draft =
                            d.copy(
                                running = show.running,
                                endYear = d.endYear.takeUnless { show.running },
                                tvmazeId = d.tvmazeId ?: show.tvmazeId,
                                malId = d.malId ?: show.malId,
                            ),
                    )
                if (filled != item) items.rewrite(filled)
                filled != item || old != episodes.list(id)
            }
        if (changed) revision.value++
    }

    override suspend fun update(
        id: String,
        draft: ItemDraft,
    ): SaveResult = saving { edit(id) { draft } }

    override suspend fun setStatus(
        id: String,
        status: Status,
    ): SaveResult = saving { edit(id) { it.copy(status = status) } }

    override suspend fun toggleFavorite(id: String): Item? =
        changing {
            items.toggleFavorite(id)?.also { if (it.favorite) log.add(id, ActivityKind.FAVOURITED, it.updatedAt) }
        }

    override suspend fun delete(id: String): Item? = changing { items.delete(id) }

    // Nothing to log: the history stayed while the title was gone.
    override suspend fun restore(item: Item): SaveResult = saving { items.restore(item) }

    override suspend fun recentActivity(limit: Int): List<Activity> = locked { log.recent(limit) }

    override suspend fun kept(key: String): Kept? = locked { answers.get(key) }

    override suspend fun keep(
        key: String,
        json: String,
        at: Long,
    ) = locked { db.transaction { answers.put(key, json, at) } }

    override suspend fun awaiting(): List<Item> = locked { items.awaiting(TRIES) }

    override suspend fun enriched(
        asked: Item,
        found: Metadata,
        poster: String?,
        backdrop: String?,
        done: Boolean,
    ) {
        changing {
            val item = items.get(asked.id) ?: return@changing null
            // A typed title is found by its name and year, so a changed one needs asking about again.
            val another = item.draft.tmdbId == null && (item.title != asked.title || item.year != asked.year)
            if (another) return@changing null
            val d = item.draft
            val draft =
                d.copy(
                    coverUrl = d.coverUrl ?: found.coverUrl,
                    genres = d.genres.ifEmpty { found.genres },
                    description = d.description ?: found.description?.take(DESCRIPTION_MAX),
                    runtime = d.runtime ?: found.runtime,
                )
            // Not if the cover was changed while its picture was on the way.
            val fits = draft.coverUrl == (asked.draft.coverUrl ?: found.coverUrl)
            val filled =
                item.copy(
                    draft = draft,
                    needsEnrich = item.needsEnrich && !done,
                    poster = item.poster ?: poster.takeIf { fits },
                    backdrop = item.backdrop ?: backdrop,
                )
            // Filling in is not an edit, so it keeps its place on the shelf.
            filled.takeIf { it != item }?.also(items::rewrite)
        }
    }

    override suspend fun enrichFailed(id: String) = locked { items.failed(id) }

    override suspend fun pictures(): Set<String> = locked { items.pictures() }

    override suspend fun forgetPictures(names: Set<String>) {
        if (names.isEmpty()) return
        locked {
            db.transaction { names.forEach(items::forgetPicture) }
            revision.value++
        }
    }

    /** The saved title [draft] would be a second copy of, other than [except]. */
    internal suspend fun twin(
        draft: ItemDraft,
        except: String? = null,
    ): Item? = locked { items.twin(draft, except) }

    /**
     * Makes this library hold exactly [incoming], as a server has it, keeping
     * each title's pictures while its cover is the same. A title new to the
     * phone is logged as added, and a changed status as reached.
     */
    internal suspend fun mirror(incoming: List<Held>) {
        locked {
            db.transaction {
                val before = items.all().associateBy { it.id }
                items.clear()
                for ((item, watched) in incoming) {
                    val old = before[item.id]
                    items.restore(item.pictured(old))
                    watched?.let { take(item.id, it) }
                    if (old == null) {
                        log.add(item.id, ActivityKind.ADDED, item.createdAt)
                    } else if (old.status != item.status) {
                        log.add(item.id, item.status.reached(), item.updatedAt)
                    }
                }
            }
            revision.value++
        }
    }

    /** Saves [item] as a server answered it, keeping its pictures while its cover is the same, and logs [kind]. */
    internal suspend fun put(
        item: Item,
        kind: ActivityKind?,
        watched: List<Watch>? = null,
    ): Item =
        locked {
            val kept =
                db.transaction {
                    val old = items.get(item.id)
                    val kept = item.pictured(old)
                    if (old == null) items.restore(kept) else items.rewrite(kept)
                    if (watched != null) take(item.id, watched)
                    if (kind != null) log.add(item.id, kind, item.updatedAt)
                    kept
                }
            revision.value++
            kept
        }

    /** Forgets a title a server no longer has. */
    internal suspend fun drop(id: String): Item? = changing { items.delete(id) }

    private fun create(draft: ItemDraft): SaveResult =
        items.create(draft).also { if (it is SaveResult.Saved) log.add(it.item.id, ActivityKind.ADDED, it.item.createdAt) }

    // Puts a backup's titles in. Call it inside a transaction.
    private fun bringIn(
        incoming: List<BackupItem>,
        mode: RestoreMode,
        saved: (String) -> Boolean,
    ): RestoreCounts {
        var removed = 0
        if (mode == RestoreMode.REPLACE) {
            removed = items.clear()
            episodes.clearWatches()
            log.clear()
        }
        var added = 0
        var overwritten = 0
        var kept = 0
        for (entry in incoming) {
            val created = entry.createdAt ?: now()
            val item =
                Item(
                    id = UUID.randomUUID().toString(),
                    draft = entry.draft,
                    needsEnrich = entry.needsEnrich,
                    createdAt = created,
                    updatedAt = entry.updatedAt ?: created,
                    poster = entry.poster?.takeIf(saved),
                    backdrop = entry.backdrop?.takeIf(saved),
                    watches = entry.watches,
                )
            val result = items.restore(item)
            if (result !is SaveResult.Duplicate) {
                log.add(item.id, ActivityKind.ADDED, created)
                entry.episodes?.let { take(item.id, it) }
                added++
            } else if ((entry.updatedAt ?: 0) > result.existing.updatedAt) {
                overwrite(result.existing, item)
                // The newer title brings its whole set of ticks. A file from before episodes says nothing of them.
                entry.episodes?.let { take(result.existing.id, it) }
                overwritten++
            } else {
                kept++
            }
        }
        return RestoreCounts(added, overwritten, kept, removed)
    }

    // The title stays the same one, so its history does too.
    private fun overwrite(
        old: Item,
        new: Item,
    ) {
        val sameCover = new.draft.coverUrl == old.draft.coverUrl
        items.rewrite(
            new.copy(
                draft = new.draft.knownAs(old.draft),
                watches = new.watches.ifEmpty { old.watches },
                id = old.id,
                poster = new.poster ?: old.poster.takeIf { sameCover },
                backdrop = new.backdrop ?: old.backdrop.takeIf { sameCover },
            ),
        )
        items.retry(old.id)
    }

    private fun edit(
        id: String,
        change: (ItemDraft) -> ItemDraft,
    ): SaveResult {
        val before = items.get(id) ?: return SaveResult.Missing
        val result = items.update(id, change(before.draft))
        if (result !is SaveResult.Saved) return result
        val saved = result.item
        val kind = if (saved.status == before.status) ActivityKind.EDITED else saved.status.reached()
        log.add(id, kind, saved.updatedAt)
        // A film just finished was watched today, unless an earlier day is already kept.
        if (kind != ActivityKind.WATCHED || saved.mediaType != MediaType.MOVIE || saved.watches.isNotEmpty()) return result
        val dated = saved.copy(watches = listOf(saved.updatedAt))
        items.rewrite(dated)
        return SaveResult.Saved(dated)
    }

    private fun stateOf(item: Item): ShowState = state(item, episodes.list(item.id), episodes.watches(item.id))

    // A show typed by hand has the episodes it was said to have.
    private fun state(
        item: Item,
        listed: List<Episode>,
        watched: List<Watch>,
    ) = ShowState(if (item.draft.seasons.isEmpty()) listed else typedEpisodes(item.draft.seasons), watched)

    private fun today(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    private fun unaired(
        item: Item,
        state: ShowState,
        refs: List<EpisodeRef>,
    ): Boolean {
        val aired = state.aired(item.draft.running, today(now())).map { it.ref }.toSet()
        val known = state.episodes.map { it.ref }.toSet()
        return refs.any { it in known && it !in aired }
    }

    // Saves what a tick or an untick does to the title itself. Call it inside a transaction.
    private fun followed(
        item: Item,
        ticked: Boolean,
        at: Long,
    ): SaveResult {
        val progress = stateOf(item).progress(item.draft.running, today(at))
        val status = statusAfter(item.status, ticked, progress.complete, item.draft.running)
        val after = item.copy(draft = item.draft.copy(status = status), updatedAt = at)
        items.rewrite(after)
        if (status != item.status) log.add(item.id, status.reached(), at)
        return SaveResult.Saved(after)
    }

    // Makes a title's ticks exactly [watched], keeping the log of episodes in step. Call it inside a transaction.
    private fun take(
        id: String,
        watched: List<Watch>,
    ) {
        val before = episodes.watches(id).associateBy { it.ref }
        episodes.replaceWatches(id, watched)
        for (watch in watched) {
            if (watch.plays > (before[watch.ref]?.plays ?: 0)) log.add(id, ActivityKind.EPISODE, watch.lastAt)
        }
        val kept = watched.map { it.ref }.toSet()
        before.values.filter { it.ref !in kept }.forEach { log.remove(id, ActivityKind.EPISODE, it.lastAt) }
    }

    private suspend fun <T> locked(block: () -> T): T = withContext(io) { lock.withLock { block() } }

    // A change happens entirely or not at all, and is announced only if something did change.
    private suspend fun saving(block: () -> SaveResult): SaveResult =
        locked { db.transaction(block).also { if (it is SaveResult.Saved) revision.value++ } }

    private suspend fun changing(block: () -> Item?): Item? = locked { db.transaction(block)?.also { revision.value++ } }
}

/** What reaching this status is called in the activity log. */
internal fun Status.reached() =
    when (this) {
        Status.WATCHED -> ActivityKind.WATCHED
        Status.WATCHING -> ActivityKind.STARTED
        Status.WISHLIST -> ActivityKind.WISHLISTED
    }

// This title with [old]'s pictures, if they show the same cover, and the ids the phone has learnt.
private fun Item.pictured(old: Item?): Item {
    if (old == null) return this
    val known = copy(draft = draft.knownAs(old.draft))
    return if (old.draft.coverUrl != draft.coverUrl) known else known.copy(poster = old.poster, backdrop = old.backdrop)
}

private fun ItemDraft.knownAs(old: ItemDraft) = copy(tvmazeId = tvmazeId ?: old.tvmazeId, malId = malId ?: old.malId)

private fun listed(id: String) = "episodes:$id"
