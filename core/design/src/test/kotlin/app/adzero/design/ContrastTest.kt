package app.adzero.design

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrastTest {
    @Test fun darkMeetsWcagAA() = check("dark", DarkColors)

    @Test fun lightMeetsWcagAA() = check("light", LightColors)

    @Test fun darkExtrasMeetWcagAA() = checkExtras("dark", DarkColors, DarkExtras)

    @Test fun lightExtrasMeetWcagAA() = checkExtras("light", LightColors, LightExtras)

    private fun checkExtras(name: String, c: ColorScheme, x: AdZeroColors) {
        listOf(c.background, c.surfaceContainerLow, c.surfaceContainer).forEach { bg ->
            assertContrast(name, x.accentText, bg, 4.5f)
            assertContrast(name, x.warn, bg, 4.5f)
            assertContrast(name, x.ok, bg, 4.5f)
            // The mark and the accent fill are graphics (switch track, bars, ring).
            assertContrast(name, x.mark, bg, 3f)
        }
        assertContrast(name, x.onAccentFill, x.accentFill, 4.5f)
        assertContrast(name, androidx.compose.ui.graphics.Color.White, x.dangerFill, 4.5f)
        // Soft tints sit on surfaces; text on them must still read.
        val soft = x.accentSoft.compositeOver(c.surfaceContainer)
        assertContrast(name, x.accentText, soft, 4.5f)
        assertContrast(name, c.inversePrimary, c.inverseSurface, 4.5f)
    }

    private fun check(name: String, c: ColorScheme) {
        val surfaces = listOf(c.background, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh)
        val text = surfaces.flatMap { bg -> listOf(c.onSurface to bg, c.onSurfaceVariant to bg, c.primary to bg) } +
            listOf(
                c.onPrimary to c.primary,
                c.onPrimaryContainer to c.primaryContainer,
                c.onSecondaryContainer to c.secondaryContainer,
                c.error to c.background,
                c.onError to c.error,
            )
        text.forEach { (fg, bg) -> assertContrast(name, fg, bg, 4.5f) }
        // Non-text graphics: the inactive ZeroMark is drawn in outline.
        assertContrast(name, c.outline, c.background, 3f)
    }

    private fun assertContrast(name: String, fg: Color, bg: Color, min: Float) {
        val (hi, lo) = listOf(fg.luminance(), bg.luminance()).sortedDescending()
        val ratio = (hi + 0.05f) / (lo + 0.05f)
        assertTrue("$name: $fg on $bg is $ratio, needs $min", ratio >= min)
    }
}
