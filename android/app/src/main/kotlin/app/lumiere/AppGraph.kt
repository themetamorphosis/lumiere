package app.lumiere

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import app.lumiere.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The app's parts, wired by hand. [prefsFile] names the settings file; tests
 * give each graph its own. [scope] lives as long as the process, so a choice
 * saved just before the screen turns or closes is still written; it runs off
 * the main thread, where settings writes belong.
 */
class AppGraph(
    context: Context,
    prefsFile: String = "lumiere",
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    val prefs = Prefs(PreferenceDataStoreFactory.create { context.preferencesDataStoreFile(prefsFile) })
}
