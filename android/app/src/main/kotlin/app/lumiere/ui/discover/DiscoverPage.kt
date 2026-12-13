package app.lumiere.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.media.Catalogue
import app.lumiere.core.media.CatalogueTitle
import app.lumiere.core.media.DECADES
import app.lumiere.core.media.DiscoverSort
import app.lumiere.core.media.Explore
import app.lumiere.core.media.Fetched
import app.lumiere.core.media.Found
import app.lumiere.core.media.ListRequest
import app.lumiere.core.media.Problem
import app.lumiere.core.media.agoText
import app.lumiere.core.media.genres
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.ui.common.EmptyState
import app.lumiere.ui.common.Loaded
import app.lumiere.ui.common.Loading
import app.lumiere.ui.common.LocalBarSpace
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PageTitle
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.PosterCard
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.SectionTitle
import app.lumiere.ui.common.Segments
import app.lumiere.ui.common.card
import app.lumiere.ui.common.rememberPreview
import app.lumiere.ui.item.Suggestions
import app.lumiere.ui.theme.PosterShape
import app.lumiere.ui.theme.lumiere

private typealias Listing = Fetched<Found<List<CatalogueTitle>>>

private const val MATCHES = 8

/**
 * Discover: search every title, or browse what is trending, popular and top
 * rated, then explore by genre, decade and order. What was read last is still
 * here offline.
 */
@Composable
fun DiscoverPage(
    catalogue: Catalogue,
    online: () -> Boolean,
    add: (CatalogueTitle, Status) -> Unit,
    openSettings: () -> Unit,
    onBack: (() -> Unit)?,
) {
    var explore by rememberSaveable(stateSaver = ExploreSaver) { mutableStateOf(Explore()) }
    var search by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable(stateSaver = OpenTitleSaver) { mutableStateOf<CatalogueTitle?>(null) }
    // Goes up to ask again after a failure.
    var attempt by remember { mutableIntStateOf(0) }
    val connected = online()
    val type = explore.type
    val trending by listing(catalogue, ListRequest.Trending(type), attempt, connected)
    val problem = (trending as? Fetched.Failed)?.problem
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("discover"),
            contentPadding =
                PaddingValues(
                    start = 24.dp,
                    end = 24.dp,
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 14.dp,
                    bottom = 24.dp + LocalBarSpace.current,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "title") { PageTitle("Discover", onBack) }
            if (!connected) item(key = "offline") { OfflineBanner(line = "Showing what was saved last time.") }
            item(key = "search") { SearchField(search) { search = it } }
            item(key = "type") { Segments(MediaType.entries, type, { it.label }, { explore = explore.of(it) }) }
            if (search.isNotBlank()) {
                item(key = "matches") { Suggestions(catalogue, type, search, MATCHES, "") { open = it } }
            } else if (problem == Problem.NO_SOURCE || problem == Problem.BAD_KEY) {
                item(key = "setup") {
                    EmptyState(R.drawable.ic_explore, "Nothing to browse yet", problem.message, Modifier.padding(top = 32.dp)) {
                        PrimaryButton(onClick = openSettings) { Text("Open settings") }
                    }
                }
            } else {
                val retry: () -> Unit = { attempt++ }
                item(key = "trending") { Row("Trending now", trending, retry) { open = it } }
                item(key = "popular") {
                    val popular by listing(catalogue, ListRequest.Popular(type), attempt, connected)
                    Row("Popular", popular, retry) { open = it }
                }
                item(key = "top") {
                    val top by listing(catalogue, ListRequest.TopRated(type), attempt, connected)
                    Row("Top rated", top, retry) { open = it }
                }
                item(key = "filters") { Filters(explore) { explore = it } }
                item(key = "explored") {
                    val explored by listing(catalogue, explore.request(), attempt, connected)
                    Row(null, explored, retry) { open = it }
                }
            }
        }
    }
    open?.let { title ->
        CatalogueSheet(
            title,
            catalogue,
            onAdd = {
                open = null
                add(title, it)
            },
            onClose = { open = null },
        )
    }
}

// A list from the catalogue, null while it is being fetched. Asked again when the network changes.
@Composable
private fun listing(
    catalogue: Catalogue,
    request: ListRequest,
    attempt: Int,
    connected: Boolean,
): State<Listing?> =
    produceState<Listing?>(null, request, attempt, connected) {
        value = null
        value = catalogue.list(request)
    }

@Composable
private fun SearchField(
    words: String,
    onChange: (String) -> Unit,
) {
    TextField(
        value = words,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().card(),
        singleLine = true,
        shape = CircleShape,
        placeholder = { Text("Search every title") },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        trailingIcon = {
            if (words.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) { Icon(painterResource(R.drawable.ic_close), "Clear search") }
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

/** A heading over posters that scroll sideways; shapes of posters while they are on their way. */
@Composable
private fun Row(
    heading: String?,
    listing: Listing?,
    retry: () -> Unit,
    onOpen: (CatalogueTitle) -> Unit,
) {
    Column {
        if (heading != null) SectionTitle(heading)
        Loaded(listing, waiting = { Loading(Modifier.fillMaxWidth().height(180.dp)) }) { answer ->
            Column {
                when (answer) {
                    is Fetched.Failed -> {
                        Note(answer.problem.message)
                        TextButton(onClick = retry) { Text("Try again") }
                    }

                    else -> {
                        val found = (answer as Fetched.Ok).value
                        if (found.stale != null) Note("Last updated ${agoText(found.fetchedAt, System.currentTimeMillis())}")
                        if (found.value.isEmpty()) Note("Nothing matches.")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            // A catalogue can list a title twice, and a key must be its own.
                            val titles = found.value.distinctBy { "${it.tmdbId} ${it.title} ${it.year}" }
                            items(titles, key = { "${it.tmdbId} ${it.title} ${it.year}" }, contentType = { "poster" }) { title ->
                                PosterCard(
                                    title.title,
                                    title.year,
                                    onClick = { onOpen(title) },
                                    modifier = Modifier.width(120.dp),
                                    poster = rememberPreview(title.posterUrl, 120.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
    )
}

@Composable
private fun Filters(
    explore: Explore,
    onChange: (Explore) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle("Explore")
        Chips("genres") {
            genres(explore.type).forEach { name -> PillChip(name, name == explore.genre) { onChange(explore.genre(name)) } }
        }
        Chips("decades") {
            DECADES.forEach { year -> PillChip("${year}s", year == explore.decade) { onChange(explore.decade(year)) } }
        }
        Segments(DiscoverSort.entries, explore.sort, { it.label }, { onChange(explore.copy(sort = it)) })
    }
}

@Composable
private fun Chips(
    tag: String,
    content: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().testTag(tag).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}
