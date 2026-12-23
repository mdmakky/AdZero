package app.adzero.design

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Brand constants: OLED black + Mangrove (owner decision, docs/redesign/design-direction.md).
 * Screens use [ColorScheme] roles and [AdZeroColors]; only [ZeroMark] and the launcher icon paint these directly.
 */
object Brand {
    /** Accent fill: switches, primary buttons, bars. White text on it is 4.9:1. */
    val Mangrove = Color(0xFF1B7F5C)

    /** Accent as text and icons on dark surfaces. */
    val Mint = Color(0xFF5FD39F)

    /** The mark and its glow. */
    val Leaf = Color(0xFF3FC48D)

    /** Light end of the mark gradient. */
    val LeafLight = Color(0xFF8BE6BD)
}

/** Roles Material 3 has no slot for. Read them through [AdZero.colors]. */
@Immutable
data class AdZeroColors(
    /** Filled accent: switch tracks, primary buttons, bars. */
    val accentFill: Color,
    val onAccentFill: Color,
    /** Accent as text, figures and icons. */
    val accentText: Color,
    /** Tint behind selected and active things. */
    val accentSoft: Color,
    val mark: Color,
    val ok: Color,
    val warn: Color,
    val warnSoft: Color,
    val badSoft: Color,
    /** Filled destructive button. White text on it passes AA. */
    val dangerFill: Color,
    val hairline: Color,
    val hairlineStrong: Color,
)

internal val DarkExtras = AdZeroColors(
    accentFill = Brand.Mangrove,
    onAccentFill = Color.White,
    accentText = Brand.Mint,
    accentSoft = Brand.Leaf.copy(alpha = 0.15f),
    mark = Brand.Leaf,
    ok = Color(0xFF7FD6B0),
    warn = Color(0xFFEBA552),
    warnSoft = Color(0xFFEBA552).copy(alpha = 0.16f),
    badSoft = Color(0xFFFF7A72).copy(alpha = 0.14f),
    dangerFill = Color(0xFFC9362E),
    hairline = Color(0xFFC8FFE6).copy(alpha = 0.075f),
    hairlineStrong = Color(0xFFC8FFE6).copy(alpha = 0.13f),
)

internal val LightExtras = AdZeroColors(
    accentFill = Brand.Mangrove,
    onAccentFill = Color.White,
    accentText = Color(0xFF17704F),
    accentSoft = Brand.Mangrove.copy(alpha = 0.12f),
    mark = Brand.Mangrove,
    ok = Color(0xFF17704F),
    warn = Color(0xFF8A5A00),
    warnSoft = Color(0xFFB57A14).copy(alpha = 0.14f),
    badSoft = Color(0xFFBA1A1A).copy(alpha = 0.10f),
    dangerFill = Color(0xFFBA1A1A),
    hairline = Color(0xFF0E1C15).copy(alpha = 0.08f),
    hairlineStrong = Color(0xFF0E1C15).copy(alpha = 0.14f),
)

internal val LocalAdZeroColors = staticCompositionLocalOf { DarkExtras }

// Dark is OLED: the ground is true black; surfaces carry a trace of green.
internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Brand.Mint,
    onPrimary = Color(0xFF00391F),
    primaryContainer = Brand.Mangrove,
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFB4C9BE),
    onSecondary = Color(0xFF1F352A),
    secondaryContainer = Color(0xFF133526),
    onSecondaryContainer = Color(0xFFBFEFD8),
    tertiary = Brand.Mint,
    onTertiary = Color(0xFF00391F),
    background = Color.Black,
    onBackground = Color(0xFFF3F2F6),
    surface = Color.Black,
    onSurface = Color(0xFFF3F2F6),
    surfaceVariant = Color(0xFF17211C),
    onSurfaceVariant = Color(0xFFA9B5AE),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A100D),
    surfaceContainer = Color(0xFF101814),
    surfaceContainerHigh = Color(0xFF17211C),
    surfaceContainerHighest = Color(0xFF1F2A24),
    inverseSurface = Color(0xFFF1F4F2),
    inverseOnSurface = Color(0xFF0A100D),
    inversePrimary = Color(0xFF17704F),
    outline = Color(0xFF7F8B84),
    outlineVariant = Color(0xFF1E2923),
    error = Color(0xFFFF7A72),
    onError = Color(0xFF410002),
    errorContainer = Color(0xFF3B0D0A),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color.Black,
)

internal val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF17704F),
    onPrimary = Color.White,
    primaryContainer = Brand.Mangrove,
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF4E6359),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5EFE3),
    onSecondaryContainer = Color(0xFF0B3A27),
    tertiary = Color(0xFF17704F),
    onTertiary = Color.White,
    background = Color(0xFFF6F8F7),
    onBackground = Color(0xFF141816),
    surface = Color(0xFFF6F8F7),
    onSurface = Color(0xFF141816),
    surfaceVariant = Color(0xFFE6EBE8),
    onSurfaceVariant = Color(0xFF56605B),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF0F3F1),
    surfaceContainerHigh = Color(0xFFE6EBE8),
    surfaceContainerHighest = Color(0xFFDDE3DF),
    inverseSurface = Color(0xFF1C2420),
    inverseOnSurface = Color(0xFFF1F4F2),
    inversePrimary = Brand.Mint,
    outline = Color(0xFF6F7A74),
    outlineVariant = Color(0xFFD3DAD6),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)
