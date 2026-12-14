package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import app.lumiere.core.progress.Episode
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A Lumière server's public catalogue, which needs no account. [address] is its
 * API's (".../api/v1"); while there is none it stays out of it.
 */
class ServerSource(
    private val http: Http,
    private val address: suspend () -> String,
) : MetadataSource() {
    override suspend fun list(request: ListRequest): Fetched<List<CatalogueTitle>>? {
        val base = base() ?: return null
        val url =
            when (request) {
                is ListRequest.Search -> {
                    base.media("search", "query" to request.query)
                }

                is ListRequest.Trending -> {
                    base.media("trending")
                }

                is ListRequest.Popular -> {
                    base.media("popular")
                }

                is ListRequest.TopRated -> {
                    base.media("top-rated")
                }

                // Only the explorer is left. (A last "is" branch would hide an unreachable one from coverage.)
                else -> {
                    val explore = request as ListRequest.Discover
                    base.media(
                        "discover",
                        "genre" to explore.genre,
                        "decade" to explore.decade?.toString(),
                        "sort_by" to explore.sort.wire(explore.type),
                    )
                }
            }
        return http.json(url.of(request.type)) { titlesFrom(it, request.type) }
    }

    override suspend fun details(
        tmdbId: Long,
        type: MediaType,
    ): Fetched<TitleDetails>? {
        val base = base() ?: return null
        return http.json(base.media("details", "tmdb_id" to tmdbId.toString()).of(type)) { detailsFrom(it, type) }
    }

    override suspend fun episodes(show: ShowRef): Fetched<ShowEpisodes>? {
        val base = base() ?: return null
        val id = show.tmdbId ?: return null

        suspend fun season(number: Int) =
            http.json(
                base
                    .media("tv")
                    .addPathSegment(id.toString())
                    .addPathSegment("seasons")
                    .addPathSegment(number.toString())
                    .of(show.mediaType),
            ) { body ->
                val episodes =
                    body.list("episodes").map {
                        Episode(number, it.int("number")!!, it.text("name"), it.text("airDate"), it.int("runtime"))
                    }
                val seasons = body.list("seasons").map { it.jsonPrimitive.int }
                Triple(seasons, body.text("running") == "true", episodes)
            }
        // The first season also says which others there are, and whether more are coming.
        val first = season(1)
        if (first !is Fetched.Ok) return first as Fetched.Failed
        val (seasons, running, ofFirst) = first.value
        val episodes = ofFirst.toMutableList()
        for (number in seasons - 1) {
            val more = season(number)
            if (more !is Fetched.Ok) return more as Fetched.Failed
            episodes += more.value.third
        }
        return Fetched.Ok(ShowEpisodes(episodes.sortedBy { it.ref }, running))
    }

    override suspend fun metadata(wanted: Wanted): Fetched<Metadata>? {
        val base = base() ?: return null
        val type = wanted.mediaType
        wanted.tmdbId?.let { id ->
            return http.json(base.media("details", "tmdb_id" to id.toString()).of(type)) {
                val found = detailsFrom(it, type)
                val about = found.about
                Metadata(about.posterUrl, about.backdropUrl, about.genres, about.overview, found.runtime)
            }
        }
        val name = arrayOf("title" to wanted.title, "year" to wanted.year?.toString())
        val poster =
            http.json(base.media("poster", *name).of(type)) { body: JsonElement ->
                Metadata(coverUrl = body.text("coverUrl"), genres = body.strings("genres"), description = body.text("description"))
            }
        if (poster !is Fetched.Ok) return poster
        val runtime = http.json(base.media("runtime", *name).of(type)) { it.int("runtime") }
        return Fetched.Ok(poster.value.copy(runtime = (runtime as? Fetched.Ok)?.value))
    }

    private suspend fun base(): HttpUrl? = address().trimEnd('/').toHttpUrlOrNull()

    private fun HttpUrl.media(
        path: String,
        vararg query: Pair<String, String?>,
    ): HttpUrl.Builder {
        val url = newBuilder().addPathSegment("media").addPathSegment(path)
        query.forEach { (name, value) -> if (value != null) url.addQueryParameter(name, value) }
        return url
    }

    private fun HttpUrl.Builder.of(type: MediaType): HttpUrl = addQueryParameter("type", type.wire).build()
}
