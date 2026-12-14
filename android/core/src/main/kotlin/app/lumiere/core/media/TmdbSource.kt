package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import app.lumiere.core.progress.Episode
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl

private const val SEARCH_LIMIT = 8
private const val APPENDED = 20
private const val CAST_LIMIT = 8
private val WRITERS = setOf("Writer", "Screenplay", "Teleplay", "Author")
private val COMPOSERS = setOf("Original Music Composer", "Music", "Composer")

/** The Movie Database, asked directly with the person's key. Without a key it stays out of it. */
class TmdbSource(
    private val http: Http,
    private val key: suspend () -> String,
    private val base: String = "https://api.themoviedb.org/3",
    private val images: String = "https://image.tmdb.org/t/p/",
) : MetadataSource() {
    override suspend fun list(request: ListRequest): Fetched<List<CatalogueTitle>>? {
        val key = key().ifBlank { return null }
        val type = request.type
        val kind = kind(type)
        val anime = type == MediaType.ANIME
        return when (request) {
            is ListRequest.Search -> {
                get(key, "search/$kind", "query" to request.query, "include_adult" to "false") { body ->
                    val found = body.list("results")
                    // TMDB has no anime of its own: it is the animation among the series.
                    val kept = if (anime) found.filter { ANIMATION in it.genreIds() } else found
                    kept.take(SEARCH_LIMIT).map { title(it, type) }
                }
            }

            is ListRequest.Trending -> {
                if (anime) discover(key, type, "popularity.desc") else shelf(key, type, "trending/$kind/day")
            }

            is ListRequest.Popular -> {
                if (anime) discover(key, type, "popularity.desc") else shelf(key, type, "$kind/popular")
            }

            is ListRequest.TopRated -> {
                if (anime) {
                    discover(key, type, "vote_average.desc", "vote_count.gte" to "100")
                } else {
                    shelf(key, type, "$kind/top_rated")
                }
            }

            // Only the explorer is left. (A last "is" branch would hide an unreachable one from coverage.)
            else -> {
                explore(key, request as ListRequest.Discover)
            }
        }
    }

    private suspend fun explore(
        key: String,
        request: ListRequest.Discover,
    ): Fetched<List<CatalogueTitle>> {
        val type = request.type
        val anime = type == MediaType.ANIME
        val ids = request.genre?.let { genreIds(type, it) }.orEmpty() + listOfNotNull(ANIMATION.takeIf { anime })
        val date = if (type == MediaType.MOVIE) "primary_release_date" else "first_air_date"
        val filters =
            buildList {
                add("include_adult" to "false")
                // A comma means "all of these", which "anime and comedy" needs.
                if (ids.isNotEmpty()) add("with_genres" to ids.joinToString(","))
                if (anime) add("with_original_language" to "ja")
                request.decade?.let {
                    add("$date.gte" to "$it-01-01")
                    add("$date.lte" to "${it + 9}-12-31")
                }
            }
        return shelf(key, type, "discover/${kind(type)}", "sort_by" to request.sort.wire(type), *filters.toTypedArray())
    }

    override suspend fun details(
        tmdbId: Long,
        type: MediaType,
    ): Fetched<TitleDetails>? {
        val key = key().ifBlank { return null }
        return get(key, "${kind(type)}/$tmdbId", "append_to_response" to "credits,videos") { body ->
            val credits = body.field("credits")
            val crew = credits?.list("crew").orEmpty()

            fun crewed(jobs: Set<String>) = crew.filter { it.text("job") in jobs }.mapNotNull { it.text("name") }.distinct()

            val videos =
                body
                    .field("videos")
                    ?.list("results")
                    .orEmpty()
                    .filter { it.text("site") == "YouTube" }
            TitleDetails(
                about =
                    title(body, type).copy(
                        tmdbId = tmdbId,
                        posterUrl = image("w500", body.text("poster_path")),
                        genres = body.names("genres"),
                    ),
                runtime = body.int("runtime")?.takeIf { it > 0 } ?: body.episodeLengths().firstOrNull(),
                directors = crewed(setOf("Director")),
                writers = crewed(WRITERS),
                composers = crewed(COMPOSERS),
                cast =
                    credits?.list("cast").orEmpty().take(CAST_LIMIT).map {
                        CastMember(it.text("name").orEmpty(), it.text("character").orEmpty(), image("w185", it.text("profile_path")))
                    },
                trailerKey = (videos.firstOrNull { it.text("type") == "Trailer" } ?: videos.firstOrNull())?.text("key"),
            )
        }
    }

    override suspend fun episodes(show: ShowRef): Fetched<ShowEpisodes>? {
        val key = key().ifBlank { return null }
        val id = show.tmdbId ?: return null
        val about =
            get(key, "tv/$id") { body ->
                val seasons = body.list("seasons").mapNotNull { it.int("season_number") }
                seasons to (body.text("in_production") == "true")
            }
        if (about !is Fetched.Ok) return about as Fetched.Failed
        val (seasons, running) = about.value
        val episodes = mutableListOf<Episode>()
        // TMDB appends at most twenty seasons to one answer.
        for (chunk in seasons.chunked(APPENDED)) {
            val found =
                get(key, "tv/$id", "append_to_response" to chunk.joinToString(",") { "season/$it" }) { body ->
                    chunk.flatMap { season ->
                        body.field("season/$season")?.list("episodes").orEmpty().map {
                            val number = it.int("episode_number")!!
                            Episode(season, number, it.text("name"), it.text("air_date"), it.int("runtime")?.takeIf { m -> m > 0 })
                        }
                    }
                }
            if (found !is Fetched.Ok) return found as Fetched.Failed
            episodes += found.value
        }
        return Fetched.Ok(ShowEpisodes(episodes, running))
    }

    override suspend fun metadata(wanted: Wanted): Fetched<Metadata>? {
        val key = key().ifBlank { return null }
        val type = wanted.mediaType
        var id = wanted.tmdbId
        if (id == null) {
            val found = firstMatch(key, wanted)
            if (found is Fetched.Failed) return found
            id = (found as Fetched.Ok).value ?: return Fetched.Ok(Metadata())
        }
        return get(key, "${kind(type)}/$id") { body ->
            Metadata(
                coverUrl = image("w780", body.text("poster_path")),
                backdropUrl = image("w1280", body.text("backdrop_path")),
                genres = body.names("genres"),
                description = body.text("overview"),
                runtime =
                    if (type == MediaType.MOVIE) {
                        body.int("runtime")?.takeIf { it > 0 }
                    } else {
                        totalTvRuntime(
                            body.episodeLengths(),
                            body.field("last_episode_to_air")?.int("runtime"),
                            body.int("number_of_episodes"),
                        )
                    },
            )
        }
    }

    // The first title TMDB finds by this name, as the server takes it.
    private suspend fun firstMatch(
        key: String,
        wanted: Wanted,
    ): Fetched<Long?> {
        val yearName = if (wanted.mediaType == MediaType.MOVIE) "year" else "first_air_date_year"
        val query =
            listOfNotNull(
                "query" to wanted.title,
                "include_adult" to "false",
                wanted.year?.let { yearName to it.toString() },
            )
        return get(key, "search/${kind(wanted.mediaType)}", *query.toTypedArray()) { it.list("results").firstOrNull()?.long("id") }
    }

    private suspend fun shelf(
        key: String,
        type: MediaType,
        path: String,
        vararg query: Pair<String, String>,
    ) = get(key, path, *query) { body -> body.list("results").map { title(it, type) } }

    private suspend fun discover(
        key: String,
        type: MediaType,
        sort: String,
        vararg more: Pair<String, String>,
    ) = shelf(
        key,
        type,
        "discover/tv",
        "sort_by" to sort,
        "with_genres" to ANIMATION.toString(),
        "with_original_language" to "ja",
        *more,
    )

    private suspend fun <T> get(
        key: String,
        path: String,
        vararg query: Pair<String, String>,
        read: (JsonElement) -> T,
    ): Fetched<T> {
        val url = "$base/$path".toHttpUrl().newBuilder()
        query.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return http.json(url.addQueryParameter("api_key", key).build(), read)
    }

    private fun title(
        body: JsonElement,
        type: MediaType,
    ): CatalogueTitle {
        val film = type == MediaType.MOVIE
        return CatalogueTitle(
            tmdbId = body.long("id"),
            title = body.text(if (film) "title" else "name").orEmpty(),
            mediaType = type,
            year = yearOf(body.text(if (film) "release_date" else "first_air_date")),
            posterUrl = image("w342", body.text("poster_path")),
            backdropUrl = image("w1280", body.text("backdrop_path")),
            overview = body.text("overview"),
            genres = body.genreIds().mapNotNull { genreName(type, it) },
            rating = body.double("vote_average"),
        )
    }

    private fun image(
        size: String,
        path: String?,
    ): String? = path?.let { "$images$size$it" }

    private fun kind(type: MediaType) = if (type == MediaType.MOVIE) "movie" else "tv"

    private fun JsonElement.genreIds(): List<Int> = list("genre_ids").map { it.jsonPrimitive.int }

    private fun JsonElement.episodeLengths(): List<Int> = list("episode_run_time").map { it.jsonPrimitive.int }
}
