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
        // The watched shelf takes in what has only been begun; the others are one status each.
        assertEquals(LibraryQuery(MediaType.MOVIE, Status.WATCHED, begun = true), view.query)
        assertFalse(ShelfView(Status.WATCHING).query.begun)
        assertFalse(ShelfView(Status.WISHLIST).query.begun)
        assertFalse(view.copy(favoritesOnly = true).query.begun)
        assertTrue(view.grid)
        assertEquals(ShelfView.PAGE, view.limit)
    }

    @Test
    fun asksForWhatIsOnScreen() {
        val view = ShelfView(Status.WATCHING, MediaType.TV, search = "dark", favoritesOnly = true, sort = Sort.TITLE)
        assertEquals(LibraryQuery(MediaType.TV, null, "dark", true, Sort.TITLE), view.query)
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
        // One thing at a time: with favourites on, no shelf is.
        assertFalse(view.copy(favoritesOnly = true).has(ShelfFilter.WATCHING))
    }

    @Test
    fun aPickTurnsToTheHeldKindWithThatFilter() {
        val view = ShelfView(Status.WATCHED, search = "x", sort = Sort.TITLE)
        assertEquals(view.copy(mediaType = MediaType.TV, status = Status.WATCHING), view.picked(MediaType.TV, ShelfFilter.WATCHING))
        assertEquals(view, view.copy(status = Status.WATCHING).picked(MediaType.MOVIE, ShelfFilter.WATCHED))
    }

    @Test
    fun inTheLibraryFavouritesTakesTheShelfsPlace() {
        val favourites = ShelfView(Status.WATCHING).picked(MediaType.MOVIE, ShelfFilter.FAVOURITES)
        assertEquals(ShelfView(Status.WATCHING, favoritesOnly = true), favourites)
        assertEquals(null, favourites.query.status)
        assertEquals(favourites, favourites.picked(MediaType.MOVIE, ShelfFilter.FAVOURITES))
        assertEquals(ShelfView(Status.WATCHED), favourites.picked(MediaType.MOVIE, ShelfFilter.WATCHED))
        // The wishlist's favourites are its own.
        assertEquals(Status.WISHLIST, ShelfView(Status.WISHLIST, favoritesOnly = true).query.status)
        assertEquals(Status.WATCHING, ShelfView(Status.WATCHING).query.status)
    }

    @Test
    fun pickingFavouritesOnTheWishlistPutsItOnAndTakesItOff() {
        val view = ShelfView(Status.WISHLIST)
        val on = view.picked(MediaType.ANIME, ShelfFilter.FAVOURITES)
        assertEquals(view.copy(mediaType = MediaType.ANIME, favoritesOnly = true), on)
        assertEquals(view.copy(mediaType = MediaType.ANIME), on.picked(MediaType.ANIME, ShelfFilter.FAVOURITES))
    }
}
