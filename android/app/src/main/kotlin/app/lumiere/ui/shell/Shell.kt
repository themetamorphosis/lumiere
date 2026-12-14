package app.lumiere.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import app.lumiere.AppGraph
import app.lumiere.Notice
import app.lumiere.core.library.SaveResult
import app.lumiere.core.library.ShelfView
import app.lumiere.core.media.CatalogueTitle
import app.lumiere.core.media.Problem
import app.lumiere.core.media.draft
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.nav.Place
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.account.AccountSettings
import app.lumiere.ui.admin.AdminPage
import app.lumiere.ui.assistant.AssistantPage
import app.lumiere.ui.common.Fading
import app.lumiere.ui.common.LocalBarSpace
import app.lumiere.ui.common.fade
import app.lumiere.ui.data.DataPage
import app.lumiere.ui.discover.DiscoverPage
import app.lumiere.ui.home.HomeActions
import app.lumiere.ui.home.HomePage
import app.lumiere.ui.item.AskAll
import app.lumiere.ui.item.Editing
import app.lumiere.ui.item.EditingSaver
import app.lumiere.ui.item.ItemSheet
import app.lumiere.ui.item.TitleActions
import app.lumiere.ui.item.TitlePage
import app.lumiere.ui.item.Write
import app.lumiere.ui.library.ShelfActions
import app.lumiere.ui.library.ShelfPage
import app.lumiere.ui.library.rememberShelfView
import app.lumiere.ui.share.ShareLinksPage
import app.lumiere.ui.social.SocialPage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch

// The tab bar (68) and the space around it.
private val BAR_SPACE = 88.dp

/** The back stack, kept across process death by the places' names. */
private val StackSaver =
    listSaver<SnapshotStateList<Place>, String>(
        save = { stack -> stack.map { it.name } },
        restore = { names -> names.map(Place::valueOf).toMutableStateList() },
    )

/**
 * The app once a mode is chosen: the mode's four places in a floating glass tab
 * bar on phones (a rail on tablets), with a title's own page over them when one
 * is opened. Choosing a place starts again from Home, so back always leads Home
 * before it leaves the app; More opens from Home and Home stays chosen.
 * [theme] is read, not passed: a page's content is kept once built, so a plain
 * value would go stale there.
 */
