package app.lumiere.core.importer

import app.lumiere.core.backup.BACKUP_FORMAT
import app.lumiere.core.backup.BACKUP_VERSION
import app.lumiere.core.backup.NEWER_BACKUP
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.rules.DESCRIPTION_MAX
import app.lumiere.core.rules.NOTES_MAX
import app.lumiere.core.rules.TITLE_MAX
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

// A port of the web's importer (apps/web/lib/libraryImport.ts): the same files give the same rows.

/** How a file's contents are laid out. With none given, it is worked out from the contents. */
enum class ImportFormat {
    CSV,
    JSON,
    TXT,
    ;

    companion object {
        fun of(fileName: String): ImportFormat? = entries.firstOrNull { fileName.endsWith(".${it.name}", ignoreCase = true) }
    }
}

/** One title as a file gave it. [row] is its line, or its place in a JSON list, counting from 1. */
sealed interface ImportRow {
    val row: Int
    val title: String

    data class Ready(
        override val row: Int,
        val draft: ItemDraft,
    ) : ImportRow {
        override val title: String get() = draft.title
    }

    /** A row that cannot be saved, and why. */
    data class Skipped(
        override val row: Int,
        override val title: String,
        val reason: String,
    ) : ImportRow
}

private const val NOT_A_LIST = "JSON imports need a valid array of titles or records."
private const val NO_TITLE_COLUMN = "The CSV header needs a Title or Name column."

private val JSON_START = Regex("^\\s*[\\[{]")
private val LINE_BREAK = Regex("\r\n|\n|\r")
private val TITLE_HEADER = Regex("""(?:^|,)\s*"?\s*(title|name)\s*"?(?=\s*,|\s*$)""", RegexOption.IGNORE_CASE)
private val TITLE_COLUMN = Regex("title|name", RegexOption.IGNORE_CASE)
private val BULLET = Regex("""^([-*•]|\d+\.)\s+""")
private val DATED = Regex("""^(.+?)\s*\((\d{4})(?:\s*[-–—]\s*(\d{4}|running|ongoing|present))?\)$""", RegexOption.IGNORE_CASE)
private val KEY_NOISE = Regex("[\\s_-]")
private val GENRE_BREAK = Regex("[,;|]")
private val WHOLE = Regex("[+-]?\\d+")
private val YEARS = 1000L..9999L

private val STATUS_WORDS =
    mapOf(
        "watched" to Status.WATCHED,
        "pending" to Status.WATCHING,
        "watching" to Status.WATCHING,
        "wishlist" to Status.WISHLIST,
    )

/**
 * The titles in [text]: a JSON list (or a backup's `library.json`), a CSV with
 * a header, or one title a line. [mediaType] and [status] are for rows that do
 * not say.
 */
fun parseLibraryImport(
    text: String,
    mediaType: MediaType,
    status: Status,
    format: ImportFormat? = null,
): List<ImportRow> {
    val source = text.removePrefix("\uFEFF")
    if (source.isBlank()) return emptyList()
    val read = { input: JsonElement, row: Int -> entry(input, mediaType, status, row) }
    if (format == ImportFormat.JSON || (format == null && JSON_START.containsMatchIn(source))) return fromJson(source, read)

    val lines = source.split(LINE_BREAK)
    val header = lines.first { it.isNotBlank() }
    val looksLikeCsv = ',' in header && TITLE_HEADER.containsMatchIn(header)
    if (format == ImportFormat.CSV || (format == null && looksLikeCsv)) return fromCsv(source, read)

    return lines.mapIndexedNotNull { i, line -> if (line.isBlank()) null else read(JsonPrimitive(line), i + 1) }
}

private fun refused(
    reason: String,
    row: Int = 1,
) = listOf(ImportRow.Skipped(row, "", reason))

private fun fromJson(
    source: String,
    read: (JsonElement, Int) -> ImportRow,
): List<ImportRow> {
    val parsed = runCatching { Json.parseToJsonElement(source) }.getOrNull()
    val backup = (parsed as? JsonObject)?.takeIf { it["format"] == JsonPrimitive(BACKUP_FORMAT) }
    val version = (backup?.get("version") as? JsonPrimitive)?.intOrNull
    if (version != null && version > BACKUP_VERSION) return refused(NEWER_BACKUP)
    val list = if (backup == null) parsed else backup["items"]
    if (list !is JsonArray) return refused(NOT_A_LIST)
    return list.mapIndexed { i, element -> read(element, i + 1) }
}

private class CsvRow(
    val fields: List<String>,
    val row: Int,
    val error: String?,
)

// Quoted fields are one value, commas and line breaks included.
private fun readCsv(text: String): List<CsvRow> {
    val rows = mutableListOf<CsvRow>()
    var fields = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var closed = false
    var line = 1
    var row = 1
    var error: String? = null
    var i = 0
    // One step past the end, so the last row is finished like any other.
    while (i <= text.length) {
        val char = text.getOrNull(i)
        val next = text.getOrNull(i + 1)
        i++
        if (quoted && char != null) {
            if (char == '"' && next == '"') {
                field.append('"')
                i++
            } else if (char == '"') {
                quoted = false
                closed = true
            } else {
                field.append(char)
                if (char == '\n' || (char == '\r' && next != '\n')) line++
            }
        } else if (char == '\r' && next == '\n') {
            // The \n that follows ends the row.
            continue
        } else if (char == null || char == ',' || char == '\n' || char == '\r') {
            if (quoted) error = "A quoted field is missing its closing quote."
            fields.add(field.toString())
            field.clear()
            closed = false
            if (char != ',') {
                if (error != null || fields.any { it.isNotBlank() }) rows.add(CsvRow(fields, row, error))
                fields = mutableListOf()
                error = null
                row = ++line
            }
        } else if (char == '"' && field.isEmpty() && !closed) {
            quoted = true
        } else {
            if (char == '"' || (closed && !char.isWhitespace())) error = "Check the placement of quotation marks."
            if (!closed) field.append(char)
        }
    }
    return rows
}

