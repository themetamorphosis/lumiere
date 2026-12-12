package app.lumiere.core.media

import kotlin.math.round

// The server's formulas (services/api/internal/media). A runtime is the total, in minutes.

private val HOURS = Regex("""(\d+)\s*hr""")
private val MINUTES = Regex("""(\d+)\s*min""")
private const val ANIME_EPISODE = 24
private const val TV_EPISODE = 25.0

/** Jikan's "24 min per ep" or "1 hr 30 min", times the number of episodes. */
fun animeRuntime(
    duration: String,
    episodes: Int?,
): Int {
    val minutes = MINUTES.find(duration)?.let { it.groupValues[1].toInt() }
    val each =
        if ("hr" in duration) {
            HOURS.find(duration)?.let { it.groupValues[1].toInt() * 60 + (minutes ?: 0) }
        } else {
            minutes
        }
    return (each ?: ANIME_EPISODE) * counted(episodes)
}

/** TMDB's episode lengths averaged (else the last episode's, else a guess), times the number of episodes. */
fun totalTvRuntime(
    episodeLengths: List<Int>,
    lastEpisode: Int?,
    episodes: Int?,
): Int {
    val each =
        if (episodeLengths.isNotEmpty()) {
            episodeLengths.average()
        } else {
            lastEpisode?.takeIf { it > 0 }?.toDouble() ?: TV_EPISODE
        }
    // kotlin.math.round takes halves to the even number, as the server does.
    return round(each * counted(episodes)).toInt()
}

// An unknown number of episodes counts as one.
private fun counted(episodes: Int?): Int = maxOf(episodes ?: 1, 1)
