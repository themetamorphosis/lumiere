package app.lumiere.ui.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.nav.Place
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.IconBadge
import app.lumiere.ui.common.LocalBarSpace
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.SectionTitle

/**
 * A top-level page: its title, large, at the top (with a back arrow when it
 * was opened from another page), then [content], clear of the floating bar.
 */
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)?,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp,
                bottom = 24.dp + LocalBarSpace.current,
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "title") { PageTitle(title, onBack) }
        content()
    }
}

/** A page's name, large, with a back arrow when the page was opened from another. */
@Composable
fun PageTitle(
    title: String,
    onBack: (() -> Unit)?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.padding(end = 4.dp)) {
                Icon(painterResource(R.drawable.ic_arrow_back), "Back")
            }
        }
        Text(title, style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
    }
}

/** What a place says until its feature arrives: (icon, title, line). */
private fun Place.empty(): Triple<Int, String, String> =
    when (this) {
        Place.Home -> {
            Triple(
                R.drawable.ic_movie,
                "Your stats are on their way",
                "Favourites, recent activity and what you've watched arrive here in a coming update. Your titles are in the Library.",
            )
        }

        Place.Discover -> {
            Triple(R.drawable.ic_explore, "Discover is on its way", "Trending, popular and top-rated titles arrive in a coming update.")
        }

        // Social: the library, the wishlist and More have pages of their own.
        else -> {
            Triple(R.drawable.ic_group, "Friends and chats", "Add friends, chat and send each other titles. Coming in a later update.")
        }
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
) {
    var ask by rememberSaveable { mutableStateOf(false) }
    val current = theme()
    val places = Place.underMore(mode)
    val card = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)
    val row = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)
    Page(Place.More.title, null) {
        if (places.isNotEmpty()) {
            item(key = "places") {
                Card(shape = MaterialTheme.shapes.large, colors = card) {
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
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = m == current,
                        onClick = { onTheme(m) },
                        shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                        icon = { Icon(painterResource(m.icon()), null, Modifier.size(18.dp)) },
                    ) { Text(m.label) }
                }
            }
        }
        item(key = "mode") {
            val local = mode == AppMode.Local
            SectionTitle("How you use Lumière")
            Card(shape = MaterialTheme.shapes.large, colors = card) {
                ListItem(
                    supportingContent = {
                        Text(if (local) "No account. Everything is stored on this device." else "Your library lives on the server.")
                    },
                    leadingContent = { IconBadge(if (local) R.drawable.ic_smartphone else R.drawable.ic_login, accent = true) },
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
