package app.lumiere.ui.data

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.R
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.BackupKind
import app.lumiere.core.backup.backupName
import app.lumiere.core.backup.restoredText
import app.lumiere.core.backup.titles
import app.lumiere.core.media.agoText
import app.lumiere.core.nav.Place
import app.lumiere.ui.common.IconBadge
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.SectionTitle
import app.lumiere.ui.common.Segments
import app.lumiere.ui.shell.Page
import app.lumiere.ui.theme.lumiere
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Your data: backing the library up, bringing a backup back, and importing a list. */
@Composable
fun DataPage(
    graph: AppGraph,
    onBack: (() -> Unit)?,
) {
    val working by graph.working.collectAsStateWithLifecycle()
    val folder by graph.prefs.backupFolder.collectAsStateWithLifecycle("")
    val every by graph.prefs.backupEvery.collectAsStateWithLifecycle(BackupEvery.OFF)
    val last by graph.prefs.lastBackup.collectAsStateWithLifecycle(null)
    val failed by graph.prefs.backupFailed.collectAsStateWithLifecycle(false)
    val folderName by produceState("", folder) {
        value = withContext(Dispatchers.IO) { graph.files.folderName(folder) }
    }
    var kind by rememberSaveable { mutableStateOf(BackupKind.FULL) }
    var restoring by rememberSaveable { mutableStateOf<String?>(null) }
    var importing by rememberSaveable { mutableStateOf(false) }

    fun backUp(
        to: Uri?,
        format: BackupKind,
    ) {
        if (to == null) return
        graph.work("Backing up…") {
            val written = graph.files.backUp(to, format)
            if (written == null) "Couldn't write that file" else "Backed up ${titles(written)}"
        }
    }

    val zipPicker = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { backUp(it, kind) }
    val jsonPicker = rememberLauncherForActivityResult(CreateDocument("application/json")) { backUp(it, BackupKind.JSON) }
    val folderPicker =
        rememberLauncherForActivityResult(OpenDocumentTree()) { tree ->
            if (tree != null) graph.scope.launch { graph.files.chooseFolder(tree) }
        }
    val backupPicker = rememberLauncherForActivityResult(OpenDocument()) { restoring = it?.toString() }

    fun zip(chosen: BackupKind) {
        kind = chosen
        zipPicker.launch(backupName(chosen, LocalDate.now()))
    }

    val idle = working == null
    Page(Place.Data.title, onBack) {
        working?.let { label -> item(key = "working") { Working(label) } }
        item(key = "backup") {
            SectionTitle("Back up")
            Panel {
                Choice(R.drawable.ic_save, "Back up everything", "Titles, settings and posters in one file", idle) {
                    zip(BackupKind.FULL)
                }
                Line()
                Choice(R.drawable.ic_save, "Back up without posters", "Much smaller. Posters are fetched again", idle) {
                    zip(BackupKind.NO_POSTERS)
                }
                Line()
                Choice(R.drawable.ic_view_list, "Export titles as JSON", "To open on the web", idle) {
                    jsonPicker.launch(backupName(BackupKind.JSON, LocalDate.now()))
                }
            }
            Note(last?.let { "Last backup: ${agoText(it, System.currentTimeMillis())}." } ?: "Not backed up yet.")
        }
        item(key = "automatic") {
            SectionTitle("Automatic backup")
            Panel {
                val chosen = folder.isNotEmpty()
                Choice(
                    R.drawable.ic_folder,
                    if (chosen) folderName.ifEmpty { "Backup folder" } else "Choose a folder",
                    if (chosen) "Tap to choose another folder" else "On this phone or in Drive",
                    idle,
                ) { folderPicker.launch(null) }
                if (chosen) {
                    Segments(
                        BackupEvery.entries,
                        every,
                        { it.label },
                        { graph.scope.launch { graph.files.backUpEvery(it) } },
                        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    )
                }
            }
            if (failed) {
                Note("The last automatic backup couldn't be written. Choose the folder again.", MaterialTheme.colorScheme.error)
            } else {
                Note("The five newest automatic backups are kept.")
            }
        }
        item(key = "bring") {
            SectionTitle("Bring titles in")
            Panel {
                Choice(R.drawable.ic_restore, "Restore a backup", "You see what it holds first", idle) {
                    backupPicker.launch(arrayOf("*/*"))
                }
                Line()
                Choice(R.drawable.ic_add, "Import a list", "CSV, JSON or one title a line", idle) { importing = true }
            }
        }
    }

    restoring?.let { file ->
        RestoreSheet(
            file.toUri(),
            graph.files,
            onRestore = { backup, mode ->
                restoring = null
                graph.work("Restoring…") {
                    graph.files.restore(backup, mode)?.let(::restoredText) ?: "Couldn't restore that file. Nothing was changed."
                }
            },
            onClose = { restoring = null },
        )
    }
    if (importing) ImportSheet(graph.library, graph.files, graph.scope) { importing = false }
}

@Composable
private fun Choice(
    @DrawableRes icon: Int,
    title: String,
    line: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        supportingContent = { Text(line) },
        leadingContent = { IconBadge(icon) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    ) { Text(title) }
}

@Composable
private fun Line() {
    HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.lumiere.glassLine)
}

@Composable
private fun Note(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
    )
}
