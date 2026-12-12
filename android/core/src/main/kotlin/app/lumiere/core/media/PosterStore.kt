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
import java.util.concurrent.ConcurrentHashMap

// Far larger than any poster or backdrop the catalogues serve.
private const val BIGGEST = 8L * 1024 * 1024

private val NAME = Regex("[0-9a-f]{32}-[0-9a-f]{32}")
private const val PART = "part-"

/** Whether [name] is one this store could have given a picture. */
internal fun isPictureName(name: String): Boolean = NAME.matches(name)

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
    // Pictures that are about to be used, which tidying must leave alone.
    private val held: MutableSet<String> = ConcurrentHashMap.newKeySet()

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

    /** Saves a picture that came from a backup, if [bytes] are what [name] says they are. */
    fun add(
        name: String,
        bytes: ByteArray,
    ): Boolean {
        val whole = bytes.size <= biggest && bytes.isPicture() && name.endsWith("-" + digest(bytes))
        if (whole) write(name, bytes)
        return whole
    }

    /** Runs [block] with the pictures called [names] safe from [sweep]. */
    suspend fun <T> holding(
        names: Set<String>,
        block: suspend () -> T,
    ): T {
        held.addAll(names)
        try {
            return block()
        } finally {
            held.removeAll(names)
        }
    }

    /** Deletes every file that is not one of [keep]. */
    fun sweep(keep: Set<String>) {
        dir
            .listFiles()
            .orEmpty()
            .filter { it.name !in keep && it.name.removePrefix(PART) !in held }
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
            write(name, bytes)
            Fetched.Ok(name)
        }

    // Written aside and then renamed, so a half-written file never has the real name.
    private fun write(
        name: String,
        bytes: ByteArray,
    ) {
        dir.mkdirs()
        val part = File(dir, PART + name)
        part.writeBytes(bytes)
        part.renameTo(File(dir, name))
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
