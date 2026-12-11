package app.lumiere.ui.data

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.lumiere.core.backup.importedText
import app.lumiere.core.backup.rowText
import app.lumiere.core.backup.titles
import app.lumiere.core.importer.ImportFormat
import app.lumiere.core.importer.ImportRow
import app.lumiere.core.importer.parseLibraryImport
import app.lumiere.core.library.Library
import app.lumiere.core.library.SaveResult
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.data.LibraryFiles
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.Segments
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// More than this would not fit in the saved screen state, and the app would crash.
private const val KEPT_TEXT = 100_000

private val PastedSaver = Saver<String, String>(save = { if (it.length <= KEPT_TEXT) it else "" }, restore = { it })

// A picked file: its name, and its text unless it could not be read.
private class Picked(
    val name: String,
    val text: String?,
)

/**
 * Adding a list of titles, pasted or from a file: each row is shown as it will
 * be saved, and, once imported, what became of it. Saving runs in [writes].
 */
@Composable
fun ImportSheet(
    library: Library,
    files: LibraryFiles,
    writes: CoroutineScope,
    onClose: () -> Unit,
) {
    var pasted by rememberSaveable(stateSaver = PastedSaver) { mutableStateOf("") }
    var uri by rememberSaveable { mutableStateOf<String?>(null) }
    var type by rememberSaveable { mutableStateOf(MediaType.MOVIE) }
    var status by rememberSaveable { mutableStateOf(Status.WATCHED) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { picked -> if (picked != null) uri = picked.toString() }
    val file by produceState<Picked?>(null, uri) {
        value = uri?.toUri()?.let { Picked(files.name(it), files.text(it)) }
    }
    val source = if (uri == null) pasted else file?.text.orEmpty()
    val format = file?.name?.let(ImportFormat::of)
    val rows by produceState(emptyList<ImportRow>(), source, format, type, status) {
        value = withContext(Dispatchers.Default) { parseLibraryImport(source, type, status, format) }
    }
    var results by remember(rows) { mutableStateOf<List<SaveResult>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val screen = rememberCoroutineScope()
    val ready = rows.filterIsInstance<ImportRow.Ready>()
    val skipped = rows.size - ready.size
    val outcomes = results?.let { done -> ready.map { it.row }.zip(done).toMap() }.orEmpty()

    DataSheet("Import a list", "import-sheet", onClose) {
        item(key = "how") {
            Text(
                "One title a line, CSV with headers, or a JSON list. A year in brackets tells two versions apart.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item(key = "source") {
            if (uri == null) {
                Column {
                    TextField(
                        value = pasted,
                        onValueChange = { pasted = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Paste titles") },
                        minLines = 4,
                        maxLines = 8,
                    )
                    TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Choose a file") }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(file?.name.orEmpty(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { uri = null }) { Text("Remove") }
                }
                if (file != null && file?.text == null) Text("Couldn't read that file.", color = MaterialTheme.colorScheme.error)
            }
        }
        item(key = "defaults") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("For rows that don't say:", style = MaterialTheme.typography.bodySmall)
                Segments(MediaType.entries, type, { it.label }, { type = it })
                Segments(Status.entries, status, { it.label }, { status = it })
            }
        }
        if (rows.isNotEmpty()) {
            item(key = "count") {
                Text(
                    results?.let { importedText(it, skipped) } ?: "${ready.size} ready to import · $skipped can't be read",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            item(key = "import") {
                PrimaryButton(
                    onClick = {
                        busy = true
                        screen.launch {
                            results = writes.async { library.addAll(ready.map { it.draft }) }.await()
                            busy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = ready.isNotEmpty() && results == null && !busy,
                ) { Text("Import ${titles(ready.size)}") }
            }
            items(rows, key = { it.row }) { row ->
                Column {
                    Text("${row.row}. ${row.title.ifEmpty { "Untitled" }}", style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    Text(
                        rowText(row, outcomes[row.row]),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
