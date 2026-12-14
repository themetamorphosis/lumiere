package app.lumiere.core.progress

import app.lumiere.core.model.Status
import java.time.LocalDate

/** Which episode: by season and number, so it survives a change of catalogue. Season 0 holds the specials. */
data class EpisodeRef(
    val season: Int,
    val number: Int,
) : Comparable<EpisodeRef> {
    val label: String get() = "S$season · E$number"

    override fun compareTo(other: EpisodeRef): Int = compareValuesBy(this, other, { it.season }, { it.number })
}

/** One episode as a catalogue lists it. [airDate] is "2026-12-14" when known. */
data class Episode(
    val season: Int,
    val number: Int,
    val name: String? = null,
    val airDate: String? = null,
    /** Minutes. */
    val runtime: Int? = null,
) {
    val ref: EpisodeRef get() = EpisodeRef(season, number)
}

/** An episode watched [plays] times, last at [lastAt] (epoch milliseconds). */
data class Watch(
    val season: Int,
    val number: Int,
    val plays: Int = 1,
    val lastAt: Long,
) {
    val ref: EpisodeRef get() = EpisodeRef(season, number)
}

/** The episodes of a show typed by hand: [counts] says how many each season has, from the first. */
fun typedEpisodes(counts: List<Int>): List<Episode> =
    buildList { counts.forEachIndexed { season, count -> repeat(count) { add(Episode(season + 1, it + 1)) } } }

/** A show's episodes, in order, and which of them have been watched. */
data class ShowState(
    val episodes: List<Episode> = emptyList(),
    val watches: List<Watch> = emptyList(),
) {
    /**
     * The episodes that can be ticked on [today]. An undated one counts unless the show may still be
     * making it: one that is [running], with dates, and nothing after it aired.
     */
    fun aired(
        running: Boolean,
        today: LocalDate,
    ): List<Episode> {
        val dates = episodes.associate { it.ref to it.airDate?.let { date -> runCatching { LocalDate.parse(date) }.getOrNull() } }
        val latest = dates.filterValues { it != null && !it.isAfter(today) }.keys.maxOrNull()
        val dated = dates.values.any { it != null }
        return episodes.filter { episode ->
            val date = dates[episode.ref]
            if (date != null) !date.isAfter(today) else !running || !dated || (latest != null && episode.ref < latest)
        }
    }

    fun progress(
        running: Boolean,
        today: LocalDate,
    ): Progress {
        val aired = aired(running, today).filter { it.season > 0 }
        val ticked = watches.filter { it.season > 0 }.map { it.ref }.toSet()
        val watched = if (episodes.isEmpty()) ticked.size else aired.count { it.ref in ticked }
        val last = ticked.maxOrNull()
        val left = aired.filter { it.ref !in ticked }
        return Progress(
            total = episodes.count { it.season > 0 },
            aired = aired.size,
            watched = watched,
            last = last,
            next = left.firstOrNull { last == null || it.ref > last } ?: left.firstOrNull(),
            running = running,
        )
    }
}

/** How far into a show someone is. Specials never count. */
data class Progress(
    /** Every episode listed, and those of them that have aired. Both are 0 while there is no list. */
    val total: Int,
    val aired: Int,
    val watched: Int,
    /** The furthest episode ticked. */
    val last: EpisodeRef?,
    val next: Episode?,
    val running: Boolean,
) {
    val complete: Boolean get() = aired > 0 && watched == aired
    val upToDate: Boolean get() = complete && running
    val fraction: Float get() = if (aired == 0) 0f else watched.toFloat() / aired

    /** "12 of 24 episodes", or just how many while there is no list. */
    val counted: String
        get() =
            when {
                aired > 0 -> "$watched of $aired episodes"
                watched == 1 -> "1 episode"
                else -> "$watched episodes"
            }
}

/** What "Mark up to here" ticks: every aired episode as far as [ref], across seasons. A special brings only specials. */
fun upTo(
    aired: List<Episode>,
    ref: EpisodeRef,
): List<EpisodeRef> = aired.map { it.ref }.filter { it <= ref && (it.season > 0) == (ref.season > 0) }

fun ofSeason(
    aired: List<Episode>,
    season: Int,
): List<EpisodeRef> = aired.filter { it.season == season }.map { it.ref }

/**
 * The status a show takes after an episode was ticked or unticked. [complete] says every aired
 * episode is now ticked.
 */
fun statusAfter(
    status: Status,
    ticked: Boolean,
    complete: Boolean,
    running: Boolean,
): Status =
    when {
        !ticked -> if (status == Status.WATCHED) Status.WATCHING else status
        complete && !running -> Status.WATCHED
        status == Status.WISHLIST -> Status.WATCHING
        else -> status
    }

/** The minutes spent on a show's episodes; [total] is the whole series' length, for those with none of their own. */
fun ShowState.minutesWatched(total: Int): Long {
    val lengths = episodes.associate { it.ref to it.runtime }
    val known = lengths.values.filterNotNull()
    val guess =
        when {
            known.isNotEmpty() -> known.average()
            episodes.isNotEmpty() -> total.toDouble() / episodes.size
            else -> 0.0
        }
    return watches.sumOf { watch -> (lengths[watch.ref]?.toDouble() ?: guess) * watch.plays }.toLong()
}
