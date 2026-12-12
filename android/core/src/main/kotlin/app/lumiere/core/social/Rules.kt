package app.lumiere.core.social

import app.lumiere.core.library.Library
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status

/** What you can do with a person, given how they stand to you. */
enum class PersonAction {
    Add,
    Message,
    Remove,
    Accept,
    Decline,
    Cancel,
}

val Relationship.actions: List<PersonAction>
    get() =
        when (this) {
            Relationship.None -> listOf(PersonAction.Add)
            Relationship.Friends -> listOf(PersonAction.Message, PersonAction.Remove)
            Relationship.Incoming -> listOf(PersonAction.Accept, PersonAction.Decline)
            Relationship.Outgoing -> listOf(PersonAction.Cancel)
            Relationship.Self -> emptyList()
        }

private const val SEARCH_MIN = 2
private const val SEARCH_MAX = 31

/** What to ask the server for when [typed] is searched: lower case, no @; null while it is too short or too long. */
fun searchTerm(typed: String): String? =
    typed
        .trim()
        .trimStart('@')
        .lowercase()
        .takeIf { it.length in SEARCH_MIN..SEARCH_MAX }

/** A sent title, as a wishlist entry to keep with one tap. */
fun Attachment.draft(): ItemDraft = ItemDraft(title, mediaType, Status.WISHLIST, year = year, coverUrl = coverUrl)

fun Item.attachment(): Attachment = Attachment(title, mediaType, year, draft.coverUrl)

fun Message.isFrom(person: String): Boolean = from == person

/** One line for a chat row: the text, else the title that was sent. */
fun Message.preview(): String = body ?: attachment?.let { "Sent ${it.title}" }.orEmpty()

/** Titles in your whole library whose name contains [text], newest change first: what a chat can send. */
suspend fun Library.picks(
    text: String,
    limit: Int,
): List<Item> =
    MediaType.entries
        .flatMap { type -> Status.entries.flatMap { status -> shelf(LibraryQuery(type, status, text.trim()), limit).items } }
        .sortedByDescending { it.updatedAt }
        .take(limit)
