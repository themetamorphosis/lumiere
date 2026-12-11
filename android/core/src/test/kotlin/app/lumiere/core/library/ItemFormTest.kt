package app.lumiere.core.library

import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import org.junit.Assert.assertEquals
import org.junit.Test

class ItemFormTest {
    private val full =
        ItemDraft(
            title = "Dark",
            mediaType = MediaType.TV,
            status = Status.WATCHING,
            favorite = true,
            genres = listOf("Drama", "Mystery"),
            notes = "Season 2",
            description = "Four families.",
            year = 2017,
            endYear = 2020,
            tmdbId = 70523,
            runtime = 1500,
            coverUrl = "https://x/p.jpg",
        )

    @Test
    fun anEmptyFormIsAimedAtTheShelfItWasOpenedFrom() {
        assertEquals(ItemDraft("", MediaType.ANIME, Status.WISHLIST), ItemForm(MediaType.ANIME, Status.WISHLIST).draft())
    }

    @Test
    fun aFormFilledFromATitleShowsEverythingItCanChange() {
        val form = ItemForm.of(full)
        assertEquals(
            ItemForm(
                mediaType = MediaType.TV,
                status = Status.WATCHING,
                title = "Dark",
                year = "2017",
                endYear = "2020",
                genres = "Drama, Mystery",
                coverUrl = "https://x/p.jpg",
                notes = "Season 2",
                favorite = true,
            ),
            form,
        )
        assertEquals(
            ItemForm(MediaType.MOVIE, Status.WATCHED, title = "Heat"),
            ItemForm.of(ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED)),
        )
    }

    @Test
    fun savingAnEditKeepsWhatTheFormHasNoFieldFor() {
        assertEquals(full, ItemForm.of(full).draft(full))
        val edited = ItemForm.of(full).copy(title = "Dark!", year = "", endYear = "", running = true, genres = "", favorite = false)
        assertEquals(
            full.copy(title = "Dark!", year = null, endYear = null, running = true, genres = emptyList(), favorite = false),
            edited.draft(full),
        )
    }

    @Test
    fun aYearFieldTakesFourDigitsAndNothingElse() {
        assertEquals("2024", yearTyped("20x2 45"))
        assertEquals("", yearTyped("abc"))
        assertEquals("19", yearTyped("-19."))
        // Digits from other scripts are left out too.
        assertEquals("", yearTyped("٢٠٢٤"))
    }
}
