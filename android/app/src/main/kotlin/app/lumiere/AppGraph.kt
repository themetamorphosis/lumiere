package app.lumiere

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.Library
import app.lumiere.core.library.LocalLibrary
import app.lumiere.data.Prefs
import app.lumiere.data.onlineFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The app's parts, wired by hand. [prefsFile] names the settings file and
 * [databaseName] the library's; tests give each graph its own. [scope] lives as
 * long as the process, so something saved just before the screen turns or
 * closes is still written; it runs off the main thread, where writes belong.
 */
class AppGraph(
    context: Context,
    prefsFile: String = "lumiere",
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    databaseName: String = "lumiere.db",
    /** Whether the internet can be reached. */
    val online: Flow<Boolean> = onlineFlow(context),
) {
    val prefs = Prefs(PreferenceDataStoreFactory.create { context.preferencesDataStoreFile(prefsFile) })
    val library: Library = LocalLibrary(BundledSQLiteDriver(), context.getDatabasePath(databaseName).path)

    /** What the foot of the screen has to say next, if anything. */
    val notice = MutableStateFlow<Notice?>(null)
}
