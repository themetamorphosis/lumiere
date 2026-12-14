package app.lumiere

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.api.LumiereApi
import app.lumiere.core.assistant.Assistant
import app.lumiere.core.auth.AccountSession
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.BackupSettings
import app.lumiere.core.backup.Backups
import app.lumiere.core.backup.RestoreCounts
import app.lumiere.core.backup.movedText
import app.lumiere.core.library.Library
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.library.ModeSwitch
import app.lumiere.core.library.MoveCounts
import app.lumiere.core.library.RemoteLibrary
import app.lumiere.core.media.Catalogue
import app.lumiere.core.media.EnrichQueue
import app.lumiere.core.media.Http
import app.lumiere.core.media.JikanSource
import app.lumiere.core.media.PosterStore
import app.lumiere.core.media.ServerSource
import app.lumiere.core.media.ShowRefresher
import app.lumiere.core.media.SourceChain
import app.lumiere.core.media.TmdbSource
import app.lumiere.core.media.TvMazeSource
import app.lumiere.core.settings.AppMode
import app.lumiere.core.social.Poller
import app.lumiere.core.social.Social
import app.lumiere.core.telegram.TELEGRAM
import app.lumiere.core.telegram.TelegramApi
import app.lumiere.core.telegram.TelegramLink
import app.lumiere.core.telegram.TelegramRestore
import app.lumiere.core.telegram.TelegramSync
import app.lumiere.core.update.Updater
import app.lumiere.data.AesGcmCipher
import app.lumiere.data.AutoBackupWorker
import app.lumiere.data.EnrichWorker
import app.lumiere.data.Installer
import app.lumiere.data.KeystoreKey
import app.lumiere.data.LibraryFiles
import app.lumiere.data.Prefs
import app.lumiere.data.SessionInstaller
import app.lumiere.data.TelegramSettings
import app.lumiere.data.TelegramWorker
import app.lumiere.data.TokenVault
import app.lumiere.data.onlineFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.File
import javax.crypto.SecretKey

/** Where the public catalogues are. */
data class Endpoints(
    val tmdb: String = "https://api.themoviedb.org/3",
    val jikan: String = "https://api.jikan.moe/v4",
    val tvMaze: String = "https://api.tvmaze.com",
    val images: String = "https://image.tmdb.org/t/p/",
    val telegram: String = TELEGRAM,
)

