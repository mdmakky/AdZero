package app.adzero.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp

/**
 * The slashed zero: AdZero's mark and its protection indicator.
 * Inactive is a thin open zero; active thickens, fills with the brand gradient and gains the slash.
 *
 * Decorative. The state must also be stated in adjacent text.
 */
@Composable
fun ZeroMark(active: Boolean, modifier: Modifier = Modifier) {
    val progress by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 700),
        label = "zeroMark",
    )
    val idle = MaterialTheme.colorScheme.outline

    // Height first: a caller that gives only leftover height (Home) gets a smaller mark, never an overflowing one.
    Canvas(modifier.aspectRatio(MARK_ASPECT, matchHeightConstraintsFirst = true)) {
        val stroke = size.width * (0.05f + 0.13f * progress)
        val inset = stroke / 2
        val brush = Brush.linearGradient(
            colors = listOf(lerp(idle, Brand.Lavender, progress), lerp(idle, Brand.Violet, progress)),
            start = Offset(size.width, 0f),
            end = Offset(0f, size.height),
        )
        drawRoundRect(
            brush = brush,
            topLeft = Offset(inset, inset),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius((size.width - stroke) / 2),
            style = Stroke(stroke),
        )
        if (progress > 0f) {
            val from = Offset(size.width * 0.36f, size.height * 0.66f)
            val to = Offset(size.width * 0.64f, size.height * 0.34f)
            drawLine(brush, from, from + (to - from) * progress, stroke * 0.8f, StrokeCap.Round)
        }
    }
}

private const val MARK_ASPECT = 0.74f
