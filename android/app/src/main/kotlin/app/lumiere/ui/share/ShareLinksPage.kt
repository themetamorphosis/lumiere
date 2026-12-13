package app.lumiere.ui.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.lumiere.AppGraph
import app.lumiere.BuildConfig
import app.lumiere.Notice
import app.lumiere.R
import app.lumiere.core.api.ApiResult
import app.lumiere.core.share.ShareLink
import app.lumiere.core.share.deleteShareLink
import app.lumiere.core.share.shareAddress
import app.lumiere.core.share.shareLinks
import app.lumiere.ui.common.Arriving
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.shell.Page
import kotlinx.coroutines.launch

/**
 * Share links, under More: the links the signed-in person has made, each one
 * copyable and shareable, with the filters it applies. Making and changing one
 * opens [ShareEditor]; revoking asks first.
 */
@Composable
fun ShareLinksPage(
    graph: AppGraph,
    online: () -> Boolean,
    onBack: (() -> Unit)?,
) {
    var links by remember { mutableStateOf<List<ShareLink>?>(null) }
    var said by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable(stateSaver = EditSaver) { mutableStateOf<ShareEdit?>(null) }
    var revoking by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val screen = rememberCoroutineScope()
    val isOnline = online()

    suspend fun load() {
        when (val answer = graph.api.shareLinks()) {
            is ApiResult.Ok -> {
                links = answer.value
                said = null
            }

            is ApiResult.Problem -> {
                said = answer.message
            }
        }
    }
    // Read again whenever the network returns.
    LaunchedEffect(isOnline) { if (isOnline) load() }

    val row = ListItemDefaults.colors(containerColor = Color.Transparent)
    Page("Share links", onBack) {
        if (!isOnline) {
            item(key = "offline") { OfflineBanner(line = "Your links show here when you're back online.") }
        }
        item(key = "new") {
            PrimaryButton({ editing = ShareEdit() }, Modifier.padding(top = 8.dp)) { Text("New link") }
        }
        said?.let { item(key = "said") { Text(it, style = MaterialTheme.typography.bodyMedium) } }
        val shown = links
        if (isOnline && shown == null && said == null) {
            item(key = "loading") { Loading(Modifier.fillMaxWidth().padding(top = 48.dp)) }
        }
        if (shown != null && shown.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    R.drawable.ic_share,
                    "No share links yet",
                    "A link lets anyone see part of your library, with no account. Notes stay private.",
                    Modifier.padding(top = 48.dp),
                )
            }
        }
        if (!shown.isNullOrEmpty()) {
            item(key = "links") {
                Arriving {
                    Panel {
                        shown.forEachIndexed { i, link ->
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            ListItem(
                                supportingContent = {
                                    Text(
                                        listOfNotNull(link.slug.takeIf { link.label != null }, link.filter.describe()).joinToString(" · "),
                                    )
                                },
                                trailingContent = {
                                    LinkActions(
                                        link,
                                        onCopy = {
                                            copy(context, shareAddress(BuildConfig.WEB_HOST, link.slug))
                                            graph.notice.value = Notice("Link copied")
                                        },
                                        onShare = { share(context, shareAddress(BuildConfig.WEB_HOST, link.slug)) },
                                        onRevoke = { revoking = link.id },
                                    )
                                },
                                colors = row,
                                modifier = Modifier.clickable { editing = ShareEdit.of(link) },
                            ) { Text(link.label ?: link.slug) }
                        }
                    }
                }
            }
        }
    }
    editing?.let { edit ->
        ShareEditor(
            graph,
            edit,
            online = isOnline,
            onChange = { editing = it },
            onClose = { editing = null },
            onSaved = {
                editing = null
                screen.launch { load() }
            },
        )
    }
    revoking?.let { id ->
        val link = links?.firstOrNull { it.id == id }
        AlertDialog(
            onDismissRequest = { revoking = null },
            title = { Text("Revoke this link?") },
            text = { Text("Anyone who has ${link?.slug ?: "it"} will see that it is gone. You can make a new one any time.") },
            confirmButton = {
                TextButton(onClick = {
                    revoking = null
                    screen.launch {
                        val answer = graph.api.deleteShareLink(id)
                        if (answer is ApiResult.Problem) graph.notice.value = Notice(answer.message)
                        load()
                    }
                }) { Text("Revoke") }
            },
            dismissButton = { TextButton(onClick = { revoking = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LinkActions(
    link: ShareLink,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onRevoke: () -> Unit,
) {
    Row {
        IconButton(onCopy) { Icon(painterResource(R.drawable.ic_content_copy), "Copy link ${link.slug}") }
        IconButton(onShare) { Icon(painterResource(R.drawable.ic_share), "Share link ${link.slug}") }
        IconButton(onRevoke) { Icon(painterResource(R.drawable.ic_delete), "Revoke ${link.slug}") }
    }
}

private fun copy(
    context: Context,
    address: String,
) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Share link", address))
}

private fun share(
    context: Context,
    address: String,
) {
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, address)
    context.startActivity(Intent.createChooser(send, "Share link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
