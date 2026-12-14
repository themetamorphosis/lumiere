package app.lumiere.core.media

import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.rules.fold

private const val DAY = 24 * 60 * 60_000L

// An ended show can come back, so it is looked at again now and then.
private const val MONTH = 30 * DAY

/** The search result that is [show]: the same name, and the same year where both say one. */
internal fun List<CatalogueTitle>.matching(show: ShowRef): CatalogueTitle? =
    firstOrNull { fold(it.title) == fold(show.title) && (show.year == null || it.year == null || show.year == it.year) }

/** Keeps the phone's lists of episodes: read once, and again when they may have grown. */
class ShowRefresher(
    private val source: MetadataSource,
    private val store: ShowStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Reads [item]'s episodes if the phone's list is missing or old. Says why when it could not. */
    suspend fun refresh(item: Item): Problem? {
        val d = item.draft
        // A film has none, and a show typed by hand has the ones it was said to have.
        if (d.mediaType == MediaType.MOVIE || d.seasons.isNotEmpty()) return null
        val read = store.listedAt(item.id)
        if (read != null && now() - read < if (d.running) DAY else MONTH) return null
        val show = ShowRef(d.title, d.mediaType, d.year, d.tmdbId, d.tvmazeId, d.malId)
        return when (val found = source.episodes(show) ?: Fetched.Failed(Problem.NO_SOURCE)) {
            is Fetched.Ok -> {
                if (found.value.episodes.isEmpty()) return Problem.NOT_FOUND
                store.keepShow(item.id, found.value)
                null
            }

            else -> {
                (found as Fetched.Failed).problem
            }
        }
    }
}
