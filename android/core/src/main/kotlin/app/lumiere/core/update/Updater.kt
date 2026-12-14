package app.lumiere.core.update

import app.lumiere.core.api.OFFLINE
import app.lumiere.core.media.int
import app.lumiere.core.media.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** The `latest.json` of the newest GitHub release: the newest signed app. */
data class Latest(
    val versionCode: Int,
    val versionName: String,
    /** SHA-256 of the APK, lowercase hex. */
    val sha256: String,
    val url: String,
)

/** Where the app's own update stands. */
sealed interface Update {
    data object Idle : Update

    /** A newer version is out; [dismissed] once the person said "Later". */
    data class Available(
        val latest: Latest,
        val dismissed: Boolean = false,
    ) : Update

    /** [progress] is 0..1, or null when the size is not known. */
    data class Downloading(
        val latest: Latest,
        val progress: Float?,
    ) : Update

    /** Downloaded and checked; Android asks the person to install it. */
    data class Ready(
        val latest: Latest,
        val file: File,
    ) : Update

    data class Failed(
        val latest: Latest,
        val message: String,
    ) : Update
}

const val DAMAGED = "The download was damaged. Try again."
const val NOT_DOWNLOADED = "The update could not be downloaded. Try again."
const val NOT_INSTALLED = "The update was not installed. Try again."

private val SHA256 = Regex("[0-9a-f]{64}")

/**
 * Checks the project's GitHub [releases] for a newer app and downloads it into [dir].
 *
 * The APK must be one of those releases' own files and match the SHA-256 in
 * `latest.json`. Android itself refuses an update signed with another key, so a
 * changed file can never replace the app.
 */
class Updater(
    private val releases: HttpUrl,
    private val client: OkHttpClient,
    private val current: Int,
    private val dir: File,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private val mutable = MutableStateFlow<Update>(Update.Idle)
    val state: StateFlow<Update> = mutable.asStateFlow()

    /** The check in flight, if any. */
    var checking: Job? = null
        private set
    private var downloading: Job = Job()

    /** Asks for the newest release. Any trouble keeps quiet: the app works as it is. */
    fun check() {
        val now = mutable.value
        if (now !is Update.Idle && now !is Update.Available) return
        checking =
            scope.launch {
                val latest = fetch() ?: return@launch
                if (latest.versionCode > current && trusted(latest)) mutable.value = Update.Available(latest)
            }
    }

    /** Hides the offer until [show]; a downloaded or failed update goes back to an offer. */
    fun later() {
        mutable.value =
            when (val now = mutable.value) {
                is Update.Available -> now.copy(dismissed = true)
                is Update.Ready -> Update.Available(now.latest, dismissed = true)
                is Update.Failed -> Update.Available(now.latest, dismissed = true)
                else -> return
            }
    }

    fun show() {
        val now = mutable.value
        if (now is Update.Available) mutable.value = now.copy(dismissed = false)
    }

    /** Downloads the offered (or failed) update. */
    fun download() {
        val latest =
            when (val now = mutable.value) {
                is Update.Available -> now.latest
                is Update.Failed -> now.latest
                else -> return
            }
        mutable.value = Update.Downloading(latest, null)
        downloading = scope.launch { mutable.value = fetchApk(latest) }
    }

    /** Stops a download and keeps the offer, hidden. */
    fun cancel() {
        val now = mutable.value
        if (now !is Update.Downloading) return
        downloading.cancel()
        mutable.value = Update.Available(now.latest, dismissed = true)
    }

    /** Android did not install the downloaded update (the person said no, say). */
    fun installFailed() {
        val now = mutable.value
        if (now is Update.Ready) mutable.value = Update.Failed(now.latest, NOT_INSTALLED)
    }

    private suspend fun fetch(): Latest? =
        withContext(io) {
            val request = Request.Builder().url(releases.newBuilder().addPathSegments("latest/download/latest.json").build()).build()
            try {
                client.newCall(request).executeAsync().use { r ->
                    if (r.isSuccessful) read(r.body.string()) else null
                }
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                // Not the JSON a release writes.
                null
            }
        }

    // Throws IllegalArgumentException for anything else, a missing field included.
    private fun read(body: String): Latest {
        val json = Json.parseToJsonElement(body)
        return Latest(
            requireNotNull(json.int("versionCode")),
            requireNotNull(json.text("versionName")),
            requireNotNull(json.text("sha256")),
            requireNotNull(json.text("url")),
        )
    }

    /** Only a file of these releases, with a proper sum. */
    private fun trusted(latest: Latest): Boolean {
        val url = latest.url.toHttpUrlOrNull() ?: return false
        return url.scheme == releases.scheme &&
            url.host == releases.host &&
            url.port == releases.port &&
            url.encodedPath.startsWith(releases.encodedPath + "download/") &&
            SHA256.matches(latest.sha256)
    }

    private suspend fun fetchApk(latest: Latest): Update =
        withContext(io) {
            // Only the newest download is kept.
            dir.deleteRecursively()
            dir.mkdirs()
            val file = File(dir, "lumiere-${latest.versionCode}.apk")
            val part = File(dir, file.name + ".part")
            try {
                val sum = save(latest, part)
                if (sum == null) {
                    part.delete()
                    Update.Failed(latest, NOT_DOWNLOADED)
                } else if (sum != latest.sha256) {
                    part.delete()
                    Update.Failed(latest, DAMAGED)
                } else {
                    part.renameTo(file)
                    Update.Ready(latest, file)
                }
            } catch (_: IOException) {
                part.delete()
                Update.Failed(latest, OFFLINE)
            } catch (e: CancellationException) {
                part.delete()
                throw e
            }
        }

    /** Writes the APK to [part] and gives its SHA-256, or null when GitHub refused. */
    private suspend fun save(
        latest: Latest,
        part: File,
    ): String? {
        val request = Request.Builder().url(latest.url).build()
        return client.newCall(request).executeAsync().use { r ->
            if (!r.isSuccessful) return@use null
            val total = r.body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var done = 0L
            part.outputStream().use { out ->
                r.body.byteStream().use { input ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                        done += n
                        if (total > 0) mutable.value = Update.Downloading(latest, done.toFloat() / total)
                    }
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
