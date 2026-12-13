package app.lumiere.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Quiet and neutral. The page is a soft charcoal or warm paper with no colour
// cast, cards are solid and one step lighter with no outlines, and posters are
// the only colour. The main action is a solid pill of the opposite tone.

internal val Charcoal = Color(0xFF0F0F0E)
internal val Paper = Color(0xFFF0EFEB)
internal val Bone = Color(0xFFECECE7)
internal val Ink = Color(0xFF161614)
private val White = Color(0xFFFFFFFF)

internal val LumiereDark =
    darkColorScheme(
        primary = Bone,
        onPrimary = Ink,
        primaryContainer = Bone,
        onPrimaryContainer = Ink,
        inversePrimary = Ink,
        secondary = Color(0xFFC6C6C0),
        onSecondary = Ink,
        secondaryContainer = Bone,
        onSecondaryContainer = Ink,
        tertiary = Color(0xFFB6B6B0),
        onTertiary = Ink,
        tertiaryContainer = Color(0xFF353532),
        onTertiaryContainer = Bone,
        background = Charcoal,
        onBackground = Bone,
        surface = Charcoal,
        onSurface = Bone,
        surfaceVariant = Color(0xFF262624),
        onSurfaceVariant = Color(0xFF9D9D96),
        surfaceTint = Bone,
        inverseSurface = Bone,
        inverseOnSurface = Ink,
        error = Color(0xFFFF9A93),
        onError = Color(0xFF4A0D09),
        errorContainer = Color(0xFF4A1F1D),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF6F6F69),
        outlineVariant = Color(0xFF2A2A27),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFF373734),
        surfaceDim = Charcoal,
        surfaceContainerLowest = Color(0xFF1A1A18),
        surfaceContainerLow = Color(0xFF1C1C1A),
        surfaceContainer = Color(0xFF20201E),
        surfaceContainerHigh = Color(0xFF282826),
        surfaceContainerHighest = Color(0xFF31312E),
    )

internal val LumiereLight =
    lightColorScheme(
        primary = Ink,
        onPrimary = White,
        primaryContainer = Ink,
        onPrimaryContainer = White,
        inversePrimary = Bone,
        secondary = Color(0xFF4F4F4A),
        onSecondary = White,
        secondaryContainer = Ink,
        onSecondaryContainer = White,
        tertiary = Color(0xFF4F4F4A),
        onTertiary = White,
        tertiaryContainer = Color(0xFFDDDCD6),
        onTertiaryContainer = Ink,
        background = Paper,
        onBackground = Ink,
        surface = Paper,
        onSurface = Ink,
        surfaceVariant = Color(0xFFE4E3DD),
        onSurfaceVariant = Color(0xFF5E5F59),
        surfaceTint = Ink,
        inverseSurface = Ink,
        inverseOnSurface = Paper,
        error = Color(0xFFB3261E),
        onError = White,
        errorContainer = Color(0xFFFBE4E1),
        onErrorContainer = Color(0xFF5F0B07),
        outline = Color(0xFF86877F),
        outlineVariant = Color(0xFFE2E1DB),
        scrim = Color(0xFF000000),
        surfaceBright = White,
        surfaceDim = Color(0xFFDDDCD6),
        surfaceContainerLowest = White,
        surfaceContainerLow = Color(0xFFF8F7F4),
        surfaceContainer = Color(0xFFEBEAE5),
        surfaceContainerHigh = Color(0xFFE4E3DD),
        surfaceContainerHighest = Color(0xFFDDDCD6),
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
        paper = Color(0xFF242422),
        onPaper = Bone,
        onPaperMuted = Color(0xFFADADA6),
        glass = Color(0x14FFFFFF),
        glassLine = Color(0x14FFFFFF),
        onArt = Color(0xFFF2F2EF),
        artGlass = Color(0x66121210),
    )

internal val LightExtras =
    LumiereColors(
        paper = Color(0xFF1C1C1A),
        onPaper = Color(0xFFF3F3EF),
        onPaperMuted = Color(0xFFADADA6),
        glass = Color(0x99FFFFFF),
        glassLine = Color(0x14000000),
        onArt = Color(0xFFF2F2EF),
        artGlass = Color(0x66121210),
    )

val LocalLumiereColors = staticCompositionLocalOf { DarkExtras }
