package app.lumiere.ui.social

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.R
import app.lumiere.core.social.Attachment
import app.lumiere.core.social.attachment
import app.lumiere.core.social.picks
import app.lumiere.ui.account.PaneField
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.rememberClosingSheet
import app.lumiere.ui.common.rememberPicture
import app.lumiere.ui.data.DataSheet

private const val SHOWN = 30

/** Titles from your own library to send: search by name, tap one. */
@Composable
fun TitlePicker(
    graph: AppGraph,
    onPick: (Attachment) -> Unit,
    onClose: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    val changes by graph.account.changes.collectAsStateWithLifecycle()
    val found by produceState(emptyList(), typed, changes) { value = graph.account.picks(typed, SHOWN) }
    val sheet = rememberClosingSheet()
    DataSheet("Send a title", "picker", onClose, sheet) {
        item(key = "search") { Panel { PaneField("Search your library", typed, null, KeyboardType.Text) { typed = it } } }
        if (found.isEmpty()) {
            item(key = "none") {
                EmptyState(R.drawable.ic_search, "Nothing here", "Titles in your library show up here, ready to send.")
            }
        }
        found.forEach { item ->
            item(key = item.id) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { sheet.leave { onPick(item.attachment()) } }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(
                        item.title,
                        rememberPicture(item.poster, 40.dp),
                        Modifier.width(40.dp).height(58.dp).clip(MaterialTheme.shapes.small),
                    )
                    Text(
                        item.title,
                        Modifier.padding(start = 14.dp).testTag("pick"),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        listOfNotNull(item.mediaType.label, item.year).joinToString(" · "),
                        Modifier.padding(start = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
