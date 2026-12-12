package app.lumiere.core.library

import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status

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

    fun widened(): ShelfView = copy(search = "", favoritesOnly = false)

    fun more(): ShelfView = copy(limit = limit + PAGE)

    /** Turned to the shelf [item] stands on, with nothing hiding it. */
    fun showing(item: Item): ShelfView = widened().copy(mediaType = item.mediaType, status = item.status, limit = PAGE)

    companion object {
        /** How many titles are read at a time. */
        const val PAGE = 60
    }
}
