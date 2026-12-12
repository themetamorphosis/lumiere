package app.lumiere.core.model

/** The three kinds of title. [wire] is the server's name, [label] the one people read. */
enum class MediaType(
    val wire: String,
    val label: String,
) {
    MOVIE("movie", "Movies"),
    TV("tv", "TV"),
    ANIME("anime", "Anime"),
    ;

    companion object {
        fun fromWire(wire: String): MediaType? = entries.firstOrNull { it.wire == wire }
    }
}
