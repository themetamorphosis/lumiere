package app.lumiere.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {
    @Test
    fun darkIsTheDefaultForACinemaApp() {
        assertEquals(ThemeMode.Dark, ThemeMode.DEFAULT)
        assertEquals(ThemeMode.Dark, ThemeMode.of(null))
        assertEquals(ThemeMode.Dark, ThemeMode.of("Sepia"))
        ThemeMode.entries.forEach { assertEquals(it, ThemeMode.of(it.name)) }
    }

    @Test
    fun systemFollowsThePhone() {
        assertTrue(ThemeMode.Dark.isDark(systemDark = false))
        assertFalse(ThemeMode.Light.isDark(systemDark = true))
        assertTrue(ThemeMode.System.isDark(systemDark = true))
        assertFalse(ThemeMode.System.isDark(systemDark = false))
        assertEquals(listOf("System", "Light", "Dark"), ThemeMode.entries.map { it.label })
    }
}
