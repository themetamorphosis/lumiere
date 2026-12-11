package app.lumiere.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.lumiere.R

private fun manrope(weight: FontWeight) =
    Font(R.font.manrope, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

/** Manrope: one variable file (SIL OFL, `android/licenses/Manrope-OFL.txt`) at the weights the app uses. */
val Manrope =
    FontFamily(
        manrope(FontWeight.Light),
        manrope(FontWeight.Normal),
        manrope(FontWeight.Medium),
        manrope(FontWeight.SemiBold),
        manrope(FontWeight.Bold),
        manrope(FontWeight.ExtraBold),
    )

// Figures in columns: every digit the same width, so counts and runtimes do not jitter.
private const val TABULAR = "tnum"

private fun TextStyle.tuned(
    weight: FontWeight,
    tracking: Double,
    figures: Boolean = false,
) = copy(
    fontFamily = Manrope,
    fontWeight = weight,
    letterSpacing = tracking.em,
    fontFeatureSettings = if (figures) TABULAR else null,
)

/** M3's type scale in Manrope: titles bold and tight, body text calm. */
internal val LumiereTypography =
    Typography().run {
        Typography(
            displayLarge = displayLarge.tuned(FontWeight.Bold, -0.035, figures = true),
            displayMedium = displayMedium.tuned(FontWeight.Bold, -0.03, figures = true),
            displaySmall = displaySmall.tuned(FontWeight.Bold, -0.025, figures = true),
            headlineLarge = headlineLarge.tuned(FontWeight.Bold, -0.025, figures = true),
            headlineMedium = headlineMedium.tuned(FontWeight.Bold, -0.02, figures = true),
            headlineSmall = headlineSmall.tuned(FontWeight.Bold, -0.015, figures = true),
            titleLarge = titleLarge.tuned(FontWeight.Bold, -0.015),
            titleMedium = titleMedium.tuned(FontWeight.SemiBold, -0.005),
            titleSmall = titleSmall.tuned(FontWeight.SemiBold, 0.0),
            bodyLarge = bodyLarge.tuned(FontWeight.Normal, 0.0),
            bodyMedium = bodyMedium.tuned(FontWeight.Normal, 0.0),
            bodySmall = bodySmall.tuned(FontWeight.Medium, 0.005),
            labelLarge = labelLarge.tuned(FontWeight.SemiBold, 0.0),
            labelMedium = labelMedium.tuned(FontWeight.SemiBold, 0.005),
            labelSmall = labelSmall.tuned(FontWeight.SemiBold, 0.01),
        )
    }

/** The name, in wide spaced capitals, as on the welcome. */
val WordmarkStyle =
    TextStyle(
        fontFamily = Manrope,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.28.em,
    )

/** The app's own colours beside M3's: see [LumiereColors]. */
val MaterialTheme.lumiere: LumiereColors
    @Composable @ReadOnlyComposable
    get() = LocalLumiereColors.current
