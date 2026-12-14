package app.lumiere.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.account.AccountSheet
import app.lumiere.ui.account.ResetSheet
import app.lumiere.ui.common.LocalPictures
import app.lumiere.ui.common.Pictures
import app.lumiere.ui.common.fade
import app.lumiere.ui.share.PublicListSheet
import app.lumiere.ui.shell.Notices
import app.lumiere.ui.shell.Shell
import app.lumiere.ui.shell.UpdatePrompt
import app.lumiere.ui.theme.LumiereTheme
import app.lumiere.ui.welcome.WelcomeScreen
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The mode as read from settings; [mode] null means none has been chosen yet. */
private data class Choice(
    val mode: AppMode?,
)

/**
 * The whole app: the theme, then the welcome (first launch) or the shell, with
 * the account form and the reset-password form over either when open.
 */
@Composable
fun LumiereApp(graph: AppGraph) {
    val theme by graph.prefs.theme.collectAsStateWithLifecycle(ThemeMode.DEFAULT)
    // Null until settings are read, so neither the welcome nor the shell flashes up by mistake.
    val choice by remember(graph) { graph.prefs.mode.map(::Choice) }.collectAsStateWithLifecycle(null)
    val scope = graph.scope
    // Each time the app comes back to the front, so a phone left open for days still hears of a new version.
    LifecycleStartEffect(graph) {
        graph.checkForUpdate()
        onStopOrDispose {}
    }
    var signingIn by rememberSaveable { mutableStateOf(false) }
    // The token of a reset link being used, kept with the screen once taken from the graph.
    var resetting by rememberSaveable { mutableStateOf<String?>(null) }
    val link by graph.resetLink.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        link?.let {
            resetting = it
            graph.resetLink.value = null
        }
    }
    // A share link being looked at, likewise.
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    val shared by graph.shareLink.collectAsStateWithLifecycle()
    LaunchedEffect(shared) {
        shared?.let {
            viewing = it
            graph.shareLink.value = null
        }
    }
    // An account's pictures are kept apart from the phone's own.
    val account = choice?.mode == AppMode.Account
    val pictures = remember(graph, account) { Pictures(if (account) graph.accountPosters else graph.posters, graph.previews) }
    CompositionLocalProvider(LocalPictures provides pictures) {
        LumiereTheme(theme) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                AnimatedContent(
                    targetState = choice,
                    contentKey = { it?.mode },
                    transitionSpec = { fade() },
                    label = "mode",
                ) { c ->
                    val mode = c?.mode
                    if (c == null) {
                        Box(Modifier.fillMaxSize())
                    } else if (mode == null) {
                        Box(Modifier.fillMaxSize()) {
                            WelcomeScreen({ scope.launch { graph.prefs.setMode(AppMode.Local) } }, { signingIn = true })
                            // Why the account was signed out, if it was.
                            Notices(graph.notice, {}, Modifier.align(Alignment.TopCenter).statusBarsPadding())
                        }
                    } else {
                        Shell(
                            graph = graph,
                            mode = mode,
                            theme = { theme },
                            onTheme = { scope.launch { graph.prefs.setTheme(it) } },
                            onSignIn = { signingIn = true },
                        )
                    }
                }
            }
            if (signingIn) {
                AccountSheet(
                    graph,
                    onDone = {
                        signingIn = false
                        scope.launch { graph.prefs.setMode(AppMode.Account) }
                    },
                    onClose = { signingIn = false },
                )
            }
            viewing?.let { slug -> PublicListSheet(graph, slug) { viewing = null } }
            UpdatePrompt(graph.updater, graph.installer)
            resetting?.let { token ->
                ResetSheet(
                    graph,
                    token,
                    onSignIn = {
                        resetting = null
                        signingIn = true
                    },
                    onClose = { resetting = null },
                )
            }
        }
    }
}
