package app.adzero.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Spacing scale (4 dp grid). */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val sm = 12.dp
    val m = 16.dp
    val ml = 20.dp
    val l = 24.dp
    val xl = 40.dp
}

/** Corner radii. Groups and cards use [l]; power rows, sheets and dialogs use [xl]. */
object Radius {
    val s = 10.dp
    val m = 16.dp
    val l = 22.dp
    val xl = 28.dp
}

/** Motion tokens. Durations in milliseconds; Compose already honours the system animation scale. */
object Motion {
    const val FAST = 160
    const val MEDIUM = 280
    const val SLOW = 420
    const val COUNT_UP = 900

    /** Emphasized decelerate: screens, sheets, state changes. */
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Things settling into place: bars, figures, the mark. */
    val Settle = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
}

/** AdZero roles beyond Material 3. */
object AdZero {
    val colors: AdZeroColors
        @Composable @ReadOnlyComposable
        get() = LocalAdZeroColors.current
}

@OptIn(ExperimentalTextApi::class)
private fun hanken(weight: FontWeight) = Font(
    R.font.hanken_grotesk,
    weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

// Bundled rather than downloadable: fetching fonts would contact a third party.
private val Hanken = FontFamily(
    hanken(FontWeight.Normal),
    hanken(FontWeight.Medium),
    hanken(FontWeight.SemiBold),
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0, figures: Boolean = false) = TextStyle(
    fontFamily = Hanken,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
    // Tabular figures keep counting numbers from jittering.
    fontFeatureSettings = if (figures) "tnum" else null,
)

private val AdZeroTypography = Typography(
    // The protection state word on Home.
    displayMedium = style(52, 54, FontWeight.SemiBold, -1.8),
    // Large screen titles.
    displaySmall = style(34, 40, FontWeight.SemiBold, -0.85),
    // Figure sentences and ledger values.
    headlineLarge = style(30, 36, FontWeight.SemiBold, -0.75, figures = true),
    headlineMedium = style(28, 34, FontWeight.SemiBold, -0.4),
    headlineSmall = style(24, 30, FontWeight.SemiBold, -0.3),
    // Sheet and dialog titles.
    titleLarge = style(22, 28, FontWeight.SemiBold, -0.3),
    titleMedium = style(17, 24, FontWeight.Medium),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(17, 25, FontWeight.Normal),
    bodyMedium = style(15, 22, FontWeight.Normal),
    bodySmall = style(13, 18, FontWeight.Normal),
    labelLarge = style(16, 20, FontWeight.SemiBold),
    labelMedium = style(13, 16, FontWeight.Medium),
    labelSmall = style(12, 16, FontWeight.Medium),
)

private val AdZeroShapes = Shapes(
    small = RoundedCornerShape(Radius.s),
    medium = RoundedCornerShape(Radius.m),
    large = RoundedCornerShape(Radius.l),
    extraLarge = RoundedCornerShape(Radius.xl),
)

@Composable
fun AdZeroTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAdZeroColors provides if (darkTheme) DarkExtras else LightExtras) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AdZeroTypography,
            shapes = AdZeroShapes,
            content = content,
        )
    }
}
