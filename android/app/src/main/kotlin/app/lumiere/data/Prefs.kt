package app.lumiere.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.lumiere.core.backup.BackupEvery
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

    /** The folder automatic backups go to, as the folder picker gave it; blank until one is chosen. */
    val backupFolder: Flow<String> = store.data.map { it[BACKUP_FOLDER].orEmpty() }

    suspend fun setBackupFolder(tree: String) {
        store.edit { it[BACKUP_FOLDER] = tree }
    }

    val backupEvery: Flow<BackupEvery> = store.data.map { BackupEvery.of(it[BACKUP_EVERY]) }

    suspend fun setBackupEvery(every: BackupEvery) {
        store.edit { it[BACKUP_EVERY] = every.name }
    }

    /** When the library was last backed up, in epoch milliseconds; null if never. */
    val lastBackup: Flow<Long?> = store.data.map { it[LAST_BACKUP] }

    /** Whether the last automatic backup could not be written. */
    val backupFailed: Flow<Boolean> = store.data.map { it[BACKUP_FAILED] == true }

    suspend fun setBackedUp(at: Long) {
        store.edit {
            it[LAST_BACKUP] = at
            it.remove(BACKUP_FAILED)
        }
    }

    suspend fun setBackupFailed() {
        store.edit { it[BACKUP_FAILED] = true }
    }

    /** The Telegram connection, as one line of text; blank when there is none. */
    val telegram: Flow<String> = store.data.map { it[TELEGRAM].orEmpty() }

    suspend fun updateTelegram(change: (String) -> String?) {
        store.edit {
            val next = change(it[TELEGRAM].orEmpty())
            if (next == null) it.remove(TELEGRAM) else it[TELEGRAM] = next
        }
    }

    private companion object {
        val TELEGRAM = stringPreferencesKey("telegram")
        val BACKUP_FOLDER = stringPreferencesKey("backup_folder")
        val BACKUP_EVERY = stringPreferencesKey("backup_every")
        val LAST_BACKUP = longPreferencesKey("last_backup")
        val BACKUP_FAILED = booleanPreferencesKey("backup_failed")
        val TMDB_KEY = stringPreferencesKey("tmdb_key")
        val SERVER = stringPreferencesKey("server_address")
        val THEME = stringPreferencesKey("theme_mode")
        val MODE = stringPreferencesKey("app_mode")
    }
}
