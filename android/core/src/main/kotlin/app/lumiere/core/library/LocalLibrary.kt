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
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.Status
import app.lumiere.core.rules.DESCRIPTION_MAX
import app.lumiere.core.store.ActivityStore
import app.lumiere.core.store.CacheStore
import app.lumiere.core.store.Db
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
import java.util.UUID

// How often fetching a title's details may fail before it is left alone.
private const val TRIES = 5

/**
 * The library kept on this phone, in the SQLite database at [path]. The
 * database is opened on first use, and everything runs on [io], one at a time.
 */
class LocalLibrary(
    private val driver: SQLiteDriver,
    private val path: String,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : Library,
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
    internal suspend fun mirror(incoming: List<Item>) {
        locked {
            db.transaction {
                val before = items.all().associateBy { it.id }
                items.clear()
                for (item in incoming) {
                    val old = before[item.id]
                    items.restore(item.pictured(old))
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
    ): Item =
        locked {
            val kept =
                db.transaction {
                    val old = items.get(item.id)
                    val kept = item.pictured(old)
                    if (old == null) items.restore(kept) else items.rewrite(kept)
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
                )
            val result = items.restore(item)
            if (result !is SaveResult.Duplicate) {
                log.add(item.id, ActivityKind.ADDED, created)
                added++
            } else if ((entry.updatedAt ?: 0) > result.existing.updatedAt) {
                overwrite(result.existing, item)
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
        if (result is SaveResult.Saved) {
            val kind = if (result.item.status == before.status) ActivityKind.EDITED else result.item.status.reached()
            log.add(id, kind, result.item.updatedAt)
        }
        return result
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

// This title with [old]'s pictures, if they show the same cover.
private fun Item.pictured(old: Item?): Item =
    if (old == null || old.draft.coverUrl != draft.coverUrl) this else copy(poster = old.poster, backdrop = old.backdrop)
