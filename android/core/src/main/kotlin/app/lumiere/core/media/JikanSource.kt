package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import app.lumiere.core.progress.Episode
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl

private const val PAUSE_MS = 400L
private const val SEARCHED = 8
private const val PAGES = 20
private const val DATE = 10

/** MyAnimeList's catalogue, through Jikan: anime only, and no key needed. */
class JikanSource(
    private val http: Http,
    private val base: String = "https://api.jikan.moe/v4",
    /** Jikan answers three requests a second, so pages of a long show are spaced out. */
    private val pause: suspend () -> Unit = { delay(PAUSE_MS) },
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

    override suspend fun episodes(show: ShowRef): Fetched<ShowEpisodes>? {
        if (show.mediaType != MediaType.ANIME) return null
        val id =
            show.malId ?: run {
                val found = search(show.title, SEARCHED) { it.map(::title).matching(show)?.malId }
                if (found !is Fetched.Ok) return found as Fetched.Failed
                found.value ?: return Fetched.Failed(Problem.NOT_FOUND)
            }
        val about =
            http.json("$base/anime/$id".toHttpUrl()) { body ->
                val data = body.field("data")!!
                val minutes = animeRuntime(data.text("duration").orEmpty(), 1)
                Triple(data.text("airing") == "true", data.int("episodes") ?: 0, minutes)
            }
        if (about !is Fetched.Ok) return about as Fetched.Failed
        val (airing, count, minutes) = about.value
        val listed = mutableMapOf<Int, Episode>()
        var page = 1
        while (page <= PAGES) {
            pause()
            val url =
                "$base/anime/$id/episodes"
                    .toHttpUrl()
                    .newBuilder()
                    .addQueryParameter("page", page.toString())
                    .build()
            val found =
                http.json(url) { body ->
                    body.list("data").forEach {
                        val number = it.int("mal_id")!!
                        listed[number] = Episode(1, number, it.text("title"), it.text("aired")?.take(DATE), minutes)
                    }
                    body.field("pagination")?.text("has_next_page") == "true"
                }
            if (found !is Fetched.Ok) return found as Fetched.Failed
            if (!found.value) break
            page++
        }
        // MyAnimeList often knows how many there are before it has named them all.
        val total = maxOf(count, listed.keys.maxOrNull() ?: 0)
        val episodes = (1..total).map { listed[it] ?: Episode(1, it, runtime = minutes) }
        return Fetched.Ok(ShowEpisodes(episodes, airing, malId = id))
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
            malId = entry.long("mal_id"),
        )
    }
}
