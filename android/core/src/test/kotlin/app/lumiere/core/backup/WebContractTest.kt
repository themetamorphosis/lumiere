package app.lumiere.core.backup

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.media.PosterStore
import app.lumiere.core.settings.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * The files the phone and the web hand each other. The web's tests read and
 * write the same two (apps/web/__tests__/lib), so neither side can drift alone.
 */
class WebContractTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun fixture(name: String) = File("../../apps/web/__tests__/fixtures", name)

    // Titles in a fixed order, since a library does not promise one.
    private fun sorted(file: String): JsonObject {
        val json = Json.parseToJsonElement(file).jsonObject
        val items =
            json.getValue("items").jsonArray.sortedBy {
                it.jsonObject
                    .getValue("title")
                    .jsonPrimitive.content
            }
        return JsonObject(json + ("items" to JsonArray(items)))
    }

    @Test
    fun aWebExportRestoresAndLeavesThePhoneAsTheFileTheWebImports() {
        val library = LocalLibrary(BundledSQLiteDriver(), File(dir.root, "phone.db").path, now = { 5 })
        val backups = Backups(library, PosterStore(dir.newFolder()), "android 0.1.0") { 1_765_447_200_000 }

        val opened = readBackup(fixture("web-export.json")) as Opened.Ok
        assertEquals(emptyList<Any>(), opened.backup.invalid)
        runBlocking { assertEquals(RestoreCounts(added = 2), backups.restore(opened.backup, RestoreMode.MERGE)) }

        val out = ByteArrayOutputStream()
        runBlocking { backups.write(out, BackupKind.JSON, BackupSettings(ThemeMode.System, "")) }
        assertEquals(sorted(fixture("phone-export.json").readText()), sorted(out.toString()))
    }
}
