package app.lumiere.core.library

import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.rules.parseGenres

/** A title as it is being typed: the editor's fields, each as its text. */
data class ItemForm(
    val mediaType: MediaType,
    val status: Status,
    val title: String = "",
    val year: String = "",
    val endYear: String = "",
    val running: Boolean = false,
    /** Separated by commas. */
    val genres: String = "",
    val coverUrl: String = "",
    val notes: String = "",
    val favorite: Boolean = false,
) {
    /** The draft this makes, keeping from [saved] whatever the form has no field for. */
    fun draft(saved: ItemDraft = ItemDraft(title, mediaType, status)): ItemDraft =
        saved.copy(
            title = title,
            mediaType = mediaType,
            status = status,
            favorite = favorite,
            genres = parseGenres(genres),
            notes = notes.ifEmpty { null },
            year = year.toIntOrNull(),
            endYear = endYear.toIntOrNull(),
            running = running,
            coverUrl = coverUrl.ifEmpty { null },
        )

    companion object {
        fun of(draft: ItemDraft): ItemForm =
            ItemForm(
                mediaType = draft.mediaType,
                status = draft.status,
                title = draft.title,
                year = draft.year?.toString().orEmpty(),
                endYear = draft.endYear?.toString().orEmpty(),
                running = draft.running,
                genres = draft.genres.joinToString(", "),
                coverUrl = draft.coverUrl.orEmpty(),
                notes = draft.notes.orEmpty(),
                favorite = draft.favorite,
            )
    }
}

/** What a year field takes of what is typed: up to four digits. */
fun yearTyped(text: String): String = text.filter { it in '0'..'9' }.take(4)
