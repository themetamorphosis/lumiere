package app.lumiere.core.backup

import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** How often a backup is made without being asked for. Saved by [name]. */
enum class BackupEvery(
    val label: String,
    val days: Long,
) {
    OFF("Off", 0),
    DAILY("Daily", 1),
    WEEKLY("Weekly", 7),
    ;

    companion object {
        fun of(name: String?): BackupEvery = entries.firstOrNull { it.name == name } ?: OFF
    }
}

/** A folder backups can be left in: on the phone, or in a cloud drive, as Android's file picker offers it. */
interface BackupFolder {
    fun names(): List<String>

    /** Makes a new file and hands [write] its stream. */
    suspend fun create(
        name: String,
        write: suspend (OutputStream) -> Unit,
    )

    fun delete(name: String)
}

private const val KEPT = 5
private val WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")
private val OURS = Regex("lumiere-auto-[0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]{6}\\.lumiere")

/**
 * Leaves a full backup in [folder] and throws out all but the newest few made
 * this way. Files made any other way are never touched.
 */
suspend fun Backups.leaveIn(
    folder: BackupFolder,
    settings: BackupSettings,
    at: LocalDateTime,
) {
    val name = "lumiere-auto-${WHEN.format(at)}.lumiere"
    runCatching { folder.create(name) { write(it, BackupKind.FULL, settings) } }
        // Half a backup is worse than none: it looks like one.
        .onFailure { folder.delete(name) }
        .getOrThrow()
    folder
        .names()
        .filter(OURS::matches)
        .sortedDescending()
        .drop(KEPT)
        .forEach(folder::delete)
}
