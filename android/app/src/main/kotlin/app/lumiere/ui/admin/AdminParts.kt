package app.lumiere.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.core.admin.ListState
import app.lumiere.core.admin.Paged
import app.lumiere.core.admin.next
import app.lumiere.core.admin.reload
import app.lumiere.core.api.ApiResult
import app.lumiere.ui.account.PaneField
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PillChip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A paged list that reads again whenever its [keys] change, and reads further on request. */
internal class Listing<T>(
    val state: MutableState<ListState<T>>,
    private val scope: CoroutineScope,
    private val fetch: State<suspend (Int) -> ApiResult<Paged<T>>>,
) {
    fun reload() {
        scope.launch { state.value = state.value.reload { fetch.value(it) } }
    }

    fun more() {
        scope.launch { state.value = state.value.next { fetch.value(it) } }
    }
}

@Composable
internal fun <T> rememberListing(
    vararg keys: Any?,
    fetch: suspend (Int) -> ApiResult<Paged<T>>,
): Listing<T> {
    val state = remember { mutableStateOf(ListState<T>()) }
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(fetch)
    LaunchedEffect(*keys) { state.value = state.value.reload { latest.value(it) } }
    return remember { Listing(state, scope, latest) }
}

/** A search box in a pane. */
@Composable
internal fun SearchBox(
    label: String,
    value: String,
    onChange: (String) -> Unit,
) {
    Panel { PaneField(label, value, null, KeyboardType.Text, onChange) }
}

/** One choice of [options] (null among them is "no filter"), as pills. */
@Composable
internal fun <T> Choice(
    options: List<T>,
    chosen: T,
    label: (T) -> String,
    onChoose: (T) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        options.forEach { PillChip(label(it), it == chosen) { onChoose(it) } }
    }
}

/** A question with its consequence, answered by [confirm] (kept off until [ready]) or by cancelling. */
@Composable
internal fun Asking(
    question: String,
    effect: String,
    confirm: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    danger: Boolean = false,
    ready: Boolean = true,
    extra: @Composable () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(question) },
        text = {
            Column(Modifier.testTag("asking"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(effect)
                extra()
            }
        },
        confirmButton = {
            TextButton(onConfirm, Modifier.testTag("confirm"), enabled = ready) {
                Text(confirm, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        },
        dismissButton = { TextButton(onCancel, Modifier.testTag("cancel")) { Text("Cancel") } },
    )
}

/** A line of small print under a heading. */
@Composable
internal fun Fine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}
