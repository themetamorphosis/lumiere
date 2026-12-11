package app.lumiere.core.nav

import app.lumiere.core.settings.AppMode

/** The app's top-level places, in bar order. */
enum class Place(
    val title: String,
) {
    Home("Home"),
    Library("Library"),
    Discover("Discover"),
    Social("Social"),
    Wishlist("Wishlist"),
    More("More"),
    ;

    companion object {
        /**
         * The phone's bar (the tablet's rail): five places. Social needs a server, so on the
         * phone alone the wishlist takes its seat.
         */
        fun bar(mode: AppMode): List<Place> = listOf(Home, Library, Discover, if (mode == AppMode.Account) Social else Wishlist, More)

        /** The places listed under More because the bar has no room for them. */
        fun underMore(mode: AppMode): List<Place> = listOf(Wishlist) - bar(mode).toSet()
    }
}
