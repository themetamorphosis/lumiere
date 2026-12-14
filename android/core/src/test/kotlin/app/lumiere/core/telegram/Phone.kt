package app.lumiere.core.telegram

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.backup.BackupSettings
import app.lumiere.core.backup.Backups
import app.lumiere.core.backup.RestoreMode
import app.lumiere.core.backup.locked
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.library.SaveResult
import app.lumiere.core.media.PosterStore
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.ThemeMode
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.Instant
import java.time.ZoneId

/** The connection kept in memory, as the phone keeps it on disk. */
class MemoryTelegram : TelegramStore {
    var kept: TelegramState? = null
    var secretToken: String? = null
    var secretPassphrase: String? = null

    override suspend fun state() = kept

    // Through the text the phone would write, so nothing is kept that would not survive it.
    override suspend fun update(change: (TelegramState?) -> TelegramState?) {
        kept = change(kept)?.let { telegramState(it.text()) }
    }

    override suspend fun token() = secretToken

    override suspend fun passphrase() = secretPassphrase

    override suspend fun keep(
        token: String?,
        passphrase: String?,
    ) {
        secretToken = token
        secretPassphrase = passphrase
    }
}

// Few rounds, so tests are quick.
private const val FEW = 100

/** A phone with a real library, sending to [telegram]. */
class Phone(
    dir: File,
    name: String,
    private val telegram: FakeTelegram,
) {
    var time: Long = Instant.parse("2026-12-14T21:40:00Z").toEpochMilli()
    var zone: ZoneId = ZoneId.of("UTC")
    var signedIn = true

    /** Run as a send reaches for the library. */
    var onSource: suspend () -> Unit = {}

    val library = LocalLibrary(BundledSQLiteDriver(), File(dir, "$name.db").path, now = { time++ })
    private val posters = PosterStore(File(dir, "$name-posters"))
    val store = MemoryTelegram()
    val backups = Backups(library, posters, "android 1") { time }
    private val api: (String) -> TelegramApi = { TelegramApi(it, telegram.base, wait = {}) }

    val sync =
        TelegramSync(
            store,
            source = {
                onSource()
                library.takeIf { signedIn }
            },
            posters = posters,
            settings = { BackupSettings(ThemeMode.Dark, "") },
            app = "android 1",
            api = api,
            now = { time },
            zone = { zone },
            seal = { bytes, passphrase -> locked(bytes, passphrase, FEW) },
        )
    val link = TelegramLink(store, api, { time }, { zone })
    val restore = TelegramRestore(store, api, backups)

    val state get() = store.kept!!

    fun connect(passphrase: String? = null): Linked = runBlocking { link.connect(telegram.token, passphrase) }.also { time++ }

    fun send(
        manual: Boolean = false,
        anyway: Boolean = false,
    ): SyncResult = runBlocking { sync.send(manual, anyway) }

    fun add(
        title: String,
        year: Int? = null,
        type: MediaType = MediaType.MOVIE,
        status: Status = Status.WATCHED,
        notes: String? = null,
    ): Item = runBlocking { (library.add(ItemDraft(title, type, status, year = year, notes = notes)) as SaveResult.Saved).item }

    fun titles() = runBlocking { library.everything() }.map { it.title }.sorted()

    fun change(to: TelegramState.() -> TelegramState) = runBlocking { store.update { it!!.to() } }

    fun later(days: Long) {
        time += days * 24 * 60 * 60 * 1000
    }

    fun restoreLatest(into: File): List<String> =
        runBlocking {
            val latest = (restore.versions() as Versions.Found).versions.first()
            val file = (restore.fetch(latest, into) as Download.Ready).file
            val backup = (backups.open(file) as app.lumiere.core.backup.Opened.Ok).backup
            backups.restore(backup, RestoreMode.MERGE)
            titles()
        }
}
