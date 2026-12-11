package app.lumiere.ui.welcome

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.auth.BeamMood
import app.lumiere.core.settings.AppMode
import app.lumiere.ui.common.SHEET_SHAPE
import app.lumiere.ui.common.Stage
import app.lumiere.ui.common.rememberReducedMotion
import app.lumiere.ui.theme.StageNight
import app.lumiere.ui.theme.WordmarkStyle
import app.lumiere.ui.theme.lumiere

/**
 * First launch: the projector stage with the name over it, and a sheet with
 * the two ways to use the app. Using it on this phone is the main choice;
 * signing in waits for accounts (Phase 6), so for now it says so.
 */
@Composable
fun WelcomeScreen(onChoose: (AppMode) -> Unit) {
    val k = MaterialTheme.lumiere
    var explain by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(StageNight)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Stage(BeamMood.Idle, still = rememberReducedMotion(), modifier = Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 28.dp, vertical = 24.dp)) {
                Text("Lumière", style = WordmarkStyle, color = k.onHero, modifier = Modifier.semantics { heading() })
                Text(
                    "Every film, series and anime you love, in one place.",
                    style = MaterialTheme.typography.titleMedium,
                    color = k.onHeroMuted,
                    modifier = Modifier.widthIn(max = 320.dp).padding(top = 4.dp),
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().clip(SHEET_SHAPE).background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.widthIn(max = 560.dp).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("How do you want to start?", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp))
                Choice(
                    R.drawable.ic_smartphone,
                    "Use on this phone",
                    "No account. Your library stays on this device.",
                    accent = true,
                ) { onChoose(AppMode.Local) }
                Choice(R.drawable.ic_login, "Sign in", "Use your Lumière account from the web.", accent = false) { explain = true }
                Text(
                    "You can change this later in More.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
    }
    if (explain) {
        AlertDialog(
            onDismissRequest = { explain = false },
            icon = { Icon(painterResource(R.drawable.ic_login), null) },
            title = { Text("Accounts come in a later update") },
            text = { Text("For now Lumière runs on this phone. When accounts arrive, your library moves over in one step.") },
            confirmButton = {
                TextButton(onClick = {
                    explain = false
                    onChoose(AppMode.Local)
                }) { Text("Start on this phone") }
            },
            dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } },
        )
    }
}

/** One way to start, as a card: amber for the main one, a quiet card for the other. */
@Composable
private fun Choice(
    @DrawableRes icon: Int,
    title: String,
    line: String,
    accent: Boolean,
    onClick: () -> Unit,
) {
    val k = MaterialTheme.lumiere
    val c = MaterialTheme.colorScheme
    val ink = if (accent) k.onAccent else c.onSurface
    val muted = if (accent) k.onAccent.copy(alpha = 0.74f) else c.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (accent) k.accent else c.surfaceContainerLowest,
        contentColor = ink,
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).background(if (accent) k.onAccent.copy(alpha = 0.12f) else k.track, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), null, Modifier.size(22.dp), tint = ink)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(line, style = MaterialTheme.typography.bodyMedium, color = muted)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = muted)
        }
    }
}
