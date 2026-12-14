package app.lumiere.core.dash

import app.lumiere.core.library.ActivityKind
import app.lumiere.core.library.Library
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.library.ShelfView
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.Progress
import app.lumiere.core.progress.ShowState
import app.lumiere.core.progress.minutesWatched
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val GENRES = 5
private const val FAVOURITES = 12
private const val RECENT = 6
private const val HOUR = 60
private const val WEEK_MS = 7 * 24 * 60 * 60 * 1000L

/** How many titles are [of] something, and the [shelf] that shows them. */
data class Slice<T>(
    val of: T,
    val count: Int,
    val shelf: ShelfView,
)

/** Something that happened to a title still in the library, and the [day] it did, as a person says it. */
data class Happening(
    val item: Item,
    val kind: ActivityKind,
    val day: String,
)

/** Everything Home says about the library below its spotlight. */
data class Dashboard(
    val total: Int,
    /** Hours of what has been watched, as far as runtimes are known. */
    val hoursWatched: Int,
    val addedThisWeek: Int,
    /** Episodes ticked, specials aside. */
    val episodesWatched: Int,
    /** How far into each show, by title id, for those with a list or a tick. */
    val progress: Map<String, Progress>,
    /** Every status, in order, even with nothing in it. */
    val statuses: List<Slice<Status>>,
    /** Every kind, in order, even with nothing in it. */
    val types: List<Slice<MediaType>>,
    /** The commonest genres of what has been watched. */
    val genres: List<Slice<String>>,
    val favorites: Slice<Unit>,
    /** The latest favourites. */
    val favoriteTitles: List<Item>,
    /** What is under way, the one touched last first. */
    val continueWatching: List<Item>,
    val recent: List<Happening>,
    val heatmap: Heatmap,
)

/** The dashboard as it stands at [now] (epoch milliseconds), with days as they fall in [zone]. */
suspend fun Library.dashboard(
    now: Long,
    zone: ZoneId,
): Dashboard {
    val items =
        MediaType.entries.flatMap { type ->
            Status.entries.flatMap { shelf(LibraryQuery(type, it), Int.MAX_VALUE).items }
        }
    val log = recentActivity(Int.MAX_VALUE)
    val shows = shows()
    return withContext(Dispatchers.Default) {
        val byId = items.associateBy { it.id }
        val today = date(now, zone)
        // Newest first, and only of titles that are still here.
        val happened = log.mapNotNull { entry -> byId[entry.itemId]?.let { it to entry } }
        val lastTouched = happened.groupBy({ it.first.id }, { it.second.at }).mapValues { it.value.first() }
        val newestFirst = items.sortedByDescending { it.updatedAt }
        val watched = items.filter { it.status == Status.WATCHED }
        val favorites = newestFirst.filter { it.favorite }
        Dashboard(
            total = items.size,
            hoursWatched = ((items.sumOf { minutes(it, shows[it.id]) } + HOUR / 2) / HOUR).toInt(),
            episodesWatched = items.sumOf { item -> shows[item.id]?.watches.orEmpty().count { it.season > 0 } },
            progress = items.mapNotNull { item -> shows[item.id]?.let { item.id to it.progress(item.draft.running, today) } }.toMap(),
            addedThisWeek = items.count { it.createdAt > now - WEEK_MS },
            statuses =
                Status.entries.map { status ->
                    val these = items.filter { it.status == status }
                    Slice(status, these.size, shelfOf(these, ShelfView(status)))
                },
            types =
                MediaType.entries.map { type ->
                    val these = items.filter { it.mediaType == type }
                    Slice(type, these.size, shelfOf(these, ShelfView(Status.WATCHED, type)))
                },
            genres = topGenres(watched),
            favorites =
                Slice(
                    Unit,
                    favorites.size,
                    shelfOf(favorites, ShelfView(Status.WATCHED)).copy(favoritesOnly = true),
                ),
            favoriteTitles = favorites.take(FAVOURITES),
            continueWatching =
                newestFirst
                    .filter { it.status == Status.WATCHING }
                    .sortedByDescending { lastTouched.getOrDefault(it.id, it.updatedAt) },
            recent =
                happened
                    .distinctBy { (item, entry) -> Triple(item.id, entry.kind, date(entry.at, zone)) }
                    .take(RECENT)
                    .map { (item, entry) -> Happening(item, entry.kind, said(date(entry.at, zone), today)) },
            heatmap = heatmap(happened.map { date(it.second.at, zone) }, today),
        )
    }
}

// What has been watched of a title, in minutes: a film each time, a show episode by episode.
private fun minutes(
    item: Item,
    state: ShowState?,
): Long {
    val length = item.draft.runtime ?: 0
    if (item.mediaType == MediaType.MOVIE) return length.toLong() * item.timesWatched
    val ticked = state?.minutesWatched(length) ?: 0
    // A show marked watched without every tick still counts whole.
    return if (item.status == Status.WATCHED) maxOf(ticked, length.toLong()) else ticked
}

private fun date(
    at: Long,
    zone: ZoneId,
): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

// The shelf holding most of [items], or [otherwise] when there are none.
private fun shelfOf(
    items: List<Item>,
    otherwise: ShelfView,
): ShelfView =
    items
        .groupingBy { it.status to it.mediaType }
        .eachCount()
        .entries
        .sortedWith(
            compareByDescending<Map.Entry<Pair<Status, MediaType>, Int>> { it.value }.thenBy { it.key.first }.thenBy { it.key.second },
        ).firstOrNull()
        ?.let { ShelfView(it.key.first, it.key.second) }
        ?: otherwise

// Most common first; a tie goes by name.
private fun topGenres(watched: List<Item>): List<Slice<String>> =
    watched
        .flatMap { item -> item.draft.genres.map { it to item } }
        .groupBy({ it.first }, { it.second })
        .entries
        .sortedWith(compareByDescending<Map.Entry<String, List<Item>>> { it.value.size }.thenBy { it.key })
        .take(GENRES)
        .map { (genre, items) ->
            Slice(genre, items.size, shelfOf(items, ShelfView(Status.WATCHED)).copy(search = genre))
        }

private val THIS_YEAR = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
private val ANOTHER_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)

private fun said(
    day: LocalDate,
    today: LocalDate,
): String {
    val ago = ChronoUnit.DAYS.between(day, today)
    return when {
        ago <= 0 -> "Today"
        ago == 1L -> "Yesterday"
        ago < 7 -> "$ago days ago"
        day.year == today.year -> day.format(THIS_YEAR)
        else -> day.format(ANOTHER_YEAR)
    }
}
