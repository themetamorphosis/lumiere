package app.lumiere.ui.shell

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.Notice
import app.lumiere.core.model.Item
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Shows the waiting [notice] for a few seconds, then forgets it. It is held
 * outside the screen, so turning the phone does not lose the chance to undo.
 */
@Composable
fun Notices(
    notice: MutableStateFlow<Notice?>,
    onUndo: (Item) -> Unit,
    modifier: Modifier = Modifier,
) {
    val waiting by notice.collectAsStateWithLifecycle()
    val host = remember { SnackbarHostState() }
    LaunchedEffect(waiting) {
        val current = waiting ?: return@LaunchedEffect
        val answer =
            host.showSnackbar(
                current.text,
                actionLabel = "Undo".takeIf { current.undo != null },
                duration = SnackbarDuration.Long,
            )
        if (answer == SnackbarResult.ActionPerformed) onUndo(current.undo!!)
        notice.compareAndSet(current, null)
    }
    SnackbarHost(host, modifier)
}
