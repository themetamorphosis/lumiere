package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import kotlinx.serialization.json.JsonElement

// The server's shapes (services/api/internal/media), read from it and from the phone's own cache.

internal fun titleFrom(
    body: JsonElement,
    type: MediaType,
): CatalogueTitle =
    CatalogueTitle(
        tmdbId = body.long("tmdbId"),
        title = body.text("title").orEmpty(),
        mediaType = type,
        year = body.int("year"),
        posterUrl = body.text("posterUrl"),
        backdropUrl = body.text("backdropUrl"),
        overview = body.text("overview"),
        genres = body.strings("genres"),
        rating = body.double("voteAverage"),
    )

internal fun titlesFrom(
    body: JsonElement,
    type: MediaType,
): List<CatalogueTitle> = body.list("results").map { titleFrom(it, type) }

internal fun detailsFrom(
    body: JsonElement,
    type: MediaType,
): TitleDetails =
    TitleDetails(
        about = titleFrom(body, type),
        runtime = body.int("runtime"),
        directors = body.strings("directors"),
        writers = body.strings("writers"),
        composers = body.strings("composers"),
        cast =
            body.list("cast").map {
                CastMember(it.text("name").orEmpty(), it.text("character").orEmpty(), it.text("profileUrl"))
            },
        trailerKey = body.text("trailerKey"),
    )
