package app.lumiere.core.backup

import app.lumiere.core.media.PosterStore
import app.lumiere.core.model.Item
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// The names inside the zip.
internal const val LIBRARY = "library.json"
internal const val SETTINGS = "settings.json"
internal const val PICTURES = "posters/"

internal fun writeBackup(
    out: OutputStream,
    items: List<Item>,
    posters: PosterStore,
    settings: BackupSettings,
    kind: BackupKind,
    app: String,
    at: Long,
    /** More entries for the zip, which restoring ignores. */
    extra: Map<String, String> = emptyMap(),
) {
    // Only whole pictures go in, each once.
    val wanted = if (kind == BackupKind.FULL) items.flatMap { listOfNotNull(it.poster, it.backdrop) } else emptyList()
    val pictures = wanted.filter(posters::intact).toSet()
    val library = library(items, pictures, app, at)
    if (kind == BackupKind.JSON) {
        out.write(library)
        return
    }
    ZipOutputStream(out).use { zip ->
        fun put(
            name: String,
            bytes: ByteArray,
        ) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(bytes)
        }
        put(LIBRARY, library)
        put(SETTINGS, json("theme" to settings.theme.name, "server" to settings.server).toString().toByteArray())
        pictures.forEach { put(PICTURES + it, posters.file(it)!!.readBytes()) }
        extra.forEach { (name, text) -> put(name, text.toByteArray()) }
    }
}

private fun library(
    items: List<Item>,
    pictures: Set<String>,
    app: String,
    at: Long,
): ByteArray =
    json(
        "format" to BACKUP_FORMAT,
        "version" to BACKUP_VERSION,
        "exportedAt" to Instant.ofEpochMilli(at).toString(),
        "app" to app,
        "items" to JsonArray(items.map { record(it, pictures) }),
    ).toString().toByteArray()

// The names are the web importer's (apps/web/lib/libraryImport.ts), which ignores the ones it does not know.
private fun record(
    item: Item,
    pictures: Set<String>,
): JsonObject {
    val d = item.draft

    fun picture(name: String?) = name?.takeIf { it in pictures }?.let { PICTURES + it }
    return json(
        "title" to d.title,
        "mediaType" to d.mediaType.wire,
        "status" to d.status.wire,
        "favorite" to d.favorite,
        "year" to d.year,
        "endYear" to d.endYear,
        "running" to d.running,
        "tmdbId" to d.tmdbId,
        "genres" to JsonArray(d.genres.map(::JsonPrimitive)),
        "notes" to d.notes,
        "description" to d.description,
        "runtime" to d.runtime,
        "coverUrl" to d.coverUrl,
        "poster" to picture(item.poster),
        "backdrop" to picture(item.backdrop),
        "needsEnrich" to item.needsEnrich,
        "createdAt" to item.createdAt,
        "updatedAt" to item.updatedAt,
    )
}

// An object of the fields that have something to say.
private fun json(vararg fields: Pair<String, Any?>): JsonObject =
    JsonObject(
        fields
            .associate { (name, value) ->
                name to
                    when (value) {
                        null -> JsonNull
                        is String -> JsonPrimitive(value)
                        is Boolean -> JsonPrimitive(value)
                        is Number -> JsonPrimitive(value)
                        else -> value as JsonArray
                    }
            }.filterValues { it != JsonNull },
    )
