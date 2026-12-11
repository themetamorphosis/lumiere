package app.lumiere

import app.lumiere.core.model.Item

/** A passing word at the foot of the screen. With [undo], it offers to bring that deleted title back. */
class Notice(
    val text: String,
    val undo: Item? = null,
)
