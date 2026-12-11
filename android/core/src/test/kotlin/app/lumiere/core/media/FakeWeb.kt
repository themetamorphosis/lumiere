package app.lumiere.core.media

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.rules.ExternalResource
import java.util.Collections
import java.util.concurrent.TimeUnit

/** A catalogue on this machine: it answers by path, and remembers what it was asked. */
class FakeWeb : ExternalResource() {
    private val server = MockWebServer()
    private val routes = mutableMapOf<String, MockResponse>()
    val asked: MutableList<HttpUrl> = Collections.synchronizedList(mutableListOf())
    val http = Http(OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build())

    val base: String get() = server.url("/").toString().removeSuffix("/")

    override fun before() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    asked += request.url
                    return routes[request.url.encodedPath] ?: MockResponse(code = 404, body = "{}")
                }
            }
        server.start()
    }

    override fun after() = server.close()

    fun json(
        path: String,
        body: String,
    ) {
        routes[path] = MockResponse(body = body)
    }

    fun status(
        path: String,
        code: Int,
    ) {
        routes[path] = MockResponse(code = code, body = "{}")
    }

    /** An answer that does not come in time. */
    fun stall(path: String) {
        routes[path] = MockResponse.Builder().headersDelay(2, TimeUnit.SECONDS).build()
    }

    fun bytes(
        path: String,
        body: ByteArray,
    ) {
        routes[path] = MockResponse.Builder().body(Buffer().write(body)).build()
    }

    /** What was asked of [path] last. */
    fun question(path: String): HttpUrl = asked.last { it.encodedPath == path }
}

fun <T> Fetched<T>?.value(): T = (this as Fetched.Ok<T>).value

fun Fetched<*>?.problem(): Problem = (this as Fetched.Failed).problem
