package app.lumiere.core.library

import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status

/** What Home leads with: titles of one [status], newest first; a null status means the library is empty. */
data class HomeFeed(
    val status: Status?,
    val items: List<Item>,
)

// What is under way matters most, then what is waiting, then what is done.
private val HOME_ORDER = listOf(Status.WATCHING, Status.WISHLIST, Status.WATCHED)

/** Up to [limit] titles of every kind from the first of those statuses that has any. */
suspend fun Library.homeFeed(limit: Int): HomeFeed {
    for (status in HOME_ORDER) {
        val items =
            MediaType.entries
                .flatMap { shelf(LibraryQuery(it, status), limit).items }
                .sortedByDescending { it.updatedAt }
                .take(limit)
        if (items.isNotEmpty()) return HomeFeed(status, items)
    }
    return HomeFeed(null, emptyList())
}
