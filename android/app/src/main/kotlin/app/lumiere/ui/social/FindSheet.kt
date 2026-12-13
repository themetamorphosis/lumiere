package app.lumiere.ui.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.AppGraph
import app.lumiere.Notice
import app.lumiere.R
import app.lumiere.core.api.ApiResult
import app.lumiere.core.social.Found
import app.lumiere.core.social.Person
import app.lumiere.core.social.PersonAction
import app.lumiere.core.social.actions
import app.lumiere.core.social.searchTerm
import app.lumiere.ui.account.PaneField
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.Panel
import app.lumiere.ui.data.DataSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Long enough that a handle being typed is asked about once.
private const val PAUSE_MS = 300L

/** Looking people up by handle, and doing what their relationship to you allows. [onMessage] opens a chat. */
@Composable
fun FindSheet(
    graph: AppGraph,
    server: String,
    onMessage: (Person) -> Unit,
    onClose: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    // Bumped after an action, so the results are asked for again.
    var again by remember { mutableStateOf(0) }
    val screen = androidx.compose.runtime.rememberCoroutineScope()
    val answer by produceState<ApiResult<List<Found>>?>(null, typed, again) {
        if (searchTerm(typed) == null) {
            value = null
            return@produceState
        }
        delay(PAUSE_MS)
        value = graph.social.search(typed)
    }

    fun act(
        person: Person,
        action: PersonAction,
    ) {
        if (action == PersonAction.Message) return onMessage(person)
        screen.launch {
            graph.social.act(person, action)?.let { graph.notice.value = Notice(it) }
            again++
        }
    }

    DataSheet("Find people", "find", onClose) {
        item(key = "search") {
            Panel { PaneField("Handle, like @ada", typed, null, KeyboardType.Ascii) { typed = it } }
        }
        when (val found = answer) {
            null -> {
                if (searchTerm(typed) != null) {
                    item(key = "loading") { Loading(Modifier.fillMaxWidth().padding(top = 48.dp)) }
                }
                item(key = "hint") {
                    Text(
                        "Friends are found by handle. Type at least two letters.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            is ApiResult.Ok -> {
                if (found.value.isEmpty()) {
                    item(key = "none") { EmptyState(R.drawable.ic_search, "No one found", "Check the handle and try again.") }
                } else {
                    items(found.value.size, key = { found.value[it].person.id }) { index ->
                        val result = found.value[index]
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            PersonAvatar(result.person, server)
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(result.person.label, style = MaterialTheme.typography.titleSmall)
                                result.person.sub()?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                                result.relationship.actions.forEach { action ->
                                    TextButton(onClick = { act(result.person, action) }) { Text(action.label) }
                                }
                            }
                        }
                    }
                }
            }

            is ApiResult.Problem -> {
                item(key = "problem") {
                    Text(found.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** What each action's button says. */
val PersonAction.label: String
    get() =
        when (this) {
            PersonAction.Add -> "Add"
            PersonAction.Message -> "Message"
            PersonAction.Remove -> "Remove"
            PersonAction.Accept -> "Accept"
            PersonAction.Decline -> "Decline"
            PersonAction.Cancel -> "Cancel request"
        }
