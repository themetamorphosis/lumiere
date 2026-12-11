package app.lumiere.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.common.LocalPictures
import app.lumiere.ui.common.Pictures
import app.lumiere.ui.shell.Shell
import app.lumiere.ui.theme.LumiereTheme
import app.lumiere.ui.welcome.WelcomeScreen
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The mode as read from settings; [mode] null means none has been chosen yet. */
private data class Choice(
    val mode: AppMode?,
)

/** The whole app: the theme, then the welcome (first launch) or the shell. */
@Composable
fun LumiereApp(graph: AppGraph) {
    val theme by graph.prefs.theme.collectAsStateWithLifecycle(ThemeMode.DEFAULT)
    // Null until settings are read, so neither the welcome nor the shell flashes up by mistake.
    val choice by remember(graph) { graph.prefs.mode.map(::Choice) }.collectAsStateWithLifecycle(null)
    val scope = graph.scope
    val pictures = remember(graph) { Pictures(graph.posters, graph.previews) }
    CompositionLocalProvider(LocalPictures provides pictures) {
        LumiereTheme(theme) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                AnimatedContent(
                    targetState = choice,
                    contentKey = { it?.mode },
                    // Chosen: the stage fades away and the app grows in behind it.
                    transitionSpec = {
                        (fadeIn(tween(420, 120)) + scaleIn(tween(520, 120), initialScale = 0.96f)) togetherWith
                            fadeOut(tween(260))
                    },
                    label = "mode",
                ) { c ->
                    val mode = c?.mode
                    if (c == null) {
                        Box(Modifier.fillMaxSize())
                    } else if (mode == null) {
                        WelcomeScreen { scope.launch { graph.prefs.setMode(it) } }
                    } else {
                        Shell(
                            graph = graph,
                            mode = mode,
                            theme = { theme },
                            onTheme = { scope.launch { graph.prefs.setTheme(it) } },
                            onChooseAgain = { scope.launch { graph.prefs.setMode(null) } },
                        )
                    }
                }
            }
        }
    }
}
