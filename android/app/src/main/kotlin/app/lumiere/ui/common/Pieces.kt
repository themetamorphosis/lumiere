package app.lumiere.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.art.titleHue
import app.lumiere.core.model.Status
import app.lumiere.ui.theme.PosterShape
import app.lumiere.ui.theme.lumiere

/**
 * A title as its poster, its name and its year. With no [poster] it shows a
 * title card, coloured by the title, so a list never has a hole. It reads as
 * one thing: "Dune: Part Two, 2024, Watched, favourite".
 */
@Composable
fun PosterCard(
    title: String,
    year: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    status: Status? = null,
    favorite: Boolean = false,
    poster: ImageBitmap? = null,
) {
    val k = MaterialTheme.lumiere
    val described = listOfNotNull(title, year?.toString(), status?.label, "favourite".takeIf { favorite }).joinToString(", ")
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .semantics { contentDescription = described },
    ) {
        // Room below the year, so the ripple's rounded corner never clips it.
        Column(Modifier.clearAndSetSemantics {}.padding(bottom = 6.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(PosterShape)) {
                if (poster != null) {
                    Image(poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    TitleCard(title)
                }
                // Top left, clear of the title card's own title at the foot.
                if (status != null) StatusChip(status, Modifier.align(Alignment.TopStart).padding(8.dp), onArt = true)
            }
            // The heart sits by the name, not on the art, where the status already is.
            Row(Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (favorite) {
                    Icon(
                        painterResource(R.drawable.ic_favorite_fill),
                        null,
                        Modifier.padding(start = 4.dp).size(14.dp),
                        tint = k.accentInk,
                    )
                }
            }
            if (year != null) {
                Text(
                    year.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
    }
}

/** The stand-in for a missing poster: a film mark and the title in white on a deep two-tone wash of its own hue. */
@Composable
private fun TitleCard(title: String) {
    val k = MaterialTheme.lumiere
    val hue = titleHue(title)
    val wash = listOf(Color.hsl(hue, 0.42f, 0.32f), Color.hsl((hue + 40f) % 360f, 0.5f, 0.12f))
    Column(Modifier.fillMaxSize().background(Brush.linearGradient(wash)).padding(12.dp)) {
        // The mark takes whatever room the title leaves, so the two never cross.
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_movie),
                null,
                Modifier.size(32.dp).testTag("film-mark"),
                tint = k.onHero.copy(alpha = 0.22f),
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = k.onHero,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A status as a quiet pill: a coloured dot and the word, never colour alone.
 * [onArt] puts it on a scrim, for use over a poster.
 */
@Composable
fun StatusChip(
    status: Status,
    modifier: Modifier = Modifier,
    onArt: Boolean = false,
) {
    val k = MaterialTheme.lumiere
    val dot =
        when (status) {
            Status.WATCHED -> k.watched
            Status.WATCHING -> k.watching
            Status.WISHLIST -> k.wishlist
        }
    Surface(
        modifier,
        shape = CircleShape,
        color = if (onArt) k.scrim else k.track,
        contentColor = if (onArt) k.onHero else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(dot, CircleShape))
            Text(status.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** A filter as a pill: amber when chosen, the quiet track otherwise, no outline. */
@Composable
fun PillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val k = MaterialTheme.lumiere
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        shape = CircleShape,
        border = null,
        colors =
            FilterChipDefaults.filterChipColors(
                containerColor = k.track,
                selectedContainerColor = k.accent,
                selectedLabelColor = k.onAccent,
            ),
    )
}

/** An icon in a round tile: amber for the thing that matters, the track otherwise. */
@Composable
fun IconBadge(
    @DrawableRes icon: Int,
    accent: Boolean = false,
    size: Dp = 40.dp,
) {
    val k = MaterialTheme.lumiere
    Box(
        Modifier.size(size).background(if (accent) k.accent else k.track, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            null,
            Modifier.size(size * 0.5f),
            tint = if (accent) k.onAccent else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Never a blank screen: an icon in a soft circle, what is missing, and a line
 * on what will fill it, with an optional [action].
 */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    line: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val k = MaterialTheme.lumiere
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(88.dp).background(k.track, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(40.dp), tint = k.accentInk)
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            line,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(8.dp))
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
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_wifi_off), null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.padding(start = 14.dp)) {
                Text("You're offline", style = MaterialTheme.typography.titleSmall)
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The one main action on a screen: a tall pill, ink (amber in the dark scheme). */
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
        contentPadding = PaddingValues(horizontal = 28.dp),
    ) { content() }
}

/** A heading over a group of cards: bold, on the page. */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp),
    )
}
