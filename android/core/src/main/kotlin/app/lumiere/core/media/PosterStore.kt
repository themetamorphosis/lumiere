package app.lumiere.core.media

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

// Far larger than any poster or backdrop the catalogues serve.
private const val BIGGEST = 8L * 1024 * 1024

private val JPEG_START = byteArrayOf(-1, -40, -1)
private val PNG_START = byteArrayOf(-119, 80, 78, 71)

/**
 * Pictures kept as files in [dir], so a title looks the same with no network.
 * A file is named after its address and then its contents, which tells a
 * whole one from a damaged one.
 */
class PosterStore(
    private val dir: File,
    private val client: OkHttpClient = OkHttpClient(),
    private val biggest: Long = BIGGEST,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** The file called [name], if it is here. */
    fun file(name: String): File? = File(dir, name).takeIf { it.isFile }

    /** Whether the file is here and holds what it did when it was saved. */
    fun intact(name: String): Boolean {
        val file = file(name) ?: return false
        return name.endsWith("-" + digest(file.readBytes()))
    }

    /** The name of the picture already saved from [url], if any. */
    fun saved(url: String): String? {
        val start = digest(url.toByteArray()) + "-"
        return dir.list().orEmpty().firstOrNull { it.startsWith(start) }
    }

    /** Brings the picture at [url] to the phone, unless it is here already, and says its name. */
    suspend fun fetch(url: String): Fetched<String> =
        withContext(io) {
            val here = saved(url)
            if (here != null && intact(here)) return@withContext Fetched.Ok(here)
            val address = url.toHttpUrlOrNull() ?: return@withContext Fetched.Failed(Problem.NOT_FOUND)
            try {
                download(address, digest(url.toByteArray()))
            } catch (_: IOException) {
                Fetched.Failed(Problem.OFFLINE)
            }
        }

    /** Deletes every file that is not one of [keep]. */
    fun sweep(keep: Set<String>) {
        dir
            .listFiles()
            .orEmpty()
            .filter { it.name !in keep }
            .forEach { it.delete() }
    }

    private fun download(
        address: HttpUrl,
        start: String,
    ): Fetched<String> =
        client.newCall(Request.Builder().url(address).build()).execute().use { response ->
            if (!response.isSuccessful) return Fetched.Failed(problemOf(response.code))
            val source = response.body.source()
            // True when there is more than the biggest we take.
            if (source.request(biggest + 1)) return Fetched.Failed(Problem.MALFORMED)
            val bytes = source.readByteArray()
            if (!bytes.isPicture()) return Fetched.Failed(Problem.MALFORMED)
            val name = "$start-${digest(bytes)}"
            dir.mkdirs()
            // Written aside and then renamed, so a half-written file never has the real name.
            val part = File(dir, "part-$name")
            part.writeBytes(bytes)
            part.renameTo(File(dir, name))
            Fetched.Ok(name)
        }

    private fun ByteArray.startsWith(
        start: ByteArray,
        at: Int = 0,
    ) = size >= at + start.size && copyOfRange(at, at + start.size).contentEquals(start)

    private fun ByteArray.isPicture() =
        startsWith(JPEG_START) || startsWith(PNG_START) || (startsWith("RIFF".toByteArray()) && startsWith("WEBP".toByteArray(), 8))

    private fun digest(bytes: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .take(16)
            .joinToString("") { "%02x".format(it) }
}
