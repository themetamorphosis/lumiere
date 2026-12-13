package app.lumiere.core.library

import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status

/** What a shelf can be narrowed to, offered by holding a kind's tab. */
enum class ShelfFilter(
    val label: String,
    /** The shelf it turns to; null for Favourites, which is put on and taken off. */
    val status: Status?,
) {
    WATCHED(Status.WATCHED.label, Status.WATCHED),
    WATCHING(Status.WATCHING.label, Status.WATCHING),
    FAVOURITES("Favourites", null),
}

/** How the Library or Wishlist page is set: which shelf, narrowed how, drawn how, and how far down it has been read. */
data class ShelfView(
    val status: Status,
    val mediaType: MediaType = MediaType.MOVIE,
    val search: String = "",
    val favoritesOnly: Boolean = false,
    val sort: Sort = Sort.RECENT,
    /** Posters in a grid, rather than a list. */
    val grid: Boolean = true,
    val limit: Int = PAGE,
) {
    val query: LibraryQuery get() = LibraryQuery(mediaType, status, search, favoritesOnly, sort)

    /** Whether a search or filter may be hiding titles. */
    val narrowed: Boolean get() = search.isNotBlank() || favoritesOnly

    /** The wishlist is one status; the library switches between two. */
    val filters: List<ShelfFilter>
        get() = if (status == Status.WISHLIST) listOf(ShelfFilter.FAVOURITES) else ShelfFilter.entries

    fun has(filter: ShelfFilter): Boolean = if (filter.status == null) favoritesOnly else status == filter.status

    /** Turned to [type]'s shelf with [filter] chosen from its menu. */
    fun picked(
        type: MediaType,
        filter: ShelfFilter,
    ): ShelfView {
        val turned = copy(mediaType = type)
        return if (filter.status == null) turned.copy(favoritesOnly = !favoritesOnly) else turned.copy(status = filter.status)
    }

    fun widened(): ShelfView = copy(search = "", favoritesOnly = false)

    fun more(): ShelfView = copy(limit = limit + PAGE)

    /** Turned to the shelf [item] stands on, with nothing hiding it. */
    fun showing(item: Item): ShelfView = widened().copy(mediaType = item.mediaType, status = item.status, limit = PAGE)

    companion object {
        /** How many titles are read at a time. */
        const val PAGE = 60
    }
}
