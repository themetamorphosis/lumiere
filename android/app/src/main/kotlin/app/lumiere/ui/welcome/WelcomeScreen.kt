package app.lumiere.ui.welcome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import app.lumiere.ui.theme.WordmarkStyle

/**
 * First launch: the lens, far larger than the screen has room for, over the
 * plain page, with the name and the two ways to use the app at the foot. Using
 * it on this phone is the main choice; [onSignIn] opens the account form.
 */
@Composable
fun WelcomeScreen(
    onLocal: () -> Unit,
    onSignIn: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // It runs off the right edge, but never down into the name.
            val size = min(maxWidth * 1.2f, maxHeight * 0.92f)
            Lens(
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .offset(x = maxWidth * 0.15f, y = 16.dp)
                    .size(size),
            )
        }
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("LUMIÈRE", style = WordmarkStyle, color = colors.onBackground, modifier = Modifier.semantics { heading() })
            Text(
                "FILMS · SERIES · ANIME",
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 0.4.em,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(34.dp))
            Button(onClick = onLocal, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Use on this phone") }
            Button(
                onClick = onSignIn,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(56.dp),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colors.onBackground.copy(alpha = 0.07f),
                        contentColor = colors.onBackground,
                    ),
            ) { Text("Sign in") }
            Text(
                "No account needed to start.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 14.dp),
            )
        }
    }
}

/** The logo: two quarter circles on a grid 52 wide, as in `ic_launcher_foreground`. */
@Composable
private fun Lens(modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onBackground
    Canvas(modifier.testTag("welcome-lens")) {
        val unit = size.width / 52f
        val quarter = Size(76 * unit, 76 * unit)
        drawArc(ink, 180f, 90f, useCenter = true, size = quarter)
        drawArc(ink, 0f, 90f, useCenter = true, topLeft = Offset(-24 * unit, -24 * unit), size = quarter)
    }
}
