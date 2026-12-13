package app.lumiere.ui.data

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.lumiere.core.backup.Backup
import app.lumiere.core.backup.Opened
import app.lumiere.core.backup.RestoreMode
import app.lumiere.core.backup.RestorePlan
import app.lumiere.core.backup.restoreText
import app.lumiere.core.backup.titles
import app.lumiere.data.LibraryFiles
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.Segments
import app.lumiere.ui.common.rememberClosingSheet

// Enough to see what is wrong with a file without scrolling past hundreds.
private const val LISTED = 5

// What the file turned out to be, and, if it is a backup, what restoring it would do.
private class Read(
    val opened: Opened,
    val plan: RestorePlan?,
)

/** What is in a picked backup, and what restoring it would do, before anything changes. */
@Composable
fun RestoreSheet(
    file: Uri,
    files: LibraryFiles,
    onRestore: (Backup, RestoreMode) -> Unit,
    onClose: () -> Unit,
) {
    val read by produceState<Read?>(null, file) {
        val opened = files.open(file)
        value = Read(opened, (opened as? Opened.Ok)?.let { files.preview(it.backup) })
    }
    var mode by rememberSaveable { mutableStateOf(RestoreMode.MERGE) }
    // The backup waiting for a yes to replacing the library with it.
    var asking by rememberSaveable { mutableStateOf(false) }
    val backup = (read?.opened as? Opened.Ok)?.backup

    val sheet = rememberClosingSheet()
    DataSheet("Restore a backup", "restore-sheet", onClose, sheet) {
        val found = read
        if (found == null) {
            item(key = "reading") { Working("Reading the file…") }
        } else if (found.opened is Opened.Refused) {
            item(key = "refused") {
                Text(found.opened.reason, style = MaterialTheme.typography.titleMedium)
                Text("Nothing was changed.", style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            val ok = (found.opened as Opened.Ok).backup
            item(key = "holds") { Text("This file holds ${titles(ok.items.size)}.", style = MaterialTheme.typography.titleMedium) }
            item(key = "mode") {
                Segments(RestoreMode.entries, mode, { if (it == RestoreMode.MERGE) "Merge" else "Replace" }, { mode = it })
            }
            item(key = "would") { Text(restoreText(checkNotNull(found.plan), mode), style = MaterialTheme.typography.bodyMedium) }
            item(key = "restore") {
                PrimaryButton(
                    onClick = { if (mode == RestoreMode.REPLACE) asking = true else sheet.leave { onRestore(ok, mode) } },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = ok.items.isNotEmpty(),
                ) { Text("Restore") }
            }
            if (ok.invalid.isNotEmpty()) {
                val rows = if (ok.invalid.size == 1) "1 row" else "${ok.invalid.size} rows"
                item(key = "invalid") { Text("$rows can't be restored:", style = MaterialTheme.typography.titleSmall) }
                items(ok.invalid.take(LISTED), key = { it.row }) {
                    Text("Row ${it.row} · ${it.title.ifEmpty { "Untitled" }}: ${it.reason}", style = MaterialTheme.typography.bodySmall)
                }
                val more = ok.invalid.size - LISTED
                if (more > 0) item(key = "more") { Text("And $more more.", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    if (asking && backup != null) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Replace your library?") },
            text = { Text("What is on this phone now will be gone. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    sheet.leave { onRestore(backup, RestoreMode.REPLACE) }
                }) { Text("Replace") }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
}
