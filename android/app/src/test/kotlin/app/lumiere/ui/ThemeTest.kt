package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.font.FontFamily
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.theme.LumiereColors
import app.lumiere.ui.theme.LumiereTheme
import app.lumiere.ui.theme.Manrope
import app.lumiere.ui.theme.lumiere
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ThemeTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    private fun pages(): Map<ThemeMode, Color> {
        val seen = mutableMapOf<ThemeMode, Color>()
        ui.setContent {
            ThemeMode.entries.forEach { m -> LumiereTheme(m) { seen[m] = MaterialTheme.colorScheme.surface } }
        }
        ui.waitForIdle()
        return seen
    }

    @Test
    fun quietNeutralPagesAndSystemFollowsALightPhone() {
        val seen = pages()
        assertEquals(Color(0xFF0F0F0E), seen[ThemeMode.Dark])
        assertEquals(Color(0xFFF0EFEB), seen[ThemeMode.Light])
        assertEquals(seen[ThemeMode.Light], seen[ThemeMode.System])
    }

    @Test
    @Config(qualifiers = "+night")
    fun systemFollowsADarkPhone() {
        val seen = pages()
        assertEquals(seen[ThemeMode.Dark], seen[ThemeMode.System])
    }

    @Test
    fun pagesAndCardsHaveNoColourCastAndCardsStandAStepAboveThePage() {
        ui.setContent {
            listOf(ThemeMode.Light, ThemeMode.Dark).forEach { m ->
                LumiereTheme(m) {
                    val c = MaterialTheme.colorScheme
                    listOf(c.surface, c.surfaceContainerLowest, c.surfaceContainer, c.surfaceContainerHighest, c.onSurface)
                        .forEach { assertTrue("$m $it", maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) < 0.03f) }
                    assertTrue("$m card", c.surfaceContainerLowest.luminance() > c.surface.luminance())
                }
            }
        }
        ui.waitForIdle()
    }

    @Test
    fun everyPairingReadsOnPageCardAndGlass() {
        val extras = mutableListOf<LumiereColors>()
        val pairs = mutableListOf<Triple<String, Color, Color>>()
        val glass = mutableListOf<Triple<String, Color, Color>>()
        var family: FontFamily? = null
        ui.setContent {
            listOf(ThemeMode.Light, ThemeMode.Dark).forEach { m ->
                LumiereTheme(m) {
                    val c = MaterialTheme.colorScheme
                    extras += MaterialTheme.lumiere
                    pairs += Triple("$m primary", c.primary, c.onPrimary)
                    pairs += Triple("$m page", c.surface, c.onSurface)
                    pairs += Triple("$m page muted", c.surface, c.onSurfaceVariant)
                    pairs += Triple("$m card muted", c.surfaceContainerLowest, c.onSurfaceVariant)
                    pairs += Triple("$m card", c.surfaceContainerLowest, c.onSurface)
                    pairs += Triple("$m raised muted", c.surfaceContainerHigh, c.onSurfaceVariant)
                    pairs += Triple("$m container", c.primaryContainer, c.onPrimaryContainer)
                    val pane = MaterialTheme.lumiere.glass.compositeOver(c.surface)
                    glass += Triple("$m glass", pane, c.onSurface)
                    glass += Triple("$m glass muted", pane, c.onSurfaceVariant)
                    family = MaterialTheme.typography.displayLarge.fontFamily
                }
            }
        }
        ui.waitForIdle()
        // WCAG AA for text.
        pairs.forEach { (name, a, b) -> assertTrue(name, contrast(a, b) >= 4.5) }
        extras.forEach { k ->
            assertTrue(contrast(k.paper, k.onPaper) >= 4.5)
            assertTrue(contrast(k.paper, k.onPaperMuted) >= 4.5)
        }
        // Text on clear glass, as it looks over the plain page.
        glass.forEach { (name, a, b) -> assertTrue(name, contrast(a, b) >= 4.5) }
        assertEquals(Manrope, family)
    }

    private fun contrast(
        a: Color,
        b: Color,
    ): Double {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }
}
