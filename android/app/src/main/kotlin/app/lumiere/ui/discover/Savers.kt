package app.lumiere.ui.discover

import androidx.compose.runtime.saveable.listSaver
import app.lumiere.core.media.CatalogueTitle
import app.lumiere.core.media.DiscoverSort
import app.lumiere.core.media.Explore
import app.lumiere.core.model.MediaType

/** Keeps the explorer's choices across process death. */
internal val ExploreSaver =
    listSaver<Explore, Any>(
        save = { listOf(it.type.name, it.genre.orEmpty(), it.decade ?: 0, it.sort.name) },
        restore = {
            Explore(
                MediaType.valueOf(it[0] as String),
                (it[1] as String).ifEmpty { null },
                (it[2] as Int).takeIf { year -> year > 0 },
                DiscoverSort.valueOf(it[3] as String),
            )
        },
    )

/** Keeps the open title open; nothing saved means none was. */
internal val OpenTitleSaver =
    listSaver<CatalogueTitle?, Any>(
        save = { title ->
            title
                ?.run {
                    listOf(
                        tmdbId ?: -1L,
                        this.title,
                        mediaType.name,
                        year ?: -1,
                        posterUrl.orEmpty(),
                        backdropUrl.orEmpty(),
                        overview.orEmpty(),
                        genres.joinToString("\n"),
                        rating ?: -1.0,
                    )
                }.orEmpty()
        },
        restore = {
            CatalogueTitle(
                tmdbId = (it[0] as Long).takeIf { id -> id >= 0 },
                title = it[1] as String,
                mediaType = MediaType.valueOf(it[2] as String),
                year = (it[3] as Int).takeIf { year -> year >= 0 },
                posterUrl = (it[4] as String).ifEmpty { null },
                backdropUrl = (it[5] as String).ifEmpty { null },
                overview = (it[6] as String).ifEmpty { null },
                genres = (it[7] as String).split("\n").filter(String::isNotEmpty),
                rating = (it[8] as Double).takeIf { rating -> rating >= 0 },
            )
        },
    )
