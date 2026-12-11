package app.lumiere.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.R
import app.lumiere.core.art.titleHue
import app.lumiere.core.library.Library
import app.lumiere.core.library.Shelf
import app.lumiere.core.library.ShelfView
import app.lumiere.core.library.Sort
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.LocalBarSpace
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.PosterCard
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.shell.PageTitle
import app.lumiere.ui.theme.PosterShape
import app.lumiere.ui.theme.lumiere

/** What can be done from a shelf. */
class ShelfActions(
    val add: (ShelfView) -> Unit,
    val open: (Item) -> Unit,
    val favorite: (Item) -> Unit,
    val startWatching: (Item) -> Unit,
)

/**
 * The Library (watched and watching) or the Wishlist: one kind of title at a
 * time, with search, a favourites filter, a sort order, and posters or a list.
 */
@Composable
fun ShelfPage(
    title: String,
    view: MutableState<ShelfView>,
    library: Library,
    online: () -> Boolean,
    actions: ShelfActions,
    onBack: (() -> Unit)?,
) {
    val v = view.value
    val revision by library.changes.collectAsStateWithLifecycle()
    val read by produceState<Shelf?>(null, library, v.query, v.limit, revision) { value = library.shelf(v.query, v.limit) }
    val scroll = rememberLazyGridState()
    val padding =
        PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp,
            // Room for the Add button, so the last row can scroll clear of it.
            bottom = LocalBarSpace.current + 96.dp,
        )
    Box(Modifier.fillMaxSize()) {
        val shelf = read
        if (shelf == null) {
            // Drawn only until the first read, so a restored scroll position finds its rows.
            Loading(title, padding, onBack)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (v.grid) 104.dp else 320.dp),
                modifier = Modifier.fillMaxSize().testTag("shelf"),
                state = scroll,
                contentPadding = padding,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                wide("title") { PageTitle(title, onBack) }
                if (!online()) wide("offline") { OfflineBanner() }
                wide("types") { Types(view) }
                wide("search") { Search(view) }
                wide("controls") { Controls(view, shelf) }
                if (shelf.total == 0) {
                    wide("empty") { EmptyShelf(v) { actions.add(v) } }
                } else if (shelf.matching == 0) {
                    wide("none") { NothingMatches { view.value = view.value.widened() } }
                } else {
                    items(shelf.items, key = { it.id }) { item ->
                        if (v.grid) Tile(item, actions) else Line(item, actions)
                    }
                }
                if (shelf.items.size < shelf.matching) {
                    wide("more") {
                        LaunchedEffect(shelf.items.size) { view.value = view.value.more() }
                        Spacer(Modifier.height(1.dp))
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            text = { Text("Add") },
            icon = { Icon(painterResource(R.drawable.ic_add), null) },
            onClick = { actions.add(view.value) },
            containerColor = MaterialTheme.lumiere.accent,
            contentColor = MaterialTheme.lumiere.onAccent,
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = LocalBarSpace.current + 8.dp)
                    // Material hides the button's text from screen readers, so it is named here.
                    .semantics { contentDescription = "Add" },
        )
    }
}

// A row of its own, across all the columns.
private fun LazyGridScope.wide(
    key: String,
    content: @Composable () -> Unit,
) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** Never a blank screen: the title and the shapes of posters while the shelf is read. */
@Composable
private fun Loading(
    title: String,
    padding: PaddingValues,
    onBack: (() -> Unit)?,
) {
    Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle(title, onBack)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) {
                Box(Modifier.weight(1f).aspectRatio(2f / 3f).background(MaterialTheme.lumiere.track, PosterShape))
            }
        }
    }
}

@Composable
private fun Types(view: MutableState<ShelfView>) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        MediaType.entries.forEachIndexed { i, type ->
            SegmentedButton(
                selected = type == view.value.mediaType,
                onClick = { view.value = view.value.copy(mediaType = type) },
                shape = SegmentedButtonDefaults.itemShape(i, MediaType.entries.size),
            ) { Text(type.label) }
        }
    }
}

