package app.lumiere.ui.welcome

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.lumiere.R
import app.lumiere.core.settings.AppMode
import app.lumiere.ui.common.liquidGlass
import app.lumiere.ui.theme.WordmarkStyle
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

// The night around the photograph, the same in either scheme.
private val Night = Color(0xFF0E1114)

/**
 * First launch: a cinema marquee in the rain, filling the screen, and a pane of
 * glass over its foot with the name and the two ways to use the app. Using it
 * on this phone is the main choice; signing in waits for accounts (Phase 6), so
 * for now it says so.
 */
@Composable
fun WelcomeScreen(onChoose: (AppMode) -> Unit) {
    val k = MaterialTheme.lumiere
    var explain by rememberSaveable { mutableStateOf(false) }
    val photo = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize().background(Night)) {
        Box(Modifier.fillMaxSize().layerBackdrop(photo)) {
            Image(painterResource(R.drawable.welcome_marquee), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(0f to Night.copy(alpha = 0.3f), 0.4f to Color.Transparent, 1f to Night)),
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .liquidGlass(photo, RoundedCornerShape(44.dp), k.artGlass, k.glassLine, lens = 28.dp, blur = 16.dp)
                .padding(start = 24.dp, end = 24.dp, top = 34.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("LUMIÈRE", style = WordmarkStyle, color = k.onArt, modifier = Modifier.semantics { heading() })
            Text(
                "FILMS · SERIES · ANIME",
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 0.4.em,
                color = k.onArt.copy(alpha = 0.82f),
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(34.dp))
            Button(
                onClick = { onChoose(AppMode.Local) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = k.onArt, contentColor = Night),
            ) { Text("Use on this phone") }
            Button(
                onClick = { explain = true },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = k.onArt.copy(alpha = 0.12f), contentColor = k.onArt),
            ) { Text("Sign in") }
            Text(
                "No account needed to start.",
                style = MaterialTheme.typography.bodySmall,
                color = k.onArt.copy(alpha = 0.82f),
                modifier = Modifier.padding(top = 14.dp),
            )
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
