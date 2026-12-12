package app.lumiere.core.media

import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the queue needs from wherever titles are kept. */
interface EnrichStore {
    /** The titles still wanting details or a poster, oldest first, leaving out those given up on. */
    suspend fun awaiting(): List<Item>

    /**
     * Fills the blanks of [asked] with what was [found] and the saved pictures,
     * unless it has since been deleted, or (a typed title) renamed. With [done]
     * its details are not asked for again.
     */
    suspend fun enriched(
        asked: Item,
        found: Metadata,
        poster: String?,
        backdrop: String?,
        done: Boolean,
    )

    /** Counts a failure against a title; after a few it is given up on. */
    suspend fun enrichFailed(id: String)

    /** The names of every picture a title uses. */
    suspend fun pictures(): Set<String>

    suspend fun forgetPictures(names: Set<String>)
}

private enum class Outcome { DONE, LATER, UNREACHED }

/** Fetches what saved titles are missing: details where blank, and their pictures. */
class EnrichQueue(
    private val store: EnrichStore,
    private val source: MetadataSource,
    private val posters: PosterStore,
) {
    private val lock = Mutex()

    /** Works through the waiting titles. False means some are worth trying again later. */
    suspend fun drain(): Boolean =
        lock.withLock {
            var settled = true
            // Each kind of title has its own catalogue, so one being down need not hold up the rest.
            val unreached = mutableSetOf<MediaType>()
            for (item in store.awaiting()) {
                // No answer, or told to wait: others of this kind would fare no better.
                if (item.mediaType in unreached) continue
                val outcome = enrich(item)
                if (outcome == Outcome.UNREACHED) unreached += item.mediaType
                if (outcome != Outcome.DONE) settled = false
            }
            settled
        }

    /** Deletes pictures no title uses, and forgets damaged ones so they are fetched again. */
    suspend fun tidy() =
        lock.withLock {
            val used = store.pictures()
            val damaged = used.filterNot(posters::intact).toSet()
            store.forgetPictures(damaged)
            posters.sweep(used - damaged)
        }

    private suspend fun enrich(item: Item): Outcome {
        var found = Metadata()
        var done = true
        if (item.needsEnrich) {
            val wanted = Wanted(item.title, item.mediaType, item.year, item.draft.tmdbId)
            val answer = source.metadata(wanted) ?: Fetched.Failed(Problem.NO_SOURCE)
            if (answer is Fetched.Ok) {
                found = answer.value
            } else {
                when ((answer as Fetched.Failed).problem) {
                    Problem.OFFLINE, Problem.BUSY -> return Outcome.UNREACHED

                    // Nothing to ask until there is a key; a typed cover can still be fetched.
                    Problem.BAD_KEY, Problem.NO_SOURCE -> done = false

                    Problem.UNAVAILABLE -> return failed(item, Outcome.LATER)

                    Problem.NOT_FOUND, Problem.MALFORMED -> return failed(item, Outcome.DONE)
                }
            }
        }
        var outcome = Outcome.DONE
        var poster: String? = null
        val cover = item.draft.coverUrl ?: found.coverUrl
        if (cover != null && item.poster == null) {
            val got = posters.fetch(cover)
            if (got is Fetched.Ok) {
                poster = got.value
            } else {
                val problem = (got as Fetched.Failed).problem
                if (problem == Problem.OFFLINE) return Outcome.UNREACHED
                val hopeless = problem == Problem.NOT_FOUND || problem == Problem.MALFORMED
                outcome = failed(item, if (hopeless) Outcome.DONE else Outcome.LATER)
            }
        }
        // The backdrop is a bonus: if it cannot be had, the title does without.
        val wide = found.backdropUrl.takeIf { item.backdrop == null }
        val backdrop = wide?.let { (posters.fetch(it) as? Fetched.Ok)?.value }
        store.enriched(item, found, poster, backdrop, done)
        return outcome
    }

    private suspend fun failed(
        item: Item,
        outcome: Outcome,
    ): Outcome {
        store.enrichFailed(item.id)
        return outcome
    }
}
