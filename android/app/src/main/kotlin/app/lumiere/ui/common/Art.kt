package app.lumiere.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.lumiere.core.art.titleHue
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.sin

// The cool blue of the scenery when no title lights it.
private const val SLATE_HUE = 205f

/**
 * The artwork of a title with no poster: a dusk landscape in the title's own
 * colour, a low sun over three ridges, each title's placed a little
 * differently. [named] letters the title along the foot, as a poster does.
 */
@Composable
fun PosterArt(
    title: String,
    modifier: Modifier = Modifier,
    named: Boolean = true,
) {
    val hue = titleHue(title)
    val seed = title.hashCode()
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) { dusk(hue, seed) }
        if (named) {
            Text(
                title.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.18.em,
                color = MaterialTheme.lumiere.onArt,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 16.dp),
            )
        }
    }
}

private fun DrawScope.dusk(
    hue: Float,
    seed: Int,
) {
    val w = size.width
    val h = size.height

    fun tone(
        shift: Float,
        saturation: Float,
        lightness: Float,
    ) = Color.hsl((hue + shift) % 360f, saturation, lightness)

    drawRect(
        Brush.verticalGradient(
            0f to tone(0f, 0.28f, 0.10f),
            0.35f to tone(10f, 0.26f, 0.24f),
            0.68f to tone(35f, 0.38f, 0.58f),
            1f to tone(20f, 0.30f, 0.16f),
        ),
    )
    val sun = Offset(w * (0.3f + Math.floorMod(seed, 41) / 100f), h * (0.28f + Math.floorMod(seed / 41, 15) / 100f))
    val radius = w * (0.14f + Math.floorMod(seed / 7, 10) / 100f)
    val light = tone(40f, 0.6f, 0.86f)
    drawCircle(Brush.radialGradient(listOf(light.copy(alpha = 0.5f), Color.Transparent), sun, radius * 2.6f), radius * 2.6f, sun)
    drawCircle(light, radius, sun)
    repeat(3) { i ->
        val base = h * (0.63f + i * 0.11f)
        val phase = Math.floorMod(seed / (i + 1), 628) / 100f
        val ridge =
            Path().apply {
                moveTo(0f, h)
                for (step in 0..STEPS) {
                    val along = step / STEPS.toFloat()
                    lineTo(w * along, base + sin(along * (4f + i * 1.7f) + phase) * h * 0.035f)
                }
                lineTo(w, h)
                close()
            }
        drawPath(ridge, tone(12f, 0.30f - i * 0.05f, 0.28f - i * 0.09f))
    }
}

private const val STEPS = 24

/**
 * A screen's scenery with its [content] over it. The scenery is the page lit by
 * two soft pools of [title]'s colour (cool slate with no title), and the glass
 * in the content bends it.
 */
@Composable
fun Scene(
    title: String?,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val scenery = rememberLayerBackdrop()
    val page = MaterialTheme.colorScheme.surface
    val lightness = if (page.luminance() < 0.5f) 0.40f else 0.72f
    val hue = title?.let(::titleHue) ?: SLATE_HUE
    Box(modifier) {
        Canvas(Modifier.matchParentSize().layerBackdrop(scenery)) {
            drawRect(page)
            pool(Color.hsl(hue, 0.42f, lightness), Offset(size.width * 0.15f, size.height * 0.06f), size.width)
            pool(Color.hsl((hue + 50f) % 360f, 0.36f, lightness), Offset(size.width, size.height * 0.36f), size.width * 0.8f)
        }
        CompositionLocalProvider(LocalScene provides scenery) { content() }
    }
}

private fun DrawScope.pool(
    colour: Color,
    at: Offset,
    radius: Float,
) = drawCircle(Brush.radialGradient(listOf(colour.copy(alpha = 0.55f), Color.Transparent), at, radius), radius, at)
