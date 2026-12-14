package app.lumiere.core.backup

import app.lumiere.core.media.PosterStore
import app.lumiere.core.model.Item
import app.lumiere.core.progress.Watch
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

enum class RestoreMode {
    /** Adds what is new; where both have a title, the one changed last wins. */
    MERGE,

    /** The library becomes what the backup holds. */
    REPLACE,
}

/** What a restore did, or would do, in titles. */
data class RestoreCounts(
    val added: Int = 0,
    val overwritten: Int = 0,
    val kept: Int = 0,
    val removed: Int = 0,
)

/** What each way of restoring would do. */
data class RestorePlan(
    val merge: RestoreCounts,
    val replace: RestoreCounts,
)

/** What a backup needs from wherever titles are kept. */
interface Archive {
    suspend fun everything(): List<Item>

    /** Every show's ticks, by title id. */
    suspend fun ticks(): Map<String, List<Watch>>

    suspend fun plan(incoming: List<BackupItem>): RestorePlan

    /** Restores entirely or not at all. [saved] says whether a picture is on the phone. */
    suspend fun restore(
        incoming: List<BackupItem>,
        mode: RestoreMode,
        saved: (String) -> Boolean,
    ): RestoreCounts
}

/** Writing the library to a file, and bringing one back. */
class Backups(
    private val archive: Archive,
    private val posters: PosterStore,
    /** Which app and version a file says wrote it. */
    private val app: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long,
) {
    /** Writes the whole library to [out], and says how many titles that was. */
    suspend fun write(
        out: OutputStream,
        kind: BackupKind,
        settings: BackupSettings,
    ): Int =
        withContext(io) {
            val items = archive.everything()
            writeBackup(out, items, posters, settings, kind, app, now(), archive.ticks())
            items.size
        }

    /** Reads a backup, which [passphrase] opens if it is locked. */
    suspend fun open(
        file: File,
        passphrase: String? = null,
    ): Opened =
        withContext(io) {
            // A file that cannot be read at all is left to the reader, which says so.
            val start = runCatching { file.inputStream().use { it.atMost(7) } }.getOrDefault(ByteArray(0))
            if (!isLocked(start)) {
                readBackup(file)
            } else if (passphrase == null) {
                Opened.Refused(LOCKED_BACKUP)
            } else {
                val plain = unlocked(file.readBytes(), passphrase)
                if (plain == null) {
                    Opened.Refused(WRONG_PASSPHRASE)
                } else {
                    readBackup(File(file.path + ".open").apply { writeBytes(plain) })
                }
            }
        }

    suspend fun preview(backup: Backup): RestorePlan = archive.plan(backup.items)

    suspend fun restore(
        backup: Backup,
        mode: RestoreMode,
    ): RestoreCounts =
        withContext(io) {
            // Until the titles are saved nothing uses these pictures, and tidying would take them.
            posters.holding(backup.pictures) {
                backup.unpack(posters)
                archive.restore(backup.items, mode, posters::intact)
            }
        }
}
