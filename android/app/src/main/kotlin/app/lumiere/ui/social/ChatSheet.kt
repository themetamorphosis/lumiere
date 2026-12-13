package app.lumiere.ui.social

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.lumiere.AppGraph
import app.lumiere.Notice
import app.lumiere.R
import app.lumiere.core.library.SaveResult
import app.lumiere.core.model.MediaType
import app.lumiere.core.social.Attachment
import app.lumiere.core.social.Chat
import app.lumiere.core.social.Message
import app.lumiere.core.social.Person
import app.lumiere.core.social.draft
import app.lumiere.ui.account.PaneField
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.RoundButton
import app.lumiere.ui.common.rememberClosingSheet
import app.lumiere.ui.theme.lumiere
import kotlinx.coroutines.launch

// What is kept of a title waiting to be sent, through a turned screen.
private val AttachmentSaver =
    Saver<Attachment?, List<Any?>>(
        save = { it?.let { a -> listOf(a.title, a.mediaType.wire, a.year, a.coverUrl) } ?: emptyList() },
        restore = { saved ->
            if (saved.isEmpty()) {
                null
            } else {
                Attachment(
                    saved[0] as String,
                    MediaType.fromWire(saved[1] as String) ?: MediaType.MOVIE,
                    saved[2] as Int?,
                    saved[3] as String?,
                )
            }
        },
    )

/** A conversation with a friend: messages oldest first, a box to write in, and a button to send one of your titles. */
@Composable
fun ChatSheet(
    graph: AppGraph,
    person: Person,
    onClose: () -> Unit,
) {
    val me by produceState("") {
        value =
            graph.session.account.value
                ?.id
                .orEmpty()
    }
    val chat = remember(person.id, me) { graph.social.chat(person, me) }
    val state by chat.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Checks at once and then on the poll's beat, only while the app is in front.
    LaunchedEffect(chat) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { graph.social.follow(chat) } }
    var draft by rememberSaveable { mutableStateOf("") }
    var staged by rememberSaveable(stateSaver = AttachmentSaver) { mutableStateOf<Attachment?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val screen = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) list.animateScrollToItem(state.messages.size)
    }

    fun send() {
        said = null
        screen.launch {
            val problem = chat.send(draft, staged)
            said = problem
            if (problem == null) {
                draft = ""
                staged = null
            }
        }
    }

    val sheet = rememberClosingSheet()
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet.state,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null,
    ) {
        Box {
            Column(Modifier.fillMaxSize().imePadding().testTag("chat")) {
                Row(Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(R.drawable.ic_close, "Close", { sheet.leave(onClose) })
                    Text(
                        person.label,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    Spacer(Modifier.size(46.dp))
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    state = list,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.hasMore) {
                        item(key = "older") {
                            TextButton(onClick = { screen.launch { chat.older() } }) { Text("Earlier messages") }
                        }
                    }
                    items(state.messages.size, key = { state.messages[it].id }) { index ->
                        val message = state.messages[index]
                        Bubble(message, chat.mine(message), graph)
                    }
                    if (!state.loaded && state.problem == null) {
                        item(key = "loading") { Loading(Modifier.fillMaxWidth().padding(top = 48.dp)) }
                    }
                    if (state.loaded && state.messages.isEmpty() && state.problem == null) {
                        item(key = "hello") {
                            Text(
                                "Say hello, or send ${person.label} a title.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                (said ?: state.problem)?.let {
                    Text(
                        it,
                        Modifier.padding(horizontal = 24.dp).testTag("chat-problem"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                staged?.let { title ->
                    Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Sending ${title.title}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = { staged = null }) { Text("Remove") }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 24.dp, top = 6.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RoundButton(R.drawable.ic_movie, "Send a title", { picking = true })
                    Column(Modifier.weight(1f)) { PaneField("Message", draft, null, KeyboardType.Text) { draft = it } }
                    RoundButton(R.drawable.ic_send, "Send", ::send, solid = true)
                }
            }
        }
    }
    if (picking) {
        TitlePicker(
            graph,
            onPick = {
                staged = it
                picking = false
            },
            onClose = { picking = false },
        )
    }
}

@Composable
private fun Bubble(
    message: Message,
    mine: Boolean,
    graph: AppGraph,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .clip(MaterialTheme.shapes.large)
                .background(if (mine) c.primary else MaterialTheme.lumiere.glass)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val ink = if (mine) c.onPrimary else c.onSurface
            message.body?.let { Text(it, color = ink, style = MaterialTheme.typography.bodyLarge) }
            message.attachment?.let { SentTitle(it, mine, ink, graph) }
        }
    }
}

@Composable
private fun SentTitle(
    title: Attachment,
    mine: Boolean,
    ink: androidx.compose.ui.graphics.Color,
    graph: AppGraph,
) {
    Column(Modifier.testTag("sent-title"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title.title, color = ink, style = MaterialTheme.typography.titleSmall)
        Text(
            listOfNotNull(title.mediaType.label, title.year).joinToString(" · "),
            color = ink.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodySmall,
        )
        if (!mine) {
            val screen = androidx.compose.runtime.rememberCoroutineScope()
            TextButton(onClick = { screen.launch { graph.notice.value = keep(graph, title) } }) { Text("Add to wishlist", color = ink) }
        }
    }
}

// Keeps a title a friend sent on the wishlist, and says how it went.
private suspend fun keep(
    graph: AppGraph,
    title: Attachment,
): Notice =
    when (val result = graph.account.add(title.draft())) {
        is SaveResult.Duplicate -> Notice("You already have ${title.title}, marked ${result.existing.status.label}")
        is SaveResult.Refused -> Notice(result.message)
        else -> Notice("Added ${title.title} to your wishlist")
    }
