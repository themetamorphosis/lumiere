package app.lumiere.core.model

/** Everything about a title that a person (or an import) supplies. The fields are the web's. */
data class ItemDraft(
    val title: String,
    val mediaType: MediaType,
    val status: Status,
    val favorite: Boolean = false,
    val genres: List<String> = emptyList(),
    val notes: String? = null,
    val description: String? = null,
    val year: Int? = null,
    val endYear: Int? = null,
    val running: Boolean = false,
    /** The TMDB id of a catalogue title; null for one typed by hand. */
    val tmdbId: Long? = null,
    /** Total minutes. */
    val runtime: Int? = null,
    val coverUrl: String? = null,
)

/** A saved title. [createdAt] and [updatedAt] are epoch milliseconds. */
data class Item(
    val id: String,
    val draft: ItemDraft,
    /** Some of its details are still to be fetched. */
    val needsEnrich: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    /** The names of the pictures saved on the phone, once they are. */
    val poster: String? = null,
    val backdrop: String? = null,
) {
    val title: String get() = draft.title
    val mediaType: MediaType get() = draft.mediaType
    val status: Status get() = draft.status
    val favorite: Boolean get() = draft.favorite
    val year: Int? get() = draft.year
}
