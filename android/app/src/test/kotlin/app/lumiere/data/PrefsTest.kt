package app.lumiere.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PrefsTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun newStore() = PreferenceDataStoreFactory.create { File(dir.root, "p.preferences_pb") }

    @Test
    fun startsDarkWithNoModeChosen() =
        runTest {
            val prefs = Prefs(newStore())
            assertEquals(ThemeMode.Dark, prefs.theme.first())
            assertNull(prefs.mode.first())
        }

    @Test
    fun keepsTheCatalogueSettingsTrimmed() =
        runTest {
            val prefs = Prefs(newStore())
            assertEquals("", prefs.tmdbKey.first())
            assertEquals("", prefs.server.first())
            prefs.setTmdbKey(" abc ")
            prefs.setServer(" https://x/api/v1 ")
            assertEquals("abc", prefs.tmdbKey.first())
            assertEquals("https://x/api/v1", prefs.server.first())
        }

    @Test
    fun keepsTheThemeAndTheModeAndForgetsTheModeWhenAskedToChooseAgain() =
        runTest {
            val store = newStore()
            val prefs = Prefs(store)
            prefs.setTheme(ThemeMode.Light)
            prefs.setMode(AppMode.Local)
            assertEquals(ThemeMode.Light, prefs.theme.first())
            assertEquals(AppMode.Local, prefs.mode.first())
            prefs.setMode(null)
            assertNull(prefs.mode.first())
            // Values this version does not know fall back to the defaults.
            store.edit {
                it[stringPreferencesKey("theme_mode")] = "Sepia"
                it[stringPreferencesKey("app_mode")] = "cloud"
            }
            assertEquals(ThemeMode.Dark, prefs.theme.first())
            assertNull(prefs.mode.first())
        }
}
