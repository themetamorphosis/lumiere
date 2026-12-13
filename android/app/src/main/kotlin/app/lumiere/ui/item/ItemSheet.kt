package app.lumiere.ui.item

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.library.ItemForm
import app.lumiere.core.library.Library
import app.lumiere.core.library.SaveResult
import app.lumiere.core.library.yearTyped
import app.lumiere.core.media.Catalogue
import app.lumiere.core.media.draft
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.rules.Field
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.GlassButton
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.Scene
import app.lumiere.ui.common.Segments
import app.lumiere.ui.common.rememberClosingSheet
import app.lumiere.ui.common.rememberPicture
import app.lumiere.ui.theme.lumiere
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
    catalogue: Catalogue,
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

    var poster by remember(editing) { mutableStateOf<String?>(null) }

    // A saved title is read once; after process death the typed form comes back instead.
    LaunchedEffect(editing) {
        if (id != null) {
            val item = library.item(id)
            poster = item?.poster
            if (form == null) {
                if (item == null) onClose() else form = ItemForm.of(item.draft)
            }
        }
    }

    val sheet = rememberClosingSheet()

    fun save(write: suspend () -> SaveResult) {
        busy = true
        screen.launch {
            val result = writes.async { write() }.await()
            busy = false
            when (result) {
                is SaveResult.Saved -> sheet.leave { onSaved(result.item) }
                is SaveResult.Invalid -> problems = result.problems
                is SaveResult.Duplicate -> refusal = "You already have this title, marked ${result.existing.status.label}."
                SaveResult.Missing -> sheet.leave(onClose)
                is SaveResult.Refused -> refusal = result.message
            }
        }
    }

    // The scenery takes the title's colour as it was when the sheet opened, not as it is typed.
    val art = remember(editing, form != null) { form?.title.orEmpty() }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet.state,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null,
    ) {
        Scene(art.ifBlank { null }) {
            Column(
                Modifier
                    .fillMaxSize()
                    .testTag("sheet")
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassButton(R.drawable.ic_close, "Close", { sheet.leave(onClose) })
                    Text(
                        if (id == null) "New title" else "Edit title",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    val current = form
                    if (id != null && current != null) {
                        GlassButton(
                            if (current.favorite) R.drawable.ic_favorite_fill else R.drawable.ic_favorite,
                            "Favourite",
                            { form = current.copy(favorite = !current.favorite) },
                            modifier = Modifier.semantics { selected = current.favorite },
                            solid = current.favorite,
                        )
                    } else {
                        // Keeps the heading in the middle.
                        Spacer(Modifier.size(46.dp))
                    }
                }
                form?.let { current ->
                    if (id != null) {
                        Artwork(
                            art,
                            rememberPicture(poster),
                            Modifier.align(Alignment.CenterHorizontally).size(112.dp, 162.dp).clip(MaterialTheme.shapes.medium),
                        )
                    }
                    Fields(
                        current,
                        new = id == null,
                        problems,
                        suggestions = {
                            if (id == null) {
                                Suggestions(catalogue, current.mediaType, current.title) { picked ->
                                    save { library.add(picked.draft(current.status)) }
                                }
                            }
                        },
                    ) {
                        form = it
                        problems = emptyMap()
                        refusal = null
                    }
                    refusal?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    if (id == null) {
                        PrimaryButton(
                            onClick = { save { library.add(current.draft()) } },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                        ) {
                            Text("Save title")
                        }
                    } else {
                        SaveOrDelete(
                            enabled = !busy,
                            onDelete = { sheet.leave { onDelete(id) } },
                            onSave = { save { library.revise(id, current) } },
                        )
                    }
                }
            }
        }
    }
}

/** One pill, two parts: delete, quietly tucked at the start, and save across the rest. */
@Composable
private fun SaveOrDelete(
    enabled: Boolean,
    onDelete: () -> Unit,
    onSave: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .background(c.primary, CircleShape)
            .padding(5.dp),
    ) {
        Button(
            onClick = onDelete,
            modifier = Modifier.height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = c.onPrimary, contentColor = c.primary),
        ) {
            Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(18.dp))
            Text("Delete", Modifier.padding(start = 6.dp))
        }
        Button(onClick = onSave, modifier = Modifier.weight(1f).height(50.dp), enabled = enabled) { Text("Save changes") }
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
    suggestions: @Composable () -> Unit,
    onChange: (ItemForm) -> Unit,
) {
    val series = form.mediaType != MediaType.MOVIE
    Panel {
        Input("Title", form.title, problem = problems[Field.TITLE], style = MaterialTheme.typography.titleLarge) {
            onChange(form.copy(title = it))
        }
    }
    suggestions()
    // A saved title keeps its kind, as on the server.
    if (new) Segments(MediaType.entries, form.mediaType, { it.label }, { onChange(form.copy(mediaType = it)) })
    Segments(Status.entries, form.status, { it.label }, { onChange(form.copy(status = it)) })
    Panel {
        Input("Year", form.year, problem = problems[Field.YEAR], keyboard = KeyboardType.Number) {
            onChange(form.copy(year = yearTyped(it)))
        }
        if (new) return@Panel
        if (series) {
            Divider()
            if (!form.running) {
                Input("End year", form.endYear, problem = problems[Field.END_YEAR], keyboard = KeyboardType.Number) {
                    onChange(form.copy(endYear = yearTyped(it)))
                }
                Divider()
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(form.running, role = Role.Switch) { onChange(form.copy(running = it)) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Still running",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Switch(form.running, onCheckedChange = null)
            }
        }
        Divider()
        Input("Genres", form.genres, hint = "Separate with commas") { onChange(form.copy(genres = it)) }
        Divider()
        Input("Cover address", form.coverUrl, hint = "Paste a link", keyboard = KeyboardType.Uri) {
            onChange(form.copy(coverUrl = it))
        }
    }
    if (new) return
    Panel {
        Input("Notes", form.notes, problem = problems[Field.NOTES], lines = 3) { onChange(form.copy(notes = it)) }
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.lumiere.glassLine)

/**
 * A row in a pane: the field's name, small, over what is typed, with no box of
 * its own. Underneath, what is wrong with it.
 */
@Composable
@NonRestartableComposable // A thin wrapper: it reads no state, so it only ever recomposes with its caller.
private fun Input(
    label: String,
    value: String,
    problem: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    hint: String? = null,
    lines: Int = 1,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    onChange: (String) -> Unit,
) {
    val clear = Color.Transparent
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        isError = problem != null,
        supportingText = problem?.let { { Text(it) } },
        singleLine = lines == 1,
        minLines = lines,
        textStyle = style.copy(fontWeight = FontWeight.SemiBold),
        keyboardOptions =
            KeyboardOptions(
                keyboardType = keyboard,
                capitalization =
                    if (keyboard == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
            ),
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = clear,
                unfocusedContainerColor = clear,
                errorContainerColor = clear,
                focusedIndicatorColor = clear,
                unfocusedIndicatorColor = clear,
                errorIndicatorColor = clear,
            ),
    )
}
