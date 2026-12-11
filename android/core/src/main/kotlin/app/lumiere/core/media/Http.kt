package app.lumiere.core.media

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

// The server waits as long for a catalogue.
private const val TIMEOUT_SECONDS = 10L

/** Asks a catalogue for JSON, and names whatever goes wrong. */
class Http(
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun <T> json(
        url: HttpUrl,
        read: (JsonElement) -> T,
    ): Fetched<T> =
        withContext(io) {
            try {
                client
                    .newCall(
                        Request
                            .Builder()
                            .url(url)
                            .header("Accept", "application/json")
                            .build(),
                    ).execute()
                    .use { response ->
                        if (response.isSuccessful) parse(response.body.string(), read) else Fetched.Failed(problem(response.code))
                    }
            } catch (_: IOException) {
                Fetched.Failed(Problem.OFFLINE)
            }
        }

    // Anything that is not the shape promised fails somewhere in here.
    private fun <T> parse(
        body: String,
        read: (JsonElement) -> T,
    ): Fetched<T> =
        runCatching { Fetched.Ok(read(Json.parseToJsonElement(body))) }
            .getOrElse { Fetched.Failed(Problem.MALFORMED) }

    private fun problem(code: Int) =
        when (code) {
            401, 403 -> Problem.BAD_KEY
            404 -> Problem.NOT_FOUND
            429 -> Problem.BUSY
            else -> Problem.UNAVAILABLE
        }
}
