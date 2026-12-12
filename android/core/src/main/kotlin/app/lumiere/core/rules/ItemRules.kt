package app.lumiere.core.rules

import app.lumiere.core.model.ItemDraft
import java.text.Normalizer

/** A field that can be refused. */
enum class Field { TITLE, YEAR, END_YEAR, NOTES, DESCRIPTION }

// The server's limits (services/api/internal/handlers/watchlist.go).
const val TITLE_MAX = 500
const val NOTES_MAX = 1000
const val DESCRIPTION_MAX = 2000

private val YEARS = 1000..9999
private val ACCENTS = Regex("\\p{Mn}+")

/** The draft as it will be saved: trimmed, blanks as nothing, genres tidied, no end year while running. */
fun ItemDraft.cleaned(): ItemDraft =
    copy(
        title = title.trim(),
        genres = tidy(genres),
        notes = notes.orNothing(),
        description = description.orNothing(),
        coverUrl = coverUrl.orNothing(),
        endYear = endYear.takeUnless { running },
    )

/** What is wrong with this (cleaned) draft, by field; empty when it can be saved. */
fun ItemDraft.problems(): Map<Field, String> =
    buildMap {
        if (title.isEmpty()) put(Field.TITLE, "Add a title")
        if (title.characters() > TITLE_MAX) put(Field.TITLE, "Keep the title to $TITLE_MAX characters")
        if (notes.orEmpty().characters() > NOTES_MAX) put(Field.NOTES, "Keep notes to $NOTES_MAX characters")
        if (description.orEmpty().characters() > DESCRIPTION_MAX) {
            put(Field.DESCRIPTION, "Keep the description to $DESCRIPTION_MAX characters")
        }
        if (year.isNoYear()) put(Field.YEAR, "Use a four-digit year")
        if (endYear.isNoYear()) put(Field.END_YEAR, "Use a four-digit year")
    }

/** The server's rule: details are still wanted while any of these is blank. */
fun ItemDraft.metadataMissing(): Boolean = coverUrl.isNullOrEmpty() || genres.isEmpty() || runtime == null || description.isNullOrEmpty()

/** Genres as typed: separated by commas. */
fun parseGenres(typed: String): List<String> = tidy(typed.split(","))

/** [text] without case or accents, so "amelie" finds "Amélie". */
fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()

private fun tidy(genres: List<String>) = genres.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

private fun String?.orNothing(): String? = orEmpty().trim().ifEmpty { null }

private fun Int?.isNoYear() = this != null && this !in YEARS

// Code points, as the server counts runes.
private fun String.characters() = codePointCount(0, length)
