package app.lumiere.core.model

/** The three kinds of title, named as the server names them. */
enum class MediaType(
    val wire: String,
) {
    MOVIE("movie"),
    TV("tv"),
    ANIME("anime"),
    ;

    companion object {
        fun fromWire(wire: String): MediaType? = entries.firstOrNull { it.wire == wire }
    }
}
