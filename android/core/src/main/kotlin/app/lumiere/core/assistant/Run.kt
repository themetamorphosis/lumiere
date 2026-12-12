package app.lumiere.core.assistant

/** A stretch of an answer, in bold or not. */
data class Run(
    val text: String,
    val bold: Boolean,
)

/**
 * An answer's text split at its `**bold**` marks. A mark still open (an answer is drawn while it
 * streams in) is bold from where it began.
 */
fun runsOf(text: String): List<Run> =
    text
        .split("**")
        .mapIndexedNotNull { index, part -> if (part.isEmpty()) null else Run(part, index % 2 == 1) }
