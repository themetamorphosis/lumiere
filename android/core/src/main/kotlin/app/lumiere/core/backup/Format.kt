package app.lumiere.core.backup

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** What marks a file's JSON as a Lumière library. The web writes and reads the same. */
const val BACKUP_FORMAT = "lumiere-backup"

/** The newest layout this app knows. A file saying more is refused. */
const val BACKUP_VERSION = 2

const val NEWER_BACKUP = "This backup was made by a newer Lumière. Update the app to open it."

private fun JsonElement?.backup(): JsonObject? = (this as? JsonObject)?.takeIf { it["format"] == JsonPrimitive(BACKUP_FORMAT) }

/** Whether [json] is a backup laid out in a way this app does not know yet. */
internal fun isNewer(json: JsonElement?): Boolean {
    val version = (json.backup()?.get("version") as? JsonPrimitive)?.intOrNull
    return version != null && version > BACKUP_VERSION
}

/** The titles of a backup's `library.json`, or of a plain list of them; null if [json] is neither. */
internal fun titleList(json: JsonElement?): JsonArray? {
    val backup = json.backup()
    return (if (backup == null) json else backup["items"]) as? JsonArray
}
