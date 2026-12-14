package app.lumiere.ui.item

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.library.Library
import app.lumiere.core.library.SaveResult
import app.lumiere.core.media.Problem
import app.lumiere.core.model.Item
import app.lumiere.core.progress.Episode
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.progress.ShowState
import app.lumiere.core.progress.Watch
import app.lumiere.core.progress.ofSeason
import app.lumiere.core.progress.upTo
import app.lumiere.core.rules.runtimeText
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.common.SectionTitle
import app.lumiere.ui.common.card
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Makes a change to the library from a title's page, and says why if it is refused. */
typealias Write = (suspend Library.() -> SaveResult) -> Unit

private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** "2026-12-14" as "14 Dec 2026"; anything else is left unsaid. */
private fun aired(date: String?): String? = date?.let { runCatching { LocalDate.parse(it).format(DATE) }.getOrNull() }

/** What "Season 2" is called; season 0 holds the specials. */
private fun seasonName(season: Int) = if (season == 0) "Specials" else "Season $season"

// Seasons in order, the specials last.
private fun List<Episode>.seasons(): List<Int> = map { it.season }.distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }

/** The season typed or chosen, else the one with the next episode, else the first. */
private fun open(
    chosen: Int?,
    seasons: List<Int>,
    next: Episode?,
): Int = chosen?.takeIf { it in seasons } ?: next?.season ?: seasons.first()

/**
 * A show's episodes, as rows of its title page: how far along it is, its
 * seasons, and the chosen season's episodes with a tick each.
 */
fun LazyListScope.episodes(
    item: Item,
    show: ShowState,
    today: LocalDate,
    problem: Problem?,
    chosen: Int?,
    onChoose: (Int) -> Unit,
    write: Write,
) {
    val progress = show.progress(item.draft.running, today)
    val seasons = show.episodes.seasons()
    if (seasons.isEmpty()) {
        item(key = "no-episodes", contentType = "note") { NoEpisodes(item, problem, write) }
        return
    }
    val airedList = show.aired(item.draft.running, today)
    val airedRefs = airedList.map { it.ref }.toSet()
    val watches = show.watches.associateBy { it.ref }
    val season = open(chosen, seasons, progress.next)
    item(key = "progress", contentType = "progress") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(progress.counted, style = MaterialTheme.typography.titleSmall)
                if (progress.upToDate) {
                    Text("Up to date", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LinearProgressIndicator({ progress.fraction }, Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
    }
    item(key = "seasons", contentType = "seasons") {
        LazyRow(
            Modifier.padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(seasons, key = { it }, contentType = { "season" }) { PillChip(seasonName(it), it == season, { onChoose(it) }) }
        }
    }
    item(key = "season", contentType = "heading") {
        SeasonHeading(
            season,
            markWatched = { write { setWatched(item.id, ofSeason(airedList, season), true) } },
            unmark = { write { setWatched(item.id, show.watches.map { it.ref }.filter { it.season == season }, false) } },
        )
    }
    if (item.draft.seasons.isNotEmpty()) {
        item(key = "change", contentType = "change") {
            Box(Modifier.padding(horizontal = 30.dp)) { SetEpisodes(item, "Change", write) }
        }
    }
    items(show.episodes.filter { it.season == season }, key = { "s${it.season}e${it.number}" }, contentType = { "episode" }) { episode ->
        val ref = episode.ref
        EpisodeRow(
            episode,
            watches[ref],
            aired = ref in airedRefs,
            tick = { write { tick(item.id, ref) } },
            untick = { write { setWatched(item.id, listOf(ref), false) } },
            upToHere = { write { setWatched(item.id, upTo(airedList, ref), true) } },
        )
    }
}

@Composable
private fun NoEpisodes(
    item: Item,
    problem: Problem?,
    write: Write,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 8.dp)) {
        Text("Episodes", style = MaterialTheme.typography.titleMedium)
        Text(
            problem?.message ?: "No list of episodes yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        SetEpisodes(item, "Set episodes", write)
    }
}

/** A button to say how many episodes each season has, for a show no catalogue knows. */
@Composable
private fun SetEpisodes(
    item: Item,
    label: String,
    write: Write,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (!asking) {
        OutlinedButton(onClick = { asking = true }) { Text(label) }
        return
    }
    var typed by rememberSaveable { mutableStateOf(item.draft.seasons.joinToString(", ")) }
    val counts = seasonCounts(typed)
    Column(Modifier.fillMaxWidth()) {
        TextField(
            typed,
            { typed = it },
            Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Episodes per season") },
            supportingText = { Text("12, 12, 10 means three seasons") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                enabled = counts != null,
                onClick = {
                    asking = false
                    write { this.item(item.id)?.let { update(it.id, it.draft.copy(seasons = counts.orEmpty())) } ?: SaveResult.Missing }
                },
            ) { Text("Save") }
            TextButton(onClick = { asking = false }) { Text("Cancel") }
        }
    }
}

private const val MOST_SEASONS = 100
private const val MOST_EPISODES = 2000

/** "12, 12 10" as three seasons; null if any part is not a number of episodes. */
internal fun seasonCounts(typed: String): List<Int>? {
    val counts = typed.split(',', ' ').filter { it.isNotEmpty() }.map { it.toIntOrNull() ?: 0 }
    return counts.takeIf { it.isNotEmpty() && it.size <= MOST_SEASONS && it.all { count -> count in 1..MOST_EPISODES } }
}

@Composable
private fun SeasonHeading(
    season: Int,
    markWatched: () -> Unit,
    unmark: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(seasonName(season), Modifier.weight(1f))
        Box {
            IconButton(onClick = { menu = true }) { Icon(painterResource(R.drawable.ic_more_horiz), "Season options") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                Choice("Mark season watched", { menu = false }, markWatched)
                Choice("Unmark season", { menu = false }, unmark)
            }
        }
    }
}

