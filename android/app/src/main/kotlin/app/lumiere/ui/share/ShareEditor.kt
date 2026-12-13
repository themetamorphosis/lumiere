package app.lumiere.ui.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.AppGraph
import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.OFFLINE
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.share.ShareDraft
import app.lumiere.core.share.ShareField
import app.lumiere.core.share.ShareFilter
import app.lumiere.core.share.ShareLink
import app.lumiere.core.share.createShareLink
import app.lumiere.core.share.shareFieldsOf
import app.lumiere.core.share.shareProblems
import app.lumiere.core.share.updateShareLink
import app.lumiere.ui.account.PaneField
import app.lumiere.ui.account.Said
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.SectionTitle
import app.lumiere.ui.common.rememberClosingSheet
import app.lumiere.ui.data.DataSheet
import kotlinx.coroutines.launch

/** What is typed into the editor: a new link when [id] is null. */
data class ShareEdit(
    val id: String? = null,
    val slug: String = "",
    val label: String = "",
    val filter: ShareFilter = ShareFilter(),
) {
    companion object {
        fun of(link: ShareLink) = ShareEdit(link.id, link.slug, link.label.orEmpty(), link.filter)
    }
}

/** Keeps an open editor, and what is typed in it, through the screen turning and the process dying. */
val EditSaver: Saver<ShareEdit?, Any> =
    listSaver(
        save = { edit ->
            if (edit == null) {
                // A list saver drops an empty list, so "no editor" is a list of its own.
                listOf("closed")
            } else {
                listOf(
                    edit.id.orEmpty(),
                    edit.slug,
                    edit.label,
                    edit.filter.statuses.joinToString(",") { it.wire },
                    edit.filter.mediaTypes.joinToString(",") { it.wire },
                    edit.filter.favoritesOnly.toString(),
                )
            }
        },
        restore = { saved ->
            if (saved.size == 1) {
                null
            } else {
                ShareEdit(
                    saved[0].ifEmpty { null },
                    saved[1],
                    saved[2],
                    ShareFilter(
                        saved[3].split(',').mapNotNull(Status::fromWire).toSet(),
                        saved[4].split(',').mapNotNull(MediaType::fromWire).toSet(),
                        saved[5].toBoolean(),
                    ),
                )
            }
        },
    )

/**
 * Making a link, or changing [edit]. [onSaved] runs once the server has it; a taken handle
 * and the other refusals are said here, and nothing is sent while the phone is offline.
 */
@Composable
internal fun ShareEditor(
    graph: AppGraph,
    edit: ShareEdit,
    online: Boolean,
    onChange: (ShareEdit) -> Unit,
    onClose: () -> Unit,
    onSaved: () -> Unit,
) {
    var problems by remember { mutableStateOf(emptyMap<ShareField, String>()) }
    var said by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val screen = rememberCoroutineScope()

    val sheet = rememberClosingSheet()

    fun save() {
        problems = shareProblems(edit.slug, edit.label)
        said = null
        if (problems.isNotEmpty()) return
        if (!online) {
            said = OFFLINE
            return
        }
        busy = true
        val draft = ShareDraft(edit.slug, edit.label, edit.filter)
        screen.launch {
            val answer = if (edit.id == null) graph.api.createShareLink(draft) else graph.api.updateShareLink(edit.id, draft)
            busy = false
            when {
                answer is ApiResult.Ok -> sheet.leave(onSaved)
                answer is ApiResult.Failure && answer.status == 409 -> problems = mapOf(ShareField.SLUG to answer.message)
                answer is ApiResult.Failure && answer.fields.isNotEmpty() -> problems = shareFieldsOf(answer.fields)
                else -> said = (answer as ApiResult.Problem).message
            }
        }
    }

    fun <T> toggle(
        set: Set<T>,
        one: T,
    ): Set<T> = if (one in set) set - one else set + one

    val filter = edit.filter
    DataSheet(if (edit.id == null) "New link" else "Edit link", "share-editor", onClose, sheet) {
        item(key = "fields") {
            Panel {
                PaneField("Handle", edit.slug, problems[ShareField.SLUG], KeyboardType.Ascii) { onChange(edit.copy(slug = it)) }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                PaneField("Label", edit.label, problems[ShareField.LABEL], KeyboardType.Text) { onChange(edit.copy(label = it)) }
            }
        }
        item(key = "filters") {
            SectionTitle("What to show")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Status.entries.forEach {
                    PillChip(
                        it.label,
                        it in filter.statuses,
                    ) { onChange(edit.copy(filter = filter.copy(statuses = toggle(filter.statuses, it)))) }
                }
                MediaType.entries.forEach {
                    PillChip(it.label, it in filter.mediaTypes) {
                        onChange(edit.copy(filter = filter.copy(mediaTypes = toggle(filter.mediaTypes, it))))
                    }
                }
                PillChip(
                    "Favourites only",
                    filter.favoritesOnly,
                ) { onChange(edit.copy(filter = filter.copy(favoritesOnly = !filter.favoritesOnly))) }
            }
        }
        item(key = "line") { Said("Shows: ${filter.describe()}. Nothing chosen on a row means all of it. Notes are never shown.") }
        said?.let { item(key = "said") { Said(it) } }
        item(key = "go") {
            PrimaryButton(::save, Modifier.fillMaxWidth().testTag("submit"), enabled = !busy) {
                Text(if (edit.id == null) "Create link" else "Save")
            }
        }
    }
}
