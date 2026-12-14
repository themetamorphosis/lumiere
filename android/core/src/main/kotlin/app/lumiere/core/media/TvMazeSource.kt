package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import app.lumiere.core.progress.Episode
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl

// TVMaze writes its summaries in HTML.
private val TAGS = Regex("<[^<]+?>")

/** TVMaze: series only, and no key needed. */
class TvMazeSource(
    private val http: Http,
    private val base: String = "https://api.tvmaze.com",
) : MetadataSource() {
    override suspend fun list(request: ListRequest): Fetched<List<CatalogueTitle>>? {
        if (request !is ListRequest.Search || request.type != MediaType.TV) return null
        return search(request.query) { it }
    }

    override suspend fun metadata(wanted: Wanted): Fetched<Metadata>? {
        if (wanted.mediaType != MediaType.TV) return null
        return search(wanted.title) { found ->
            found.firstOrNull()?.let { Metadata(coverUrl = it.posterUrl, genres = it.genres, description = it.overview) } ?: Metadata()
        }
    }

    override suspend fun episodes(show: ShowRef): Fetched<ShowEpisodes>? {
        if (show.mediaType != MediaType.TV) return null
        val id =
            show.tvmazeId ?: run {
                val found = search(show.title) { it.matching(show)?.tvmazeId }
                if (found !is Fetched.Ok) return found as Fetched.Failed
                found.value ?: return Fetched.Failed(Problem.NOT_FOUND)
            }
        val url =
            "$base/shows/$id"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("embed", "episodes")
                .build()
        return http.json(url) { body ->
            val episodes =
                body.field("_embedded")!!.list("episodes").mapNotNull { entry ->
                    val number = entry.int("number") ?: return@mapNotNull null
                    Episode(entry.int("season")!!, number, entry.text("name"), entry.text("airdate"), entry.int("runtime"))
                }
            ShowEpisodes(episodes, running = body.text("status") != "Ended", tvmazeId = id)
        }
    }

    private suspend fun <T> search(
        query: String,
        read: (List<CatalogueTitle>) -> T,
    ): Fetched<T> {
        val url =
            "$base/search/shows"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("q", query)
                .build()
        return http.json(url) { body -> read(body.jsonArray.map(::title)) }
    }

    private fun title(entry: JsonElement): CatalogueTitle {
        val show = entry.field("show")!!
        val image = show.field("image")
        return CatalogueTitle(
            tmdbId = null,
            title = show.text("name").orEmpty(),
            mediaType = MediaType.TV,
            year = yearOf(show.text("premiered")),
            posterUrl = image?.text("original") ?: image?.text("medium"),
            overview = show.text("summary")?.let { it.replace(TAGS, "").ifBlank { null } },
            genres = show.strings("genres"),
            rating = show.field("rating")?.double("average"),
            tvmazeId = show.long("id"),
        )
    }
}
