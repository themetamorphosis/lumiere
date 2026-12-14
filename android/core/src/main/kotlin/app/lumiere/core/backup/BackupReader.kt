package app.lumiere.core.backup

import app.lumiere.core.importer.ImportRow
import app.lumiere.core.importer.readEntry
import app.lumiere.core.media.isPictureName
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.Watch
import app.lumiere.core.rules.cleaned
import app.lumiere.core.rules.metadataMissing
import app.lumiere.core.settings.ThemeMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.util.zip.CRC32
import java.util.zip.ZipFile

const val DAMAGED = "That file is damaged and can't be read."
const val NOT_A_BACKUP = "That isn't a Lumière backup."

// Far more than any library comes to; a bigger file is not one.
private const val BIGGEST_LIBRARY = 64L * 1024 * 1024
internal const val BIGGEST_PICTURE = 8L * 1024 * 1024

private val BYTE_ORDER_MARK = 0xFEFF.toChar().toString()

sealed interface Opened {
    data class Ok(
        val backup: Backup,
    ) : Opened

    /** Why the file cannot be restored. Nothing has been changed. */
    data class Refused(
        val reason: String,
    ) : Opened
}

/** Reads a backup: a `.lumiere` zip, its `library.json` on its own, or the web's plain list. */
fun readBackup(
    file: File,
    biggest: Long = BIGGEST_LIBRARY,
): Opened =
    try {
        if (file.isZip()) readZip(file, biggest) else readJson(file, biggest)
    } catch (_: IOException) {
        Opened.Refused(DAMAGED)
    }

private fun File.isZip(): Boolean = inputStream().use { it.read() == 'P'.code && it.read() == 'K'.code }

private fun readJson(
    file: File,
    biggest: Long,
): Opened {
    if (file.length() > biggest) return Opened.Refused(NOT_A_BACKUP)
    return read(file.readText().removePrefix(BYTE_ORDER_MARK), settings = null, zip = null, unreadable = NOT_A_BACKUP)
}

// A zip is opened by the list at its end, so one that was cut short does not open at all.
private fun readZip(
    file: File,
    biggest: Long,
): Opened =
    ZipFile(file).use { zip ->
        val library = zip.getEntry(LIBRARY) ?: return Opened.Refused(NOT_A_BACKUP)
        val bytes = zip.getInputStream(library).use { it.atMost(biggest) }
        // ZipFile does not check the contents itself.
        val whole = bytes.size <= biggest && CRC32().apply { update(bytes) }.value == library.crc
        if (!whole) return Opened.Refused(DAMAGED)
        val settings = zip.getEntry(SETTINGS)?.let { entry -> settingsFrom(zip.getInputStream(entry).use { it.atMost(biggest) }) }
        read(bytes.decodeToString(), settings, file, unreadable = DAMAGED)
    }

/** The first bytes of a stream: one more than [most] at the least, if there are more than that. */
internal fun InputStream.atMost(most: Long): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (out.size() <= most) {
        val read = read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

private fun read(
    text: String,
    settings: BackupSettings?,
    zip: File?,
    unreadable: String,
): Opened {
    val json = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return Opened.Refused(unreadable)
    if (isNewer(json)) return Opened.Refused(NEWER_BACKUP)
    val list = titleList(json) ?: return Opened.Refused(NOT_A_BACKUP)
    val items = mutableListOf<BackupItem>()
    val invalid = mutableListOf<ImportRow.Skipped>()
    list.forEachIndexed { i, element ->
        val row = readEntry(element, MediaType.MOVIE, Status.WATCHED, i + 1)
        if (row is ImportRow.Skipped) {
            invalid += row
        } else {
            items += item(element, (row as ImportRow.Ready).draft.cleaned())
        }
    }
    return Opened.Ok(Backup(items, invalid, settings, zip))
}

// The fields a backup has that an import has no use for.
private fun item(
    element: JsonElement,
    draft: ItemDraft,
): BackupItem {
    val fields = element as? JsonObject ?: JsonObject(emptyMap())

    fun said(key: String) = fields[key] as? JsonPrimitive

    fun numbers(key: String) = (fields[key] as? JsonArray).orEmpty().mapNotNull(::number)
    return BackupItem(
        draft =
            draft.copy(
                tvmazeId = said("tvmazeId")?.longOrNull,
                malId = said("malId")?.longOrNull,
                seasons = numbers("seasons").map { it.toInt() }.filter { it in 0..EPISODES_MOST },
            ),
        createdAt = said("createdAt")?.let { time(it.content) },
        updatedAt = said("updatedAt")?.let { time(it.content) },
        needsEnrich = said("needsEnrich")?.booleanOrNull ?: draft.metadataMissing(),
        poster = said("poster")?.let { pictureName(it.content) },
        backdrop = said("backdrop")?.let { pictureName(it.content) },
        episodes = (fields["episodes"] as? JsonArray)?.let(::ticksFrom),
        watches = numbers("watchedAt"),
    )
}

private const val EPISODES_MOST = 5_000

private fun number(element: JsonElement): Long? = (element as? JsonPrimitive)?.longOrNull

/** The ticks in `[season, number, plays, lastAt]` rows, leaving out any that are not that. */
internal fun ticksFrom(rows: JsonArray): List<Watch> =
    rows.mapNotNull { row ->
        val said = (row as? JsonArray).orEmpty().mapNotNull(::number)
        if (said.size != 4 || said[2] < 1) return@mapNotNull null
        Watch(said[0].toInt(), said[1].toInt(), said[2].toInt(), said[3])
    }

// Milliseconds, or a date and time as the server writes one.
private fun time(said: String): Long? = said.toLongOrNull() ?: runCatching { Instant.parse(said).toEpochMilli() }.getOrNull()

// Only a name the app could have given, so a file cannot point anywhere else.
private fun pictureName(path: String): String? = path.removePrefix(PICTURES).takeIf { path.startsWith(PICTURES) && isPictureName(it) }

private fun settingsFrom(bytes: ByteArray): BackupSettings? {
    val json = runCatching { Json.parseToJsonElement(bytes.decodeToString()) }.getOrNull() as? JsonObject ?: return null

    fun said(key: String) = (json[key] as? JsonPrimitive)?.content
    return BackupSettings(ThemeMode.of(said("theme")), said("server").orEmpty())
}
