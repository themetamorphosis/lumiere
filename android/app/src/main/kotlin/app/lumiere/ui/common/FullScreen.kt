package app.lumiere.ui.common

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlin.coroutines.cancellation.CancellationException

/** Whether a [FullScreen] is on its way out, and [leave]: fade it away, then do what was asked. */
class Leaving {
    internal val shown = MutableTransitionState(false).apply { targetState = true }
    internal var then by mutableStateOf<(() -> Unit)?>(null)

    fun leave(then: () -> Unit) {
        this.then = then
        shown.targetState = false
    }
}

@Composable
fun rememberLeaving(): Leaving = remember { Leaving() }

/** A back swipe fades what is on screen as far as the finger has gone; letting go finishes with [onBack]. */
@Composable
fun Modifier.fadingBack(onBack: () -> Unit): Modifier {
    var swiped by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler { events ->
        try {
            events.collect { swiped = it.progress }
            onBack()
        } catch (cancelled: CancellationException) {
            swiped = 0f
            throw cancelled
        }
    }
    return graphicsLayer { alpha = 1f - swiped }
}

/**
 * A screen over everything, opened and closed with the app's one fade. Its window
 * neither slides, scales nor dims; [leaving] closes it, and so does back.
 */
@Composable
fun FullScreen(
    leaving: Leaving,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    val surface = MaterialTheme.colorScheme.surface
    Dialog(
        onDismissRequest = { leaving.leave(onClose) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        SideEffect {
            val window = (view.parent as DialogWindowProvider).window
            window.setWindowAnimations(-1)
            window.setDimAmount(0f)
            // Dark icons over a light page, light over a dark one.
            WindowCompat.getInsetsController(window, view).run {
                isAppearanceLightStatusBars = surface.luminance() > 0.5f
                isAppearanceLightNavigationBars = surface.luminance() > 0.5f
            }
        }
        AnimatedVisibility(leaving.shown, enter = fadeIn(tween(FADE_MS)), exit = fadeOut(tween(FADE_MS))) {
            Surface(Modifier.fillMaxSize().fadingBack { leaving.leave(onClose) }, color = surface) {
                Box(Modifier.systemBarsPadding().imePadding()) { content() }
            }
        }
        val gone = leaving.shown.isIdle && !leaving.shown.currentState
        LaunchedEffect(gone) { if (gone) leaving.then?.invoke() }
    }
}
