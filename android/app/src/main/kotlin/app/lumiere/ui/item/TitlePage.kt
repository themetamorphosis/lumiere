package app.lumiere.ui.item

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.R
import app.lumiere.core.library.Library
import app.lumiere.core.media.Catalogue
import app.lumiere.core.media.Fetched
import app.lumiere.core.media.Problem
import app.lumiere.core.media.TitleDetails
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.ShowState
import app.lumiere.core.rules.runtimeText
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.Loaded
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.RoundButton
import app.lumiere.ui.common.Segments
import app.lumiere.ui.common.card
import app.lumiere.ui.common.fadingBack
import app.lumiere.ui.common.rememberPicture
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.time.LocalDate

/** What can be done on a title's page. */
class TitleActions(
    val edit: (Item) -> Unit,
    val favorite: () -> Unit,
    val status: (Status) -> Unit,
    val close: () -> Unit,
    /** Reads a show's episodes if the phone's list is missing or old, and says why it could not. */
    val refresh: suspend (Item) -> Problem?,
    val write: Write,
)

/**
 * One title, full screen: its artwork fading into the page, its name and facts,
 * where it stands, and your notes. A title that is gone closes its page.
 */
@Composable
fun TitlePage(
    id: String,
    library: Library,
    catalogue: Catalogue,
    actions: TitleActions,
) {
    val revision by library.changes.collectAsStateWithLifecycle()
    var item by remember(id) { mutableStateOf<Item?>(null) }
    LaunchedEffect(id, revision) {
        val found = library.item(id)
        if (found == null) actions.close() else item = found
    }
    // Only a TMDB title has a page in the catalogue; offline, it is the one read last time.
    val details by produceState<TitleDetails?>(null, item?.draft?.tmdbId) {
        val known = item ?: return@produceState
        val tmdbId = known.draft.tmdbId ?: return@produceState
        value = (catalogue.details(tmdbId, known.mediaType) as? Fetched.Ok)?.value?.value
    }
    val show by produceState(ShowState(), id, library, revision) { value = library.show(id) }
    var problem by remember(id) { mutableStateOf<Problem?>(null) }
    // The season looked at; null follows the next episode.
    var season by rememberSaveable(id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(item?.id, item?.draft?.seasons) { item?.let { problem = actions.refresh(it) } }
    // It takes every touch, so none reaches the page it covers.
    Box(
        Modifier
            .fillMaxSize()
            .fadingBack(actions.close)
            .background(MaterialTheme.colorScheme.surface)
            .pointerInput(Unit) {},
    ) {
        // Read from the phone in a moment: a spinner would only flash inside the fade.
        Loaded(item, waiting = {}) { known ->
            Details(known, details, actions) {
                if (known.mediaType != MediaType.MOVIE) {
                    episodes(known, show, LocalDate.now(), problem, season, { season = it }, actions.write)
                }
            }
        }
    }
}

private fun MediaType.one(): String =
    when (this) {
        MediaType.MOVIE -> "Movie"
        MediaType.TV -> "TV show"
        MediaType.ANIME -> "Anime"
    }

@Composable
private fun Details(
    item: Item,
    details: TitleDetails?,
    actions: TitleActions,
    episodes: LazyListScope.() -> Unit,
) {
    val k = MaterialTheme.lumiere
    // The buttons at the top are glass over the artwork itself.
    val artwork = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("title-page")) {
            item(key = "art", contentType = "art") {
                Box(Modifier.fillMaxWidth().height(470.dp)) {
                    Artwork(
                        item.title,
                        rememberPicture(item.poster ?: item.backdrop),
                        Modifier.fillMaxSize().layerBackdrop(artwork).fadingOut(),
                    )
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            listOfNotNull(item.mediaType.one(), item.year?.toString()).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            item.title,
                            style = MaterialTheme.typography.headlineLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp).semantics { heading() },
                        )
                        Row(
                            Modifier.padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOfNotNull(item.draft.genres.firstOrNull(), item.draft.runtime?.let(::runtimeText)).forEach { Fact(it) }
                            RoundButton(
                                if (item.favorite) R.drawable.ic_favorite_fill else R.drawable.ic_favorite,
                                if (item.favorite) "Remove from favourites" else "Add to favourites",
                                actions.favorite,
                            )
                        }
                    }
                }
            }
            item(key = "head", contentType = "head") {
                Part(Modifier.padding(top = 20.dp)) {
                    Segments(Status.entries, item.status, { it.label }, actions.status)
                    item.draft.description?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 6.dp))
                    }
                    if (item.mediaType == MediaType.MOVIE && item.timesWatched > 0) Rewatches(item, actions.write)
                }
            }
            episodes()
            item(key = "rest", contentType = "rest") {
                Part(Modifier.navigationBarsPadding().padding(bottom = 20.dp)) {
                    item.draft.notes?.let {
                        Panel {
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                                Text(
                                    "Your notes",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    details?.let { AboutTitle(it) }
                    if (item.status != Status.WATCHED) {
                        PrimaryButton(
                            onClick = { actions.status(Status.WATCHED) },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        ) { Text("Mark as watched") }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RoundButton(R.drawable.ic_arrow_back, "Back", actions.close, over = artwork)
            RoundButton(R.drawable.ic_edit, "Edit", { actions.edit(item) }, over = artwork)
        }
    }
}

// A stretch of the page under the artwork.
@Composable
private fun Part(
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 7.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
    content = content,
)

// The artwork thins away into the page, so it ends without an edge.
private fun Modifier.fadingOut(): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(0.45f to Color.Black, 0.82f to Color.Black.copy(alpha = 0.14f), 1f to Color.Transparent),
            blendMode = BlendMode.DstIn,
        )
    }

@Composable
private fun Fact(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        modifier = Modifier.card().padding(horizontal = 16.dp, vertical = 9.dp),
    )
}
