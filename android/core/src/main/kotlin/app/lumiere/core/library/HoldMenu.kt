package app.lumiere.core.library

/** Where a press-and-hold menu's rows are: [count] of them, one under another from [top]. */
data class MenuRows(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val count: Int,
) {
    /** The row under the point, or null when it is over none. */
    fun at(
        x: Float,
        y: Float,
    ): Int? {
        if (x < left || x >= left + width || y < top || y >= top + height * count) return null
        return ((y - top) / height).toInt().coerceAtMost(count - 1)
    }
}

/** What lifting the finger does to the menu. */
sealed interface Release {
    data class Pick(
        val row: Int,
    ) : Release

    /** Stays open, to be tapped. */
    data object Keep : Release

    data object Close : Release
}

/**
 * The finger is lifted over [row] (or none). Holding and letting go without
 * ever having [strayed] from the tab leaves the menu open.
 */
fun release(
    row: Int?,
    onTab: Boolean,
    strayed: Boolean,
): Release =
    when {
        row != null -> Release.Pick(row)
        onTab && !strayed -> Release.Keep
        else -> Release.Close
    }
