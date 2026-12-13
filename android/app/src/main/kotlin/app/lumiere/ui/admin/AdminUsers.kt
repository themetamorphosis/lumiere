package app.lumiere.ui.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.Notice
import app.lumiere.R
import app.lumiere.core.admin.AdminUser
import app.lumiere.core.admin.Role
import app.lumiere.core.admin.Standing
import app.lumiere.core.admin.UserAction
import app.lumiere.core.admin.UserDetail
import app.lumiere.core.admin.UserQuery
import app.lumiere.core.admin.UserSort
import app.lumiere.core.admin.actionsFor
import app.lumiere.core.admin.adminDeleteUser
import app.lumiere.core.admin.adminRevokeSessions
import app.lumiere.core.admin.adminSetRole
import app.lumiere.core.admin.adminSetSuspended
import app.lumiere.core.admin.adminUser
import app.lumiere.core.admin.adminUsers
import app.lumiere.core.admin.deleteConfirmed
import app.lumiere.core.api.ApiResult
import app.lumiere.ui.account.PaneField
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.SectionTitle
import app.lumiere.ui.data.DataSheet
import kotlinx.coroutines.launch

/** People: search, filter, and open one to act on them. */
@Composable
internal fun UsersSection(graph: AppGraph) {
    var text by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(UserSort.Newest.wire) }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<UserDetail?>(null) }
    val query =
        UserQuery(
            text,
            Role.entries.firstOrNull { it.wire == role },
            Standing.entries.firstOrNull { it.wire == status },
            UserSort.entries.first { it.wire == sort },
        )
    val list = rememberListing(query) { graph.api.adminUsers(query, it) }
    // A person's page opens once it has been read, so it never shows half-empty.
    LaunchedEffect(viewing) {
        detail = null
        val id = viewing ?: return@LaunchedEffect
        when (val answer = graph.api.adminUser(id)) {
            is ApiResult.Ok -> {
                detail = answer.value
            }

            else -> {
                graph.notice.value = Notice((answer as ApiResult.Problem).message)
                viewing = null
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchBox("Search users", text) { text = it }
        Choice(listOf(null) + Role.entries, Role.entries.firstOrNull { it.wire == role }, { Role.label(it) }) { role = it?.wire.orEmpty() }
        Choice(listOf(null) + Standing.entries, query.status, { Standing.label(it) }) { status = it?.wire.orEmpty() }
        Choice(UserSort.entries, query.sort, { it.label }) { sort = it.wire }
        val state = list.state.value
        state.said?.let { Text(it) }
        if (!state.loaded) Loading(Modifier.fillMaxWidth().padding(top = 48.dp))
        if (state.loaded && state.said == null && state.items.isEmpty()) {
            EmptyState(R.drawable.ic_group, "No one matches", "Try another search or filter.", Modifier.padding(top = 24.dp))
        }
        if (state.items.isNotEmpty()) {
            Text(if (state.total == 1) "1 person" else "${state.total} people", style = MaterialTheme.typography.bodySmall)
            Panel {
                state.items.forEachIndexed { i, user ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        supportingContent = { Text(describe(user)) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { viewing = user.id },
                    ) { Text(user.name ?: user.email) }
                }
            }
        }
        if (state.more) PrimaryButton(list::more) { Text("Load more") }
    }

    val shown = detail
    if (shown != null && viewing == shown.user.id) {
        UserSheet(
            graph,
            shown,
            onChange = { detail = it },
            onDone = { gone ->
                if (gone) viewing = null
                list.reload()
            },
            onClose = { viewing = null },
        )
    }
}

private fun describe(user: AdminUser) =
    listOfNotNull(
        user.email.takeIf { user.name != null },
        if (user.admin) "Admin" else "Member",
        "Suspended".takeIf { user.suspended },
    ).joinToString(" · ")

private val COUNTS =
    listOf(
        "items" to "Titles",
        "favorites" to "Favourites",
        "friends" to "Friends",
        "pendingRequests" to "Pending requests",
        "messagesSent" to "Messages sent",
        "messagesReceived" to "Messages received",
        "shareLinks" to "Share links",
    )

@Composable
private fun UserSheet(
    graph: AppGraph,
    detail: UserDetail,
    onChange: (UserDetail) -> Unit,
    onDone: (gone: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val user = detail.user
    val account by graph.session.account.collectAsStateWithLifecycle()
    val me = account?.id.orEmpty()
    var pending by remember { mutableStateOf<UserAction?>(null) }
    var typed by remember { mutableStateOf("") }
    val screen = rememberCoroutineScope()

    fun perform(action: UserAction) {
        pending = null
        screen.launch {
            val answer: ApiResult<*> =
                when (action) {
                    UserAction.MakeAdmin -> graph.api.adminSetRole(user.id, Role.Admin)
                    UserAction.MakeUser -> graph.api.adminSetRole(user.id, Role.User)
                    UserAction.Suspend -> graph.api.adminSetSuspended(user.id, true)
                    UserAction.Restore -> graph.api.adminSetSuspended(user.id, false)
                    UserAction.SignOut -> graph.api.adminRevokeSessions(user.id)
                    UserAction.Delete -> graph.api.adminDeleteUser(user.id, typed)
                }
            graph.notice.value = Notice(if (answer is ApiResult.Problem) answer.message else action.done)
            if (answer is ApiResult.Ok) {
                (answer.value as? AdminUser)?.let { onChange(detail.copy(user = it)) }
                onDone(action == UserAction.Delete)
            }
        }
    }

    DataSheet(user.name ?: user.email, "user-sheet", onClose) {
        item(key = "who") {
            Panel {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(user.email)
                    Text(describe(user.copy(name = null)))
                    user.handle?.let { Text("@$it") }
                }
            }
        }
        item(key = "counts") {
            Panel {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    COUNTS.forEach { (key, label) -> Text("$label: ${detail.counts[key] ?: 0}") }
                    detail.byType.entries
                        .joinToString(" · ") { "${it.key} ${it.value}" }
                        .takeIf { it.isNotEmpty() }
                        ?.let { Text(it) }
                }
            }
        }
        if (detail.links.isNotEmpty()) {
            item(key = "links") {
                SectionTitle("Share links")
                Panel { Column(Modifier.padding(20.dp)) { detail.links.forEach { Text(it.slug) } } }
            }
        }
        if (detail.recent.isNotEmpty()) {
            item(key = "recent") {
                SectionTitle("Latest titles")
                Panel { Column(Modifier.padding(20.dp)) { detail.recent.forEach { Text("${it.title} · ${it.mediaType} · ${it.status}") } } }
            }
        }
        val actions = actionsFor(me, user)
        if (actions.isEmpty()) {
            item(key = "self") { Text("This is you. Nobody changes their own role or account from here.") }
        } else {
            item(key = "actions") {
                val asked = pending
                if (asked != null && asked.destructive) {
                    // Deleting is asked here in the sheet, with the person's email to type.
                    Panel {
                        Column(Modifier.testTag("asking").padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(asked.question, style = MaterialTheme.typography.titleMedium)
                            Text(asked.effect)
                            PaneField("Type ${user.email} to confirm", typed, null, KeyboardType.Email) { typed = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton({ pending = null }, Modifier.testTag("cancel")) { Text("Cancel") }
                                TextButton({ perform(asked) }, Modifier.testTag("confirm"), enabled = deleteConfirmed(typed, user.email)) {
                                    Text(asked.label, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
                Column {
                    actions.filter { it != asked || !it.destructive }.forEach { action ->
                        TextButton({
                            typed = ""
                            pending = action
                        }) { Text(action.label, color = if (action.destructive) MaterialTheme.colorScheme.error else Color.Unspecified) }
                    }
                }
            }
        }
    }

    pending?.takeUnless { it.destructive }?.let { action ->
        Asking(action.question, action.effect, action.label, onConfirm = { perform(action) }, onCancel = { pending = null })
    }
}
