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

/** Soft, generous corners: fields 12, tiles 18, rows 22, cards and posters 26, hero cards and sheets 40. Buttons are pills. */
private val LumiereShapes =
    Shapes(
        extraSmall = RoundedCornerShape(12.dp),
        small = RoundedCornerShape(18.dp),
        medium = RoundedCornerShape(22.dp),
        large = RoundedCornerShape(26.dp),
        extraLarge = RoundedCornerShape(40.dp),
    )

/** A poster's corners. */
val PosterShape = RoundedCornerShape(26.dp)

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
