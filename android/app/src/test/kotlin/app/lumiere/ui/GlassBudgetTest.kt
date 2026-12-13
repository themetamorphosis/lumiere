package app.lumiere.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Glass is a full refraction pass on every frame, so each place that draws it is listed here on purpose. */
class GlassBudgetTest {
    @Test
    fun onlyWhatFloatsIsGlass() {
        val call = Regex("""(?<!fun Modifier\.)\b(liquidGlass|drawBackdrop)\(""")
        val uses =
            File("src/main/kotlin")
                .walk()
                .filter { it.isFile && it.extension == "kt" }
                .associate { it.name to call.findAll(it.readText()).count() }
                .filterValues { it > 0 }
        assertEquals(
            mapOf(
                // The one drawBackdrop behind liquidGlass, the round buttons floating over artwork,
                // and the filters' menu floating over a shelf.
                "FilterMenu.kt" to 1,
                "Glass.kt" to 1,
                "Pieces.kt" to 1,
                "TabBar.kt" to 1,
                "WelcomeScreen.kt" to 1,
            ),
            uses,
        )
    }
}
