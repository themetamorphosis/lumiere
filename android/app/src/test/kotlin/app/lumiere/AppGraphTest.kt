package app.lumiere

import androidx.test.core.app.ApplicationProvider
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.library.SaveResult
import app.lumiere.core.media.Fetched
import app.lumiere.core.media.ListRequest
import app.lumiere.core.media.Problem
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class AppGraphTest {
    private val server = MockWebServer()
    private val asked = mutableListOf<String>()

    private val web: String by lazy {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    synchronized(asked) { asked += request.url.toString() }
                    val base = server.url("/").toString()
                    return when (request.url.encodedPath) {
                        "/search/movie" -> MockResponse(body = """{"results":[{"id":7,"title":"Heat"}]}""")
                        "/movie/7" -> MockResponse(body = """{"runtime":170,"overview":"Cops.","poster_path":"/p.jpg"}""")
                        "/img/w780/p.jpg" -> MockResponse.Builder().body(Buffer().write(byteArrayOf(-1, -40, -1, 1))).build()
                        "/api/v1/media/popular" -> MockResponse(body = """{"results":[]}""")
                        else -> MockResponse(code = 404, body = base)
                    }
                }
            }
        server.start()
        server.url("/").toString().removeSuffix("/")
    }

    @After
    fun stop() = server.close()

    private val heat = ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED)

    private suspend fun AppGraph.only() = library.shelf(LibraryQuery(MediaType.MOVIE, Status.WATCHED), 10).items.single()

    /** The real SQLite, in the app's own database folder. */
    @Test
    fun titlesAreKeptInADatabaseOnThePhone() =
        runBlocking {
            val library = testGraph().library
            assertTrue(library.add(heat) is SaveResult.Saved)
            assertEquals(1, library.shelf(LibraryQuery(MediaType.MOVIE, Status.WATCHED), 10).total)
        }

    @Test
    fun aTitleAddedOfflineGetsItsPosterOnItsOwnOnceTheNetworkReturns() =
        runBlocking {
            val online = MutableStateFlow(false)
            val postponed = CountDownLatch(1)
            val graph = testGraph(online = online, web = web, key = "k", later = postponed::countDown)
            graph.keepEnriching()
            // Asking twice starts it once.
            graph.keepEnriching()
            graph.library.add(heat)
            // A job is left for when there is a network, in case the app is closed by then.
            assertTrue(postponed.await(10, TimeUnit.SECONDS))
            assertEquals(emptyList<String>(), asked)

            online.value = true
            val filled =
                withTimeout(10_000) {
                    graph.library.changes
                        .first { graph.only().poster != null }
                        .let { graph.only() }
                }
            assertEquals(170, filled.draft.runtime)
            assertNotNull(graph.posters.file(filled.poster!!))
        }

    @Test
    fun aTypedKeyIsUsedAtOnce() =
        runBlocking {
            val graph = testGraph(web = web)
            assertEquals(Problem.NO_SOURCE, (graph.catalogue.list(ListRequest.Popular(MediaType.MOVIE)) as Fetched.Failed).problem)
            graph.prefs.setTmdbKey(" typed ")
            graph.catalogue.list(ListRequest.Search(MediaType.MOVIE, "heat"))
            assertTrue(asked.single().contains("api_key=typed"))
        }

    @Test
    fun aTypedServerIsAskedWhenThereIsNoKey() =
        runBlocking {
            val graph = testGraph(web = web)
            graph.prefs.setServer("$web/api/v1")
            assertTrue(graph.catalogue.list(ListRequest.Popular(MediaType.MOVIE)) is Fetched.Ok)
        }

    /** The app as installed knows the real catalogues; making it asks nothing of them. */
    @Test
    @Config(application = LumiereApplication::class)
    fun theInstalledAppHasItsOwnGraph() {
        val app = ApplicationProvider.getApplicationContext<LumiereApplication>()
        assertNotNull(app.graph.catalogue)
        assertEquals("https://api.themoviedb.org/3", Endpoints().tmdb)
    }
}
