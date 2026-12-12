package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import app.lumiere.core.rules.fold
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

// How long an answer is fresh: the server's times.
private const val SEARCH_FRESH = 5 * 60_000L
private const val LIST_FRESH = 30 * 60_000L
private const val DETAILS_FRESH = 6 * 60 * 60_000L

/** A catalogue's answer as it was saved, and when. */
data class Kept(
    val json: String,
    /** Epoch milliseconds. */
    val at: Long,
)

/** Where answers are kept on the phone. */
interface ResponseCache {
    suspend fun kept(key: String): Kept?

    suspend fun keep(
        key: String,
        json: String,
        at: Long,
    )
}

/** An answer and its age. [stale] says why there is no newer one, when it is an old one. */
data class Found<T>(
    val value: T,
    val fetchedAt: Long,
    val stale: Problem?,
)

/**
 * The catalogue as the screens use it: a fresh saved answer if there is one,
 * else a new one, else (offline, say) the old one.
 */
class Catalogue(
    private val source: SourceChain,
    private val cache: ResponseCache,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun list(request: ListRequest): Fetched<Found<List<CatalogueTitle>>> =
        cached(
            key = request.key(),
            fresh = if (request is ListRequest.Search) SEARCH_FRESH else LIST_FRESH,
            read = { titlesFrom(it, request.type) },
            write = { it.toJson() },
            // As the server: nothing found is asked again next time.
            worthKeeping = { it.isNotEmpty() },
            ask = { source.list(request) },
        )

    suspend fun details(
        tmdbId: Long,
        type: MediaType,
    ): Fetched<Found<TitleDetails>> =
        cached(
            key = "details:${type.wire}:$tmdbId",
            fresh = DETAILS_FRESH,
            read = { detailsFrom(it, type) },
            write = { it.toJson() },
            worthKeeping = { true },
            ask = { source.details(tmdbId, type) },
        )

    private suspend fun <T> cached(
        key: String,
        fresh: Long,
        read: (JsonElement) -> T,
        write: (T) -> JsonElement,
        worthKeeping: (T) -> Boolean,
        ask: suspend () -> Fetched<T>,
    ): Fetched<Found<T>> {
        // One that cannot be read (an older app's shape, say) is as good as none.
        val old =
            cache.kept(key)?.let { kept ->
                runCatching { Found(read(Json.parseToJsonElement(kept.json)), kept.at, null) }.getOrNull()
            }
        val at = now()
        if (old != null && at - old.fetchedAt < fresh) return Fetched.Ok(old)
        val answer = ask()
        if (answer is Fetched.Ok) {
            if (worthKeeping(answer.value)) cache.keep(key, write(answer.value).toString(), at)
            return Fetched.Ok(Found(answer.value, at, null))
        }
        val failed = answer as Fetched.Failed
        return if (old != null) Fetched.Ok(old.copy(stale = failed.problem)) else failed
    }
}

private fun ListRequest.key(): String {
    val what =
        when (this) {
            is ListRequest.Search -> "search:${fold(query.trim())}"

            is ListRequest.Trending -> "trending"

            is ListRequest.Popular -> "popular"

            is ListRequest.TopRated -> "top"

            // Only the explorer is left.
            else -> (this as ListRequest.Discover).let { "discover:${it.genre}:${it.decade}:${it.sort}" }
        }
    return "${type.wire}:$what"
}
