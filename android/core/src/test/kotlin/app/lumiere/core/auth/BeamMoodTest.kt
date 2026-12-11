package app.lumiere.core.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BeamMoodTest {
    @Test
    fun restsAtFullBeamWithNothingGoingOn() {
        assertEquals(BeamMood.Idle, beamMood(busy = false, refused = false, passwordFocused = false, passwordShown = false))
    }

    @Test
    fun dimsWhileAHiddenPasswordIsTypedAndComesHalfUpWhenItIsShown() {
        assertEquals(BeamMood.Dimmed, beamMood(busy = false, refused = false, passwordFocused = true, passwordShown = false))
        assertEquals(BeamMood.HalfUp, beamMood(busy = false, refused = false, passwordFocused = true, passwordShown = true))
        // Showing the password means nothing while another field has focus.
        assertEquals(BeamMood.Idle, beamMood(busy = false, refused = false, passwordFocused = false, passwordShown = true))
    }

    @Test
    fun aRefusalOutranksThePasswordFieldAndSigningInOutranksEverything() {
        for (focused in listOf(true, false)) {
            for (shown in listOf(true, false)) {
                assertEquals(BeamMood.Refused, beamMood(busy = false, refused = true, passwordFocused = focused, passwordShown = shown))
                assertEquals(BeamMood.Sweeping, beamMood(busy = true, refused = true, passwordFocused = focused, passwordShown = shown))
                assertEquals(BeamMood.Sweeping, beamMood(busy = true, refused = false, passwordFocused = focused, passwordShown = shown))
            }
        }
    }

    @Test
    fun eachMoodSetsTheLightAndWhereTheBeamPoints() {
        assertEquals(1f, BeamMood.Idle.light)
        assertTrue(BeamMood.Dimmed.light < BeamMood.HalfUp.light)
        assertTrue(BeamMood.HalfUp.light < BeamMood.Idle.light)
        assertEquals(1f, BeamMood.Sweeping.light)
        assertEquals(1f, BeamMood.Refused.light)
        // Only the half-up beam turns towards the form.
        assertEquals(listOf(BeamMood.HalfUp), BeamMood.entries.filter { it.aim != 0f })
        assertTrue(BeamMood.Sweeping.sweeps)
        assertFalse(BeamMood.Idle.sweeps)
        assertTrue(BeamMood.Refused.flashes)
        assertFalse(BeamMood.Sweeping.flashes)
    }
}
