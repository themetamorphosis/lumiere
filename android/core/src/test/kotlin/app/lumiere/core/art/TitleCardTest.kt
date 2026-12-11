package app.lumiere.core.art

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleCardTest {
    @Test
    fun aTitleAlwaysGetsTheSameHueWhateverItsCase() {
        assertEquals(titleHue("Dune: Part Two"), titleHue("dune: part two"))
        assertEquals(titleHue("  Dune "), titleHue("Dune"))
        assertNotEquals(titleHue("Dune"), titleHue("Arrival"))
    }

    @Test
    fun theHueIsOnTheWheel() {
        // Including titles whose hash is negative.
        listOf("", "a", "Dune", "Spirited Away", "Shōgun", "ü".repeat(40), "zzzzzzzzzzzzz").forEach {
            val hue = titleHue(it)
            assertTrue("$it → $hue", hue >= 0f && hue < 360f)
        }
        assertTrue("zzzzzzzzzzzzz".hashCode() < 0)
    }
}
