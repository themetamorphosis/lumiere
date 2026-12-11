package app.lumiere.ui.shell

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import app.lumiere.AppGraph
import app.lumiere.Notice
import app.lumiere.core.model.Item
import app.lumiere.core.model.Status
import app.lumiere.core.nav.Place
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.common.LocalBarSpace
import app.lumiere.ui.item.Editing
import app.lumiere.ui.item.EditingSaver
import app.lumiere.ui.item.ItemSheet
import app.lumiere.ui.library.ShelfActions
import app.lumiere.ui.library.ShelfPage
import app.lumiere.ui.library.rememberShelfView
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch

// Pages cross-fade both ways, and a back swipe fades too (never the shrinking card).
private const val FADE_MS = 220

private fun fade() = fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS))

// The pill bar (68) and the space around it (16).
private val BAR_SPACE = 84.dp

/** The back stack, kept across process death by the places' names. */
private val StackSaver =
    listSaver<SnapshotStateList<Place>, String>(
        save = { stack -> stack.map { it.name } },
        restore = { names -> names.map(Place::valueOf).toMutableStateList() },
    )

/**
 * The app once a mode is chosen: the mode's five places in a floating glass
 * pill on phones (a rail on tablets). Choosing a place starts again from Home,
 * so back always leads Home before it leaves the app; a place opened from
 * More stacks on it, and More stays chosen. [theme] is read, not passed: a
 * page's content is kept once built, so a plain value would go stale there.
 */
@Composable
fun Shell(
    graph: AppGraph,
    mode: AppMode,
    theme: () -> ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    onChooseAgain: () -> Unit,
) {
    val bar = Place.bar(mode)
    val stack = rememberSaveable(mode, saver = StackSaver) { mutableStateListOf(Place.Home) }
    val layout = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfoV2())
    val phone = layout == NavigationSuiteType.NavigationBar
    val top = stack.last { it in bar }
    val libraryView = rememberShelfView(Status.WATCHED)
    val wishlistView = rememberShelfView(Status.WISHLIST)
    val online by graph.online.collectAsStateWithLifecycle(true)
    var editing by rememberSaveable(stateSaver = EditingSaver) { mutableStateOf<Editing?>(null) }
    val actions =
        remember(graph) {
            ShelfActions(
                add = { editing = Editing(null, it.mediaType, it.status) },
                open = { editing = Editing(it.id, it.mediaType, it.status) },
                favorite = { graph.scope.launch { graph.library.toggleFavorite(it.id) } },
                startWatching = {
                    graph.scope.launch {
                        graph.library.setStatus(it.id, Status.WATCHING)
                        graph.notice.value = Notice("${it.title} moved to Watching")
                    }
                },
            )
        }

    // A new title: turn its shelf to it, and say where it went if that is not the shelf it was added from.
    fun added(
        item: Item,
        from: Status,
    ) {
        val wished = item.status == Status.WISHLIST
        val view = if (wished) wishlistView else libraryView
        view.value = view.value.showing(item)
        if (wished != (from == Status.WISHLIST)) {
            graph.notice.value = Notice("Added ${item.title} to your ${if (wished) "wishlist" else "library"}")
        }
    }

    fun delete(id: String) {
        graph.scope.launch {
            graph.library.delete(id)?.let { graph.notice.value = Notice("Deleted ${it.title}", undo = it) }
        }
    }

    fun select(place: Place) {
        stack.clear()
        stack.add(Place.Home)
        if (place != Place.Home) stack.add(place)
    }

    NavigationSuiteScaffold(
        // Phones get the floating pill below; tablets keep the rail.
        layoutType = if (phone) NavigationSuiteType.None else layout,
        navigationSuiteColors = NavigationSuiteDefaults.colors(navigationRailContainerColor = MaterialTheme.colorScheme.surface),
        navigationSuiteItems = {
            bar.forEach { place ->
                item(
                    selected = place == top,
                    onClick = { select(place) },
                    icon = { Icon(painterResource(place.icon(place == top)), place.title) },
                    label = { Text(place.title) },
                )
            }
        },
    ) {
        // The pages are recorded so the floating bar can bend them as they scroll under it.
        val glass = rememberLayerBackdrop()
        Box {
            Box(Modifier.fillMaxSize().layerBackdrop(glass)) {
                CompositionLocalProvider(LocalBarSpace provides if (phone) BAR_SPACE else 0.dp) {
                    NavDisplay(
                        backStack = stack,
                        onBack = { stack.removeAt(stack.lastIndex) },
                        transitionSpec = { fade() },
                        popTransitionSpec = { fade() },
                        predictivePopTransitionSpec = { fade() },
                        entryProvider = { place ->
                            NavEntry(place) {
                                // Opened from More rather than the bar, so it can go back there.
                                val back: (() -> Unit)? = if (place in bar) null else ({ stack.removeAt(stack.lastIndex) })
                                when (place) {
                                    Place.Library -> {
                                        ShelfPage(place.title, libraryView, graph.library, { online }, actions, back)
                                    }

                                    Place.Wishlist -> {
                                        ShelfPage(place.title, wishlistView, graph.library, { online }, actions, back)
                                    }

                                    Place.More -> {
                                        MorePage(mode, theme, onTheme, { stack.add(it) }, onChooseAgain)
                                    }

                                    else -> {
                                        EmptyPlacePage(place, { online }, back)
                                    }
                                }
                            }
                        },
                    )
                }
            }
            Notices(
                graph.notice,
                onUndo = { graph.scope.launch { graph.library.restore(it) } },
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    // Above the bar and the Add button.
                    .padding(bottom = (if (phone) BAR_SPACE else 0.dp) + 72.dp),
            )
            if (phone) {
                FloatingPillBar(
                    bar.map { place -> PillItem(place.title, place.icon(), place.icon(true), place == top) { select(place) } },
                    glass,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                )
            }
        }
    }
    editing?.let { open ->
        ItemSheet(
            open,
            graph.library,
            graph.scope,
            onSaved = {
                editing = null
                if (open.id == null) added(it, open.status)
            },
            onDelete = {
                editing = null
                delete(it)
            },
            onClose = { editing = null },
        )
    }
}
