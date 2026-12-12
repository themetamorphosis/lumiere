package app.lumiere.core.api

import app.lumiere.core.auth.TokenStore
import app.lumiere.core.auth.Tokens
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.rules.ExternalResource
import java.util.Collections
import java.util.concurrent.TimeUnit

/** One request as the server saw it. */
data class Seen(
    val method: String,
    val path: String,
    val query: String?,
    val bearer: String?,
    val body: String,
    val contentType: String?,
)

/** A Lumière server on this machine: [answer] decides each reply, and every request is kept in [seen]. */
class FakeServer : ExternalResource() {
    private val server = MockWebServer()
    val seen: MutableList<Seen> = Collections.synchronizedList(mutableListOf())

    /** Answers by "METHOD /path"; anything else is a 404. */
    var answer: (Seen) -> MockResponse = { MockResponse(code = 404, body = """{"detail":"Not Found"}""") }

    val tokens = MemoryTokens()

    val address: String get() = server.url("/api/v1").toString()

    fun api(address: String = this.address) =
        LumiereApi(
            address = { address },
            tokens = tokens,
            client = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build(),
            streaming = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build(),
        )

    /** An API at an address nothing listens on; a session held now is bound to it, so only the connection fails. */
    fun deadApi(): LumiereApi {
        tokens.held = tokens.held?.copy(server = DEAD)
        return api(DEAD)
    }

    override fun before() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.url
                    val seen =
                        Seen(
                            request.method,
                            url.encodedPath.removePrefix("/api/v1"),
                            url.encodedQuery,
                            request.headers["Authorization"]?.removePrefix("Bearer "),
                            request.body?.utf8().orEmpty(),
                            request.headers["Content-Type"],
                        )
                    this@FakeServer.seen += seen
                    return answer(seen)
                }
            }
        server.start()
    }

    override fun after() = server.close()

    /** The requests made to [path]. */
    fun to(path: String) = seen.filter { it.path == path }
}

const val DEAD = "http://127.0.0.1:1/api/v1"

fun json(
    body: String,
    code: Int = 200,
) = MockResponse(code = code, body = body)

fun detail(
    code: Int,
    text: String,
) = json("""{"detail":"$text"}""", code)

/** Tokens kept in memory, as the phone keeps them sealed. */
class MemoryTokens(
    var held: Tokens? = null,
) : TokenStore {
    var profile: String? = null

    override suspend fun read(): Tokens? = held

    override suspend fun write(tokens: Tokens?) {
        held = tokens
    }

    override suspend fun readProfile(): String? = profile

    override suspend fun writeProfile(json: String?) {
        profile = json
    }
}

fun <T> ApiResult<T>.value(): T = (this as ApiResult.Ok<T>).value

fun ApiResult<*>.failure(): ApiResult.Failure = this as ApiResult.Failure
