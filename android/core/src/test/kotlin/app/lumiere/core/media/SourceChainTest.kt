package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceChainTest {
    private val asked = mutableListOf<String>()

    /** A source that gives the same answers to everything. */
    private fun source(
        name: String,
        list: Fetched<List<CatalogueTitle>>? = null,
        details: Fetched<TitleDetails>? = null,
        metadata: Fetched<Metadata>? = null,
    ) = object : MetadataSource() {
        override suspend fun list(request: ListRequest) = list.also { asked += name }

        override suspend fun details(
            tmdbId: Long,
            type: MediaType,
        ) = details.also { asked += name }

        override suspend fun metadata(wanted: Wanted) = metadata.also { asked += name }
    }

    private val popular = ListRequest.Popular(MediaType.MOVIE)
    private val heat = CatalogueTitle(7, "Heat", MediaType.MOVIE)
    private val wanted = Wanted("Heat", MediaType.MOVIE, null, null)

    private fun <T> ok(value: T) = Fetched.Ok(value)

    private fun failed(problem: Problem) = Fetched.Failed(problem)

    @Test
    fun theFirstAnswerWinsAndNobodyElseIsAsked() =
        runBlocking {
            val chain =
                SourceChain(
                    listOf(source("a"), source("b", list = failed(Problem.BAD_KEY)), source("c", list = ok(listOf(heat))), source("d")),
                )
            assertEquals(listOf(heat), chain.list(popular).value())
            assertEquals(listOf("a", "b", "c"), asked)
        }

    @Test
    fun anEmptyListIsStillAnAnswer() =
        runBlocking {
            val chain = SourceChain(listOf(source("a", list = ok(emptyList())), source("b", list = ok(listOf(heat)))))
            assertEquals(emptyList<CatalogueTitle>(), chain.list(popular).value())
        }

    @Test
    fun whenAllFailTheFirstReasonIsGiven() =
        runBlocking {
            val chain =
                SourceChain(listOf(source("a", details = failed(Problem.BAD_KEY)), source("b", details = failed(Problem.OFFLINE))))
            assertEquals(Problem.BAD_KEY, chain.details(7, MediaType.MOVIE).problem())
            assertEquals(listOf("a", "b"), asked)
        }

    @Test
    fun whenNobodyCanAnswerThereIsNoSource() =
        runBlocking {
            val chain = SourceChain(listOf(source("a")))
            assertEquals(Problem.NO_SOURCE, chain.list(popular).problem())
            assertEquals(Problem.NO_SOURCE, chain.details(7, MediaType.MOVIE).problem())
            assertEquals(Problem.NO_SOURCE, chain.metadata(wanted).problem())
        }

    @Test
    fun metadataIsGatheredUntilNothingIsMissing() =
        runBlocking {
            val chain =
                SourceChain(
                    listOf(
                        source("a", metadata = ok(Metadata(coverUrl = "c", genres = listOf("Crime")))),
                        source("b", metadata = failed(Problem.BUSY)),
                        source("c", metadata = ok(Metadata(coverUrl = "other", description = "d", runtime = 170))),
                        source("d", metadata = ok(Metadata())),
                    ),
                )
            assertEquals(Metadata("c", null, listOf("Crime"), "d", 170), chain.metadata(wanted).value())
            assertEquals(listOf("a", "b", "c"), asked)
        }

    @Test
    fun someMetadataIsBetterThanNone() =
        runBlocking {
            val chain = SourceChain(listOf(source("a", metadata = ok(Metadata("c"))), source("b", metadata = failed(Problem.OFFLINE))))
            assertEquals(Metadata("c"), chain.metadata(wanted).value())
        }

    @Test
    fun nothingFoundAndAFailureIsAFailureSoItIsTriedAgain() =
        runBlocking {
            val chain =
                SourceChain(
                    listOf(
                        source("a", metadata = ok(Metadata())),
                        source("b", metadata = failed(Problem.OFFLINE)),
                        source("c", metadata = failed(Problem.BUSY)),
                    ),
                )
            assertEquals(Problem.OFFLINE, chain.metadata(wanted).problem())
        }

    @Test
    fun nothingFoundAnywhereIsAnAnswer() =
        runBlocking {
            assertEquals(Metadata(), SourceChain(listOf(source("a", metadata = ok(Metadata())))).metadata(wanted).value())
        }
}
