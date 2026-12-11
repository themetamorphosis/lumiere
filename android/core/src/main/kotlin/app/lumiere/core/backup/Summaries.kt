package app.lumiere.core.backup

import app.lumiere.core.importer.ImportRow
import app.lumiere.core.library.MoveCounts
import app.lumiere.core.library.SaveResult

// What the screens say about a backup, a restore or an import.

fun titles(count: Int): String = if (count == 1) "1 title" else "$count titles"

// "2 new · 1 updated", leaving out what there is none of.
private fun listed(vararg counts: Pair<Int, String>) = counts.filter { it.first > 0 }.joinToString(" · ") { "${it.first} ${it.second}" }

/** What restoring this way is going to do. */
fun restoreText(
    plan: RestorePlan,
    mode: RestoreMode,
): String {
    if (mode == RestoreMode.MERGE) {
        val merge = plan.merge
        return listed(merge.added to "new", merge.overwritten to "updated from the file", merge.kept to "kept as they are")
            .ifEmpty { "Nothing in this file to add." }
    }
    val replace = plan.replace
    return if (replace.removed == 0) {
        "Your library is empty, so this adds ${titles(replace.added)}."
    } else {
        "Removes ${titles(replace.removed)} from this phone, then adds ${titles(replace.added)} from the file."
    }
}

/** What moving the phone's titles to an account did. */
fun movedText(done: MoveCounts): String =
    listed(done.imported to "added", done.duplicate to "already there", done.unconfirmed to "not confirmed")
        .ifEmpty { "Nothing to move" }

fun restoredText(done: RestoreCounts): String {
    val brought = done.added + done.overwritten
    return if (brought == 0) "Everything in that file was already here" else "Restored ${titles(brought)}"
}

fun importedText(
    results: List<SaveResult>,
    skipped: Int,
): String {
    val saved = results.count { it is SaveResult.Saved }
    val there = results.count { it is SaveResult.Duplicate }
    return listed(saved to "imported", there to "already there", results.size - saved - there to "not saved", skipped to "skipped")
}

/** The line under a row of an import: what it is, then, once imported, what became of it. */
fun rowText(
    row: ImportRow,
    result: SaveResult?,
): String {
    if (row is ImportRow.Skipped) return "Skipped: ${row.reason}"
    val draft = (row as ImportRow.Ready).draft
    val became =
        result?.let {
            when (it) {
                is SaveResult.Saved -> "Imported"
                is SaveResult.Duplicate -> "Already there"
                else -> "Not saved"
            }
        }
    val facts = listOf(draft.year?.toString(), draft.mediaType.label, draft.status.label, "Favourite".takeIf { draft.favorite }, became)
    return facts.filterNotNull().joinToString(" · ")
}
