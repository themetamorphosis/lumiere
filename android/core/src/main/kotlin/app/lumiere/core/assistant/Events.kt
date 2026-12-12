package app.lumiere.core.assistant

import app.lumiere.core.media.CatalogueTitle
import app.lumiere.core.media.double
import app.lumiere.core.media.field
import app.lumiere.core.media.int
import app.lumiere.core.media.list
import app.lumiere.core.media.long
import app.lumiere.core.media.text
import app.lumiere.core.model.MediaType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the server's `POST /ai/chat` streams, one per `data:` line. */
sealed interface AssistantEvent {
    /** A piece of the answer. */
    data class Text(
        val text: String,
    ) : AssistantEvent

    /** A tool the assistant ran for you, with what it found. */
    data class ToolRan(
        val id: String,
        val card: ToolCard,
    ) : AssistantEvent

    /** The answer could not be finished. The last event. */
    data class Failed(
        val message: String,
    ) : AssistantEvent

    /** The answer is complete. The last event. */
    data object Done : AssistantEvent
}

/** What a tool did, for a card under the answer. [error] is what the tool said went wrong, if anything. */
sealed interface ToolCard {
    val error: String?

    /** `searchMedia`: titles to add. */
    data class Search(
        val titles: List<CatalogueTitle>,
        override val error: String?,
    ) : ToolCard

    /** `getUserLibrary`: how many of your titles it read. */
    data class Library(
        val titles: Int,
        override val error: String?,
    ) : ToolCard

    /** `addToLibrary`: the title it added (or tried to). */
    data class Added(
        val title: String,
        override val error: String?,
    ) : ToolCard

    /** A tool this app does not know yet. */
    data class Other(
        val name: String,
        override val error: String?,
    ) : ToolCard
}

/** The line a card shows under the answer; null when the tool has nothing to say (a search shows its titles instead). */
fun ToolCard.line(): String? =
    when (this) {
        is ToolCard.Library -> error ?: "Read your library · $titles ${if (titles == 1) "title" else "titles"}"
        is ToolCard.Added -> if (error == null) "Added $title to your library" else "Could not add $title: $error"
        else -> error
    }

/** One `data:` line as an event; null for anything that is not one this app knows. */
fun assistantEvent(data: String): AssistantEvent? {
    val json = runCatching { Json.parseToJsonElement(data) }.getOrNull() as? JsonObject ?: return null
    return when (json.text("type")) {
        "text" -> {
            json.text("text")?.let { AssistantEvent.Text(it) }
        }

        "tool" -> {
            AssistantEvent.ToolRan(
                json.text("id").orEmpty(),
                cardOf(json.text("name").orEmpty(), json.field("arguments"), json.field("result")),
            )
        }

        "error" -> {
            AssistantEvent.Failed(json.text("message") ?: "Something went wrong. Please try again.")
        }

        "done" -> {
            AssistantEvent.Done
        }

        else -> {
            null
        }
    }
}

private fun cardOf(
    name: String,
    arguments: JsonElement?,
    result: JsonElement?,
): ToolCard {
    val error = result?.text("error")
    return when (name) {
        "searchMedia" -> ToolCard.Search(result?.list("results").orEmpty().mapNotNull(::titleOf), error)
        "getUserLibrary" -> ToolCard.Library(result?.list("library").orEmpty().size, error)
        "addToLibrary" -> ToolCard.Added(arguments?.text("title") ?: result?.field("item")?.text("title").orEmpty(), error)
        else -> ToolCard.Other(name, error)
    }
}

private fun titleOf(json: JsonElement): CatalogueTitle? {
    val title = json.text("title") ?: return null
    return CatalogueTitle(
        tmdbId = json.long("tmdbId"),
        title = title,
        mediaType = json.text("mediaType")?.let(MediaType::fromWire) ?: MediaType.MOVIE,
        year = json.int("year"),
        posterUrl = json.text("posterUrl"),
        backdropUrl = json.text("backdropUrl"),
        overview = json.text("overview"),
        genres = json.list("genres").map { it.jsonPrimitive.content },
        rating = json.double("voteAverage"),
    )
}