@Composable
fun Shell(
    graph: AppGraph,
    mode: AppMode,
    theme: () -> ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    onSignIn: () -> Unit,
) {
    val library = graph.library(mode)
    val bar = Place.bar(mode)
    val stack = rememberSaveable(mode, saver = StackSaver) { mutableStateListOf(Place.Home) }
    val layout = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfoV2())
    val phone = layout == NavigationSuiteType.NavigationBar
    val top = stack.last { it in bar }
    val libraryView = rememberShelfView(Status.WATCHED)
    val wishlistView = rememberShelfView(Status.WISHLIST)
    val account by graph.session.account.collectAsStateWithLifecycle()
    val isAdmin = account?.admin == true
    val online by graph.online.collectAsStateWithLifecycle(true)
    var editing by rememberSaveable(stateSaver = EditingSaver) { mutableStateOf<Editing?>(null) }
    // The title whose page is open, if any.
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    // Keeps each place's scroll while a title's page covers them.
    val places = rememberSaveableStateHolder()

    // A show just set to Watched by hand, while it is asked about its episodes.
    var finished by rememberSaveable { mutableStateOf<String?>(null) }
    val refresh: suspend (Item) -> Problem? = remember(graph, mode) { { graph.shows(mode).refresh(it) } }

    // A change made on a title, and why if it was refused.
    val write: Write =
        remember(graph, library) {
            { change ->
                graph.scope.launch {
                    val result = library.change()
                    if (result is SaveResult.Refused) graph.notice.value = Notice(result.message)
                }
            }
        }

    fun askAboutEpisodes(item: Item) {
        if (item.status == Status.WATCHED && item.mediaType != MediaType.MOVIE) finished = item.id
    }

    // A new status, or why it could not be given (offline in Account mode, say).
    fun status(
        id: String,
        status: Status,
        moved: String? = null,
    ) {
        graph.scope.launch {
            val result = library.setStatus(id, status)
            val said = if (result is SaveResult.Refused) result.message else moved
            said?.let { graph.notice.value = Notice(it) }
            if (result is SaveResult.Saved) askAboutEpisodes(result.item)
        }
    }

    fun tick(
        item: Item,
        episode: EpisodeRef,
    ) = write { tick(item.id, episode) }

    fun move(
        item: Item,
        status: Status,
    ) = status(item.id, status, "${item.title} moved to ${status.label}")

    val shelves =
        remember(graph) {
            ShelfActions(
                add = { editing = Editing(null, it.mediaType, it.status) },
                open = { viewing = it.id },
                favorite = { graph.scope.launch { library.toggleFavorite(it.id) } },
                startWatching = { move(it, Status.WATCHING) },
                next = ::tick,
            )
        }
    val home =
        remember(graph, stack) {
            HomeActions(
                open = { viewing = it.id },
                add = { editing = Editing(null, MediaType.MOVIE, Status.WATCHING) },
                more = { stack.add(Place.More) },
                markWatched = { move(it, Status.WATCHED) },
                startWatching = { move(it, Status.WATCHING) },
                next = ::tick,
                refresh = refresh,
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

    // A title kept from Discover.
    fun keep(
        title: CatalogueTitle,
        status: Status,
    ) {
        graph.scope.launch {
            val result = library.add(title.draft(status))
            graph.notice.value =
                when (result) {
                    is SaveResult.Duplicate -> Notice("You already have ${title.title}, marked ${result.existing.status.label}")
                    is SaveResult.Refused -> Notice(result.message)
                    else -> Notice("Added ${title.title} to your ${if (status == Status.WISHLIST) "wishlist" else "library"}")
                }
        }
    }

    fun delete(id: String) {
        viewing = null
        graph.scope.launch {
            library.delete(id)?.let { graph.notice.value = Notice("Deleted ${it.title}", undo = it) }
        }
    }

    fun select(place: Place) {
        stack.clear()
        stack.add(Place.Home)
        if (place != Place.Home) stack.add(place)
    }

    // The shelf behind one of Home's numbers.
    fun show(view: ShelfView) {
        val wished = view.status == Status.WISHLIST
        (if (wished) wishlistView else libraryView).value = view
        select(if (wished) Place.Wishlist else Place.Library)
    }

    // Friends' messages waiting, over the Social place; only an account has any.
    val unread by graph.social.unread.collectAsStateWithLifecycle()

    fun Place.badge() = if (this == Place.Social) unread else 0

    // Checks for new messages every 15 seconds, only while the app is in front.
    if (mode == AppMode.Account) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { graph.social.poll() } }
    }

    val open = viewing
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            // Any touch counts as use, which keeps the checking going.
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    graph.social.touch()
                }
            }
        },
    ) {
        // The places stay built under a title's page, so coming back has nothing to rebuild.
        // Covered, they are hidden from a screen reader.
        Box(if (open == null) Modifier else Modifier.clearAndSetSemantics {}) {
            places.SaveableStateProvider("places") {
                NavigationSuiteScaffold(
                    // Phones get the floating bar below; tablets keep the rail.
                    layoutType = if (phone) NavigationSuiteType.None else layout,
                    navigationSuiteColors =
                        NavigationSuiteDefaults.colors(navigationRailContainerColor = MaterialTheme.colorScheme.surface),
                    navigationSuiteItems = {
                        bar.forEach { place ->
                            item(
                                selected = place == top,
                                onClick = { select(place) },
                                icon = {
                                    BadgedBox(badge = { if (place.badge() > 0) Badge { Text("${place.badge()}") } }) {
                                        Icon(painterResource(place.icon(place == top)), null)
                                    }
                                },
                                label = { Text(place.title) },
                            )
                        }
                    },
                ) {
                    // The pages are recorded so the floating bar can bend them as they scroll under it.
                    val glass = rememberLayerBackdrop()
                    Box {
                        Box(Modifier.fillMaxSize().layerBackdrop(glass).background(MaterialTheme.colorScheme.surface)) {
                            CompositionLocalProvider(LocalBarSpace provides if (phone) BAR_SPACE else 0.dp) {
                                NavDisplay(
                                    backStack = stack,
                                    onBack = { stack.removeAt(stack.lastIndex) },
                                    transitionSpec = { fade() },
                                    popTransitionSpec = { fade() },
                                    predictivePopTransitionSpec = { fade() },
                                    entryProvider = { place ->
                                        NavEntry(place) {
                                            // Not in the bar, so it was opened from a page and can go back to it.
                                            val back: (() -> Unit)? =
                                                if (place in bar) null else ({ stack.removeAt(stack.lastIndex) })
                                            when (place) {
                                                Place.Home -> {
                                                    HomePage(library, { online }, home, ::show)
                                                }

                                                Place.Library -> {
                                                    ShelfPage(place.title, libraryView, library, { online }, shelves, back)
                                                }

                                                Place.Wishlist -> {
                                                    ShelfPage(place.title, wishlistView, library, { online }, shelves, back)
                                                }

                                                Place.More -> {
                                                    MorePage(
                                                        mode,
                                                        isAdmin,
                                                        theme,
                                                        onTheme,
                                                        { stack.add(it) },
                                                        back,
                                                        { AccountSettings(graph, mode, onSignIn) },
                                                    ) {
                                                        CatalogueSettings(graph.prefs, graph.scope)
                                                        UpdateRow(graph.updater)
                                                    }
                                                }

                                                Place.Data -> {
                                                    DataPage(graph, mode, back)
                                                }

                                                Place.Share -> {
                                                    ShareLinksPage(graph, { online }, back)
                                                }

                                                Place.Assistant -> {
                                                    AssistantPage(graph, { online }, back)
                                                }

                                                Place.Admin -> {
                                                    AdminPage(graph, { online }, back)
                                                }

                                                Place.Discover -> {
                                                    DiscoverPage(
                                                        graph.catalogue,
                                                        { online },
                                                        ::keep,
                                                        { stack.add(Place.More) },
                                                        back,
                                                    )
                                                }

                                                // Social: the one place left, so the `when` needs no branch for what cannot happen.
                                                else -> {
                                                    SocialPage(graph, { online }, back)
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                        if (phone) {
                            TabBar(
                                bar.map { place ->
                                    TabItem(place.title, place.icon(), place.icon(true), place == top, { select(place) }, place.badge())
                                },
                                glass,
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp),
                            )
                        }
                    }
                }
            }
        }
        // A title's page covers them, and fades away again on the way back.
        Fading(open, Modifier.fillMaxSize(), key = { it == null }) { title ->
            if (title != null) {
                TitlePage(
                    title,
                    library,
                    graph.catalogue,
                    TitleActions(
                        edit = { editing = Editing(it.id, it.mediaType, it.status) },
                        favorite = { graph.scope.launch { library.toggleFavorite(title) } },
                        status = { status(title, it) },
                        close = { viewing = null },
                        refresh = refresh,
                        write = write,
                    ),
                )
            }
        }
        Notices(
            graph.notice,
            onUndo = { graph.scope.launch { library.restore(it) } },
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (phone && open == null) BAR_SPACE else 8.dp),
        )
    }
    finished?.let { id -> AskAll(id, library, refresh, write) { finished = null } }
    editing?.let { sheet ->
        ItemSheet(
            sheet,
            library,
            graph.catalogue,
            graph.scope,
            onSaved = {
                editing = null
                if (sheet.id == null) {
                    added(it, sheet.status)
                } else if (sheet.status != Status.WATCHED) {
                    askAboutEpisodes(it)
                }
            },
            onDelete = {
                editing = null
                delete(it)
            },
            onClose = { editing = null },
        )
    }
}
