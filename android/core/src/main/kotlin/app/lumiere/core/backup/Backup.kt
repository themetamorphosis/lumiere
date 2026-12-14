package app.lumiere.core.backup

import app.lumiere.core.importer.ImportRow
import app.lumiere.core.media.PosterStore
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.progress.Watch
import app.lumiere.core.settings.ThemeMode
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipFile

/** The kinds of file a library can be written to. */
enum class BackupKind(
    val extension: String,
) {
    /** A zip of the library, its settings and its posters. */
    FULL("lumiere"),

    /** The same without the posters: small, and they are fetched again after a restore. */
    NO_POSTERS("lumiere"),

    /** The titles alone, as the web reads and writes them. */
    JSON("json"),
}

fun backupName(
    kind: BackupKind,
    day: LocalDate,
): String = "lumiere-backup-$day.${kind.extension}"

/** The settings that travel with a library. Never a key or a password. */
data class BackupSettings(
    val theme: ThemeMode,
    val server: String,
)

/** A title as a backup file holds it. The times are epoch milliseconds, where the file says. */
data class BackupItem(
    val draft: ItemDraft,
    val createdAt: Long?,
    val updatedAt: Long?,
    val needsEnrich: Boolean,
    /** The names of its pictures, whether or not the file carries them. */
    val poster: String?,
    val backdrop: String?,
    /** A show's ticks; null from a file that says nothing of them (version 1, an import). */
    val episodes: List<Watch>? = null,
    /** When a film was watched. */
    val watches: List<Long> = emptyList(),
)

/** What was found in a backup file: the titles that can be restored, and the rows that cannot. */
class Backup(
    val items: List<BackupItem>,
    val invalid: List<ImportRow.Skipped>,
    val settings: BackupSettings?,
    // The zip the pictures are still in; null for a plain JSON file.
    private val zip: File?,
) {
    internal val pictures: Set<String> = items.flatMap { listOfNotNull(it.poster, it.backdrop) }.toSet()

    /** Copies the pictures the file carries into [posters]. */
    internal fun unpack(posters: PosterStore) {
        if (zip == null) return
        ZipFile(zip).use { archive ->
            pictures.forEach { name ->
                archive.getEntry(PICTURES + name)?.let { entry ->
                    posters.add(name, archive.getInputStream(entry).use { it.atMost(BIGGEST_PICTURE) })
                }
            }
        }
    }
}
