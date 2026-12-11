package app.lumiere.core.media

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.model.MediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

/** The catalogue over the phone's real database. */
class CatalogueCacheTest {
    @get:Rule
    val dir = TemporaryFolder()

    private var time = 1_000L
    private var list: Fetched<List<CatalogueTitle>> = Fetched.Failed(Problem.OFFLINE)
    private var details: Fetched<TitleDetails> = Fetched.Failed(Problem.OFFLINE)
    private var asked = 0

    private val source =
        object : MetadataSource() {
            override suspend fun list(request: ListRequest) = list.also { asked++ }

            override suspend fun details(
                tmdbId: Long,
                type: MediaType,
            ) = details.also { asked++ }
        }

    private fun library() = LocalLibrary(BundledSQLiteDriver(), File(dir.root, "t.db").path)

    private fun catalogue(cache: ResponseCache = library()) = Catalogue(SourceChain(listOf(source)), cache) { time }

    private val full =
        CatalogueTitle(7, "Heat \"2\"", MediaType.MOVIE, 1995, "p", "b", "o", listOf("Crime", "Drama"), 7.9)
    private val bare = CatalogueTitle(null, "Bare", MediaType.MOVIE)
    private val page =
        TitleDetails(full, 170, listOf("Mann"), listOf("Mann"), listOf("G"), listOf(CastMember("Al", "V", null)), "t")

    private val popular = ListRequest.Popular(MediaType.MOVIE)

    private fun Catalogue.popular() = runBlocking { list(popular) }

    @Test
    fun aListIsAskedForOnceAndThenReadFromThePhone() {
        val catalogue = catalogue()
        list = Fetched.Ok(listOf(full, bare))
        assertEquals(Found(listOf(full, bare), 1_000, null), catalogue.popular().value())
        time += 29 * MINUTE
        assertEquals(Found(listOf(full, bare), 1_000, null), catalogue.popular().value())
        assertEquals(1, asked)
    }

    @Test
    fun itSurvivesARestartAndIsShownOfflineWithItsAge() {
        list = Fetched.Ok(listOf(full))
        catalogue().popular()
        time += 3 * DAY
        list = Fetched.Failed(Problem.OFFLINE)
        assertEquals(Found(listOf(full), 1_000, Problem.OFFLINE), catalogue().popular().value())
        assertEquals(2, asked)
    }

    @Test
    fun anOldListIsReplacedWhenThereIsANewOne() {
        val catalogue = catalogue()
        list = Fetched.Ok(listOf(full))
        catalogue.popular()
        time += 30 * MINUTE
        list = Fetched.Ok(listOf(bare))
        assertEquals(Found(listOf(bare), time, null), catalogue.popular().value())
    }

    @Test
    fun aSearchGoesStaleSoonerAndIgnoresCaseAndSpace() {
        val catalogue = catalogue()
        list = Fetched.Ok(listOf(full))
        runBlocking { catalogue.list(ListRequest.Search(MediaType.MOVIE, "Heat")) }
        runBlocking { catalogue.list(ListRequest.Search(MediaType.MOVIE, " heat ")) }
        assertEquals(1, asked)
        time += 5 * MINUTE
        runBlocking { catalogue.list(ListRequest.Search(MediaType.MOVIE, "heat")) }
        assertEquals(2, asked)
    }

    @Test
    fun differentQuestionsAreKeptApart() {
        val catalogue = catalogue()
        list = Fetched.Ok(listOf(full))
        listOf(
            popular,
            ListRequest.Popular(MediaType.TV),
            ListRequest.Trending(MediaType.MOVIE),
            ListRequest.TopRated(MediaType.MOVIE),
            ListRequest.Search(MediaType.MOVIE, "a"),
            ListRequest.Discover(MediaType.MOVIE, null, null, DiscoverSort.POPULAR),
            ListRequest.Discover(MediaType.MOVIE, "Drama", 1990, DiscoverSort.POPULAR),
        ).forEach { runBlocking { catalogue.list(it) } }
        assertEquals(7, asked)
    }

    @Test
    fun anEmptyListIsNotKept() {
        val catalogue = catalogue()
        list = Fetched.Ok(emptyList())
        assertEquals(emptyList<CatalogueTitle>(), catalogue.popular().value().value)
        catalogue.popular()
        assertEquals(2, asked)
    }

    @Test
    fun withNothingSavedTheFailureShows() {
        assertEquals(Problem.OFFLINE, catalogue().popular().problem())
        assertEquals(Problem.OFFLINE, runBlocking { catalogue().details(7, MediaType.MOVIE) }.problem())
    }

    @Test
    fun detailsAreKeptForSixHours() {
        val catalogue = catalogue()
        details = Fetched.Ok(page)
        assertEquals(page, runBlocking { catalogue.details(7, MediaType.MOVIE) }.value().value)
        time += 6 * HOUR - 1
        assertEquals(page, runBlocking { catalogue.details(7, MediaType.MOVIE) }.value().value)
        assertEquals(1, asked)
        time += 1
        details = Fetched.Failed(Problem.BUSY)
        assertEquals(Found(page, 1_000, Problem.BUSY), runBlocking { catalogue.details(7, MediaType.MOVIE) }.value())
    }

    @Test
    fun whatCannotBeReadAnyMoreIsAskedForAgain() {
        val library = library()
        runBlocking {
            library.keep("popular:movie", "not json", 1_000)
            library.keep("details:movie:7", "[]", 1_000)
        }
        list = Fetched.Ok(listOf(full))
        assertEquals(listOf(full), catalogue(library).popular().value().value)
        assertEquals(Problem.OFFLINE, runBlocking { catalogue(library).details(7, MediaType.MOVIE) }.problem())
    }

    @Test
    fun answersOlderThanAMonthAreThrownOut() =
        runBlocking {
            val library = library()
            library.keep("old", "{}", 0)
            library.keep("new", "{}", 31 * DAY)
            assertEquals(null, library.kept("old"))
            assertEquals(Kept("{}", 31 * DAY), library.kept("new"))
        }
}