/** How many of the phone's titles have gone to the account, of how many, and once finished what became of them. */
data class Moving(
    val sent: Int,
    val of: Int,
    val done: MoveCounts? = null,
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
    private val endpoints: Endpoints = Endpoints(),
    private val builtIn: BuiltIn = BuiltIn(),
    /** Asks for the waiting details to be fetched when there is next a network. */
    private val later: () -> Unit = { EnrichWorker.schedule(context) },
    /** Sets up the job that backs up on its own, as often as asked. */
    scheduleBackups: (BackupEvery) -> Unit = { AutoBackupWorker.schedule(context, it) },
    /** Seals the session; the Android Keystore's own key on a phone. */
    sessionKey: () -> SecretKey = KeystoreKey(),
    /** How often friends and chats are checked while the app is in front, in milliseconds. */
    pollEvery: Long = 15_000,
    /** The GitHub releases this app's newer versions are published in. */
    releases: String = "https://github.com/themetamorphosis/lumiere/releases/",
    /** Only a release build looks for a newer app; debug builds are installed by hand. */
    private val checkUpdates: Boolean = !BuildConfig.DEBUG,
    val installer: Installer = SessionInstaller(context.applicationContext),
    /** Asks for the library to be sent to Telegram shortly. */
    private val scheduleTelegram: () -> Unit = { TelegramWorker.schedule(context) },
) {
    /** Newer versions of this app. */
    val updater =
        Updater(releases.toHttpUrl(), OkHttpClient(), BuildConfig.VERSION_CODE, File(context.cacheDir, "updates"), scope, Dispatchers.IO)

    /** Looks for a newer app (release builds only). */
    fun checkForUpdate() {
        if (checkUpdates) updater.check()
    }

    val prefs = Prefs(PreferenceDataStoreFactory.create { context.preferencesDataStoreFile(prefsFile) })
    private val local = LocalLibrary(BundledSQLiteDriver(), context.getDatabasePath(databaseName).path)

    /** The library kept on this phone (Local mode). */
    val library: Library = local

    private val tokens =
        TokenVault(PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("$prefsFile-session") }, AesGcmCipher(sessionKey))

    /** The Lumière server to sign in to: the one typed under More or when signing in, else the one built in. */
    suspend fun server(): String = prefs.server.first().ifEmpty { builtIn.server }

    val api = LumiereApi({ server() }, tokens)

    /** Friends, chats and the unread count of the signed-in account. */
    val social = Social(api, Poller(pollEvery, System::currentTimeMillis))

    /** The conversation with the server's assistant. */
    val assistant = Assistant(api)

    /** Who is signed in, if anyone. */
    val session = AccountSession(api, tokens)

    // The phone's copy of the account's library, and its pictures, apart from the phone's own.
    private val accountCopy = LocalLibrary(BundledSQLiteDriver(), context.getDatabasePath("account-$databaseName").path)
    val accountPosters = PosterStore(File(context.filesDir, "account-posters"))

    /** The library kept on the server (Account mode). A change it cannot make says why at the foot of the screen. */
    val account = RemoteLibrary(api, accountCopy) { notice.value = Notice(it) }

    /** The library that [mode] uses. */
    fun library(mode: AppMode): Library = if (mode == AppMode.Account) account else local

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

    private val phoneShows = ShowRefresher(sources, local)
    private val accountShows = ShowRefresher(sources, accountCopy)

    /** What keeps [mode]'s lists of episodes. */
    fun shows(mode: AppMode): ShowRefresher = if (mode == AppMode.Account) accountShows else phoneShows

    /** The library's own pictures. */
    val posters = PosterStore(File(context.filesDir, "posters"))

    /** Pictures of titles only being browsed; the phone may clear them when it needs room. */
    val previews = PosterStore(File(context.cacheDir, "previews"))
    val enrich = EnrichQueue(local, sources, posters)
    private val accountEnrich = EnrichQueue(accountCopy, sources, accountPosters)
    private val modes = ModeSwitch(local, posters, account, accountCopy, accountPosters)

    private val appName = "android ${BuildConfig.VERSION_NAME}"
    private val backups = Backups(local, posters, appName) { System.currentTimeMillis() }

    /** Backups and imports, to and from files. */
    val files = LibraryFiles(context, prefs, backups, scheduleBackups)

    /** The connection to a Telegram chat, if there is one. */
    val telegram = TelegramSettings(prefs, tokens)

    private fun bot(token: String) = TelegramApi(token, endpoints.telegram)

    val telegramSync =
        TelegramSync(
            telegram,
            source = {
                when (prefs.mode.first()) {
                    AppMode.Local -> local
                    AppMode.Account -> accountCopy
                    null -> null
                }
            },
            posters = posters,
            settings = { BackupSettings(prefs.theme.first(), prefs.server.first()) },
            app = appName,
            api = ::bot,
        )
    val telegramLink = TelegramLink(telegram, ::bot)
    val telegramRestore = TelegramRestore(telegram, ::bot, backups)

    /** What the foot of the screen has to say next, if anything. */
    val notice = MutableStateFlow<Notice?>(null)

    /** The token of a password reset link the app was opened with, until the screen takes it. */
    val resetLink = MutableStateFlow<String?>(null)

    /** The handle of a share link the app was opened with, until the screen takes it. */
    val shareLink = MutableStateFlow<String?>(null)

    /** What is being done with a file, while it is: "Restoring…". */
    val working = MutableStateFlow<String?>(null)

    init {
        // The server ended the session (revoked, or the account suspended): say why, and go back to the welcome.
        // A check of the unread count still on its way when the person signs out must not read as the server
        // ending the session, so only an account that is still in use can be ended.
        scope.launch { api.signedOut.collect { why -> if (!leaving && prefs.mode.first() == AppMode.Account) leaveAccount(why) } }
        scope.launch { session.restore() }
        // Every change to the library in use is sent on, while there is a chat that will have it.
        scope.launch {
            combine(prefs.mode, telegram.states) { mode, state -> mode.takeIf { state?.stopped == false } }
                .distinctUntilChanged()
                .collectLatest { mode -> if (mode != null) library(mode).changes.collect { scheduleTelegram() } }
        }
    }

    // True while the person is leaving the account by choice.
    @Volatile
    private var leaving = false

    /** Signs out by choice: the account's copy leaves the phone, and the welcome asks again. */
    suspend fun signOut() {
        leaving = true
        session.signOut()
        leaveAccount(null)
        leaving = false
    }

    /** How moving the phone's titles to an account is going, once it has started. */
    val moving = MutableStateFlow<Moving?>(null)

    /** How many titles are on the phone. */
    suspend fun phoneTitles(): Int = local.everything().size

    /** Sends the phone's titles to the account just signed in to. It carries on if the screen closes, and says how it went. */
    fun moveToAccount() {
        scope.launch {
            moving.value = Moving(0, phoneTitles())
            val done = modes.toAccount { sent, of -> moving.value = Moving(sent, of) }
            moving.value = moving.value?.copy(done = done)
            notice.value = Notice("Moved to your account: ${movedText(done)}")
        }
    }

    /** Copies the account's library onto the phone, signs out, and carries on on the phone. */
    suspend fun moveToPhone(): RestoreCounts {
        val done = modes.toPhone()
        leaving = true
        session.signOut()
        social.clear()
        assistant.clear()
        forgetAccount()
        prefs.setMode(AppMode.Local)
        leaving = false
        return done
    }

    private suspend fun leaveAccount(why: String?) {
        session.ended()
        social.clear()
        assistant.clear()
        forgetAccount()
        // Whoever signs in next must not have their library sent to this chat.
        telegramLink.disconnect()
        prefs.setMode(null)
        if (why != null) notice.value = Notice(why)
    }

    private suspend fun forgetAccount() = account.forget()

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
        scope.launch {
            accountEnrich.tidy()
            // The account's library is read again whenever it is the one in use and the network returns.
            launch {
                combine(prefs.mode, online) { mode, online -> mode == AppMode.Account && online }
                    .distinctUntilChanged()
                    .collect { if (it) account.sync() }
            }
            combine(online, account.changes) { online, _ -> online }.collect { if (it) accountEnrich.drain() }
        }
    }
}
