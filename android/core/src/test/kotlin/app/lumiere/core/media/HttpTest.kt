package app.lumiere.core.media

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HttpTest {
    @get:Rule
    val web = FakeWeb()

    private fun ask(path: String) = runBlocking { web.http.json("${web.base}$path".toHttpUrl()) { it.text("name") } }

    @Test
    fun anAnswerIsRead() {
        web.json("/a", """{"name":"Heat"}""")
        assertEquals("Heat", ask("/a").value())
    }

    @Test
    fun eachWayOfFailingHasItsName() {
        mapOf(
            401 to Problem.BAD_KEY,
            403 to Problem.BAD_KEY,
            404 to Problem.NOT_FOUND,
            429 to Problem.BUSY,
            500 to Problem.UNAVAILABLE,
            503 to Problem.UNAVAILABLE,
        ).forEach { (code, problem) ->
            web.status("/a", code)
            assertEquals(problem, ask("/a").problem())
        }
    }

    @Test
    fun aBodyThatIsNotWhatWasPromisedIsMalformed() {
        web.json("/a", "<html>")
        assertEquals(Problem.MALFORMED, ask("/a").problem())
        web.json("/a", "[1]")
        assertEquals(Problem.MALFORMED, ask("/a").problem())
    }

    @Test
    fun noAnswerInTimeIsOffline() {
        web.stall("/a")
        assertEquals(Problem.OFFLINE, ask("/a").problem())
    }

    @Test
    fun nobodyThereIsOffline() =
        runBlocking {
            assertEquals(Problem.OFFLINE, Http().json("http://127.0.0.1:1/".toHttpUrl()) { it }.problem())
        }
}
