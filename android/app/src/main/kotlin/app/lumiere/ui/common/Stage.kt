package app.lumiere.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lumiere.core.auth.BeamMood
import app.lumiere.ui.theme.PosterWall
import app.lumiere.ui.theme.StageNight
import app.lumiere.ui.theme.lumiere
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

// The stage the welcome, sign-in and first load share, the counterpart of the
// ticket app's turtle: a projector beam (the name is a nod to the Lumière
// brothers) shining down across a slowly drifting wall of blurred posters, with
// dust turning in the light. The beam tells the story: it flickers on like a
// projector lamp, dims while a hidden password is typed, comes half up when it
// is shown, sweeps while signing in and flashes red and shakes at a refusal.

/** What the beam is doing (for tests; never spoken). */
val Beam = SemanticsPropertyKey<BeamMood>("BeamMood")
var SemanticsPropertyReceiver.beam by Beam

/** Whether the stage is animating (for tests; never spoken). */
val StageMoving = SemanticsPropertyKey<Boolean>("StageMoving")
var SemanticsPropertyReceiver.stageMoving by StageMoving

/**
 * The projector beam over the poster wall, for [mood]. It fills [modifier].
 * [still] skips the warm-up and every loop, and moves between moods at once.
 */
@Composable
fun Stage(
    mood: BeamMood,
    still: Boolean,
    modifier: Modifier = Modifier,
) {
    val k = MaterialTheme.lumiere
    val error = MaterialTheme.colorScheme.error

    // The lamp warms up with a stutter, as an old projector's does, then follows the mood.
    val power = remember { Animatable(if (still) mood.light else 0f) }
    val warm = remember { mutableStateOf(still) }
    LaunchedEffect(mood) {
        if (still) {
            power.snapTo(mood.light)
            return@LaunchedEffect
        }
        if (!warm.value) {
            warm.value = true
            delay(200)
            power.animateTo(
                1f,
                keyframes {
                    durationMillis = 560
                    0.7f at 70
                    0.1f at 140
                    0.85f at 240
                    0.3f at 310
                    0.95f at 420
                },
            )
        }
        power.animateTo(mood.light, tween(450))
    }
    // A refusal flashes the beam the error colour and shakes the whole stage.
    val flash = remember { Animatable(0f) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(mood) {
        if (mood.flashes && !still) {
            launch {
                shake.snapTo(1f)
                shake.animateTo(0f, spring(dampingRatio = 0.15f, stiffness = 900f))
            }
            flash.animateTo(1f, tween(90))
            flash.animateTo(0f, tween(650))
        }
    }
    val aim by animateFloatAsState(mood.aim, if (still) snap() else spring(dampingRatio = 0.6f, stiffness = 120f), label = "aim")
    val loop = if (still) null else rememberInfiniteTransition(label = "stage")
    // The wall drifts nine posters' height in 90 s: slow enough to feel, never to watch.
    val drift: State<Float>? = loop?.animateFloat(0f, 1f, infiniteRepeatable(tween(90_000, easing = LinearEasing)), label = "drift")
    val time: State<Float>? = loop?.animateFloat(0f, 1f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "time")
    val sweep =
        loop?.animateFloat(
            -1f,
            1f,
            infiniteRepeatable(tween(if (mood.sweeps) 900 else 7_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "sweep",
        )

    Box(
        modifier
            .testTag("stage")
            .semantics {
                beam = mood
                stageMoving = !still
            }.clipToBounds()
            .background(StageNight)
            .graphicsLayer { translationX = shake.value * 14.dp.toPx() },
    ) {
        Canvas(Modifier.fillMaxSize().blur(5.dp)) { posterWall(drift?.value ?: 0f, k.onHero) }
        Canvas(Modifier.fillMaxSize()) {
            val light = power.value * flicker(time?.value)
            val beam = lerp(lerp(k.onHero, k.accent, 0.4f), error, flash.value)
            val swing = aim + (sweep?.value ?: 0f) * (if (mood.sweeps) 0.32f else 0.05f)
            projector(light, beam, swing, time?.value ?: 0f, k.onHero)
            // Darker at the top for the status bar, and at the foot where the sheet rises.
            drawRect(
                Brush.verticalGradient(
                    0f to StageNight.copy(alpha = 0.7f),
                    0.22f to Color.Transparent,
                    0.62f to Color.Transparent,
                    1f to StageNight.copy(alpha = 0.92f),
                ),
            )
        }
    }
}

/** A projector lamp's unsteady light: a few per cent of shimmer, never a strobe. Steady when [time] is null (still). */
private fun flicker(time: Float?): Float =
    if (time == null) {
        1f
    } else {
        val t = time * 2f * PI.toFloat()
        0.95f + 0.05f * (sin(t * 61f) * sin(t * 23f))
    }

/**
 * The wall of posters, tilted, each column drifting the other way to its
 * neighbours, its details drawn in [ink]. [drift] runs 0 to 1 per loop and moves each column nine posters,
 * which brings every colour back to where it started.
 */
private fun DrawScope.posterWall(
    drift: Float,
    ink: Color,
) {
    val w = size.width
    val h = size.height
    val pw = minOf(w / 3.4f, 150.dp.toPx())
    val ph = pw * 1.5f
    val gap = pw * 0.14f
    val pitchX = pw + gap
    val pitchY = ph + gap
    val span = hypot(w, h)
    val cols = (span / pitchX).toInt() + 2
    val rows = (span / pitchY).toInt() + 3
    val left = (w - cols * pitchX) / 2f
    val top = (h - span) / 2f
    val corner = CornerRadius(12.dp.toPx())
    rotate(-12f) {
        for (c in 0 until cols) {
            val shift = (if (c % 2 == 0) drift else -drift) * PosterWall.size * pitchY + (c % 3) * pitchY * 0.4f
            val first = floor((top - shift) / pitchY).toInt() - 1
            for (r in first until first + rows) {
                val x = left + c * pitchX
                val y = r * pitchY + shift
                val (from, to) = PosterWall[Math.floorMod(c * 4 + r * 7, PosterWall.size)]
                drawRoundRect(Brush.verticalGradient(listOf(from, to), startY = y, endY = y + ph), Offset(x, y), Size(pw, ph), corner)
                // Half the posters have a figure; all have a title.
                if (Math.floorMod(r + c, 2) == 0) {
                    drawCircle(lerp(from, ink, 0.18f).copy(alpha = 0.55f), pw * 0.2f, Offset(x + pw * 0.5f, y + ph * 0.4f))
                }
                val line = ink.copy(alpha = 0.12f)
                val strip = CornerRadius(ph * 0.02f)
                drawRoundRect(
                    line,
                    Offset(x + pw * 0.12f, y + ph * 0.76f),
                    Size(pw * (0.5f + Math.floorMod(r, 3) * 0.12f), ph * 0.045f),
                    strip,
                )
                drawRoundRect(line, Offset(x + pw * 0.12f, y + ph * 0.84f), Size(pw * 0.36f, ph * 0.03f), strip)
            }
        }
    }
    // The wall waits in the dark; only the beam shows it.
    drawRect(StageNight.copy(alpha = 0.5f))
}

/**
 * The beam: from a lens in the projection booth, top right, down across the
 * wall to a pool of light, with dust turning in it. [swing] turns it (positive
 * towards the middle of the screen). Light adds to the wall ([BlendMode.Screen]).
 */
private fun DrawScope.projector(
    light: Float,
    beam: Color,
    swing: Float,
    time: Float,
    dust: Color,
) {
    val w = size.width
    val h = size.height
    val lamp = Offset(w * 0.86f, -h * 0.04f)
    val target = Offset(w * (0.3f + swing * 0.4f), h * 0.8f)
    val along = target - lamp
    val length = along.getDistance()
    val unit = along / length
    val across = Offset(-unit.y, unit.x)
    val reach = length * 1.5f
    val end = lamp + unit * reach
    val lens = 10.dp.toPx()

    fun cone(spread: Float) =
        Path().apply {
            moveTo(lamp.x + across.x * lens, lamp.y + across.y * lens)
            lineTo(lamp.x - across.x * lens, lamp.y - across.y * lens)
            lineTo(end.x - across.x * spread, end.y - across.y * spread)
            lineTo(end.x + across.x * spread, end.y + across.y * spread)
            close()
        }

    val fade = Brush.linearGradient(listOf(beam.copy(alpha = 0.4f * light), beam.copy(alpha = 0.12f * light), Color.Transparent), lamp, end)
    drawPath(cone(reach * 0.36f), fade, blendMode = BlendMode.Screen)
    // A hotter core down the middle.
    val core = Brush.linearGradient(listOf(beam.copy(alpha = 0.3f * light), Color.Transparent), lamp, lamp + unit * length)
    drawPath(cone(reach * 0.14f), core, blendMode = BlendMode.Screen)
    // The pool where it lands on the wall: a soft disc, no edge.
    val pool = reach * 0.3f
    drawCircle(
        Brush.radialGradient(listOf(beam.copy(alpha = 0.26f * light), Color.Transparent), target, pool),
        pool,
        target,
        blendMode = BlendMode.Screen,
    )
    // Dust turning slowly in the light.
    repeat(MOTES) { i ->
        val seed = i * 0.6180339f
        val p = (seed + time * (0.5f + (i % 3) * 0.25f)) % 1f
        val side = ((seed * 7.31f) % 1f - 0.5f) * 2f
        val at = lamp + unit * (p * length * 1.3f) + across * (side * reach * 0.36f * p * 1.3f * 0.75f)
        drawCircle(dust.copy(alpha = 0.5f * sin(p * PI).toFloat() * light), (0.8f + (i % 3) * 0.5f).dp.toPx(), at)
    }
    // The lens itself, glowing in the booth window.
    val glow = 72.dp.toPx()
    drawCircle(
        Brush.radialGradient(listOf(beam.copy(alpha = 0.9f * light), Color.Transparent), lamp, glow),
        glow,
        lamp,
        blendMode = BlendMode.Screen,
    )
}

private const val MOTES = 22

/** The sheet's rounded top, where the welcome's choices sit over the stage. */
val SHEET_SHAPE = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp)
