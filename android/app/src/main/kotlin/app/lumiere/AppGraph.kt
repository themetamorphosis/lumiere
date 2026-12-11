package app.lumiere

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.Backups
import app.lumiere.core.library.Library
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.media.Catalogue
import app.lumiere.core.media.EnrichQueue
import app.lumiere.core.media.Http
import app.lumiere.core.media.JikanSource
import app.lumiere.core.media.PosterStore
import app.lumiere.core.media.ServerSource
import app.lumiere.core.media.SourceChain
import app.lumiere.core.media.TmdbSource
import app.lumiere.core.media.TvMazeSource
import app.lumiere.data.AutoBackupWorker
import app.lumiere.data.EnrichWorker
import app.lumiere.data.LibraryFiles
import app.lumiere.data.Prefs
import app.lumiere.data.onlineFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/** Where the public catalogues are. */
data class Endpoints(
    val tmdb: String = "https://api.themoviedb.org/3",
    val jikan: String = "https://api.jikan.moe/v4",
    val tvMaze: String = "https://api.tvmaze.com",
    val images: String = "https://image.tmdb.org/t/p/",
)

/** What the build put in: a TMDB key and a Lumière server, either of which may be blank. */
data class BuiltIn(
    val tmdbKey: String = BuildConfig.TMDB_API_KEY,
    val server: String = BuildConfig.API_BASE_URL,
)

/**
 * The app's parts, wired by hand. [prefsFile] names the settings file and
 * [databaseName] the library's; tests give each graph its own. [scope] lives as
 * long as the process, so something saved just before the screen turns or
 * closes is still written; it runs off the main thread, where writes belong.
 */
class AppGraph(
    context: Context,
    prefsFile: String = "lumiere",
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    databaseName: String = "lumiere.db",
    /** Whether the internet can be reached. */
    val online: Flow<Boolean> = onlineFlow(context),
    endpoints: Endpoints = Endpoints(),
    builtIn: BuiltIn = BuiltIn(),
    /** Asks for the waiting details to be fetched when there is next a network. */
    private val later: () -> Unit = { EnrichWorker.schedule(context) },
    /** Sets up the job that backs up on its own, as often as asked. */
    scheduleBackups: (BackupEvery) -> Unit = { AutoBackupWorker.schedule(context, it) },
) {
    val prefs = Prefs(PreferenceDataStoreFactory.create { context.preferencesDataStoreFile(prefsFile) })
    private val local = LocalLibrary(BundledSQLiteDriver(), context.getDatabasePath(databaseName).path)
    val library: Library = local

    private val http = Http()

    // In the order they are tried.
    private val sources =
        SourceChain(
            listOf(
                TmdbSource(http, { prefs.tmdbKey.first().ifEmpty { builtIn.tmdbKey } }, endpoints.tmdb, endpoints.images),
                ServerSource(http) { prefs.server.first().ifEmpty { builtIn.server } },
                JikanSource(http, endpoints.jikan),
                TvMazeSource(http, endpoints.tvMaze),
            ),
        )
    val catalogue = Catalogue(sources, local)

    /** The library's own pictures. */
    val posters = PosterStore(File(context.filesDir, "posters"))

    /** Pictures of titles only being browsed; the phone may clear them when it needs room. */
    val previews = PosterStore(File(context.cacheDir, "previews"))
    val enrich = EnrichQueue(local, sources, posters)

    private val backups = Backups(local, posters, "android ${BuildConfig.VERSION_NAME}") { System.currentTimeMillis() }

    /** Backups and imports, to and from files. */
    val files = LibraryFiles(context, prefs, backups, scheduleBackups)

    /** What the foot of the screen has to say next, if anything. */
    val notice = MutableStateFlow<Notice?>(null)

    /** What is being done with a file, while it is: "Restoring…". */
    val working = MutableStateFlow<String?>(null)

    /** Does a slow [job] with a file in the background, then says how it went. */
    fun work(
        label: String,
        job: suspend () -> String,
    ) {
        working.value = label
        scope.launch {
            val said = job()
            working.value = null
            notice.value = Notice(said)
        }
    }

    private var enriching: Job? = null

    /**
     * Fetches what titles are missing, for as long as the process lives:
     * whenever the network returns, a title changes or a key is typed.
     */
    fun keepEnriching() {
        if (enriching != null) return
        enriching =
            scope.launch {
                enrich.tidy()
                combine(online, library.changes, prefs.tmdbKey, prefs.server) { online, _, _, _ -> online }.collect { online ->
                    val settled = if (online) enrich.drain() else local.awaiting().isEmpty()
                    if (!settled) later()
                }
            }
    }
}
