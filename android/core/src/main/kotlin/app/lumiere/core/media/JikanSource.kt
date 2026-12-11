package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl

/** MyAnimeList's catalogue, through Jikan: anime only, and no key needed. */
class JikanSource(
    private val http: Http,
    private val base: String = "https://api.jikan.moe/v4",
) : MetadataSource() {
    override suspend fun list(request: ListRequest): Fetched<List<CatalogueTitle>>? {
        if (request !is ListRequest.Search || request.type != MediaType.ANIME) return null
        return search(request.query, 8) { found -> found.map(::title) }
    }

    override suspend fun metadata(wanted: Wanted): Fetched<Metadata>? {
        if (wanted.mediaType != MediaType.ANIME) return null
        return search(wanted.title, 1) { found ->
            found.firstOrNull()?.let {
                val about = title(it)
                Metadata(
                    coverUrl = about.posterUrl,
                    genres = about.genres,
                    description = about.overview,
                    runtime = animeRuntime(it.text("duration").orEmpty(), it.int("episodes")),
                )
            } ?: Metadata()
        }
    }

    private suspend fun <T> search(
        query: String,
        limit: Int,
        read: (List<JsonElement>) -> T,
    ): Fetched<T> {
        val url =
            "$base/anime"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("limit", limit.toString())
                .build()
        return http.json(url) { read(it.list("data")) }
    }

    private fun title(entry: JsonElement): CatalogueTitle {
        val images = entry.field("images")?.field("jpg")
        return CatalogueTitle(
            tmdbId = null,
            title = entry.text("title_english") ?: entry.text("title").orEmpty(),
            mediaType = MediaType.ANIME,
            year = entry.int("year"),
            posterUrl = images?.text("large_image_url") ?: images?.text("image_url"),
            overview = entry.text("synopsis"),
            genres = entry.names("genres"),
            rating = entry.double("score"),
        )
    }
}
