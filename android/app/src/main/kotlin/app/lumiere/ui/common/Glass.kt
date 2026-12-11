package app.lumiere.ui.common

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
 * Liquid glass: what is behind is blurred, made more vivid and bent at the
 * rounded edge (a lens with a little colour fringing), under a thin specular
 * rim and a soft shadow, tinted with [tint]. [swell] (from [pressSwell]) makes
 * it grow when touched, the lens with it.
 *
 * Refraction needs Android 13 (runtime shaders) and blur Android 12; on older
 * phones the library leaves those out and the tint alone remains, so [tint]
 * must always be readable by itself. Glass floats over content; it never holds
 * body text.
 */
fun Modifier.liquidGlass(
    backdrop: Backdrop,
    shape: CornerBasedShape,
    tint: Color,
    lens: Dp,
    blur: Dp,
    swell: () -> Float = NoSwell,
): Modifier =
    drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(blur.toPx())
            lens(
                refractionHeight = lens.toPx() * (1f + swell() * 0.5f),
                refractionAmount = lens.toPx() * (1.2f + swell()),
                depthEffect = true,
                chromaticAberration = true,
            )
        },
        highlight = { Highlight.Default.copy(alpha = 0.9f) },
        shadow = { Shadow(radius = 24.dp, color = Color.Black.copy(alpha = 0.22f)) },
        layerBlock = {
            val grow = 1f + swell() * 0.06f
            scaleX = grow
            scaleY = grow
        },
        onDrawSurface = { drawRect(tint) },
    )

private val NoSwell = { 0f }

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
