package app.lumiere.ui.item

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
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
import app.lumiere.core.media.TitleDetails
import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.rules.runtimeText
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.GlassButton
import app.lumiere.ui.common.Loaded
import app.lumiere.ui.common.LocalScene
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.Scene
import app.lumiere.ui.common.Segments
import app.lumiere.ui.common.glass
import app.lumiere.ui.common.rememberPicture
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/** What can be done on a title's page. */
class TitleActions(
    val edit: (Item) -> Unit,
    val favorite: () -> Unit,
    val status: (Status) -> Unit,
    val close: () -> Unit,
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
    BackHandler(onBack = actions.close)
    // Only a TMDB title has a page in the catalogue; offline, it is the one read last time.
    val details by produceState<TitleDetails?>(null, item?.draft?.tmdbId) {
        val known = item ?: return@produceState
        val tmdbId = known.draft.tmdbId ?: return@produceState
        value = (catalogue.details(tmdbId, known.mediaType) as? Fetched.Ok)?.value?.value
    }
    Scene(item?.title, Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Loaded(item) { Details(it, details, actions) }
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
) {
    val k = MaterialTheme.lumiere
    // The buttons at the top are glass over the artwork itself.
    val artwork = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().testTag("title-page").verticalScroll(rememberScrollState())) {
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
                        GlassButton(
                            if (item.favorite) R.drawable.ic_favorite_fill else R.drawable.ic_favorite,
                            if (item.favorite) "Remove from favourites" else "Add to favourites",
                            actions.favorite,
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Segments(Status.entries, item.status, { it.label }, actions.status)
                item.draft.description?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 6.dp))
                }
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
                    PrimaryButton(onClick = { actions.status(Status.WATCHED) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text("Mark as watched")
                    }
                }
            }
        }
        CompositionLocalProvider(LocalScene provides artwork) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                GlassButton(R.drawable.ic_arrow_back, "Back", actions.close, tint = k.artGlass, ink = k.onArt)
                GlassButton(R.drawable.ic_edit, "Edit", { actions.edit(item) }, tint = k.artGlass, ink = k.onArt)
            }
        }
    }
}

// The artwork thins away into the scenery, so it ends without an edge.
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
        modifier = Modifier.glass(CircleShape).padding(horizontal = 16.dp, vertical = 9.dp),
    )
}
