package app.lumiere.core.telegram

import app.lumiere.core.backup.titles
import app.lumiere.core.library.Activity
import app.lumiere.core.library.ActivityKind
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The name of the pinned library, which is how it is known again. */
const val LIBRARY_FILE = "lumiere-library.lumiere"
internal const val LIST_FILE = "lumiere-list"
const val LIST_OFF = "The readable list is switched off."

// Telegram takes 50 MB; this leaves room.
private const val BIGGEST_LIST = 45 * 1024 * 1024

// More changes than this at once, as after an import, are told in one line.
private const val MOST_POSTS = 5

private val WHEN = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.US)
private val COUNT = Regex("([0-9]+) titles?")

internal fun moment(
    at: Long,
    zone: ZoneId,
): String = WHEN.format(Instant.ofEpochMilli(at).atZone(zone))

/** The line under the pinned library. */
internal fun caption(
    count: Int,
    at: Long,
    zone: ZoneId,
): String = "Lumière · ${titles(count)} · updated ${moment(at, zone)}"

/** How many titles a caption says there are. */
internal fun countIn(caption: String): Int? = COUNT.find(caption)?.let { it.groupValues[1].toInt() }

/** A text file of the list, to be read in Telegram. */
class ListFile(
    val name: String,
    val text: String,
)

/**
 * Every title, grouped by kind and status, as text. One file, unless that would
 * be too big for Telegram, when there is one for each kind.
 */
fun readableList(
    items: List<Item>,
    at: Long,
    zone: ZoneId,
    biggest: Int = BIGGEST_LIST,
): List<ListFile> {
    val head = "Lumière · ${titles(items.size)} · updated ${moment(at, zone)}\n"
    val kinds =
        MediaType.entries
            .map { type -> type to items.filter { it.mediaType == type } }
            .filter { it.second.isNotEmpty() }
    val sections = kinds.map { (type, of) -> type to section(type, of) }
    val whole = head + sections.joinToString("") { it.second }
    if (whole.toByteArray().size <= biggest) return listOf(ListFile("$LIST_FILE.txt", whole))
    return sections.map { (type, text) -> ListFile("$LIST_FILE-${type.wire}.txt", head + text) }
}

private fun section(
    type: MediaType,
    items: List<Item>,
): String =
    buildString {
        append("\n").append(type.label.uppercase()).append("\n")
        for (status in Status.entries) {
            val there = items.filter { it.status == status }.sortedBy { it.title.lowercase() }
            if (there.isEmpty()) continue
            append("\n")
                .append(status.label)
                .append(" (")
                .append(there.size)
                .append(")\n")
            there.forEach { append(line(it)).append("\n") }
        }
    }

private fun line(item: Item): String {
    val year = item.year?.let { " ($it)" }.orEmpty()
    val favourite = if (item.favorite) " ★" else ""
    val notes =
        item.draft.notes
            ?.let { ": " + it.replace('\n', ' ') }
            .orEmpty()
    return "• ${item.title}$year$favourite$notes"
}

private val POSTED = setOf(ActivityKind.ADDED, ActivityKind.WATCHED, ActivityKind.STARTED, ActivityKind.WISHLISTED)

/** Whether a change is one worth a message. */
internal fun isPosted(change: Activity): Boolean = change.kind in POSTED

/** A short message for each title added or moved in [changes] (oldest first), or one line if there are many. */
internal fun changeMessages(
    changes: List<Activity>,
    items: List<Item>,
): List<String> {
    val byId = items.associateBy { it.id }
    val lines =
        changes.groupBy { it.itemId }.mapNotNull { (id, of) ->
            byId[id]?.let { item ->
                val verb = if (of.any { it.kind == ActivityKind.ADDED }) "Added" else "Updated"
                val year = item.year?.let { " ($it)" }.orEmpty()
                val kind = if (item.mediaType == MediaType.MOVIE) "Movie" else item.mediaType.label
                "$verb <i>${escaped(item.title)}</i>$year · $kind · ${item.status.label}"
            }
        }
    return if (lines.size > MOST_POSTS) listOf("${titles(lines.size)} added or updated") else lines
}

private fun escaped(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
