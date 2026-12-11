package app.lumiere.core.media

import app.lumiere.core.model.MediaType

/** The decades the explorer offers, newest first. */
val DECADES: List<Int> = (2020 downTo 1950 step 10).toList()

/** What the explorer is set to. */
data class Explore(
    val type: MediaType = MediaType.MOVIE,
    val genre: String? = null,
    val decade: Int? = null,
    val sort: DiscoverSort = DiscoverSort.POPULAR,
) {
    /** [name] chosen, or taken back if it already was. */
    fun genre(name: String): Explore = copy(genre = name.takeIf { it != genre })

    fun decade(year: Int): Explore = copy(decade = year.takeIf { it != decade })

    /** Another kind of title, keeping the genre only if that kind has it. */
    fun of(kind: MediaType): Explore = copy(type = kind, genre = genre?.takeIf { it in genres(kind) })

    fun request(): ListRequest = ListRequest.Discover(type, genre, decade, sort)
}

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

/** How long ago [then] was, seen from [now]: "3 hours ago". */
fun agoText(
    then: Long,
    now: Long,
): String {
    val age = now - then

    fun many(
        count: Long,
        unit: String,
    ) = "$count $unit${if (count == 1L) "" else "s"} ago"

    return when {
        age < MINUTE -> "just now"
        age < HOUR -> many(age / MINUTE, "minute")
        age < DAY -> many(age / HOUR, "hour")
        else -> many(age / DAY, "day")
    }
}
