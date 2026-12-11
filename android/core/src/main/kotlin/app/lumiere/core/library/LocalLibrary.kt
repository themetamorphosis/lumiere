package app.lumiere.core.library

import androidx.sqlite.SQLiteDriver
import app.lumiere.core.media.Kept
import app.lumiere.core.media.ResponseCache
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.Status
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
    ResponseCache {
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

    override suspend fun add(draft: ItemDraft): SaveResult =
        saving {
            items.create(draft).also { if (it is SaveResult.Saved) log.add(it.item.id, ActivityKind.ADDED, it.item.createdAt) }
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

    private fun Status.reached() =
        when (this) {
            Status.WATCHED -> ActivityKind.WATCHED
            Status.WATCHING -> ActivityKind.STARTED
            Status.WISHLIST -> ActivityKind.WISHLISTED
        }

    private suspend fun <T> locked(block: () -> T): T = withContext(io) { lock.withLock { block() } }

    // A change happens entirely or not at all, and is announced only if something did change.
    private suspend fun saving(block: () -> SaveResult): SaveResult =
        locked { db.transaction(block).also { if (it is SaveResult.Saved) revision.value++ } }

    private suspend fun changing(block: () -> Item?): Item? = locked { db.transaction(block)?.also { revision.value++ } }
}
