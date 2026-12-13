package app.lumiere.ui.common

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

/** Room the floating bar takes at the bottom, so a page's last card can scroll clear of it. */
val LocalBarSpace = staticCompositionLocalOf { 0.dp }

/**
 * Liquid Glass: what is behind is made more vivid, blurred and bent at the
 * rounded edge like a thick lens (with a little colour fringing), under a
 * bright specular rim and a soft shadow. The [tint] is thin, so the colour
 * comes from behind. [swell] (from [pressSwell]) makes it grow when touched,
 * the lens with it.
 *
 * Refraction needs Android 13 (runtime shaders) and blur Android 12; on older
 * phones the library leaves those out and the tint and [edge] remain. Glass is
 * only for what floats over the page or artwork (see GlassBudgetTest); [fringe]
 * adds a little colour at the lens edge. [layer] moves or stretches the glass
 * while what it shows stays where it is.
 */
fun Modifier.liquidGlass(
    backdrop: Backdrop,
    shape: CornerBasedShape,
    tint: Color,
    edge: Color,
    lens: Dp,
    blur: Dp,
    swell: () -> Float = NoSwell,
    fringe: Boolean = false,
    layer: GraphicsLayerScope.() -> Unit = {},
): Modifier =
    drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(blur.toPx())
            lens(
                refractionHeight = lens.toPx() * (1f + swell() * 0.5f),
                refractionAmount = lens.toPx() * (1.6f + swell()),
                depthEffect = true,
                chromaticAberration = fringe,
            )
        },
        highlight = { Highlight.Default },
        shadow = { Shadow(radius = 20.dp, color = Color.Black.copy(alpha = 0.18f)) },
        layerBlock = {
            val grow = 1f + swell() * 0.06f
            scaleX = grow
            scaleY = grow
            layer()
        },
        onDrawSurface = {
            drawRect(tint)
            // A hairline all round, so the shape holds even where the scenery is flat.
            val outline = shape.createOutline(size, layoutDirection, this)
            drawOutline(outline, edge, style = Stroke(1.dp.toPx()))
        },
    )

private val NoSwell = { 0f }

/** A solid card a step above the page, with no outline: what everything that does not float is made of. */
@Composable
fun Modifier.card(shape: CornerBasedShape = CircleShape): Modifier = background(MaterialTheme.colorScheme.surfaceContainerLowest, shape)

/** 0 at rest, springing to 1 while [source] is pressed: the jelly squish of a touched glass button. */
@Composable
fun pressSwell(source: MutableInteractionSource): () -> Float {
    val pressed by source.collectIsPressedAsState()
    val swell by animateFloatAsState(
        if (pressed) 1f else 0f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "glass",
    )
    return { swell }
}