private fun fromCsv(
    source: String,
    read: (JsonElement, Int) -> ImportRow,
): List<ImportRow> {
    val rows = readCsv(source)
    val header = rows.firstOrNull() ?: return refused(NO_TITLE_COLUMN)
    header.error?.let { return refused(it, header.row) }
    val names = header.fields
    if (names.none { TITLE_COLUMN.matches(it.trim()) }) return refused(NO_TITLE_COLUMN, header.row)
    return rows.drop(1).map { line ->
        if (line.error != null || line.fields.size != names.size) {
            ImportRow.Skipped(line.row, line.fields.first(), line.error ?: "Column count does not match the CSV header.")
        } else {
            read(JsonObject(names.zip(line.fields).associate { (name, value) -> name to JsonPrimitive(value) }), line.row)
        }
    }
}

/** A line such as "- Dark (2017–2020)" as the fields it stands for. */
private fun fromLine(line: String): Map<String, JsonElement> {
    val title = line.trim().replace(BULLET, "")
    val dated = DATED.find(title) ?: return mapOf("title" to JsonPrimitive(title))
    val (name, year, end) = dated.destructured
    return buildMap {
        put("title", JsonPrimitive(name))
        put("year", JsonPrimitive(year))
        // The end is a year, or a word for "still going", or not there.
        if (end.toIntOrNull() != null) {
            put("endyear", JsonPrimitive(end))
        } else if (end.isNotEmpty()) {
            put("running", JsonPrimitive(true))
        }
    }
}

private class Bad(
    val field: String,
) : Exception()

private fun entry(
    input: JsonElement,
    mediaType: MediaType,
    status: Status,
    row: Int,
): ImportRow {
    val fields: Map<String, JsonElement> =
        if (input is JsonObject) {
            input.entries.associate { (key, value) -> key.lowercase().replace(KEY_NOISE, "") to value }
        } else {
            input.string()?.let(::fromLine).orEmpty()
        }
    val values = fields.filterValues { it != JsonNull && it != JsonPrimitive("") }
    val rawTitle = (values["title"] ?: values["name"])?.string()?.trim().orEmpty()
    return try {
        ImportRow.Ready(row, draft(rawTitle, values, mediaType, status))
    } catch (bad: Bad) {
        val reason = if (bad.field == "title") "Provide a title of 1–$TITLE_MAX characters." else "Check the ${bad.field} value."
        ImportRow.Skipped(row, rawTitle, reason)
    }
}

// The fields are checked in the web's order, so the same one is blamed.
private fun draft(
    title: String,
    values: Map<String, JsonElement>,
    mediaType: MediaType,
    status: Status,
): ItemDraft {
    fun <T : Any> field(
        key: String,
        name: String,
        read: (JsonElement) -> T?,
    ): T? = values[key]?.let { read(it) ?: throw Bad(name) }

    fun year(value: JsonElement) = whole(value)?.takeIf { it in YEARS }?.toInt()

    if (title.isEmpty() || title.characters() > TITLE_MAX) throw Bad("title")
    val type = field("mediatype", "mediaType") { value -> value.string()?.let(MediaType::fromWire) } ?: mediaType
    val said = values["status"]
    val word = said?.string()?.let { it.trim().lowercase() }
    // These words say whether a show is still going, not where it stands.
    val going =
        when (word) {
            "running", "ongoing" -> true
            "ended" -> false
            else -> null
        }
    val stands = if (said == null || going != null) status else STATUS_WORDS[word] ?: throw Bad("status")
    val favorite = field("favorite", "favorite", ::truth) ?: false
    val released = field("year", "year", ::year) ?: field("releaseyear", "year", ::year)
    val endYear = field("endyear", "endYear", ::year)
    val running = field("running", "running", ::truth) ?: going ?: false
    val tmdbId = field("tmdbid", "tmdbId") { value -> whole(value)?.takeIf { it > 0 } }
    val genres = field("genres", "genres", ::genreList).orEmpty()
    val notes = field("notes", "notes") { value -> value.string()?.takeIf { it.characters() <= NOTES_MAX } }
    val description = field("description", "description") { value -> value.string()?.takeIf { it.characters() <= DESCRIPTION_MAX } }
    val coverUrl = field("coverurl", "coverUrl") { it.string() }
    val runtime = field("runtime", "runtime") { value -> whole(value)?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt() }
    return ItemDraft(title, type, stands, favorite, genres, notes, description, released, endYear, running, tmdbId, runtime, coverUrl)
}

private fun JsonElement.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

// Code points, as the server counts runes.
private fun String.characters() = codePointCount(0, length)

private fun truth(value: JsonElement): Boolean? {
    if (value !is JsonPrimitive) return null
    if (!value.isString) return value.content.toBooleanStrictOrNull()
    return when (value.content.trim().lowercase()) {
        "true", "yes", "1" -> true
        "false", "no", "0" -> false
        else -> null
    }
}

private fun whole(value: JsonElement): Long? {
    if (value !is JsonPrimitive) return null
    val text =
        if (value.isString) {
            value.content
                .trim()
                .takeIf(WHOLE::matches)
                .orEmpty()
        } else {
            value.content
        }
    return runCatching { text.toBigDecimal().longValueExact() }.getOrNull()
}

private fun genreList(value: JsonElement): List<String>? {
    if (value is JsonArray) return value.mapNotNull { it.string() }.takeIf { it.size == value.size }
    return value.string()?.let { text -> text.split(GENRE_BREAK).map { it.trim() }.filter { it.isNotEmpty() } }
}
