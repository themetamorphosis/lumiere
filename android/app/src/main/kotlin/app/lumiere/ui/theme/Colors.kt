package app.lumiere.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Midnight and amber. Posters are the colour; the chrome stays quiet so the
// artwork carries each screen. Amber is the one accent, taken from the web's
// --accent-amber: a fill under midnight text (the chosen tab, a chip, the main
// action) or an icon, never small text on a light card. In the light scheme
// M3's primary is ink, so stock buttons are ink pills with white text and amber
// lives in the containers; in the dark scheme amber itself is primary.

internal val Midnight = Color(0xFF0B0B0F)
internal val Amber = Color(0xFFF0A500)

/** Amber deepened for the light page, where it shows as an icon or a large figure. */
internal val AmberDeep = Color(0xFFB87800)
internal val Paper = Color(0xFFF5F2EC)
internal val Ink = Color(0xFF16151C)

internal val LumiereLight =
    lightColorScheme(
        primary = Ink,
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Amber,
        onPrimaryContainer = Midnight,
        inversePrimary = Amber,
        secondary = Color(0xFF5A564E),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Amber,
        onSecondaryContainer = Midnight,
        tertiary = Color(0xFF6A4FC4),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE9E1FF),
        onTertiaryContainer = Color(0xFF26145E),
        background = Paper,
        onBackground = Ink,
        surface = Paper,
        onSurface = Ink,
        surfaceVariant = Color(0xFFE9E4DA),
        onSurfaceVariant = Color(0xFF66625A),
        surfaceTint = Ink,
        inverseSurface = Ink,
        inverseOnSurface = Color(0xFFF5F2EC),
        error = Color(0xFFB3261E),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFBE4E1),
        onErrorContainer = Color(0xFF5F0B07),
        outline = Color(0xFF8E897F),
        outlineVariant = Color(0xFFE2DDD2),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFFFFFFFF),
        surfaceDim = Color(0xFFDDD8CE),
        // Cards are white on the warm page.
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFAF8F3),
        surfaceContainer = Color(0xFFF0ECE4),
        surfaceContainerHigh = Color(0xFFEAE5DC),
        surfaceContainerHighest = Color(0xFFE3DED3),
    )

internal val LumiereDark =
    darkColorScheme(
        primary = Amber,
        onPrimary = Midnight,
        primaryContainer = Amber,
        onPrimaryContainer = Midnight,
        inversePrimary = AmberDeep,
        secondary = Color(0xFFCAC5BC),
        onSecondary = Color(0xFF2A2822),
        secondaryContainer = Amber,
        onSecondaryContainer = Midnight,
        tertiary = Color(0xFFC4B5FD),
        onTertiary = Color(0xFF2A1A66),
        tertiaryContainer = Color(0xFF3B2C7A),
        onTertiaryContainer = Color(0xFFE9E1FF),
        background = Midnight,
        onBackground = Color(0xFFF2EFE8),
        surface = Midnight,
        onSurface = Color(0xFFF2EFE8),
        surfaceVariant = Color(0xFF25252E),
        onSurfaceVariant = Color(0xFFA19D96),
        surfaceTint = Amber,
        inverseSurface = Color(0xFFF2EFE8),
        inverseOnSurface = Color(0xFF16151C),
        error = Color(0xFFFF8A80),
        onError = Color(0xFF5F0B07),
        errorContainer = Color(0xFF4A1714),
        onErrorContainer = Color(0xFFFFDAD5),
        outline = Color(0xFF6E6A73),
        outlineVariant = Color(0xFF26262F),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFF32323C),
        surfaceDim = Midnight,
        // The card colour: a step lighter than the page.
        surfaceContainerLowest = Color(0xFF15151C),
        surfaceContainerLow = Color(0xFF18181F),
        surfaceContainer = Color(0xFF1C1C24),
        surfaceContainerHigh = Color(0xFF23232C),
        surfaceContainerHighest = Color(0xFF2B2B35),
    )

/**
 * The colours M3 has no role for: the page itself, the dark hero card and its
 * text, amber as a fill ([accent], with [onAccent] on it) and as an icon on the
 * page ([accentInk]), the three statuses, the scrim over artwork and the quiet
 * track behind chips and fields.
 */
@Immutable
data class LumiereColors(
    val page: Color,
    val hero: Color,
    val onHero: Color,
    val onHeroMuted: Color,
    val accent: Color,
    val onAccent: Color,
    val accentInk: Color,
    val watched: Color,
    val watching: Color,
    val wishlist: Color,
    val scrim: Color,
    val track: Color,
)

internal val LightExtras =
    LumiereColors(
        page = Paper,
        hero = Ink,
        onHero = Color(0xFFFFFFFF),
        onHeroMuted = Color(0xFFA9A59E),
        accent = Amber,
        onAccent = Midnight,
        accentInk = AmberDeep,
        watched = Color(0xFF3DBA6E),
        watching = Amber,
        wishlist = Color(0xFFA78BFA),
        scrim = Color(0x99000000),
        track = Color(0xFFEDE8DF),
    )

internal val DarkExtras =
    LumiereColors(
        page = Midnight,
        hero = Color(0xFF1C1C25),
        onHero = Color(0xFFFFFFFF),
        onHeroMuted = Color(0xFF9E9AA6),
        accent = Amber,
        onAccent = Midnight,
        accentInk = Amber,
        watched = Color(0xFF3DBA6E),
        watching = Amber,
        wishlist = Color(0xFFA78BFA),
        scrim = Color(0x99000000),
        track = Color(0xFF22222B),
    )

val LocalLumiereColors = staticCompositionLocalOf { DarkExtras }

/** The stage behind the welcome and first load: always a dark cinema, in either scheme. */
internal val StageNight = Color(0xFF060609)

/**
 * The welcome stage's wall of blurred posters: deep cinema tones (top, bottom).
 * Nine of them, so the wall's drift loops without a seam.
 */
internal val PosterWall =
    listOf(
        Color(0xFF1F3A4D) to Color(0xFF0E1A24),
        Color(0xFF5A1E24) to Color(0xFF240C10),
        Color(0xFF2E2A5E) to Color(0xFF14122B),
        Color(0xFF6B4A12) to Color(0xFF2A1C06),
        Color(0xFF1E4A36) to Color(0xFF0C1F17),
        Color(0xFF4A2350) to Color(0xFF1E0E22),
        Color(0xFF3A3F47) to Color(0xFF16181C),
        Color(0xFF6A2E14) to Color(0xFF2A1208),
        Color(0xFF213B5E) to Color(0xFF0D1828),
    )
