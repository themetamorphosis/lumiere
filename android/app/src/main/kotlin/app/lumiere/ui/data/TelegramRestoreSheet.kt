package app.lumiere.ui.data

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.core.telegram.Download
import app.lumiere.core.telegram.Version
import app.lumiere.core.telegram.Versions
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.rememberLeaving
import kotlinx.coroutines.launch
import java.io.File

/** The libraries in the chat; the one picked is fetched, and [onFetched] takes over. */
@Composable
fun TelegramRestoreSheet(
    graph: AppGraph,
    onFetched: (Uri) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val chat by graph.telegram.states.collectAsStateWithLifecycle(null)
    val versions by produceState<Versions?>(null, chat?.chatId) {
        value = null
        value = chat?.let { graph.telegramRestore.versions() }
    }
    var fetching by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var fetched by remember { mutableStateOf<Uri?>(null) }
    val sheet = rememberLeaving()

    fetched?.let { file ->
        fetched = null
        sheet.leave { onFetched(file) }
    }

    fun fetch(version: Version) {
        fetching = true
        trouble = null
        graph.scope.launch {
            val done = graph.telegramRestore.fetch(version, File(context.cacheDir, "telegram.backup"))
            fetching = false
            when (done) {
                is Download.Ready -> fetched = done.file.toUri()
                is Download.Refused -> trouble = done.reason
            }
        }
    }

    DataSheet("From Telegram", "telegram-restore-sheet", onClose, sheet) {
        val found = versions
        if (chat == null) {
            item(key = "connect") { ConnectForm(graph) {} }
        } else if (found == null) {
            item(key = "looking") { Working("Looking in your chat…") }
        } else if (found is Versions.Refused) {
            item(key = "refused") { Text(found.reason, style = MaterialTheme.typography.titleMedium) }
        } else {
            item(key = "pick") { Text("Choose what to restore.", style = MaterialTheme.typography.titleMedium) }
            if (fetching) item(key = "fetching") { Working("Fetching…") }
            trouble?.let { item(key = "trouble") { Text(it, color = MaterialTheme.colorScheme.error) } }
            item(key = "versions") {
                Panel {
                    (found as Versions.Found).versions.forEach { version ->
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable(enabled = !fetching) { fetch(version) },
                        ) { Text(version.label) }
                    }
                }
            }
        }
    }
}
