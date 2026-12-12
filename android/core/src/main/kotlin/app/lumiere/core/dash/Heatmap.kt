package app.lumiere.core.dash

import java.time.LocalDate

private const val DAYS = 365L
private const val WEEK = 7

/** One day and how much happened on it. */
data class Day(
    val date: LocalDate,
    val count: Int,
) {
    /** How dark its square is: 0 for nothing, up to 3. */
    val level: Int
        get() =
            when {
                count == 0 -> 0
                count == 1 -> 1
                count < 4 -> 2
                else -> 3
            }
}

/** The last 365 days, oldest first, ending today. */
data class Heatmap(
    val days: List<Day>,
) {
    /** On how many of them anything happened. */
    val activeDays: Int get() = days.count { it.count > 0 }

    /** The days in columns of a week from Monday; the first starts with a null for each day before the window. */
    val weeks: List<List<Day?>>
        get() =
            (
                List<Day?>(
                    days
                        .first()
                        .date.dayOfWeek.value - 1,
                ) { null } + days
            ).chunked(WEEK)
}

/** A heatmap of [happened], one date for each thing that did. */
internal fun heatmap(
    happened: List<LocalDate>,
    today: LocalDate,
): Heatmap {
    val counts = happened.groupingBy { it }.eachCount()
    val first = today.minusDays(DAYS - 1)
    return Heatmap(List(DAYS.toInt()) { first.plusDays(it.toLong()) }.map { Day(it, counts.getOrDefault(it, 0)) })
}
