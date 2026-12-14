package app.lumiere.ui.item

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.model.Item
import app.lumiere.ui.common.Panel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

private fun day(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DAY)

/** How many times a film has been watched and when, to add to or take from. */
@Composable
internal fun Rewatches(
    item: Item,
    write: Write,
) {
    Panel {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            val times = item.timesWatched
            Text(
                if (times == 1) "Watched once" else "Watched $times times",
                style = MaterialTheme.typography.titleSmall,
            )
            item.watches.sortedDescending().forEach { at ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        day(at),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { write { forgetWatch(item.id, at) } }) {
                        Icon(painterResource(R.drawable.ic_close), "Forget ${day(at)}")
                    }
                }
            }
            TextButton(onClick = { write { watchedAgain(item.id) } }) { Text("Watched again") }
        }
    }
}
