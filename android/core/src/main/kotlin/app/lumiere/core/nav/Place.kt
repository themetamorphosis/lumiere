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
    Data("Your data"),
    Share("Share links"),
    Assistant("Assistant"),
    More("More"),
    ;

    companion object {
        /**
         * The phone's bar (the tablet's rail): four places. Social needs a server, so on the
         * phone alone the wishlist takes its seat. More has a button of its own on Home.
         */
        fun bar(mode: AppMode): List<Place> = listOf(Home, Library, Discover, if (mode == AppMode.Account) Social else Wishlist)

        /**
         * The places listed under More because the bar has no room for them. Your data
         * backs up and imports the phone's own library, so it is not offered with an account.
         * Share links need an account to keep them, and the assistant lives on the server.
         */
        fun underMore(mode: AppMode): List<Place> = if (mode == AppMode.Account) listOf(Wishlist, Share, Assistant) else listOf(Data)
    }
}
