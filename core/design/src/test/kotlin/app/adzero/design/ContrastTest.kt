package app.adzero.design

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrastTest {
    @Test fun darkMeetsWcagAA() = check("dark", DarkColors)

    @Test fun lightMeetsWcagAA() = check("light", LightColors)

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
