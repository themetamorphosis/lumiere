package app.lumiere.core.settings

/** How the app looks. Saved by [name]. */
enum class ThemeMode(
    val label: String,
) {
    System("System"),
    Light("Light"),
    Dark("Dark"),
    ;

    /** Whether to draw in the dark scheme, given whether the phone is dark. */
    fun isDark(systemDark: Boolean): Boolean =
        when (this) {
            Dark -> true
            Light -> false
            System -> systemDark
        }

    companion object {
        /** A cinema app starts in the dark. */
        val DEFAULT = Dark

        /** The mode saved as [name], or [DEFAULT] for nothing saved or a name this version does not know. */
        fun of(name: String?): ThemeMode = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