@Composable
private fun Search(view: MutableState<ShelfView>) {
    val words = view.value.search
    val track = MaterialTheme.lumiere.track
    TextField(
        value = words,
        onValueChange = { view.value = view.value.copy(search = it) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = CircleShape,
        placeholder = { Text("Search this shelf") },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        trailingIcon = {
            if (words.isNotEmpty()) {
                IconButton(onClick = { view.value = view.value.copy(search = "") }) {
                    Icon(painterResource(R.drawable.ic_close), "Clear search")
                }
            }
        },
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = track,
                unfocusedContainerColor = track,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
    )
}

@Composable
private fun Controls(
    view: MutableState<ShelfView>,
    shelf: Shelf,
) {
    val v = view.value
    var sorting by remember { mutableStateOf(false) }
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The wishlist is one status; the library switches between two.
            if (v.status != Status.WISHLIST) {
                listOf(Status.WATCHED, Status.WATCHING).forEach { status ->
                    PillChip(status.label, v.status == status) { view.value = view.value.copy(status = status) }
                }
            }
            PillChip("Favourites", v.favoritesOnly) { view.value = view.value.copy(favoritesOnly = !v.favoritesOnly) }
        }
        // Nothing to count, sort or lay out on an empty shelf.
        if (shelf.total > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (shelf.matching == 1) "1 title" else "${shelf.matching} titles",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                Box {
                    IconButton(onClick = { sorting = true }) { Icon(painterResource(R.drawable.ic_sort), "Sort") }
                    DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                        Sort.entries.forEach { sort ->
                            DropdownMenuItem(
                                text = { Text(sort.label) },
                                onClick = {
                                    sorting = false
                                    view.value = view.value.copy(sort = sort)
                                },
                                trailingIcon = { if (sort == v.sort) Icon(painterResource(R.drawable.ic_check), null) },
                                modifier = Modifier.semantics { selected = sort == v.sort },
                            )
                        }
                    }
                }
                IconButton(onClick = { view.value = view.value.copy(grid = !v.grid) }) {
                    Icon(
                        painterResource(if (v.grid) R.drawable.ic_view_list else R.drawable.ic_grid_view),
                        if (v.grid) "Show as list" else "Show as grid",
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyShelf(
    view: ShelfView,
    onAdd: () -> Unit,
) {
    val kind =
        when (view.mediaType) {
            MediaType.MOVIE -> "movies"
            MediaType.TV -> "TV shows"
            MediaType.ANIME -> "anime"
        }
    val (title, line) =
        when (view.status) {
            Status.WATCHED -> "No watched $kind yet" to "Add what you've seen. It stays on this phone and works offline."
            Status.WATCHING -> "No $kind in progress" to "Add what you're watching now, so you can pick it up again."
            Status.WISHLIST -> "No $kind on your wishlist" to "Save the titles you want to watch next."
        }
    val icon = if (view.status == Status.WISHLIST) R.drawable.ic_bookmark else R.drawable.ic_video_library
    EmptyState(icon, title, line, Modifier.padding(top = 32.dp)) {
        PrimaryButton(onClick = onAdd) { Text("Add a title") }
    }
}

@Composable
private fun NothingMatches(onShowAll: () -> Unit) {
    EmptyState(R.drawable.ic_search, "Nothing matches", "Try other words, or take the filter off.", Modifier.padding(top = 32.dp)) {
        TextButton(onClick = onShowAll) { Text("Show everything") }
    }
}

/** A poster in the grid; on the wishlist, with a button to start it. */
@Composable
private fun Tile(
    item: Item,
    actions: ShelfActions,
) {
    Column {
        PosterCard(item.title, item.year, onClick = { actions.open(item) }, favorite = item.favorite)
        if (item.status == Status.WISHLIST) {
            FilledTonalButton(
                onClick = { actions.startWatching(item) },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Start watching ${item.title}" },
                // Quiet: amber is kept for the one main action, Add.
                colors =
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.lumiere.track,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text("Start watching", style = MaterialTheme.typography.labelMedium, maxLines = 1) }
        }
    }
}

/** A title in the list: a small cover, its name, year and genres, and the heart. */
@Composable
private fun Line(
    item: Item,
    actions: ShelfActions,
) {
    val k = MaterialTheme.lumiere
    Card(
        onClick = { actions.open(item) },
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Row(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(item.title)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val about =
                    listOf(item.year?.toString().orEmpty(), item.draft.genres.joinToString(", "))
                        .filter { it.isNotEmpty() }
                        .joinToString(" · ")
                if (about.isNotEmpty()) {
                    Text(
                        about,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (item.status == Status.WISHLIST) {
                IconButton(onClick = { actions.startWatching(item) }) {
                    Icon(painterResource(R.drawable.ic_play_arrow), "Start watching ${item.title}")
                }
            }
            IconButton(onClick = { actions.favorite(item) }) {
                if (item.favorite) {
                    Icon(painterResource(R.drawable.ic_favorite_fill), "Remove ${item.title} from favourites", tint = k.accentInk)
                } else {
                    Icon(painterResource(R.drawable.ic_favorite), "Add ${item.title} to favourites")
                }
            }
        }
    }
}

// The list's cover: the title's own colour, until there are posters.
@Composable
private fun Thumb(title: String) {
    Box(
        Modifier
            .width(44.dp)
            .height(64.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(Color.hsl(titleHue(title), 0.42f, 0.28f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_movie), null, Modifier.size(20.dp), tint = MaterialTheme.lumiere.onHero.copy(alpha = 0.5f))
    }
}
