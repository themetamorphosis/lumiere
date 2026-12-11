package app.lumiere.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.net.toUri
import app.lumiere.core.backup.Backup
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.BackupKind
import app.lumiere.core.backup.BackupSettings
import app.lumiere.core.backup.Backups
import app.lumiere.core.backup.DAMAGED
import app.lumiere.core.backup.Opened
import app.lumiere.core.backup.RestoreCounts
import app.lumiere.core.backup.RestoreMode
import app.lumiere.core.backup.RestorePlan
import app.lumiere.core.backup.leaveIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime

// Tens of thousands of titles, one to a line.
private const val LONGEST_LIST = 5_000_000

/**
 * Everything that goes between the library and files the person picks. A file
 * somewhere else can fail in many ways (gone, no permission, no room), so
 * these answer with nothing rather than throw.
 */
class LibraryFiles(
    private val context: Context,
    private val prefs: Prefs,
    private val backups: Backups,
    /** Sets up, changes or cancels the job that backs up on its own. */
    private val schedule: (BackupEvery) -> Unit,
) {
    private val resolver get() = context.contentResolver

    /** Writes a backup into the file picked for it, and says how many titles it holds. */
    suspend fun backUp(
        to: Uri,
        kind: BackupKind,
    ): Int? =
        attempt {
            val written = checkNotNull(resolver.openOutputStream(to, "wt")).use { backups.write(it, kind, settings()) }
            prefs.setBackedUp(System.currentTimeMillis())
            written
        }

    /** Reads the file picked to restore from. */
    suspend fun open(from: Uri): Opened =
        attempt {
            // A copy of our own: it is read more than once, and a cloud file may not be there twice.
            val copy = File(context.cacheDir, "restore.backup")
            checkNotNull(resolver.openInputStream(from)).use { input -> copy.outputStream().use { input.copyTo(it) } }
            backups.open(copy)
        } ?: Opened.Refused(DAMAGED)

    suspend fun preview(backup: Backup): RestorePlan = backups.preview(backup)

    suspend fun restore(
        backup: Backup,
        mode: RestoreMode,
    ): RestoreCounts? =
        attempt {
            val done = backups.restore(backup, mode)
            val saved = backup.settings
            // Replacing makes this phone like the one the file came from; adding to a library does not.
            if (mode == RestoreMode.REPLACE && saved != null) {
                prefs.setTheme(saved.theme)
                if (prefs.server.first().isEmpty()) prefs.setServer(saved.server)
            }
            done
        }

    /** A picked list of titles, as text; null if it cannot be read or is far too big to be one. */
    suspend fun text(from: Uri): String? =
        attempt {
            checkNotNull(resolver.openInputStream(from)).bufferedReader().use { reader ->
                val text = StringBuilder()
                val chunk = CharArray(DEFAULT_BUFFER_SIZE)
                while (text.length <= LONGEST_LIST) {
                    val read = reader.read(chunk)
                    if (read < 0) break
                    text.appendRange(chunk, 0, read)
                }
                text.toString().takeIf { it.length <= LONGEST_LIST }
            }
        }

    /** What a picked file is called. */
    fun name(file: Uri): String =
        runCatching {
            resolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null)?.use { rows ->
                rows.moveToFirst()
                rows.getString(rows.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
            }
        }.getOrNull().orEmpty()

    /** What the folder chosen for automatic backups is called. */
    fun folderName(tree: String): String {
        val uri = tree.toUri()
        return runCatching { name(DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))) }
            .getOrDefault("")
    }

    /** Keeps hold of a picked folder and starts backing up to it. */
    suspend fun chooseFolder(tree: Uri) {
        // Without this the folder is forgotten when the phone restarts.
        resolver.takePersistableUriPermission(
            tree,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        prefs.setBackupFolder(tree.toString())
        backUpEvery(prefs.backupEvery.first().takeUnless { it == BackupEvery.OFF } ?: BackupEvery.DAILY)
    }

    suspend fun backUpEvery(every: BackupEvery) {
        prefs.setBackupEvery(every)
        schedule(every)
    }

    /** Leaves a backup in the chosen folder, if one is. False means it could not. */
    suspend fun backUpToFolder(): Boolean {
        val folder = prefs.backupFolder.first()
        if (folder.isEmpty()) return true
        val done = attempt { backups.leaveIn(SafFolder(resolver, folder.toUri()), settings(), LocalDateTime.now()) } != null
        if (done) prefs.setBackedUp(System.currentTimeMillis()) else prefs.setBackupFailed()
        return done
    }

    private suspend fun settings() = BackupSettings(prefs.theme.first(), prefs.server.first())

    private suspend fun <T> attempt(block: suspend () -> T): T? = withContext(Dispatchers.IO) { runCatching { block() }.getOrNull() }
}
