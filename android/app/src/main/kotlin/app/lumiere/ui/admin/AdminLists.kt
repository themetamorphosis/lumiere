package app.lumiere.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.lumiere.AppGraph
import app.lumiere.Notice
import app.lumiere.R
import app.lumiere.core.admin.AdminLink
import app.lumiere.core.admin.CacheEntry
import app.lumiere.core.admin.FlushScope
import app.lumiere.core.admin.MediaKind
import app.lumiere.core.admin.adminAudit
import app.lumiere.core.admin.adminDeleteCacheEntry
import app.lumiere.core.admin.adminFlushCache
import app.lumiere.core.admin.adminMediaCache
import app.lumiere.core.admin.adminRevokeShareLink
import app.lumiere.core.admin.adminShareLinks
import app.lumiere.core.admin.summary
import app.lumiere.core.admin.title
import app.lumiere.core.api.ApiResult
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.PrimaryButton
import kotlinx.coroutines.launch

@Composable
private fun row() = ListItemDefaults.colors(containerColor = Color.Transparent)

/** Everyone's share links, with who owns each; revoking one asks first. */
@Composable
internal fun LinksSection(graph: AppGraph) {
    var text by rememberSaveable { mutableStateOf("") }
    var revoking by remember { mutableStateOf<AdminLink?>(null) }
    val list = rememberListing(text) { graph.api.adminShareLinks(text, it) }
    val screen = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchBox("Search links", text) { text = it }
        val state = list.state.value
        state.said?.let { Text(it) }
        if (!state.loaded) Loading(Modifier.fillMaxWidth().padding(top = 48.dp))
        if (state.loaded && state.said == null && state.items.isEmpty()) {
            EmptyState(R.drawable.ic_share, "No share links", "Links people make show here.", Modifier.padding(top = 24.dp))
        }
        if (state.items.isNotEmpty()) {
            Panel {
                state.items.forEachIndexed { i, link ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        supportingContent = {
                            Text(
                                listOf(
                                    link.slug,
                                    link.owner.email,
                                    if (link.owner.suspended) "owner suspended" else null,
                                ).filterNotNull().joinToString(" · "),
                            )
                        },
                        trailingContent = {
                            IconButton({ revoking = link }) { Icon(painterResource(R.drawable.ic_delete), "Revoke ${link.slug}") }
                        },
                        colors = row(),
                    ) { Text(link.label ?: link.slug) }
                }
            }
        }
        if (state.more) PrimaryButton(list::more) { Text("Load more") }
    }
    revoking?.let { link ->
        Asking(
            "Revoke this link?",
            "Anyone who has ${link.slug} will see that it is gone.",
            "Revoke",
            onConfirm = {
                revoking = null
                screen.launch {
                    val answer = graph.api.adminRevokeShareLink(link.id)
                    if (answer is ApiResult.Problem) graph.notice.value = Notice(answer.message)
                    list.reload()
                }
            },
            onCancel = { revoking = null },
            danger = true,
        )
    }
}

/** What the server remembers from the catalogue: search it, remove an entry, or flush by scope. */
@Composable
internal fun CacheSection(graph: AppGraph) {
    var text by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("") }
    var removing by remember { mutableStateOf<CacheEntry?>(null) }
    var flushing by remember { mutableStateOf<FlushScope?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val chosen = MediaKind.entries.firstOrNull { it.wire == kind }
    val list = rememberListing(text, kind) { graph.api.adminMediaCache(text, chosen, it) }
    val screen = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchBox("Search cache", text) { text = it }
        Choice(listOf(null) + MediaKind.entries, chosen, { MediaKind.label(it) }) { kind = it?.wire.orEmpty() }
        PrimaryButton({
            flushing = FlushScope.Catalogue
            choosing = true
        }) { Text("Flush cache") }
        val state = list.state.value
        state.said?.let { Text(it) }
        if (!state.loaded) Loading(Modifier.fillMaxWidth().padding(top = 48.dp))
        if (state.loaded && state.said == null && state.items.isEmpty()) {
            EmptyState(
                R.drawable.ic_video_library,
                "No cache entries",
                "Titles the server looked up show here.",
                Modifier.padding(top = 24.dp),
            )
        }
        if (state.items.isNotEmpty()) {
            Panel {
                state.items.forEachIndexed { i, entry ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    entry.mediaType,
                                    entry.year?.toString(),
                                    if (entry.fresh) "fresh" else "stale",
                                ).joinToString(" · "),
                            )
                        },
                        trailingContent = {
                            IconButton({ removing = entry }) { Icon(painterResource(R.drawable.ic_delete), "Remove ${entry.title}") }
                        },
                        colors = row(),
                    ) { Text(entry.title) }
                }
            }
        }
        if (state.more) PrimaryButton(list::more) { Text("Load more") }
    }
    removing?.let { entry ->
        Asking(
            "Remove this entry?",
            "${entry.title} is looked up again the next time it is needed.",
            "Remove",
            onConfirm = {
                removing = null
                screen.launch {
                    val answer = graph.api.adminDeleteCacheEntry(entry.id)
                    if (answer is ApiResult.Problem) graph.notice.value = Notice(answer.message)
                    list.reload()
                }
            },
            onCancel = { removing = null },
        )
    }
    val scope = flushing
    if (choosing && scope != null) {
        Asking(
            "What should be flushed?",
            scope.effect,
            "Flush",
            onConfirm = {
                choosing = false
                screen.launch {
                    val answer = graph.api.adminFlushCache(scope)
                    graph.notice.value =
                        Notice(if (answer is ApiResult.Ok) "Dropped ${answer.value} keys" else (answer as ApiResult.Problem).message)
                    list.reload()
                }
            },
            onCancel = { choosing = false },
            danger = true,
        ) {
            Column(Modifier.testTag("flush"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlushScope.entries.forEach { PillChip(it.label, it == scope) { flushing = it } }
            }
        }
    }
}

/** What admins did, newest first, narrowed by the action's name. */
@Composable
internal fun AuditSection(graph: AppGraph) {
    var action by rememberSaveable { mutableStateOf("") }
    val list = rememberListing(action) { graph.api.adminAudit(action = action, offset = it) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchBox("Action", action) { action = it }
        val state = list.state.value
        state.said?.let { Text(it) }
        if (!state.loaded) Loading(Modifier.fillMaxWidth().padding(top = 48.dp))
        if (state.loaded && state.said == null && state.items.isEmpty()) {
            EmptyState(R.drawable.ic_view_list, "Nothing logged", "Admin actions are recorded here.", Modifier.padding(top = 24.dp))
        }
        if (state.items.isNotEmpty()) {
            Panel {
                state.items.forEachIndexed { i, entry ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        supportingContent = {
                            Text(
                                listOf("by ${entry.actorEmail}", entry.summary).filter { it.isNotEmpty() }.joinToString(" · "),
                            )
                        },
                        colors = row(),
                    ) { Text(entry.title) }
                }
            }
        }
        if (state.more) PrimaryButton(list::more) { Text("Load more") }
    }
}
