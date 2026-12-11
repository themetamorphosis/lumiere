package app.lumiere.core.model

/** Where a title stands for its owner. [wire] is the server's name, [label] the one people read. */
enum class Status(
    val wire: String,
    val label: String,
) {
    WATCHED("watched", "Watched"),
    WATCHING("pending", "Watching"),
    WISHLIST("wishlist", "Wishlist"),
    ;

    companion object {
        fun fromWire(wire: String): Status? = entries.firstOrNull { it.wire == wire }
    }
}
