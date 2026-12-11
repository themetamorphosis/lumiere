package app.lumiere.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.lumiere.core.settings.ThemeMode

/** Soft, generous corners: fields 12, tiles 20, cards 28, hero cards and sheets 36. Posters 16; buttons are pills. */
private val LumiereShapes =
    Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(36.dp),
    )

/** A poster's corners. */
val PosterShape = RoundedCornerShape(16.dp)

@Composable
fun LumiereTheme(
    theme: ThemeMode,
    content: @Composable () -> Unit,
) {
    val dark = theme.isDark(isSystemInDarkTheme())
    // Status and navigation bar icons follow the app's scheme, not the phone's.
    val view = LocalView.current
    SideEffect {
        val window = (view.context as Activity).window
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalLumiereColors provides if (dark) DarkExtras else LightExtras) {
        MaterialExpressiveTheme(
            colorScheme = if (dark) LumiereDark else LumiereLight,
            motionScheme = MotionScheme.expressive(),
            shapes = LumiereShapes,
            typography = LumiereTypography,
            content = content,
        )
    }
}
