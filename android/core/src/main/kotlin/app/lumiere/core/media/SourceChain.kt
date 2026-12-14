package app.lumiere.core.media

import app.lumiere.core.model.MediaType

/** The sources in the order they are tried (TMDB, a server, then the free ones). Always answers. */
class SourceChain(
    private val sources: List<MetadataSource>,
) : MetadataSource() {
    override suspend fun list(request: ListRequest): Fetched<List<CatalogueTitle>> = first { it.list(request) }

    override suspend fun details(
        tmdbId: Long,
        type: MediaType,
    ): Fetched<TitleDetails> = first { it.details(tmdbId, type) }

    override suspend fun episodes(show: ShowRef): Fetched<ShowEpisodes> = first { it.episodes(show) }

    /** Asks one source after another until nothing is missing. */
    override suspend fun metadata(wanted: Wanted): Fetched<Metadata> {
        var gathered = Metadata()
        var answered = false
        var failure: Fetched.Failed? = null
        for (source in sources) {
            val found = source.metadata(wanted) ?: continue
            if (found is Fetched.Ok) {
                answered = true
                gathered = gathered.filledBy(found.value)
            } else if (failure == null) {
                failure = found as Fetched.Failed
            }
            if (gathered.complete) break
        }
        // Empty-handed after a failure is worth another try; empty-handed otherwise is the answer.
        if (gathered == Metadata() && failure != null) return failure
        return if (answered) Fetched.Ok(gathered) else Fetched.Failed(Problem.NO_SOURCE)
    }

    private suspend fun <T> first(ask: suspend (MetadataSource) -> Fetched<T>?): Fetched<T> {
        var failure: Fetched.Failed? = null
        for (source in sources) {
            val found = ask(source) ?: continue
            if (found is Fetched.Ok) return found
            if (failure == null) failure = found as Fetched.Failed
        }
        return failure ?: Fetched.Failed(Problem.NO_SOURCE)
    }
}
