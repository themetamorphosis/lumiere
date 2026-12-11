package app.lumiere.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The app's own settings: how it looks and how it is used on this phone. */
class Prefs(
    private val store: DataStore<Preferences>,
) {
    val theme: Flow<ThemeMode> = store.data.map { ThemeMode.of(it[THEME]) }

    suspend fun setTheme(theme: ThemeMode) {
        store.edit { it[THEME] = theme.name }
    }

    /** The mode chosen on first launch, or null until one is (the welcome asks). */
    val mode: Flow<AppMode?> = store.data.map { AppMode.of(it[MODE]) }

    /** Saves [mode]; null forgets the choice, so the welcome asks again. */
    suspend fun setMode(mode: AppMode?) {
        store.edit { if (mode == null) it.remove(MODE) else it[MODE] = mode.stored }
    }

    /** The TMDB key typed under More; blank means the one built into the app, if any. */
    val tmdbKey: Flow<String> = store.data.map { it[TMDB_KEY].orEmpty() }

    suspend fun setTmdbKey(key: String) {
        store.edit { it[TMDB_KEY] = key.trim() }
    }

    /** The address of a Lumière server to look titles up on, if one was typed. */
    val server: Flow<String> = store.data.map { it[SERVER].orEmpty() }

    suspend fun setServer(address: String) {
        store.edit { it[SERVER] = address.trim() }
    }

    private companion object {
        val TMDB_KEY = stringPreferencesKey("tmdb_key")
        val SERVER = stringPreferencesKey("server_address")
        val THEME = stringPreferencesKey("theme_mode")
        val MODE = stringPreferencesKey("app_mode")
    }
}
