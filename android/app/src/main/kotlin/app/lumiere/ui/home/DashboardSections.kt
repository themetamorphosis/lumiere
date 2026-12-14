package app.lumiere.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.dash.Dashboard
import app.lumiere.core.dash.Happening
import app.lumiere.core.library.ActivityKind
import app.lumiere.core.library.ShelfView
import app.lumiere.core.model.Item
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.progress.Progress
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PosterCard
import app.lumiere.ui.common.ProgressNote
import app.lumiere.ui.common.SectionTitle
import app.lumiere.ui.common.rememberPicture

/**
 * Everything below the spotlight: what is under way, the numbers, favourites,
 * the year, genres, kinds and what happened lately. A section with nothing to
 * say is left out. A number opens the shelf it counts.
 */
@Composable
internal fun DashboardSections(
    d: Dashboard,
    open: (Item) -> Unit,
    next: (Item, EpisodeRef) -> Unit,
    onShow: (ShelfView) -> Unit,
    onShare: () -> Unit,
) {
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 16.dp)) {
        if (d.continueWatching.isNotEmpty()) {
            Heading("Continue watching")
            Posters(d.continueWatching, favorite = false, open) { item -> UpNext(item, d.progress[item.id], next) }
        }
        Heading("Your numbers")
        Inset { StatBento(d, onShow) }
        OutlinedButton(onClick = onShare, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp)) {
            Icon(painterResource(R.drawable.ic_share), null, Modifier.padding(end = 8.dp).size(18.dp))
            Text("Share my stats")
        }
        if (d.favoriteTitles.isNotEmpty()) {
            Heading("Favourites")
            Posters(d.favoriteTitles, favorite = true, open)
        }
        Heading("Past year")
        Inset { HeatmapChart(d.heatmap) }
        if (d.genres.isNotEmpty()) {
            Heading("Top genres")
            Inset { GenreBars(d.genres, onShow) }
        }
        Heading("What you keep")
        Inset { TypeSplit(d.types, d.total, onShow) }
        // Titles put back from elsewhere may have no history yet.
        if (d.recent.isNotEmpty()) {
            Heading("Recent activity")
            Inset { ActivityFeed(d.recent, open) }
        }
    }
}

@Composable
private fun Heading(text: String) = SectionTitle(text, Modifier.padding(start = 24.dp, top = 8.dp))

@Composable
private fun Inset(content: @Composable () -> Unit) = Column(Modifier.padding(horizontal = 24.dp)) { content() }

/**
 * One thing to a screen reader, said as [description] instead of the pieces
 * inside. Put it after `clickable`, which keeps it pressable.
 */
internal fun Modifier.saidAs(description: String): Modifier = clearAndSetSemantics { contentDescription = description }

private fun counted(
    n: Int,
    one: String,
) = "$n $one${if (n == 1) "" else "s"}"

/** The headline figure across the top, then a tile for each status and one for favourites. */
@Composable
private fun StatBento(
    d: Dashboard,
    onShow: (ShelfView) -> Unit,
) {
    val hours = "${counted(d.hoursWatched, "hour")} watched"
    val rest = "${counted(d.total, "title")}, ${d.addedThisWeek} added this week"
    val episodes = if (d.episodesWatched > 0) "${counted(d.episodesWatched, "episode")} watched" else null
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(Modifier.saidAs(listOfNotNull(hours, episodes, rest).joinToString(", "))) {
            Column(Modifier.padding(20.dp)) {
                Text(d.hoursWatched.toString(), style = MaterialTheme.typography.displayMedium)
                Text(if (d.hoursWatched == 1) "hour watched" else "hours watched", style = MaterialTheme.typography.titleSmall)
                episodes?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                Text(rest, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val (watched, watching, wishlist) = d.statuses
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(R.drawable.ic_check, Status.WATCHED.label, watched.count, Modifier.weight(1f)) { onShow(watched.shelf) }
            Tile(R.drawable.ic_play_arrow, Status.WATCHING.label, watching.count, Modifier.weight(1f)) { onShow(watching.shelf) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(R.drawable.ic_bookmark, Status.WISHLIST.label, wishlist.count, Modifier.weight(1f)) { onShow(wishlist.shelf) }
            Tile(R.drawable.ic_favorite, "Favourites", d.favorites.count, Modifier.weight(1f)) { onShow(d.favorites.shelf) }
        }
    }
}

@Composable
private fun Tile(
    @DrawableRes icon: Int,
    label: String,
    count: Int,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Panel(
        modifier
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .saidAs("$label: $count"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(count.toString(), style = MaterialTheme.typography.headlineMedium)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** A row of posters to swipe along. */
@Composable
private fun Posters(
    items: List<Item>,
    favorite: Boolean,
    open: (Item) -> Unit,
    under: @Composable (Item) -> Unit = {},
) {
    LazyRow(
        contentPadding =
            androidx.compose.foundation.layout
                .PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(items, key = { it.id }, contentType = { "poster" }) { item ->
            Column(Modifier.width(112.dp)) {
                PosterCard(
                    item.title,
                    item.year,
                    onClick = { open(item) },
                    favorite = favorite,
                    poster = rememberPicture(item.poster, 112.dp),
                )
                under(item)
            }
        }
    }
}

/** A show's next episode, with a button that ticks it from here. */
@Composable
private fun UpNext(
    item: Item,
    progress: Progress?,
    next: (Item, EpisodeRef) -> Unit,
) {
    val episode = progress?.next ?: return
    ProgressNote(progress, finished = false, Modifier.padding(horizontal = 6.dp))
    Text(
        listOfNotNull("Next: ${episode.ref.label}", episode.name).joinToString(", "),
        style = MaterialTheme.typography.bodySmall,
        maxLines = 2,
        minLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
    )
    OutlinedButton(
        onClick = { next(item, episode.ref) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Watched ${episode.ref.label} of ${item.title}" },
    ) { Text("+1") }
}

private val ActivityKind.said: String
    get() =
        when (this) {
            ActivityKind.ADDED -> "added"
            ActivityKind.WATCHED -> "watched"
            ActivityKind.STARTED -> "started"
            ActivityKind.WISHLISTED -> "moved to the wishlist"
            ActivityKind.FAVOURITED -> "added to favourites"
            ActivityKind.EDITED -> "edited"
            ActivityKind.EPISODE -> "watched an episode"
        }

/** What happened lately, a title to a row. */
@Composable
private fun ActivityFeed(
    recent: List<Happening>,
    open: (Item) -> Unit,
) {
    Panel {
        Column(Modifier.padding(vertical = 6.dp)) {
            recent.forEach { (item, kind, day) ->
                // "Today" reads as part of the sentence; a month keeps its capital.
                val on = if (day == "Today" || day == "Yesterday") day.lowercase() else day
                val line = "${kind.said} $on"
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { open(item) }
                        .saidAs("${item.title}, $line")
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(
                        item.title,
                        rememberPicture(item.poster, 36.dp),
                        Modifier.width(36.dp).height(52.dp).clip(MaterialTheme.shapes.extraSmall),
                    )
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            line.replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
