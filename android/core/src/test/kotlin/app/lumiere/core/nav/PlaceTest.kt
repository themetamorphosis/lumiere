package app.lumiere.core.nav

import app.lumiere.core.settings.AppMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceTest {
    @Test
    fun onThePhoneTheWishlistTakesSocialsPlace() {
        assertEquals(listOf(Place.Home, Place.Library, Place.Discover, Place.Wishlist, Place.More), Place.bar(AppMode.Local))
        assertEquals(emptyList<Place>(), Place.underMore(AppMode.Local))
    }

    @Test
    fun withAnAccountSocialIsInTheBarAndTheWishlistMovesUnderMore() {
        assertEquals(listOf(Place.Home, Place.Library, Place.Discover, Place.Social, Place.More), Place.bar(AppMode.Account))
        assertEquals(listOf(Place.Wishlist), Place.underMore(AppMode.Account))
    }

    @Test
    fun theBarNeverHoldsMoreThanFiveAndEveryPlaceIsReachable() {
        AppMode.entries.forEach { mode ->
            assertTrue(Place.bar(mode).size <= 5)
            assertEquals(Place.Home, Place.bar(mode).first())
        }
        assertEquals(Place.entries.toSet(), AppMode.entries.flatMap { Place.bar(it) + Place.underMore(it) }.toSet())
        assertEquals(listOf("Home", "Library", "Discover", "Social", "Wishlist", "More"), Place.entries.map { it.title })
    }
}
