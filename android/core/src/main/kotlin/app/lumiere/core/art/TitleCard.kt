package app.lumiere.core.art

/**
 * The hue (0 to 360) of the card that stands in for a missing poster. The same
 * title always gets the same colour, whatever its case or spacing.
 */
fun titleHue(title: String): Float = Math.floorMod(title.trim().lowercase().hashCode(), 360).toFloat()
