package app.lumiere.core.library

import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfViewTest {
    @Test
    fun startsOnMoviesNewestFirstAsAGrid() {
        val view = ShelfView(Status.WATCHED)
        assertEquals(LibraryQuery(MediaType.MOVIE, Status.WATCHED), view.query)
        assertTrue(view.grid)
        assertEquals(ShelfView.PAGE, view.limit)
    }

    @Test
    fun asksForWhatIsOnScreen() {
        val view = ShelfView(Status.WATCHING, MediaType.TV, search = "dark", favoritesOnly = true, sort = Sort.TITLE)
        assertEquals(LibraryQuery(MediaType.TV, Status.WATCHING, "dark", true, Sort.TITLE), view.query)
    }

    @Test
    fun readsAnotherPageAtTheEnd() {
        assertEquals(ShelfView.PAGE * 3, ShelfView(Status.WATCHED).more().more().limit)
    }

    @Test
    fun saysWhenSomethingIsHidingTitlesAndCanStop() {
        val view = ShelfView(Status.WATCHED, sort = Sort.YEAR)
        assertFalse(view.narrowed)
        assertFalse(view.copy(search = "  ").narrowed)
        assertTrue(view.copy(search = "a").narrowed)
        assertTrue(view.copy(favoritesOnly = true).narrowed)
        assertEquals(view, view.copy(search = "a", favoritesOnly = true).widened())
    }

    @Test
    fun turnsToTheShelfATitleStandsOnWithNothingInTheWay() {
        val anime = Item("1", ItemDraft("Frieren", MediaType.ANIME, Status.WATCHING), true, 0, 0)
        val view = ShelfView(Status.WATCHED, search = "x", favoritesOnly = true, sort = Sort.TITLE, grid = false)
        assertEquals(ShelfView(Status.WATCHING, MediaType.ANIME, sort = Sort.TITLE, grid = false), view.showing(anime))
    }

    @Test
    fun theLibraryOffersItsTwoStatusesAndFavouritesAndTheWishlistOnlyFavourites() {
        assertEquals(listOf(ShelfFilter.WATCHED, ShelfFilter.WATCHING, ShelfFilter.FAVOURITES), ShelfView(Status.WATCHED).filters)
        assertEquals(listOf(ShelfFilter.FAVOURITES), ShelfView(Status.WISHLIST).filters)
        assertEquals(listOf("Watched", "Watching", "Favourites"), ShelfFilter.entries.map { it.label })
    }

    @Test
    fun saysWhichFiltersAreOn() {
        val view = ShelfView(Status.WATCHING)
        assertTrue(view.has(ShelfFilter.WATCHING))
        assertFalse(view.has(ShelfFilter.WATCHED))
        assertFalse(view.has(ShelfFilter.FAVOURITES))
        assertTrue(view.copy(favoritesOnly = true).has(ShelfFilter.FAVOURITES))
    }

    @Test
    fun aPickTurnsToTheHeldKindWithThatFilter() {
        val view = ShelfView(Status.WATCHED, search = "x", sort = Sort.TITLE)
        assertEquals(view.copy(mediaType = MediaType.TV, status = Status.WATCHING), view.picked(MediaType.TV, ShelfFilter.WATCHING))
        assertEquals(view, view.copy(status = Status.WATCHING).picked(MediaType.MOVIE, ShelfFilter.WATCHED))
    }

    @Test
    fun pickingFavouritesPutsItOnAndTakesItOff() {
        val view = ShelfView(Status.WISHLIST)
        val on = view.picked(MediaType.ANIME, ShelfFilter.FAVOURITES)
        assertEquals(view.copy(mediaType = MediaType.ANIME, favoritesOnly = true), on)
        assertEquals(view.copy(mediaType = MediaType.ANIME), on.picked(MediaType.ANIME, ShelfFilter.FAVOURITES))
    }
}
