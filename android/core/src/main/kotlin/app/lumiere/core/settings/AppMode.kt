package app.lumiere.core.settings

/** How Lumière is used on this phone, chosen on first launch and changeable in Settings. */
enum class AppMode(
    val stored: String,
) {
    /** Everything on the phone: no account, no server. */
    Local("local"),

    /** Signed in to a Lumière server, which holds the library. */
    Account("account"),
    ;

    companion object {
        /** The mode saved as [stored], or null when none has been chosen (or this version does not know it). */
        fun of(stored: String?): AppMode? = entries.firstOrNull { it.stored == stored }
    }
}
