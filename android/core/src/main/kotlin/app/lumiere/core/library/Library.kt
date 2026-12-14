package app.lumiere.core.library

import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.progress.ShowState
import app.lumiere.core.progress.Watch
import kotlinx.coroutines.flow.StateFlow

/** The first [items] of a shelf: [matching] titles pass its search and filter, out of [total] on it. */
data class Shelf(
    val items: List<Item>,
    val matching: Int,
    val total: Int,
)

/** A title with its ticks, as a server holds it. No [episodes] means the answer did not say. */
data class Held(
    val item: Item,
    val episodes: List<Watch>? = null,
)

/** A title to send to a server, with what has been watched of it. */
data class Upload(
    val draft: ItemDraft,
    val watches: List<Long> = emptyList(),
    val episodes: List<Watch> = emptyList(),
)

/** This film, watched once more at [at]. */
internal fun Item.watchedAt(at: Long): Item {
    // Watched before its day was kept: the day it was last touched is the best there is.
    val before = watches.ifEmpty { listOfNotNull(updatedAt.takeIf { status == Status.WATCHED }) }
    return copy(draft = draft.copy(status = Status.WATCHED), watches = before + at, updatedAt = at)
}

/** This film without the watch at [watched]; with none left it is no longer a watched one. */
internal fun Item.withoutWatch(
    watched: Long,
    at: Long,
): Item {
    val left = watches - watched
    val status = if (left.isEmpty() && status == Status.WATCHED) Status.WATCHING else status
    return copy(draft = draft.copy(status = status), watches = left, updatedAt = at)
}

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
    EPISODE("episode"),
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

    /** Every show with a list of episodes or a tick, by title id. */
    suspend fun shows(): Map<String, ShowState>

    suspend fun show(id: String): ShowState

    /** Counts one more watch of an episode: the first tick, or a rewatch. */
    suspend fun tick(
        id: String,
        episode: EpisodeRef,
    ): SaveResult

    /** Ticks those of [episodes] not yet ticked, or unticks them; all of them, or none. */
    suspend fun setWatched(
        id: String,
        episodes: List<EpisodeRef>,
        watched: Boolean,
    ): SaveResult

    /** Counts one more watch of a film, today. */
    suspend fun watchedAgain(id: String): SaveResult

    /** Takes back the watch of a film at [at]. */
    suspend fun forgetWatch(
        id: String,
        at: Long,
    ): SaveResult

    /** What happened lately, newest first. */
    suspend fun recentActivity(limit: Int): List<Activity>
}
