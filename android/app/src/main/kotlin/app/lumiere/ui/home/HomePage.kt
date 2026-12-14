package app.lumiere.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.R
import app.lumiere.core.dash.Dashboard
import app.lumiere.core.dash.dashboard
import app.lumiere.core.library.HomeFeed
import app.lumiere.core.library.Library
import app.lumiere.core.library.ShelfView
import app.lumiere.core.library.homeFeed
import app.lumiere.core.media.Problem
import app.lumiere.core.model.Item
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.rules.runtimeText
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.Loaded
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.LocalBarSpace
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.RoundButton
import app.lumiere.ui.common.rememberPicture
import app.lumiere.ui.theme.lumiere
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** What can be done from Home. */
class HomeActions(
    val open: (Item) -> Unit,
    val add: () -> Unit,
    val more: () -> Unit,
    val markWatched: (Item) -> Unit,
    val startWatching: (Item) -> Unit,
    /** Ticks a show's next episode. */
    val next: (Item, EpisodeRef) -> Unit,
    val refresh: suspend (Item) -> Problem?,
)

// How many titles can be swiped through.
private const val SPOTLIGHT = 8

/**
 * Home: one title at a time, large, on a solid card, with the one thing to do
 * with it. Swipe for the next. The scenery takes the title's colour. Below it,
 * the dashboard; [onShow] opens the shelf behind one of its numbers.
 */
@Composable
fun HomePage(
    library: Library,
    online: () -> Boolean,
    actions: HomeActions,
    onShow: (ShelfView) -> Unit,
) {
    val revision by library.changes.collectAsStateWithLifecycle()
    val read by produceState<Pair<HomeFeed, Dashboard>?>(null, library, revision) {
        value = library.homeFeed(SPOTLIGHT) to library.dashboard(System.currentTimeMillis(), ZoneId.systemDefault())
    }
    val items = read?.first?.items.orEmpty()
    // The shows under way may have new episodes, which only their lists know.
    val watching =
        read
            ?.second
            ?.continueWatching
            .orEmpty()
    val connected = online()
    LaunchedEffect(watching.map { it.id }, connected) {
        if (connected) watching.forEach { val _ = actions.refresh(it) }
    }
    val scroll = rememberScrollState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { items.size }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .testTag("home")
                // Only once there is something to scroll, so a restored position is not cut short.
                .then(if (read == null) Modifier else Modifier.verticalScroll(scroll))
                .statusBarsPadding()
                .padding(top = 14.dp, bottom = LocalBarSpace.current + 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(R.drawable.ic_more_horiz, "More", actions.more)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        "LUMIÈRE",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.42.em,
                    )
                }
                RoundButton(R.drawable.ic_add, "Add", actions.add)
            }
            if (!online()) OfflineBanner(Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp))
            Loaded(read, waiting = { Loading(Modifier.fillMaxWidth().padding(top = 160.dp)) }) { (feed, dashboard) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val status = feed.status
                    if (status == null) {
                        EmptyState(
                            R.drawable.ic_movie,
                            "Your library starts here",
                            "Add a film, series or anime. It stays on this phone and works offline.",
                            Modifier.padding(top = 96.dp),
                        ) { PrimaryButton(onClick = actions.add) { Text("Add a title") } }
                    } else {
                        Spotlight(status, items, pager, actions)
                        DashboardSections(dashboard, actions.open, actions.next, onShow) {
                            scope.launch { context.startActivity(withContext(Dispatchers.IO) { statsShare(context, dashboard) }) }
                        }
                    }
                }
            }
        }
    }
}

private fun headline(status: Status): Pair<String, String> =
    when (status) {
        Status.WATCHING -> "Pick up where" to "you left off"
        Status.WISHLIST -> "Ready when" to "you are"
        Status.WATCHED -> "Lately" to "you watched"
    }

@Composable
private fun Spotlight(
    status: Status,
    items: List<Item>,
    pager: PagerState,
    actions: HomeActions,
) {
    val (lead, rest) = headline(status)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = 18.dp)
            .semantics(mergeDescendants = true) { heading() },
    ) {
        Text(
            lead,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Light,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(rest, style = MaterialTheme.typography.headlineMedium)
    }
    HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 26.dp), pageSpacing = 10.dp) { page ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { HeroCard(items[page], actions) }
    }
    if (items.size > 1) {
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(items.size) { i ->
                val on = i == pager.currentPage
                val ink = MaterialTheme.colorScheme.onSurface
                Box(
                    Modifier
                        .width(if (on) 18.dp else 6.dp)
                        .height(6.dp)
                        .background(ink.copy(alpha = if (on) 0.9f else 0.3f), CircleShape),
                )
            }
        }
    }
}

/** The title's artwork, name and facts on a solid card, with one button. */
@Composable
private fun HeroCard(
    item: Item,
    actions: HomeActions,
) {
    val k = MaterialTheme.lumiere
    val (label, act) =
        when (item.status) {
            Status.WATCHING -> "Mark as watched" to actions.markWatched
            Status.WISHLIST -> "Start watching" to actions.startWatching
            Status.WATCHED -> "See details" to actions.open
        }
    Column(
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(k.paper)
            .clickable { actions.open(item) }
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(
            item.title,
            rememberPicture(item.poster, 300.dp),
            Modifier
                .fillMaxWidth(0.72f)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(30.dp))
                .testTag("spotlight-art"),
        )
        Text(
            item.title,
            style = MaterialTheme.typography.titleLarge,
            color = k.onPaper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 14.dp),
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item.facts().forEach { fact ->
                Text(
                    fact,
                    style = MaterialTheme.typography.labelMedium,
                    color = k.onPaperMuted,
                    maxLines = 1,
                    modifier =
                        Modifier
                            .border(1.dp, k.onPaperMuted.copy(alpha = 0.4f), CircleShape)
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                )
            }
        }
        Button(
            onClick = { act(item) },
            modifier = Modifier.padding(top = 14.dp).fillMaxWidth(0.76f).height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = k.onPaper, contentColor = k.paper),
        ) { Text(label) }
    }
}

/** A title in a few words: its first genre, its year, how long it runs. */
internal fun Item.facts(): List<String> = listOfNotNull(draft.genres.firstOrNull(), year?.toString(), draft.runtime?.let(::runtimeText))
