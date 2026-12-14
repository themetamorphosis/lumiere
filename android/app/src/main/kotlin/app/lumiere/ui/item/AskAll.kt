package app.lumiere.ui.item

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import app.lumiere.core.library.Library
import app.lumiere.core.media.Problem
import app.lumiere.core.model.Item
import app.lumiere.core.progress.EpisodeRef
import java.time.LocalDate

// How many episodes have aired, and which of them are not ticked.
private data class Left(
    val aired: Int,
    val unticked: List<EpisodeRef>,
)

/**
 * A whole show was just set to Watched by hand: asks whether to tick what has
 * aired too. With nothing left to tick, or no list to tick from, it is [done].
 */
@Composable
fun AskAll(
    id: String,
    library: Library,
    refresh: suspend (Item) -> Problem?,
    write: Write,
    done: () -> Unit,
) {
    val left by produceState<Left?>(null, id) {
        val item = library.item(id)
        val _ = item?.let { refresh(it) }
        val show = library.show(id)
        val aired = show.aired(item?.draft?.running == true, LocalDate.now()).map { it.ref }.filter { it.season > 0 }
        val ticked = show.watches.map { it.ref }.toSet()
        value = Left(aired.size, aired.filter { it !in ticked })
    }
    val found = left ?: return
    if (found.unticked.isEmpty()) {
        LaunchedEffect(id) { done() }
        return
    }
    AlertDialog(
        onDismissRequest = done,
        title = { Text("Mark all ${found.aired} aired episodes too?") },
        text = { Text("The title is marked as watched either way.") },
        confirmButton = {
            TextButton(onClick = {
                write { setWatched(id, found.unticked, true) }
                done()
            }) { Text("Mark all") }
        },
        dismissButton = { TextButton(onClick = done) { Text("Not now") } },
    )
}