@Composable
private fun Choice(
    label: String,
    close: () -> Unit,
    act: () -> Unit,
) = DropdownMenuItem(
    text = { Text(label) },
    onClick = {
        close()
        act()
    },
)

/**
 * One episode. A tap ticks it; on a ticked one, or a long press, a menu. One
 * not aired yet is dimmed and cannot be ticked.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(
    episode: Episode,
    watch: Watch?,
    aired: Boolean,
    tick: () -> Unit,
    untick: () -> Unit,
    upToHere: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val name = episode.name ?: "Episode ${episode.number}"
    val said =
        when {
            watch != null && watch.plays > 1 -> "watched ${watch.plays} times"
            watch != null -> "watched"
            aired -> "not watched"
            else -> "not aired yet"
        }
    val about = listOfNotNull(aired(episode.airDate), episode.runtime?.let(::runtimeText)).joinToString(" · ")
    Box(Modifier.padding(horizontal = 24.dp, vertical = 3.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .card(MaterialTheme.shapes.medium)
                .alpha(if (aired || watch != null) 1f else 0.45f)
                .combinedClickable(
                    enabled = aired || watch != null,
                    onClickLabel = if (watch == null) "Tick" else "Change",
                    onLongClickLabel = "More",
                    onLongClick = { menu = true },
                    onClick = { if (watch == null) tick() else menu = true },
                ).semantics { contentDescription = "${EpisodeRef(episode.season, episode.number).label}, $name, $said" }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                episode.number.toString(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 14.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (about.isNotEmpty()) {
                    Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (watch != null && watch.plays > 1) {
                Text("×${watch.plays}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 8.dp))
            }
            Tick(watch != null)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (watch != null) {
                Choice("Watched again", { menu = false }, tick)
                Choice("Not watched", { menu = false }, untick)
            }
            Choice("Mark up to here", { menu = false }, upToHere)
        }
    }
}

@Composable
private fun Tick(on: Boolean) {
    val c = MaterialTheme.colorScheme
    val ring = if (on) Modifier.background(c.primary, CircleShape) else Modifier.border(1.5.dp, c.outline, CircleShape)
    Box(Modifier.size(26.dp).then(ring), contentAlignment = Alignment.Center) {
        if (on) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(17.dp), tint = c.onPrimary)
    }
}
