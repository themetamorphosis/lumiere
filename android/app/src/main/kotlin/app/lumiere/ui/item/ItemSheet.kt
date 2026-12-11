package app.lumiere.ui.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.library.ItemForm
import app.lumiere.core.library.Library
import app.lumiere.core.library.SaveResult
import app.lumiere.core.library.yearTyped
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.rules.Field
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.PrimaryButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * The sheet that adds a title (just its name, kind, year and status) or edits
 * one (every field). Saving runs in [writes], which outlives the screen.
 */
@Composable
fun ItemSheet(
    editing: Editing,
    library: Library,
    writes: CoroutineScope,
    onSaved: (Item) -> Unit,
    onDelete: (String) -> Unit,
    onClose: () -> Unit,
) {
    val id = editing.id
    var form by rememberSaveable(editing, stateSaver = FormSaver) {
        mutableStateOf(if (id == null) ItemForm(editing.mediaType, editing.status) else null)
    }
    var problems by remember(editing) { mutableStateOf(emptyMap<Field, String>()) }
    var refusal by remember(editing) { mutableStateOf<String?>(null) }
    var busy by remember(editing) { mutableStateOf(false) }
    val screen = rememberCoroutineScope()

    // A saved title is read once; after process death the typed form comes back instead.
    LaunchedEffect(editing) {
        if (id != null && form == null) {
            val item = library.item(id)
            if (item == null) onClose() else form = ItemForm.of(item.draft)
        }
    }

    fun save(filled: ItemForm) {
        busy = true
        screen.launch {
            val result = writes.async { if (id == null) library.add(filled.draft()) else library.revise(id, filled) }.await()
            busy = false
            when (result) {
                is SaveResult.Saved -> onSaved(result.item)
                is SaveResult.Invalid -> problems = result.problems
                is SaveResult.Duplicate -> refusal = "You already have this title, marked ${result.existing.status.label}."
                SaveResult.Missing -> onClose()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        // All the way up or gone: no half-open stop.
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier
                .testTag("sheet")
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (id == null) "New title" else "Edit title",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), "Close") }
            }
            form?.let { current ->
                Fields(current, new = id == null, problems) {
                    form = it
                    problems = emptyMap()
                    refusal = null
                }
                refusal?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                PrimaryButton(onClick = { save(current) }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                    Text(if (id == null) "Save title" else "Save changes")
                }
                if (id != null) {
                    TextButton(onClick = { onDelete(id) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                        Text("Delete", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

// The form's fields over what is saved now, so nothing the form does not show is lost.
private suspend fun Library.revise(
    id: String,
    form: ItemForm,
): SaveResult = item(id)?.let { update(id, form.draft(it.draft)) } ?: SaveResult.Missing

@Composable
private fun Fields(
    form: ItemForm,
    new: Boolean,
    problems: Map<Field, String>,
    onChange: (ItemForm) -> Unit,
) {
    val series = form.mediaType != MediaType.MOVIE
    Input("Title", form.title, problem = problems[Field.TITLE]) { onChange(form.copy(title = it)) }
    // A saved title keeps its kind, as on the server.
    if (new) Choice(MediaType.entries, form.mediaType, { it.label }) { onChange(form.copy(mediaType = it)) }
    Choice(Status.entries, form.status, { it.label }) { onChange(form.copy(status = it)) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Input("Year", form.year, Modifier.weight(1f), problems[Field.YEAR], KeyboardType.Number) {
            onChange(form.copy(year = yearTyped(it)))
        }
        if (!new && series && !form.running) {
            Input("End year", form.endYear, Modifier.weight(1f), problems[Field.END_YEAR], KeyboardType.Number) {
                onChange(form.copy(endYear = yearTyped(it)))
            }
        }
    }
    if (new) return
    if (series) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(form.running, role = Role.Switch) { onChange(form.copy(running = it)) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Still running", Modifier.weight(1f))
            Switch(form.running, onCheckedChange = null)
        }
    }
    Input("Genres", form.genres, hint = "Separate with commas") { onChange(form.copy(genres = it)) }
    Input("Cover address", form.coverUrl, keyboard = KeyboardType.Uri) { onChange(form.copy(coverUrl = it)) }
    Input("Notes", form.notes, problem = problems[Field.NOTES], lines = 3) { onChange(form.copy(notes = it)) }
    PillChip("Favourite", form.favorite) { onChange(form.copy(favorite = !form.favorite)) }
}

/** One text field, with what is wrong with it (or a [hint]) underneath. */
@Composable
private fun Input(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    problem: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    hint: String? = null,
    lines: Int = 1,
    onChange: (String) -> Unit,
) {
    val below = problem ?: hint
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        isError = problem != null,
        supportingText = below?.let { { Text(it) } },
        singleLine = lines == 1,
        minLines = lines,
        shape = MaterialTheme.shapes.small,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = keyboard,
                capitalization =
                    if (keyboard == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
            ),
    )
}

@Composable
private fun <T> Choice(
    options: List<T>,
    chosen: T,
    label: (T) -> String,
    onChoose: (T) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == chosen,
                onClick = { onChoose(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(label(option)) }
        }
    }
}
