package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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
        tvmazeId = body.long("tvmazeId"),
        malId = body.long("malId"),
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

internal fun List<CatalogueTitle>.toJson(): JsonElement = JsonObject(mapOf("results" to JsonArray(map { JsonObject(it.fields()) })))

internal fun TitleDetails.toJson(): JsonElement =
    JsonObject(
        about.fields() +
            mapOf(
                "runtime" to JsonPrimitive(runtime),
                "directors" to texts(directors),
                "writers" to texts(writers),
                "composers" to texts(composers),
                "cast" to
                    JsonArray(
                        cast.map {
                            JsonObject(
                                mapOf(
                                    "name" to JsonPrimitive(it.name),
                                    "character" to JsonPrimitive(it.character),
                                    "profileUrl" to JsonPrimitive(it.photoUrl),
                                ),
                            )
                        },
                    ),
                "trailerKey" to JsonPrimitive(trailerKey),
            ),
    )

private fun CatalogueTitle.fields(): Map<String, JsonElement> =
    mapOf(
        "tmdbId" to JsonPrimitive(tmdbId),
        "title" to JsonPrimitive(title),
        "year" to JsonPrimitive(year),
        "posterUrl" to JsonPrimitive(posterUrl),
        "backdropUrl" to JsonPrimitive(backdropUrl),
        "overview" to JsonPrimitive(overview),
        "genres" to texts(genres),
        "voteAverage" to JsonPrimitive(rating),
        "tvmazeId" to JsonPrimitive(tvmazeId),
        "malId" to JsonPrimitive(malId),
    )

private fun texts(values: List<String>) = JsonArray(values.map(::JsonPrimitive))
