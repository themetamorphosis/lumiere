package app.lumiere.ui.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.BuildConfig
import app.lumiere.data.Prefs
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.SectionTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Where titles are looked up, and the credit TMDB asks for. */
@Composable
fun CatalogueSettings(
    prefs: Prefs,
    writes: CoroutineScope,
) {
    Column {
        SectionTitle("Catalogue")
        Panel {
            KeySetting(prefs, writes)
            HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ServerSetting(prefs, writes)
        }
        Hint(
            "A free key from themoviedb.org gives search, Discover and posters. " +
                "Without one, a Lumière server's address (ending /api/v1) does too.",
        )
        SectionTitle("About")
        Hint("Version ${BuildConfig.VERSION_NAME}")
        Hint("This product uses the TMDB API but is not endorsed or certified by TMDB.")
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
    )
}

// Each field starts with what is saved and saves every change, in the order typed.

@Composable
private fun KeySetting(
    prefs: Prefs,
    writes: CoroutineScope,
) {
    // Not saveable: a key has no business in the saved screen state.
    val typed = remember { TextFieldState() }
    LaunchedEffect(Unit) {
        typed.setTextAndPlaceCursorAtEnd(prefs.tmdbKey.first())
        snapshotFlow { typed.text.toString() }.collect {
            writes.launch(start = CoroutineStart.UNDISPATCHED) { prefs.setTmdbKey(it) }
        }
    }
    SecureTextField(
        state = typed,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        label = { Text("TMDB key") },
        colors = bare(),
    )
}

@Composable
private fun ServerSetting(
    prefs: Prefs,
    writes: CoroutineScope,
) {
    var text by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { text = prefs.server.first() }
    TextField(
        value = text,
        onValueChange = {
            text = it
            writes.launch(start = CoroutineStart.UNDISPATCHED) { prefs.setServer(it) }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        label = { Text("Lumière server") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        colors = bare(),
    )
}

// No box of its own: the pane is the box.
@Composable
private fun bare() =
    TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
    )
