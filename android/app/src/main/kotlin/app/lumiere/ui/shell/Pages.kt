package app.lumiere.ui.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.nav.Place
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.IconBadge
import app.lumiere.ui.common.LocalBarSpace
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PageTitle
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.Scene
import app.lumiere.ui.common.SectionTitle
import app.lumiere.ui.common.Segments

/**
 * A plain page: its title at the top (with a back button when it was opened
 * from another page), then [content], clear of the floating bar.
 */
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)?,
    content: LazyListScope.() -> Unit,
) {
    Scene(null, Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = 24.dp,
                    end = 24.dp,
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 14.dp,
                    bottom = 24.dp + LocalBarSpace.current,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "title") { PageTitle(title, onBack) }
            content()
        }
    }
}

/** What a place says until its feature arrives: (icon, title, line). */
private fun Place.empty(): Triple<Int, String, String> =
    if (this == Place.Discover) {
        Triple(R.drawable.ic_explore, "Discover is on its way", "Trending, popular and top-rated titles arrive in a coming update.")
    } else {
        // Social: every other place has a page of its own.
        Triple(R.drawable.ic_group, "Friends and chats", "Add friends, chat and send each other titles. Coming in a later update.")
    }

/** A place whose feature has not arrived yet: its title and a calm empty state. */
@Composable
fun EmptyPlacePage(
    place: Place,
    online: () -> Boolean,
    onBack: (() -> Unit)?,
) {
    val (icon, title, line) = place.empty()
    Page(place.title, onBack) {
        if (!online()) item(key = "offline") { OfflineBanner() }
        item(key = "empty") { EmptyState(icon, title, line, Modifier.padding(top = 72.dp)) }
    }
}

/**
 * More: the places the bar has no room for, then the settings: appearance,
 * and how Lumière is used on this phone (with a way to choose again).
 */
@Composable
fun MorePage(
    mode: AppMode,
    theme: () -> ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    onOpen: (Place) -> Unit,
    onChooseAgain: () -> Unit,
    onBack: (() -> Unit)?,
) {
    var ask by rememberSaveable { mutableStateOf(false) }
    val current = theme()
    val places = Place.underMore(mode)
    val row = ListItemDefaults.colors(containerColor = Color.Transparent)
    Page(Place.More.title, onBack) {
        if (places.isNotEmpty()) {
            item(key = "places") {
                Panel {
                    places.forEachIndexed { i, place ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        ListItem(
                            leadingContent = { IconBadge(place.icon()) },
                            trailingContent = { Icon(painterResource(R.drawable.ic_chevron_right), null) },
                            colors = row,
                            modifier = Modifier.clickable { onOpen(place) },
                        ) { Text(place.title) }
                    }
                }
            }
        }
        item(key = "appearance") {
            SectionTitle("Appearance")
            Segments(ThemeMode.entries, current, { it.label }, onTheme)
        }
        item(key = "mode") {
            val local = mode == AppMode.Local
            SectionTitle("How you use Lumière")
            Panel {
                ListItem(
                    supportingContent = {
                        Text(if (local) "No account. Everything is stored on this device." else "Your library lives on the server.")
                    },
                    leadingContent = { IconBadge(if (local) R.drawable.ic_smartphone else R.drawable.ic_login) },
                    trailingContent = { TextButton(onClick = { ask = true }) { Text("Change") } },
                    colors = row,
                ) { Text(if (local) "On this phone" else "Signed in to a Lumière server") }
            }
        }
    }
    if (ask) {
        AlertDialog(
            onDismissRequest = { ask = false },
            title = { Text("Choose again?") },
            text = { Text("You'll go back to the welcome screen. Nothing on this phone is deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    ask = false
                    onChooseAgain()
                }) { Text("Choose again") }
            },
            dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } },
        )
    }
}
