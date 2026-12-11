package app.lumiere.core.media

import app.lumiere.core.model.MediaType

// TMDB's genre ids, as the server lists them. Series and anime share the series list.
private val MOVIE_GENRES =
    mapOf(
        28 to "Action",
        12 to "Adventure",
        16 to "Animation",
        35 to "Comedy",
        80 to "Crime",
        99 to "Documentary",
        18 to "Drama",
        10751 to "Family",
        14 to "Fantasy",
        36 to "History",
        27 to "Horror",
        10402 to "Music",
        9648 to "Mystery",
        10749 to "Romance",
        878 to "Science Fiction",
        10770 to "TV Movie",
        53 to "Thriller",
        10752 to "War",
        37 to "Western",
    )

private val TV_GENRES =
    mapOf(
        10759 to "Action & Adventure",
        16 to "Animation",
        35 to "Comedy",
        80 to "Crime",
        99 to "Documentary",
        18 to "Drama",
        10751 to "Family",
        10762 to "Kids",
        9648 to "Mystery",
        10763 to "News",
        10764 to "Reality",
        10765 to "Sci-Fi & Fantasy",
        10766 to "Soap",
        10767 to "Talk",
        10768 to "War & Politics",
        37 to "Western",
    )

internal const val ANIMATION = 16

private fun table(type: MediaType) = if (type == MediaType.MOVIE) MOVIE_GENRES else TV_GENRES

/** The genres a kind of title can be filtered by. */
fun genres(type: MediaType): List<String> = table(type).values.toList()

fun genreName(
    type: MediaType,
    id: Int,
): String? = table(type)[id]

fun genreIds(
    type: MediaType,
    name: String,
): List<Int> = table(type).filterValues { it.equals(name, ignoreCase = true) }.keys.toList()
