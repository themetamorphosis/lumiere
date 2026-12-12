package app.lumiere.core.share

import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareRulesTest {
    private fun item(
        status: Status = Status.WATCHED,
        type: MediaType = MediaType.MOVIE,
        favorite: Boolean = false,
    ) = Item("1", ItemDraft("Heat", type, status, favorite), needsEnrich = false, createdAt = 0, updatedAt = 0)

    @Test
    fun noFilterMeansEverything() {
        val none = ShareFilter()
        assertTrue(none.everything)
        assertTrue(none.matches(item(Status.WISHLIST, MediaType.ANIME, favorite = false)))
        assertEquals("Everything", none.describe())
    }

    @Test
    fun anEmptyDimensionDoesNotFilterWhileAFilledOneDoes() {
        val watchedOnly = ShareFilter(statuses = setOf(Status.WATCHED))
        assertFalse(watchedOnly.everything)
        assertFalse(ShareFilter(mediaTypes = setOf(MediaType.TV)).everything)
        assertFalse(ShareFilter(favoritesOnly = true).everything)
        assertTrue(watchedOnly.matches(item(Status.WATCHED, MediaType.TV)))
        assertFalse(watchedOnly.matches(item(Status.WISHLIST)))

        val films = ShareFilter(mediaTypes = setOf(MediaType.MOVIE, MediaType.ANIME))
        assertTrue(films.matches(item(type = MediaType.ANIME)))
        assertFalse(films.matches(item(type = MediaType.TV)))
    }

    @Test
    fun favouritesOnlyNeedsTheHeart() {
        val hearts = ShareFilter(favoritesOnly = true)
        assertTrue(hearts.matches(item(favorite = true)))
        assertFalse(hearts.matches(item(favorite = false)))
    }

    @Test
    fun theDimensionsMustAllAgree() {
        val strict = ShareFilter(setOf(Status.WATCHED), setOf(MediaType.MOVIE), favoritesOnly = true)
        assertTrue(strict.matches(item(Status.WATCHED, MediaType.MOVIE, true)))
        assertFalse(strict.matches(item(Status.WATCHING, MediaType.MOVIE, true)))
        assertFalse(strict.matches(item(Status.WATCHED, MediaType.TV, true)))
        assertFalse(strict.matches(item(Status.WATCHED, MediaType.MOVIE, false)))
    }

    @Test
    fun aFilterIsDescribedInReadingOrder() {
        assertEquals(
            "Watched, Watching · Movies · Favourites",
            ShareFilter(setOf(Status.WATCHING, Status.WATCHED), setOf(MediaType.MOVIE), true).describe(),
        )
        assertEquals("Favourites", ShareFilter(favoritesOnly = true).describe())
        assertEquals("TV", ShareFilter(mediaTypes = setOf(MediaType.TV)).describe())
    }

    @Test
    fun aHandleIsTidiedAndChecked() {
        assertEquals("my-list", normalSlug("  My-List "))
        assertTrue(shareProblems("my-list", "").isEmpty())
        assertTrue(shareProblems("abc", "x".repeat(80)).isEmpty())
        assertTrue(shareProblems("a".repeat(32), "").isEmpty())
        assertEquals("Use 3 to 32 characters", shareProblems("ab", "")[ShareField.SLUG])
        assertEquals("Use 3 to 32 characters", shareProblems("a".repeat(33), "")[ShareField.SLUG])
        assertEquals(
            "Use only lowercase letters, numbers and hyphens, starting and ending with a letter or number",
            shareProblems("-abc", "")[ShareField.SLUG],
        )
        assertEquals(
            "Use only lowercase letters, numbers and hyphens, starting and ending with a letter or number",
            shareProblems("ab_c", "")[ShareField.SLUG],
        )
        assertEquals(
            "Use only lowercase letters, numbers and hyphens, starting and ending with a letter or number",
            shareProblems("abc-", "")[ShareField.SLUG],
        )
        assertEquals("'share' is reserved. Choose another handle", shareProblems("Share", "")[ShareField.SLUG])
    }

    @Test
    fun aLabelHasALimit() {
        assertEquals("Keep the label to 80 characters", shareProblems("fine", "x".repeat(81))[ShareField.LABEL])
    }

    @Test
    fun theServersFieldErrorsLandOnTheFields() {
        assertEquals(
            mapOf(ShareField.SLUG to "taken", ShareField.LABEL to "long"),
            shareFieldsOf(
                mapOf(
                    "slug" to "taken",
                    "label" to "long",
                    "statuses" to "?",
                ),
            ),
        )
    }

    @Test
    fun aShareLinkNamesItsHandle() {
        assertEquals("heat-fans", shareSlug("https://lumiere.example/share/heat-fans"))
        assertEquals("heat-fans", shareSlug("https://lumiere.example/share/Heat-Fans/"))
        assertNull(shareSlug("https://lumiere.example/share"))
        assertNull(shareSlug("https://lumiere.example/share/a/b"))
        assertNull(shareSlug("https://lumiere.example/reset-password"))
        assertNull(shareSlug("https://lumiere.example/library/heat-fans"))
        assertNull(shareSlug("not a url"))
        assertNull(shareSlug(null))
    }

    @Test
    fun theAddressToHandOutIsOnTheWebHost() {
        assertEquals("https://lumiere.example/share/heat-fans", shareAddress("lumiere.example", "heat-fans"))
    }
}
