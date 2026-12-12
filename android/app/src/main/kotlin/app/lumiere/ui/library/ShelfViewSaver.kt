package app.lumiere.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import app.lumiere.core.library.ShelfView
import app.lumiere.core.library.Sort
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status

private val Saver =
    listSaver<ShelfView, Any>(
        save = { listOf(it.status.name, it.mediaType.name, it.search, it.favoritesOnly, it.sort.name, it.grid, it.limit) },
        restore = {
            ShelfView(
                status = Status.valueOf(it[0] as String),
                mediaType = MediaType.valueOf(it[1] as String),
                search = it[2] as String,
                favoritesOnly = it[3] as Boolean,
                sort = Sort.valueOf(it[4] as String),
                grid = it[5] as Boolean,
                limit = it[6] as Int,
            )
        },
    )

/** A shelf page's settings, kept while the screen turns and across process death. */
@Composable
fun rememberShelfView(status: Status): MutableState<ShelfView> = rememberSaveable(stateSaver = Saver) { mutableStateOf(ShelfView(status)) }
