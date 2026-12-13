package app.lumiere.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// The app's one motion: everything that comes, goes or is replaced cross-fades.

const val FADE_MS = 220

/** The fade for [AnimatedContent] and navigation: the old fades out as the new fades in, at the new size at once. */
fun fade() = ContentTransform(fadeIn(tween(FADE_MS)), fadeOut(tween(FADE_MS)), sizeTransform = null)

/** [content] for [target], cross-fading whenever [key] of it changes. */
@Composable
fun <T> Fading(
    target: T,
    modifier: Modifier = Modifier,
    key: (T) -> Any? = { it },
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(target, modifier, { fade() }, contentKey = key, label = "fade") { content(it) }
}

/** [waiting] until [value] has arrived, then [content] fades in over it. */
@Composable
fun <T : Any> Loaded(
    value: T?,
    modifier: Modifier = Modifier,
    waiting: @Composable () -> Unit = { Loading(Modifier.fillMaxSize()) },
    content: @Composable (T) -> Unit,
) {
    Fading(value, modifier, { it == null }) { if (it == null) waiting() else content(it) }
}

/** Waiting for something: the one loading animation, centred in [modifier]. */
@Composable
fun Loading(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        LoadingIndicator(Modifier.size(size).semantics { contentDescription = "Loading" })
    }
}

/** Fades [content] in when it first appears, for rows added to a list once they are read. */
@Composable
fun Arriving(content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(state, enter = fadeIn(tween(FADE_MS)), exit = fadeOut(tween(FADE_MS))) { content() }
}

/** A full-height sheet's state, and [leave]: slide it away, then do what was asked. */
class ClosingSheet(
    val state: SheetState,
    val leave: (then: () -> Unit) -> Unit,
)

/** So that a button closes a sheet the way a swipe does, instead of cutting it off. */
@Composable
fun rememberClosingSheet(): ClosingSheet {
    // All the way up or gone: no half-open stop.
    val state = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    return ClosingSheet(state) { then -> scope.launch { state.hide() }.invokeOnCompletion { then() } }
}
