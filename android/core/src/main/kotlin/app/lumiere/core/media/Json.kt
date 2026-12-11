package app.lumiere.core.media

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

// Reading a field that may be missing or null. A field of the wrong kind throws, which Http calls malformed.

internal fun JsonElement.field(name: String): JsonElement? = jsonObject[name]?.takeUnless { it is JsonNull }

/** The text of [name]; blank counts as missing. */
internal fun JsonElement.text(name: String): String? = field(name)?.let { it.jsonPrimitive.content.ifBlank { null } }

internal fun JsonElement.int(name: String): Int? = field(name)?.let { it.jsonPrimitive.int }

internal fun JsonElement.long(name: String): Long? = field(name)?.let { it.jsonPrimitive.long }

internal fun JsonElement.double(name: String): Double? = field(name)?.let { it.jsonPrimitive.double }

internal fun JsonElement.list(name: String): List<JsonElement> = field(name)?.jsonArray.orEmpty()

internal fun JsonElement.strings(name: String): List<String> = list(name).map { it.jsonPrimitive.content }

/** The "name" of each thing listed under [field]. */
internal fun JsonElement.names(field: String): List<String> = list(field).mapNotNull { it.text("name") }

/** The year a date such as "2024-02-27" starts with. */
internal fun yearOf(date: String?): Int? = date?.let { it.take(4).toIntOrNull() }
