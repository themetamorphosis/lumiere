package app.lumiere.core.library

import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.Status
import kotlinx.coroutines.flow.StateFlow

/** The first [items] of a shelf: [matching] titles pass its search and filter, out of [total] on it. */
data class Shelf(
    val items: List<Item>,
    val matching: Int,
    val total: Int,
)

/** Something that happened to a title. Saved by [stored]. */
enum class ActivityKind(
    val stored: String,
) {
    ADDED("added"),
    WATCHED("watched"),
    STARTED("started"),
    WISHLISTED("wishlisted"),
    FAVOURITED("favourited"),
    EDITED("edited"),
}

data class Activity(
    val itemId: String,
    val kind: ActivityKind,
    /** Epoch milliseconds. */
    val at: Long,
)

/**
 * The one seam between the screens and wherever titles are kept. Screens talk
 * to this, never to SQLite or HTTP.
 */
interface Library {
    /** Goes up after every change, so a screen knows to read again. */
    val changes: StateFlow<Int>

    suspend fun shelf(
        query: LibraryQuery,
        limit: Int,
    ): Shelf

    suspend fun item(id: String): Item?

    suspend fun add(draft: ItemDraft): SaveResult

    /** Adds many titles in one go, such as an imported list, and says what became of each. */
    suspend fun addAll(drafts: List<ItemDraft>): List<SaveResult>

    suspend fun update(
        id: String,
        draft: ItemDraft,
    ): SaveResult

    suspend fun setStatus(
        id: String,
        status: Status,
    ): SaveResult

    /** The title with its heart flipped, or null if it is gone. */
    suspend fun toggleFavorite(id: String): Item?

    /** Removes a title and hands it back, for [restore]; null if it was already gone. */
    suspend fun delete(id: String): Item?

    suspend fun restore(item: Item): SaveResult

    /** What happened lately, newest first. */
    suspend fun recentActivity(limit: Int): List<Activity>
}
