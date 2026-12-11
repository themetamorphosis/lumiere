package app.lumiere.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Slate and glass. The artwork is the only colour: the chrome is cool slate,
// off-white and clear glass, with no accent. The main action is a solid pale
// pill on the dark page and an ink one on the light page.

internal val Slate = Color(0xFF1A2025)
internal val Mist = Color(0xFFE9EEF0)
internal val Frost = Color(0xFFDCE3E6)
internal val Ink = Color(0xFF151A1D)
private val White = Color(0xFFFFFFFF)

internal val LumiereDark =
    darkColorScheme(
        primary = Frost,
        onPrimary = Ink,
        primaryContainer = Frost,
        onPrimaryContainer = Ink,
        inversePrimary = Ink,
        secondary = Color(0xFFC3CED3),
        onSecondary = Ink,
        secondaryContainer = Frost,
        onSecondaryContainer = Ink,
        tertiary = Color(0xFFB4C0C6),
        onTertiary = Ink,
        tertiaryContainer = Color(0xFF3A464D),
        onTertiaryContainer = Color(0xFFE4EAED),
        background = Slate,
        onBackground = Color(0xFFF2F5F6),
        surface = Slate,
        onSurface = Color(0xFFF2F5F6),
        surfaceVariant = Color(0xFF2C353B),
        onSurfaceVariant = Color(0xFFAFBCC2),
        surfaceTint = Frost,
        inverseSurface = Frost,
        inverseOnSurface = Ink,
        error = Color(0xFFFF9A93),
        onError = Color(0xFF4A0D09),
        errorContainer = Color(0xFF4A1F1D),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF74838B),
        outlineVariant = Color(0xFF323C43),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFF3A444B),
        surfaceDim = Slate,
        surfaceContainerLowest = Color(0xFF232A30),
        surfaceContainerLow = Color(0xFF20272C),
        surfaceContainer = Color(0xFF262E34),
        surfaceContainerHigh = Color(0xFF2C353B),
        surfaceContainerHighest = Color(0xFF333D44),
    )

internal val LumiereLight =
    lightColorScheme(
        primary = Ink,
        onPrimary = White,
        primaryContainer = Ink,
        onPrimaryContainer = White,
        inversePrimary = Frost,
        secondary = Color(0xFF46535A),
        onSecondary = White,
        secondaryContainer = Ink,
        onSecondaryContainer = White,
        tertiary = Color(0xFF46535A),
        onTertiary = White,
        tertiaryContainer = Color(0xFFD3DCE0),
        onTertiaryContainer = Ink,
        background = Mist,
        onBackground = Ink,
        surface = Mist,
        onSurface = Ink,
        surfaceVariant = Color(0xFFD9E1E4),
        onSurfaceVariant = Color(0xFF48555C),
        surfaceTint = Ink,
        inverseSurface = Ink,
        inverseOnSurface = Mist,
        error = Color(0xFFB3261E),
        onError = White,
        errorContainer = Color(0xFFFBE4E1),
        onErrorContainer = Color(0xFF5F0B07),
        outline = Color(0xFF78868D),
        outlineVariant = Color(0xFFCDD6DA),
        scrim = Color(0xFF000000),
        surfaceBright = White,
        surfaceDim = Color(0xFFD3DCE0),
        surfaceContainerLowest = White,
        surfaceContainerLow = Color(0xFFF4F7F8),
        surfaceContainer = Color(0xFFE2E8EB),
        surfaceContainerHigh = Color(0xFFDCE3E6),
        surfaceContainerHighest = Color(0xFFD3DCE0),
    )

/**
 * The colours M3 has no role for: the solid card a screen leads with and its
 * text, the tint of clear glass and its edge, and what goes over artwork (white
 * text, and a darker glass so it reads on a bright picture).
 */
@Immutable
data class LumiereColors(
    val paper: Color,
    val onPaper: Color,
    val onPaperMuted: Color,
    val glass: Color,
    val glassLine: Color,
    val onArt: Color,
    val artGlass: Color,
)

internal val DarkExtras =
    LumiereColors(
        paper = Frost,
        onPaper = Ink,
        onPaperMuted = Color(0xFF46535A),
        glass = Color(0x14FFFFFF),
        glassLine = Color(0x1FFFFFFF),
        onArt = Color(0xFFF2F5F6),
        artGlass = Color(0x59141A1E),
    )

internal val LightExtras =
    LumiereColors(
        paper = White,
        onPaper = Ink,
        onPaperMuted = Color(0xFF48555C),
        glass = Color(0x80FFFFFF),
        glassLine = Color(0xB3FFFFFF),
        onArt = Color(0xFFF2F5F6),
        artGlass = Color(0x59141A1E),
    )

val LocalLumiereColors = staticCompositionLocalOf { DarkExtras }
