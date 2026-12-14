package app.lumiere.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.R
import app.lumiere.core.library.Library
import app.lumiere.core.library.Shelf
import app.lumiere.core.library.ShelfView
import app.lumiere.core.library.Sort
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.progress.Progress
import app.lumiere.core.progress.ShowState
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.Loaded
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.LocalBarSpace
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PageTitle
import app.lumiere.ui.common.PosterCard
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.ProgressNote
import app.lumiere.ui.common.RoundButton
import app.lumiere.ui.common.Segments
import app.lumiere.ui.common.card
import app.lumiere.ui.common.rememberPicture
import app.lumiere.ui.theme.PosterShape
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.time.LocalDate

/** What can be done from a shelf. */
class ShelfActions(
    val add: (ShelfView) -> Unit,
    val open: (Item) -> Unit,
    val favorite: (Item) -> Unit,
    val startWatching: (Item) -> Unit,
    /** Ticks a show's next episode. */
    val next: (Item, EpisodeRef) -> Unit,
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
    val shows by produceState(emptyMap<String, ShowState>(), library, revision) { value = library.shows() }
    val today = LocalDate.now()
    val scroll = rememberLazyGridState()
    var searching by rememberSaveable { mutableStateOf(false) }
    // Words being searched for always have their field on screen.
    val field = searching || v.search.isNotEmpty()
    val padding =
        PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 14.dp,
            bottom = LocalBarSpace.current + 24.dp,
        )
    val header: @Composable () -> Unit = {
        PageTitle(title, onBack, lead = "Your") {
            RoundButton(R.drawable.ic_search, "Search", {
                searching = !field
                if (field) view.value = view.value.copy(search = "")
            })
            RoundButton(R.drawable.ic_add, "Add", { actions.add(view.value) }, solid = true)
        }
    }
    val menu = remember(view) { FilterMenu(view) }
    val behind = rememberLayerBackdrop()
    // The page is only recorded while a menu is there to bend it, so scrolling pays nothing for it.
    val recorded = if (menu.held == null) Modifier else Modifier.layerBackdrop(behind).background(MaterialTheme.colorScheme.surface)
    Box(Modifier.fillMaxSize().onGloballyPositioned { menu.page = it }) {
        Box(Modifier.fillMaxSize().then(recorded)) {
            // Drawn only until the first read, so a restored scroll position finds its rows.
            Loaded(read, waiting = { Waiting(padding, header) }) { shelf ->
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (v.grid) 100.dp else 320.dp),
                    modifier = Modifier.fillMaxSize().testTag("shelf"),
                    state = scroll,
                    contentPadding = padding,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    wide("title") { header() }
                    if (!online()) wide("offline") { OfflineBanner() }
                    if (field) wide("search") { Search(view) }
                    wide("types") {
                        Segments(
                            MediaType.entries,
                            v.mediaType,
                            { it.label },
                            { view.value = view.value.copy(mediaType = it) },
                            height = 56.dp,
                            option = { Modifier.holdFilters(menu, it) },
                            note = { if (it == v.mediaType) FilterNote(v) },
                        )
                    }
                    wide("controls") { Controls(view, shelf) }
                    if (shelf.total == 0) {
                        wide("empty") { EmptyShelf(v) { actions.add(v) } }
                    } else if (shelf.matching == 0) {
                        wide("none") { NothingMatches { view.value = view.value.widened() } }
                    } else {
                        items(shelf.items, key = { it.id }, contentType = { v.grid }) { item ->
                            val progress = shows[item.id]?.progress(item.draft.running, today)
                            if (v.grid) Tile(item, progress, actions) else Line(item, progress, actions)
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
        }
        FilterMenuLayer(menu, behind)
    }
}

// A row of its own, across all the columns.
private fun LazyGridScope.wide(
    key: String,
    content: @Composable () -> Unit,
) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** Never a blank screen: the title stays while the shelf is read. */
@Composable
private fun Waiting(
    padding: PaddingValues,
    header: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(padding)) {
        header()
        Loading(Modifier.fillMaxSize())
    }
}

@Composable
private fun Search(view: MutableState<ShelfView>) {
    val words = view.value.search
    TextField(
        value = words,
        onValueChange = { view.value = view.value.copy(search = it) },
        modifier = Modifier.fillMaxWidth().card(),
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
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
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
        // Nothing to count, sort or lay out on an empty shelf.
        if (shelf.total > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (shelf.matching == 1) "1 title" else "${shelf.matching} titles",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 6.dp),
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

/** What the chosen tab is narrowed to, so the choice shows with its menu put away. */
@Composable
private fun FilterNote(view: ShelfView) {
    val ink = MaterialTheme.colorScheme.onPrimary
    val library = view.status != Status.WISHLIST
    if (!library && !view.favoritesOnly) return
    val note = if (view.favoritesOnly) "Favourites" else view.status.label
    Text(note, style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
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
    progress: Progress?,
    actions: ShelfActions,
) {
    var held by remember { mutableStateOf(false) }
    Column {
        PosterCard(
            item.title,
            item.year,
            onClick = { actions.open(item) },
            favorite = item.favorite,
            poster = rememberPicture(item.poster, 120.dp),
            progress = progress,
            finished = item.status == Status.WATCHED,
            onHold = { held = true },
        )
        NextEpisode(item, progress, held, { held = false }, actions)
        if (item.status == Status.WISHLIST) {
            OutlinedButton(
                onClick = { actions.startWatching(item) },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Start watching ${item.title}" },
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text("Start watching", style = MaterialTheme.typography.labelMedium, maxLines = 1) }
        }
    }
}

/** A title in the list: a small cover, its name, year and genres, and the heart. */
@Composable
private fun Line(
    item: Item,
    progress: Progress?,
    actions: ShelfActions,
) {
    var held by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.lumiere.glass)
            .combinedClickable(onLongClick = { held = true }) { actions.open(item) }
            .padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(item.title, rememberPicture(item.poster, 48.dp), Modifier.width(48.dp).height(68.dp).clip(MaterialTheme.shapes.extraSmall))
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
            ProgressNote(progress, item.status == Status.WATCHED, Modifier.padding(top = 4.dp, end = 12.dp))
            NextEpisode(item, progress, held, { held = false }, actions)
        }
        if (item.status == Status.WISHLIST) {
            IconButton(onClick = { actions.startWatching(item) }) {
                Icon(painterResource(R.drawable.ic_play_arrow), "Start watching ${item.title}")
            }
        }
        IconButton(onClick = { actions.favorite(item) }) {
            if (item.favorite) {
                Icon(painterResource(R.drawable.ic_favorite_fill), "Remove ${item.title} from favourites")
            } else {
                Icon(painterResource(R.drawable.ic_favorite), "Add ${item.title} to favourites")
            }
        }
    }
}

/** What holding a show offers: ticking its next episode. */
@Composable
private fun NextEpisode(
    item: Item,
    progress: Progress?,
    held: Boolean,
    close: () -> Unit,
    actions: ShelfActions,
) {
    val next = progress?.next?.ref ?: return
    DropdownMenu(expanded = held, onDismissRequest = close) {
        DropdownMenuItem(
            text = { Text("+1 · ${next.label}") },
            onClick = {
                close()
                actions.next(item, next)
            },
        )
    }
}
