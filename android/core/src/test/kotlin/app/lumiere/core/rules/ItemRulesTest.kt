package app.lumiere.core.rules

import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemRulesTest {
    private val draft = ItemDraft("Dune", MediaType.MOVIE, Status.WATCHED)

    @Test
    fun aPlainTitleCanBeSaved() {
        assertEquals(emptyMap<Field, String>(), draft.problems())
    }

    @Test
    fun theTitleHasOneToFiveHundredCharacters() {
        assertEquals("Add a title", draft.copy(title = "").problems()[Field.TITLE])
        assertNull(draft.copy(title = "a".repeat(500)).problems()[Field.TITLE])
        assertEquals("Keep the title to 500 characters", draft.copy(title = "a".repeat(501)).problems()[Field.TITLE])
        // Counted as the server counts them: an emoji is one character, not two.
        assertNull(draft.copy(title = "🎬".repeat(500)).problems()[Field.TITLE])
    }

    @Test
    fun notesAndDescriptionHaveTheServersLimits() {
        assertNull(draft.copy(notes = "n".repeat(1000), description = "d".repeat(2000)).problems()[Field.NOTES])
        val long = draft.copy(notes = "n".repeat(1001), description = "d".repeat(2001)).problems()
        assertEquals("Keep notes to 1000 characters", long[Field.NOTES])
        assertEquals("Keep the description to 2000 characters", long[Field.DESCRIPTION])
    }

    @Test
    fun yearsHaveFourDigits() {
        assertEquals(emptyMap<Field, String>(), draft.copy(year = 1000, endYear = 9999).problems())
        val bad = draft.copy(year = 999, endYear = 10000).problems()
        assertEquals("Use a four-digit year", bad[Field.YEAR])
        assertEquals("Use a four-digit year", bad[Field.END_YEAR])
    }

    @Test
    fun cleaningTrimsAndTurnsBlanksIntoNothing() {
        val messy =
            draft.copy(
                title = "  Dune  ",
                notes = "   ",
                description = " Sand. ",
                coverUrl = "",
                genres = listOf(" Sci-Fi ", "", "Drama", "Sci-Fi"),
            )
        val clean = messy.cleaned()
        assertEquals("Dune", clean.title)
        assertNull(clean.notes)
        assertEquals("Sand.", clean.description)
        assertNull(clean.coverUrl)
        assertEquals(listOf("Sci-Fi", "Drama"), clean.genres)
        assertNull(draft.cleaned().notes)
    }

    @Test
    fun aSeriesStillRunningHasNoEndYear() {
        assertNull(draft.copy(running = true, endYear = 2024).cleaned().endYear)
        assertEquals(2024, draft.copy(running = false, endYear = 2024).cleaned().endYear)
    }

    @Test
    fun genresAreTypedWithCommas() {
        assertEquals(listOf("Action", "Sci-Fi"), parseGenres(" Action , Sci-Fi,, Action "))
        assertEquals(emptyList<String>(), parseGenres("  "))
    }

    @Test
    fun aTitleNeedsDetailsWhileAnyOfThemIsMissing() {
        val full = draft.copy(coverUrl = "https://x/p.jpg", genres = listOf("Drama"), runtime = 155, description = "Sand.")
        assertFalse(full.metadataMissing())
        listOf(
            full.copy(coverUrl = null),
            full.copy(coverUrl = ""),
            full.copy(genres = emptyList()),
            full.copy(runtime = null),
            full.copy(description = null),
            full.copy(description = ""),
        ).forEach { assertTrue(it.toString(), it.metadataMissing()) }
    }

    @Test
    fun foldingIgnoresCaseAndAccents() {
        assertEquals("amelie", fold("Amélie"))
        assertEquals("shogun", fold("SHŌGUN"))
        assertEquals("千と千尋", fold("千と千尋"))
    }

    @Test
    fun anItemGivesBackTheDraftItCameFrom() {
        val full =
            ItemDraft(
                title = "Shōgun",
                mediaType = MediaType.TV,
                status = Status.WATCHING,
                favorite = true,
                genres = listOf("Drama"),
                notes = "n",
                description = "d",
                year = 2024,
                endYear = 2026,
                running = false,
                tmdbId = 126308,
                runtime = 600,
                coverUrl = "https://x/p.jpg",
            )
        val item = Item("id", full, needsEnrich = false, createdAt = 1, updatedAt = 2)
        assertEquals(full, item.draft)
        assertEquals("Shōgun", item.title)
        assertEquals(MediaType.TV, item.mediaType)
        assertEquals(Status.WATCHING, item.status)
        assertTrue(item.favorite)
        assertEquals(2024, item.year)
    }

    @Test
    fun typesHaveWordsForTheScreen() {
        assertEquals(listOf("Movies", "TV", "Anime"), MediaType.entries.map { it.label })
    }
}
