package app.lumiere.core.media

import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddFromCatalogueTest {
    private val heat =
        CatalogueTitle(949, "Heat", MediaType.MOVIE, 1995, "small", "wide", "Cops.", listOf("Crime"), 7.9)

    @Test
    fun aTmdbTitleLeavesItsPosterForTheQueueWhichFetchesABiggerOne() {
        assertEquals(
            ItemDraft("Heat", MediaType.MOVIE, Status.WISHLIST, genres = listOf("Crime"), description = "Cops.", year = 1995, tmdbId = 949),
            heat.draft(Status.WISHLIST),
        )
    }

    @Test
    fun aTitleFromTheFreeSourcesKeepsThePosterItCameWith() {
        assertEquals("small", heat.copy(tmdbId = null).draft(Status.WATCHED).coverUrl)
    }

    @Test
    fun aLongDescriptionIsCutAndABareTitleIsFine() {
        assertEquals(
            2_000,
            heat
                .copy(overview = "a".repeat(3_000))
                .draft(Status.WATCHED)
                .description!!
                .length,
        )
        assertNull(CatalogueTitle(null, "Bare", MediaType.TV).draft(Status.WATCHED).description)
    }
}
