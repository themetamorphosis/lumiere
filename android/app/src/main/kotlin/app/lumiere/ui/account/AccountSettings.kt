package app.lumiere.ui.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.R
import app.lumiere.core.auth.imageAddress
import app.lumiere.core.backup.titles
import app.lumiere.core.settings.AppMode
import app.lumiere.ui.common.IconBadge
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.SectionTitle
import app.lumiere.ui.common.rememberPreview
import app.lumiere.ui.data.Working
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What a dialog is asking. */
private enum class Asking { MOVE, SIGN_OUT }

/**
 * How Lumière is used on this phone, under More. On the phone alone it offers
 * to sign in ([onSignIn]); with an account it shows who is signed in, opens the
 * profile, moves the library to the phone, and signs out.
 */
@Composable
fun AccountSettings(
    graph: AppGraph,
    mode: AppMode,
    onSignIn: () -> Unit,
) {
    val row = ListItemDefaults.colors(containerColor = Color.Transparent)
    if (mode == AppMode.Local) {
        SectionTitle("How you use Lumière")
        Panel {
            ListItem(
                supportingContent = { Text("No account. Everything is stored on this device.") },
                leadingContent = { IconBadge(R.drawable.ic_smartphone) },
                trailingContent = { TextButton(onClick = onSignIn) { Text("Sign in") } },
                colors = row,
            ) { Text("On this phone") }
        }
        return
    }
    val account by graph.session.account.collectAsStateWithLifecycle()
    val working by graph.working.collectAsStateWithLifecycle()
    val server by produceState("") { value = graph.server() }
    val picture = rememberPreview(imageAddress(account?.image, server))
    var profile by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf<Asking?>(null) }
    val divider = @Composable { HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant) }
    SectionTitle("Your account")
    Panel {
        ListItem(
            supportingContent = { Text(account?.handle?.let { "@$it" } ?: account?.email.orEmpty()) },
            leadingContent = { Avatar(account, picture, 40.dp) },
            trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), null) },
            colors = row,
            modifier = Modifier.clickable { profile = true },
        ) { Text(account?.name ?: account?.email ?: "Signed in") }
        divider()
        ListItem(
            supportingContent = { Text("Your library lives on the server, with a copy here for when you're offline.") },
            leadingContent = { IconBadge(R.drawable.ic_login) },
            trailingContent = { TextButton(onClick = { asking = Asking.MOVE }) { Text("Change") } },
            colors = row,
        ) { Text("Signed in to ${server.toHttpUrlOrNull()?.host ?: "a Lumière server"}") }
        divider()
        ListItem(
            leadingContent = { IconBadge(R.drawable.ic_close) },
            colors = row,
            modifier = Modifier.clickable { asking = Asking.SIGN_OUT },
        ) { Text("Sign out") }
    }
    working?.let { Working(it) }
    if (profile) ProfileSheet(graph) { profile = false }
    if (asking == Asking.MOVE) {
        Confirm(
            "Use on this phone instead?",
            "Your library is copied to this phone, then you're signed out. It stays on the server too.",
            "Copy and sign out",
            { asking = null },
        ) {
            graph.work("Copying your library to this phone…") {
                val done = graph.moveToPhone()
                "Copied ${titles(done.added + done.overwritten)} to this phone"
            }
        }
    }
    if (asking == Asking.SIGN_OUT) {
        Confirm(
            "Sign out?",
            "The copy of your library on this phone is removed. Everything stays on the server.",
            "Sign out",
            { asking = null },
        ) { graph.scope.launch { graph.signOut() } }
    }
}

@Composable
private fun Confirm(
    title: String,
    text: String,
    yes: String,
    onDismiss: () -> Unit,
    onYes: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onYes()
            }) { Text(yes) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
