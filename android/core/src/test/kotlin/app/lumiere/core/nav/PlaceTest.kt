package app.lumiere.core.nav

import app.lumiere.core.settings.AppMode
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceTest {
    @Test
    fun onThePhoneTheWishlistTakesSocialsPlace() {
        assertEquals(listOf(Place.Home, Place.Library, Place.Discover, Place.Wishlist), Place.bar(AppMode.Local))
        assertEquals(listOf(Place.Data), Place.underMore(AppMode.Local))
    }

    @Test
    fun withAnAccountSocialIsInTheBarAndTheWishlistMovesUnderMore() {
        assertEquals(listOf(Place.Home, Place.Library, Place.Discover, Place.Social), Place.bar(AppMode.Account))
        assertEquals(listOf(Place.Wishlist, Place.Share, Place.Assistant, Place.Data), Place.underMore(AppMode.Account))
    }

    @Test
    fun adminIsUnderMoreOnlyForAnAdminSignedInToAnAccount() {
        assertEquals(
            listOf(Place.Wishlist, Place.Share, Place.Assistant, Place.Data, Place.Admin),
            Place.underMore(AppMode.Account, admin = true),
        )
        assertEquals(listOf(Place.Wishlist, Place.Share, Place.Assistant, Place.Data), Place.underMore(AppMode.Account, admin = false))
        // A phone on its own has no server, so no admin section, whoever it belongs to.
        assertEquals(listOf(Place.Data), Place.underMore(AppMode.Local, admin = true))
    }

    @Test
    fun theBarHoldsFourStartingAtHomeAndEveryPlaceIsReachable() {
        AppMode.entries.forEach { mode ->
            assertEquals(4, Place.bar(mode).size)
            assertEquals(Place.Home, Place.bar(mode).first())
        }
        // More has a button of its own on Home.
        val reachable = AppMode.entries.flatMap { Place.bar(it) + Place.underMore(it, admin = true) } + Place.More
        assertEquals(Place.entries.toSet(), reachable.toSet())
        assertEquals(
            listOf("Home", "Library", "Discover", "Social", "Wishlist", "Your data", "Share links", "Assistant", "Admin", "More"),
            Place.entries.map {
                it.title
            },
        )
    }
}
