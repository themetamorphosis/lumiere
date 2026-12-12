package app.lumiere.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.Notice
import app.lumiere.R
import app.lumiere.core.assistant.ToolCard
import app.lumiere.core.assistant.Turn
import app.lumiere.core.assistant.runsOf
import app.lumiere.core.library.SaveResult
import app.lumiere.core.media.CatalogueTitle
import app.lumiere.core.media.draft
import app.lumiere.core.model.Status
import app.lumiere.ui.account.PaneField
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.GlassButton
import app.lumiere.ui.common.LocalBarSpace
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PageTitle
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.Scene
import app.lumiere.ui.theme.lumiere
import kotlinx.coroutines.launch

private val SUGGESTIONS = listOf("Recommend something from my library", "What's that movie about dreams?")

/** The assistant: ask about a title or what to watch next, and add what it finds. It runs on the server, so it needs an account. */
@Composable
fun AssistantPage(
    graph: AppGraph,
    online: () -> Boolean,
    onBack: (() -> Unit)?,
) {
    val state by graph.assistant.state.collectAsStateWithLifecycle()
    var draft by rememberSaveable { mutableStateOf("") }
    var said by remember { mutableStateOf<String?>(null) }
    val screen = rememberCoroutineScope()
    val isOnline = online()
    LaunchedEffect(isOnline) {
        if (isOnline) graph.assistant.check()
    }
    // What it added is on the server: read the library again to see it.
    val added = state.turns.sumOf { turn -> turn.cards.count { it is ToolCard.Added && it.error == null } }
    LaunchedEffect(added) {
        if (added > 0) graph.account.sync()
    }
    val list = rememberLazyListState()
    LaunchedEffect(
        state.turns.size,
        state.turns
            .lastOrNull()
            ?.text
            ?.length,
    ) {
        if (state.turns.isNotEmpty()) list.animateScrollToItem(state.turns.size)
    }

    fun ask(question: String) {
        said = null
        draft = ""
        screen.launch {
            val problem = graph.assistant.ask(question)
            if (problem != null) {
                said = problem
                draft = question
            }
        }
    }

    Scene(null, Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding().testTag("assistant")) {
            PageTitle(
                "Assistant",
                onBack,
                Modifier.padding(start = 24.dp, end = 24.dp, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 14.dp),
            ) {
                if (state.turns.isNotEmpty()) TextButton(onClick = { graph.assistant.clear() }) { Text("New chat") }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = list,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!isOnline) item(key = "offline") { OfflineBanner(line = "Questions need a connection.") }
                if (state.enabled == false) {
                    item(key = "off") {
                        EmptyState(
                            R.drawable.ic_auto_awesome,
                            "The assistant isn't set up",
                            "This server has no AI key yet. Ask whoever runs it.",
                        )
                    }
                } else if (state.turns.isEmpty()) {
                    item(key = "hello") {
                        EmptyState(
                            R.drawable.ic_auto_awesome,
                            "Ask about a title, or what to watch next",
                            "It can search for titles, read your library to suggest more, and add what you pick.",
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SUGGESTIONS.forEach { PillChip(it, false) { ask(it) } }
                            }
                        }
                    }
                }
                items(state.turns.size, key = { it }) { index ->
                    val turn = state.turns[index]
                    val writing = state.busy && index == state.turns.lastIndex
                    if (turn.mine || turn.text.isNotEmpty() || turn.cards.isNotEmpty() || writing) TurnView(turn, writing, graph)
                }
                state.failure?.let {
                    item(key = "failure") {
                        Row(Modifier.fillMaxWidth().testTag("assistant-failure"), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                it,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(onClick = { screen.launch { graph.assistant.retry() } }) { Text("Retry") }
                        }
                    }
                }
            }
            said?.let {
                Text(
                    it,
                    Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (state.enabled != false) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 24.dp, top = 6.dp, bottom = 12.dp + LocalBarSpace.current),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) { PaneField("Message", draft, null, KeyboardType.Text) { draft = it } }
                    GlassButton(R.drawable.ic_send, "Send", { ask(draft) }, solid = true)
                }
            }
        }
    }
}

@Composable
private fun TurnView(
    turn: Turn,
    writing: Boolean,
    graph: AppGraph,
) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = if (turn.mine) Alignment.End else Alignment.Start,
    ) {
        turn.cards.forEach { CardView(it, graph) }
        if (turn.mine || turn.text.isNotEmpty()) {
            Column(
                Modifier
                    .widthIn(max = 320.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(if (turn.mine) c.primary else MaterialTheme.lumiere.glass)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    emphasised(turn.text),
                    color = if (turn.mine) c.onPrimary else c.onSurface,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        if (writing && turn.text.isEmpty()) CircularProgressIndicator(Modifier.padding(start = 8.dp), strokeWidth = 2.dp)
    }
}

private fun emphasised(text: String): AnnotatedString =
    buildAnnotatedString {
        runsOf(text).forEach { if (it.bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(it.text) } else append(it.text) }
    }

@Composable
private fun CardView(
    card: ToolCard,
    graph: AppGraph,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().testTag("tool-card"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        when (card) {
            is ToolCard.Search -> {
                card.titles.forEach { FoundTitle(it, graph) }
            }

            is ToolCard.Library -> {
                if (card.error ==
                    null
                ) {
                    Text("Read your library · ${card.titles} titles", style = MaterialTheme.typography.labelLarge, color = muted)
                }
            }

            is ToolCard.Added -> {
                val line = if (card.error == null) "Added ${card.title} to your library" else "Could not add ${card.title}: ${card.error}"
                Text(line, style = MaterialTheme.typography.labelLarge, color = muted)
            }

            is ToolCard.Other -> {}
        }
        // What a tool said went wrong (an add says it above).
        if (card !is ToolCard.Added) card.error?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = muted) }
    }
}

@Composable
private fun FoundTitle(
    title: CatalogueTitle,
    graph: AppGraph,
) {
    val screen = rememberCoroutineScope()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.lumiere.glass)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title.title, style = MaterialTheme.typography.titleSmall)
            Text(
                listOfNotNull(title.mediaType.label, title.year).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = { screen.launch { graph.notice.value = keep(graph, title) } },
            Modifier.semantics { contentDescription = "Add ${title.title}" },
        ) { Text("Add") }
    }
}

// Keeps a title the assistant found on the wishlist, and says how it went.
private suspend fun keep(
    graph: AppGraph,
    title: CatalogueTitle,
): Notice =
    when (val result = graph.account.add(title.draft(Status.WISHLIST))) {
        is SaveResult.Duplicate -> Notice("You already have ${title.title}, marked ${result.existing.status.label}")
        is SaveResult.Refused -> Notice(result.message)
        else -> Notice("Added ${title.title} to your wishlist")
    }
