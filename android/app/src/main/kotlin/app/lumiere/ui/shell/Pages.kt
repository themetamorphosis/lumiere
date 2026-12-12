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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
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
            Modifier.fillMaxSize().testTag("page"),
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

/** Social, until it arrives: every other place has a page of its own. */
@Composable
fun EmptyPlacePage(
    place: Place,
    online: () -> Boolean,
    onBack: (() -> Unit)?,
) {
    Page(place.title, onBack) {
        if (!online()) item(key = "offline") { OfflineBanner() }
        item(key = "empty") {
            EmptyState(
                R.drawable.ic_group,
                "Friends and chats",
                "Add friends, chat and send each other titles. Coming in a later update.",
                Modifier.padding(top = 72.dp),
            )
        }
    }
}

/**
 * More: how Lumière is used on this phone ([account]: the account, or a way to
 * sign in), the places the bar has no room for, then the settings.
 */
@Composable
fun MorePage(
    mode: AppMode,
    theme: () -> ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    onOpen: (Place) -> Unit,
    onBack: (() -> Unit)?,
    account: @Composable () -> Unit,
    catalogue: @Composable () -> Unit,
) {
    val current = theme()
    val places = Place.underMore(mode)
    val row = ListItemDefaults.colors(containerColor = Color.Transparent)
    Page(Place.More.title, onBack) {
        item(key = "account") { account() }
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
        item(key = "appearance") {
            SectionTitle("Appearance")
            Segments(ThemeMode.entries, current, { it.label }, onTheme)
        }
        item(key = "catalogue") { catalogue() }
    }
}
