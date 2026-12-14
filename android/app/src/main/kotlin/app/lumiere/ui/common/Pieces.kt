package app.lumiere.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.progress.Progress
import app.lumiere.ui.theme.PosterShape
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.Backdrop

/**
 * A title as its poster, its name and its year. With no [poster] it shows the
 * title's own artwork, so a list never has a hole. It reads as one thing:
 * "Dune: Part Two, 2024, favourite".
 */
@Composable
fun PosterCard(
    title: String,
    year: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    favorite: Boolean = false,
    poster: ImageBitmap? = null,
    /** How far into a show, under its year. */
    progress: Progress? = null,
    /** Marked watched, so there is nothing left to measure. */
    finished: Boolean = false,
    onHold: (() -> Unit)? = null,
) {
    val far = progress?.last?.label
    val described = listOfNotNull(title, year?.toString(), "favourite".takeIf { favorite }, far).joinToString(", ")
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(onLongClick = onHold, onClick = onClick)
            .semantics { contentDescription = described },
    ) {
        // Room below the year, so the ripple's rounded corner never clips it.
        Column(Modifier.clearAndSetSemantics {}.padding(bottom = 6.dp)) {
            val frame = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(PosterShape)
            Artwork(title, poster, frame, named = true)
            Row(Modifier.padding(top = 10.dp, start = 6.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (favorite) {
                    Icon(painterResource(R.drawable.ic_favorite_fill), null, Modifier.padding(start = 6.dp).size(13.dp))
                }
            }
            if (year != null) {
                Text(
                    year.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
            ProgressNote(progress, finished, Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp))
        }
    }
}

/** "S2 · E5" for a show with something ticked, over a thin bar while there is more to watch. */
@Composable
fun ProgressNote(
    progress: Progress?,
    finished: Boolean,
    modifier: Modifier = Modifier,
) {
    val last = progress?.last ?: return
    Column(modifier) {
        Text(last.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Without a list of episodes there is nothing to measure against.
        if (progress.aired > 0 && !progress.complete && !finished) {
            ProgressLine(progress.fraction, Modifier.padding(top = 3.dp).height(3.dp))
        }
    }
}

/**
 * A round button with an icon, named [label] for screen readers. It is a solid
 * card on a page; give the artwork it floats [over] and it is glass instead.
 * [solid] fills it, for a screen's main action.
 */
@Composable
fun RoundButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    solid: Boolean = false,
    over: Backdrop? = null,
) {
    val c = MaterialTheme.colorScheme
    val k = MaterialTheme.lumiere
    val touch = remember { MutableInteractionSource() }
    val swell = pressSwell(touch)
    val surface =
        when {
            solid -> Modifier.background(c.primary, CircleShape)
            over != null -> Modifier.liquidGlass(over, CircleShape, k.artGlass, k.glassLine, lens = 14.dp, blur = 10.dp, swell = swell)
            else -> Modifier.card()
        }
    val ink =
        when {
            solid -> c.onPrimary
            over != null -> k.onArt
            else -> c.onSurface
        }
    Box(
        modifier
            .size(46.dp)
            .then(surface)
            .clip(CircleShape)
            .clickable(touch, ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(21.dp), tint = ink)
    }
}

/**
 * One choice of a few, side by side in a solid capsule; the chosen one is solid.
 * [option] adds to a choice's touch target, and [note] writes under its name.
 */
@Composable
fun <T> Segments(
    options: List<T>,
    chosen: T,
    label: (T) -> String,
    onChoose: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 50.dp,
    option: @Composable (T) -> Modifier = { Modifier },
    note: @Composable (T) -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .card()
            .height(height)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        options.forEach { choice ->
            val on = choice == chosen
            val fill by animateColorAsState(if (on) c.primary else Color.Transparent, label = "segment")
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(option(choice))
                    .clip(CircleShape)
                    .background(fill)
                    .selectable(on, role = Role.RadioButton) { onChoose(choice) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    label(choice),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) c.onPrimary else c.onSurfaceVariant,
                    maxLines = 1,
                )
                note(choice)
            }
        }
    }
}

/** A filter as an outlined pill: bright edge when chosen, faint otherwise. */
@Composable
fun PillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        shape = CircleShape,
        border = BorderStroke(1.dp, c.onSurface.copy(alpha = if (selected) 0.7f else 0.24f)),
        colors =
            FilterChipDefaults.filterChipColors(
                containerColor = Color.Transparent,
                labelColor = c.onSurfaceVariant,
                selectedContainerColor = c.onSurface.copy(alpha = 0.1f),
                selectedLabelColor = c.onSurface,
            ),
    )
}

/** A group of rows on a solid card. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().card(MaterialTheme.shapes.large), content = content)
}

/** An icon in a round tile. */
@Composable
fun IconBadge(
    @DrawableRes icon: Int,
) {
    Box(Modifier.size(40.dp).background(MaterialTheme.lumiere.glass, CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * A page's name: large and bold, after a light [lead] word ("Your Library"),
 * with a back button when the page was opened from another, and [actions] at
 * the end.
 */
@Composable
fun PageTitle(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    lead: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) RoundButton(R.drawable.ic_arrow_back, "Back", onBack)
        Row(Modifier.weight(1f).padding(start = 4.dp)) {
            if (lead != null) {
                Text(
                    lead,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline(),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                modifier = Modifier.alignByBaseline().semantics { heading() },
            )
        }
        actions()
    }
}

/**
 * Never a blank screen: an icon in a round card, what is missing, and a
 * line on what will fill it, with an optional [action].
 */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    line: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(84.dp).card(), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(34.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            line,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(10.dp))
            action()
        }
    }
}

/** Offline is a normal state, not an error: a calm card that says what still works. */
@Composable
fun OfflineBanner(
    modifier: Modifier = Modifier,
    line: String = "Everything on this phone still works.",
) {
    Row(
        modifier.fillMaxWidth().card(MaterialTheme.shapes.large).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_wifi_off), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.padding(start = 14.dp)) {
            Text("You're offline", style = MaterialTheme.typography.titleSmall)
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The one main action on a screen: a tall solid pill. */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(56.dp),
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 32.dp),
    ) { content() }
}

/** A heading over a group of rows. */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.padding(start = 6.dp, top = 14.dp, bottom = 10.dp),
    )
}

/** How far along something is: one line, the part still to go faint. */
@Composable
fun ProgressLine(
    fraction: Float,
    modifier: Modifier = Modifier,
) = LinearProgressIndicator(
    { fraction },
    modifier.fillMaxWidth(),
    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
    gapSize = 0.dp,
    drawStopIndicator = {},
)
