package app.lumiere.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.font.FontFamily
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.theme.Geist
import app.lumiere.ui.theme.LumiereColors
import app.lumiere.ui.theme.LumiereTheme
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
    fun midnightAndWarmPaperAndSystemFollowsALightPhone() {
        val seen = pages()
        assertEquals(Color(0xFF0B0B0F), seen[ThemeMode.Dark])
        assertEquals(Color(0xFFF5F2EC), seen[ThemeMode.Light])
        assertEquals(seen[ThemeMode.Light], seen[ThemeMode.System])
    }

    @Test
    @Config(qualifiers = "+night")
    fun systemFollowsADarkPhone() {
        val seen = pages()
        assertEquals(seen[ThemeMode.Dark], seen[ThemeMode.System])
    }

    @Test
    fun amberOnlyEverCarriesDarkTextAndEveryPairingReads() {
        val extras = mutableListOf<LumiereColors>()
        val pairs = mutableListOf<Triple<String, Color, Color>>()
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
                    pairs += Triple("$m container", c.primaryContainer, c.onPrimaryContainer)
                    family = MaterialTheme.typography.displayLarge.fontFamily
                }
            }
        }
        ui.waitForIdle()
        // WCAG AA for text.
        pairs.forEach { (name, a, b) -> assertTrue(name, contrast(a, b) >= 4.5) }
        extras.forEach { k ->
            assertTrue(contrast(k.accent, k.onAccent) >= 4.5)
            assertTrue(contrast(k.hero, k.onHero) >= 4.5)
            assertTrue(contrast(k.hero, k.onHeroMuted) >= 4.5)
            // Amber as an icon or a large figure on the page: 3:1 for non-text and large text.
            assertTrue(contrast(k.accentInk, k.page) >= 3.0)
        }
        assertEquals(Geist, family)
    }

    private fun contrast(
        a: Color,
        b: Color,
    ): Double {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }
}
