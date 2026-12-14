package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import app.lumiere.core.progress.Episode

/** A title as a catalogue lists it. Only a TMDB title has a [tmdbId]. */
data class CatalogueTitle(
    val tmdbId: Long?,
    val title: String,
    val mediaType: MediaType,
    val year: Int? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    /** Out of ten. */
    val rating: Double? = null,
    /** TVMaze's and MyAnimeList's ids, from their own searches. */
    val tvmazeId: Long? = null,
    val malId: Long? = null,
)

data class CastMember(
    val name: String,
    val character: String,
    val photoUrl: String?,
)

/** Everything a title's page can show. */
data class TitleDetails(
    val about: CatalogueTitle,
    /** Minutes. */
    val runtime: Int? = null,
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val composers: List<String> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    /** A YouTube video id. */
    val trailerKey: String? = null,
)

/** What a saved title can be given. */
data class Metadata(
    val coverUrl: String? = null,
    val backdropUrl: String? = null,
    val genres: List<String> = emptyList(),
    val description: String? = null,
    val runtime: Int? = null,
) {
    /** There is nothing left to ask another source for. A backdrop is a bonus. */
    val complete: Boolean get() = coverUrl != null && genres.isNotEmpty() && description != null && runtime != null

    /** This, with its blanks taken from [other]. */
    fun filledBy(other: Metadata): Metadata =
        Metadata(
            coverUrl ?: other.coverUrl,
            backdropUrl ?: other.backdropUrl,
            genres.ifEmpty { other.genres },
            description ?: other.description,
            runtime ?: other.runtime,
        )
}

/** The title that metadata is wanted for. */
data class Wanted(
    val title: String,
    val mediaType: MediaType,
    val year: Int?,
    val tmdbId: Long?,
)

enum class DiscoverSort(
    val label: String,
) {
    POPULAR("Popular"),
    RATING("Top rated"),
    NEWEST("Newest"),
    ;

    /** TMDB's name for it; films and series date themselves differently. */
    fun wire(type: MediaType): String =
        when (this) {
            POPULAR -> "popularity.desc"
            RATING -> "vote_average.desc"
            NEWEST -> if (type == MediaType.MOVIE) "primary_release_date.desc" else "first_air_date.desc"
        }
}

/** A list of titles that can be asked for. */
sealed interface ListRequest {
    val type: MediaType

    data class Search(
        override val type: MediaType,
        val query: String,
    ) : ListRequest

    data class Trending(
        override val type: MediaType,
    ) : ListRequest

    data class Popular(
        override val type: MediaType,
    ) : ListRequest

    data class TopRated(
        override val type: MediaType,
    ) : ListRequest

    data class Discover(
        override val type: MediaType,
        val genre: String?,
        /** The first year of it: 1990. */
        val decade: Int?,
        val sort: DiscoverSort,
    ) : ListRequest
}

/** Why a catalogue gave nothing. [message] is for the person. */
enum class Problem(
    val message: String,
) {
    OFFLINE("You're offline."),
    BAD_KEY("The TMDB key was refused. Check it under More."),
    BUSY("The catalogue is busy. Try again in a minute."),
    UNAVAILABLE("The catalogue isn't answering. Try again later."),
    MALFORMED("The catalogue sent something unreadable."),
    NOT_FOUND("The catalogue doesn't have this title."),
    NO_SOURCE("Add a TMDB key under More to browse titles."),
}

sealed interface Fetched<out T> {
    data class Ok<T>(
        val value: T,
    ) : Fetched<T>

    data class Failed(
        val problem: Problem,
    ) : Fetched<Nothing>
}

/**
 * Somewhere titles can be looked up. Each answers only what it knows: null
 * means "not something I can do", so the next source is asked.
 */
abstract class MetadataSource {
    open suspend fun list(request: ListRequest): Fetched<List<CatalogueTitle>>? = null

    open suspend fun details(
        tmdbId: Long,
        type: MediaType,
    ): Fetched<TitleDetails>? = null

    open suspend fun metadata(wanted: Wanted): Fetched<Metadata>? = null

    open suspend fun episodes(show: ShowRef): Fetched<ShowEpisodes>? = null
}

/** A show's episodes as a catalogue gives them, and the ids it goes by there. */
data class ShowEpisodes(
    val episodes: List<Episode>,
    /** More are still coming. */
    val running: Boolean,
    val tvmazeId: Long? = null,
    val malId: Long? = null,
)

/** The show whose episodes are wanted. */
data class ShowRef(
    val title: String,
    val mediaType: MediaType,
    val year: Int?,
    val tmdbId: Long? = null,
    val tvmazeId: Long? = null,
    val malId: Long? = null,
)

/** Where a show's list of episodes is kept on the phone. */
interface ShowStore {
    /** When the list was last read from a catalogue, or null. */
    suspend fun listedAt(id: String): Long?

    /** Replaces the list, and what the catalogue says of the show. Not an edit. */
    suspend fun keepShow(
        id: String,
        show: ShowEpisodes,
    )
}
