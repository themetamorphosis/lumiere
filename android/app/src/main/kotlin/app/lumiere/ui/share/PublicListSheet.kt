package app.lumiere.ui.share

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.lumiere.AppGraph
import app.lumiere.R
import app.lumiere.core.api.ApiResult
import app.lumiere.core.share.PublicItem
import app.lumiere.core.share.PublicList
import app.lumiere.core.share.publicList
import app.lumiere.ui.common.Arriving
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.rememberPreview
import app.lumiere.ui.data.DataSheet

/**
 * What a share link shows, opened from the link itself: whoever it belongs to, what it
 * filters by, and the titles. It reads without signing in, so it works on a phone with
 * no account. A link that is gone says so; offline it can be tried again.
 */
@Composable
fun PublicListSheet(
    graph: AppGraph,
    slug: String,
    onClose: () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val answer by produceState<ApiResult<PublicList>?>(null, slug, attempt) {
        value = null
        value = graph.api.publicList(slug)
    }
    val list = (answer as? ApiResult.Ok)?.value
    DataSheet(list?.label ?: "Shared list", "public-list", onClose) {
        when (val a = answer) {
            null -> {
                item(key = "loading") { Loading(Modifier.fillMaxWidth().padding(top = 96.dp)) }
            }

            is ApiResult.Problem -> {
                item(key = "problem") { Text(a.message, style = MaterialTheme.typography.bodyMedium) }
                // A link that is gone stays gone; anything else may work another time.
                if (!(a is ApiResult.Failure && a.status == 404)) {
                    item(key = "again") { TextButton({ attempt++ }) { Text("Try again") } }
                }
            }

            is ApiResult.Ok -> {
                listContent(a.value)
            }
        }
    }
}

private fun LazyListScope.listContent(list: PublicList) {
    item(key = "owner") {
        Text("Shared by ${list.ownerName ?: "someone"}", style = MaterialTheme.typography.titleSmall)
        Text(
            "${list.filter.describe()} · ${list.total} ${if (list.total == 1) "title" else "titles"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (list.items.isEmpty()) {
        item(key = "empty") { Text("Nothing is shared here yet.", style = MaterialTheme.typography.bodyMedium) }
    } else {
        item(key = "titles") {
            Arriving {
                Panel {
                    list.items.forEach { TitleRow(it) }
                }
            }
        }
    }
}

@Composable
private fun TitleRow(item: PublicItem) {
    val picture = rememberPreview(item.coverUrl)
    val facts =
        listOfNotNull(item.year?.toString(), item.mediaType.label, item.status.label, item.lastEpisode?.label).joinToString(" · ")
    ListItem(
        leadingContent = {
            Artwork(item.title, picture, Modifier.size(width = 44.dp, height = 66.dp).clip(RoundedCornerShape(10.dp)))
        },
        supportingContent = { Text(facts) },
        trailingContent = {
            if (item.favorite) Icon(painterResource(R.drawable.ic_favorite_fill), "Favourite", Modifier.size(16.dp))
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(item.title) }
}
