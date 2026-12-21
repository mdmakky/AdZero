package app.adzero.design

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Brand constants. Screens should use [ColorScheme] roles; only [ZeroMark] paints these directly. */
object Brand {
    val Violet = Color(0xFF7658F6)
    val Lavender = Color(0xFFC3B5FF)
}

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Brand.Lavender,
    onPrimary = Color(0xFF24106E),
    primaryContainer = Brand.Violet,
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFCBC5D8),
    onSecondary = Color(0xFF322E3D),
    secondaryContainer = Color(0xFF35313F),
    onSecondaryContainer = Color(0xFFE7E1F4),
    background = Color(0xFF131216),
    onBackground = Color(0xFFECEAF0),
    surface = Color(0xFF131216),
    onSurface = Color(0xFFECEAF0),
    surfaceVariant = Color(0xFF2A2830),
    onSurfaceVariant = Color(0xFFACA8B6),
    surfaceContainerLowest = Color(0xFF0E0D10),
    surfaceContainerLow = Color(0xFF19181D),
    surfaceContainer = Color(0xFF1E1C22),
    surfaceContainerHigh = Color(0xFF26242B),
    surfaceContainerHighest = Color(0xFF312E37),
    outline = Color(0xFF7D7888),
    outlineVariant = Color(0xFF3A3742),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

internal val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF5F40E0),
    onPrimary = Color.White,
    primaryContainer = Brand.Violet,
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF5E586C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6E0F5),
    onSecondaryContainer = Color(0xFF2B2539),
    background = Color(0xFFFAF9FC),
    onBackground = Color(0xFF1B191F),
    surface = Color(0xFFFAF9FC),
    onSurface = Color(0xFF1B191F),
    surfaceVariant = Color(0xFFE8E5EE),
    onSurfaceVariant = Color(0xFF5D5968),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F2F8),
    surfaceContainer = Color(0xFFEFEDF4),
    surfaceContainerHigh = Color(0xFFE9E6EF),
    surfaceContainerHighest = Color(0xFFE2DFE9),
    outline = Color(0xFF7C7788),
    outlineVariant = Color(0xFFCECAD8),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)
