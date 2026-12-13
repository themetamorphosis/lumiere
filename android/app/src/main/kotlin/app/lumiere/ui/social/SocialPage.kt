package app.lumiere.ui.social

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.Notice
import app.lumiere.R
import app.lumiere.core.social.Conversation
import app.lumiere.core.social.Friend
import app.lumiere.core.social.FriendRequest
import app.lumiere.core.social.Person
import app.lumiere.core.social.PersonAction
import app.lumiere.core.social.preview
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.Segments
import app.lumiere.ui.shell.Page
import kotlinx.coroutines.launch

private val TABS = listOf(0, 1, 2)

/** Social: your friends, the requests waiting, and your chats. Opening a friend or a chat opens the conversation. */
@Composable
fun SocialPage(
    graph: AppGraph,
    online: () -> Boolean,
    onBack: (() -> Unit)?,
) {
    val overview by graph.social.overview.collectAsStateWithLifecycle()
    val chats by graph.social.conversations.collectAsStateWithLifecycle()
    val server by produceState("") { value = graph.server() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var finding by rememberSaveable { mutableStateOf(false) }
    // The person whose chat is open: kept by id, and found again in what the server last said.
    var chatting by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val screen = rememberCoroutineScope()
    val isOnline = online()
    LaunchedEffect(isOnline) {
        if (isOnline) graph.social.refresh()
    }

    fun act(
        person: Person,
        action: PersonAction,
    ) {
        screen.launch { graph.social.act(person, action)?.let { graph.notice.value = Notice(it) } }
    }

    val friends = overview?.friends.orEmpty()
    val incoming = overview?.incoming.orEmpty()
    val outgoing = overview?.outgoing.orEmpty()
    val conversations = chats.orEmpty()
    val unread = conversations.sumOf { it.unread }
    val labels =
        listOf(
            "Friends",
            if (incoming.isEmpty()) "Requests" else "Requests · ${incoming.size}",
            if (unread ==
                0
            ) {
                "Chats"
            } else {
                "Chats · $unread"
            },
        )
    val people = friends.map { it.person } + conversations.map { it.person } + incoming.map { it.person } + outgoing.map { it.person }

    Page("Social", onBack) {
        if (!isOnline) item(key = "offline") { OfflineBanner(line = "Friends and chats need a connection.") }
        item(key = "tabs") { Segments(TABS, tab, { labels[it] }, { tab = it }) }
        item(key = "find") { PrimaryButton({ finding = true }, Modifier.fillMaxWidth()) { Text("Find people") } }
        if (isOnline && (if (tab == 2) chats == null else overview == null)) {
            item(key = "loading") { Loading(Modifier.fillMaxWidth().padding(top = 48.dp)) }
        }
        when (tab) {
            0 -> friendsTab(friends, server, { chatting = it.id }) { removing = it.id }
            1 -> requestsTab(incoming, outgoing, server, ::act)
            else -> chatsTab(conversations, server) { chatting = it.id }
        }
    }
    if (finding) {
        FindSheet(
            graph,
            server,
            onMessage = {
                finding = false
                chatting = it.id
            },
            onClose = { finding = false },
        )
    }
    // Opened from a friend or a chat, found among everyone the server has named.
    people.firstOrNull { it.id == chatting }?.let { person -> ChatSheet(graph, person) { chatting = null } }
    people.firstOrNull { it.id == removing }?.let { person ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${person.label}?") },
            text = { Text("You will no longer be friends. Your messages stay as they are.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    act(person, PersonAction.Remove)
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep") } },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.friendsTab(
    friends: List<Friend>,
    server: String,
    onOpen: (Person) -> Unit,
    onRemove: (Person) -> Unit,
) {
    if (friends.isEmpty()) {
        item(key = "no-friends") {
            EmptyState(R.drawable.ic_group, "No friends yet", "Find people by their handle, then chat and send each other titles.")
        }
        return
    }
    item(key = "friends") {
        Panel {
            friends.forEach { friend ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onOpen(
                                friend.person,
                            )
                        }.padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("friend"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PersonAvatar(friend.person, server)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(friend.person.label, style = MaterialTheme.typography.titleSmall)
                        friend.person.sub()?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (friend.unread > 0) Text("${friend.unread} new", style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { onRemove(friend.person) }) { Text("Remove") }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.requestsTab(
    incoming: List<FriendRequest>,
    outgoing: List<FriendRequest>,
    server: String,
    act: (Person, PersonAction) -> Unit,
) {
    if (incoming.isEmpty() && outgoing.isEmpty()) {
        item(
            key = "no-requests",
        ) { EmptyState(R.drawable.ic_group, "No requests", "When someone asks to be your friend, it shows up here.") }
        return
    }
    item(key = "requests") {
        Panel {
            incoming.forEach { RequestRow(it, server, listOf(PersonAction.Accept, PersonAction.Decline), act) }
            outgoing.forEach { RequestRow(it, server, listOf(PersonAction.Cancel), act) }
        }
    }
}

@Composable
private fun RequestRow(
    request: FriendRequest,
    server: String,
    actions: List<PersonAction>,
    act: (Person, PersonAction) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        PersonAvatar(request.person, server)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(request.person.label, style = MaterialTheme.typography.titleSmall)
            request.person.sub()?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            actions.forEach { action -> TextButton(onClick = { act(request.person, action) }) { Text(action.label) } }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.chatsTab(
    conversations: List<Conversation>,
    server: String,
    onOpen: (Person) -> Unit,
) {
    if (conversations.isEmpty()) {
        item(key = "no-chats") { EmptyState(R.drawable.ic_group, "No chats yet", "Chats with your friends show up here.") }
        return
    }
    item(key = "chats") {
        Panel {
            conversations.forEach { chat ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onOpen(
                                chat.person,
                            )
                        }.padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("chat-row"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PersonAvatar(chat.person, server)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(chat.person.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            chat.last?.preview() ?: "No messages yet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if (chat.unread > 0) Text("${chat.unread}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
