package app.lumiere.core.media

import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.Status
import app.lumiere.core.rules.DESCRIPTION_MAX

/**
 * This title as one to save. Its length is left to the queue (a series' is a
 * total the lists do not give), as is a TMDB poster, which it fetches larger.
 */
fun CatalogueTitle.draft(status: Status): ItemDraft =
    ItemDraft(
        title = title,
        mediaType = mediaType,
        status = status,
        genres = genres,
        description = overview?.take(DESCRIPTION_MAX),
        year = year,
        tmdbId = tmdbId,
        coverUrl = posterUrl.takeIf { tmdbId == null },
        tvmazeId = tvmazeId,
        malId = malId,
    )
