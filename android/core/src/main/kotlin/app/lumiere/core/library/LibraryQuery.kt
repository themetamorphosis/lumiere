package app.lumiere.core.library

import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.rules.Field

/** How a shelf is ordered. */
enum class Sort(
    val label: String,
) {
    RECENT("Recently updated"),
    TITLE("Title"),
    YEAR("Year"),
    RUNTIME("Runtime"),
}

/**
 * One shelf: a kind of title with a status, narrowed by [search] and [favoritesOnly].
 * With no status it is both of the library's shelves, and never the wishlist.
 * [begun] adds, after the rest, those under way with an episode ticked.
 */
data class LibraryQuery(
    val mediaType: MediaType,
    val status: Status?,
    val search: String = "",
    val favoritesOnly: Boolean = false,
    val sort: Sort = Sort.RECENT,
    val begun: Boolean = false,
)

/** What came of saving a title. */
sealed interface SaveResult {
    data class Saved(
        val item: Item,
    ) : SaveResult

    /** Nothing was saved; each field in [problems] says what is wrong with it. */
    data class Invalid(
        val problems: Map<Field, String>,
    ) : SaveResult

    /** The title is already saved, as [existing]. */
    data class Duplicate(
        val existing: Item,
    ) : SaveResult

    /** There is no such title any more. */
    data object Missing : SaveResult

    /** It could not be saved now, for the reason in [message]: offline, say, in Account mode. */
    data class Refused(
        val message: String,
    ) : SaveResult
}
