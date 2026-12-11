package app.lumiere.ui.item

import androidx.compose.runtime.saveable.listSaver
import app.lumiere.core.library.ItemForm
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status

/** What the item sheet is open on: the saved title with [id], or a new one aimed at a shelf. */
data class Editing(
    val id: String?,
    val mediaType: MediaType,
    val status: Status,
)

/** Keeps the sheet open across process death; nothing saved means it was closed. */
val EditingSaver =
    listSaver<Editing?, String>(
        save = { editing -> editing?.run { listOf(id.orEmpty(), mediaType.name, status.name) }.orEmpty() },
        restore = { Editing(it[0].ifEmpty { null }, MediaType.valueOf(it[1]), Status.valueOf(it[2])) },
    )

/** Keeps what has been typed; nothing saved means the title was still being read. */
internal val FormSaver =
    listSaver<ItemForm?, Any>(
        save = { form ->
            form
                ?.run { listOf(mediaType.name, status.name, title, year, endYear, running, genres, coverUrl, notes, favorite) }
                .orEmpty()
        },
        restore = {
            ItemForm(
                mediaType = MediaType.valueOf(it[0] as String),
                status = Status.valueOf(it[1] as String),
                title = it[2] as String,
                year = it[3] as String,
                endYear = it[4] as String,
                running = it[5] as Boolean,
                genres = it[6] as String,
                coverUrl = it[7] as String,
                notes = it[8] as String,
                favorite = it[9] as Boolean,
            )
        },
    )
