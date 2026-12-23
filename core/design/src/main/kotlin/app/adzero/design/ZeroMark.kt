package app.adzero.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer

/** What the mark shows. */
enum class MarkState { Off, Starting, On }

/** Kept for existing callers: on or off only. */
@Composable
fun ZeroMark(active: Boolean, modifier: Modifier = Modifier) =
    ZeroMark(if (active) MarkState.On else MarkState.Off, modifier)

/**
 * The slashed zero: AdZero's mark and its protection indicator.
 * Off is a plain "0". Starting runs an arc around it. On, the slash strikes through and the ring settles with a small pop.
 * [glow] adds a soft light behind the mark while on.
 *
 * Decorative. The state must also be stated in adjacent text.
 */
@Composable
fun ZeroMark(state: MarkState, modifier: Modifier = Modifier, glow: Boolean = false) {
    val on = state == MarkState.On
    val idle = MaterialTheme.colorScheme.outline
    val mark = AdZero.colors.mark
    val ring by animateColorAsState(
        targetValue = if (state == MarkState.Off) idle else mark,
        animationSpec = tween(Motion.SLOW, easing = Motion.Emphasized),
        label = "zeroMarkColor",
    )
    val slash by animateFloatAsState(
        targetValue = if (on) 1f else 0f,
        animationSpec = if (on) tween(520, delayMillis = 140, easing = Motion.Settle) else tween(Motion.FAST),
        label = "zeroMarkSlash",
    )
    val pop = remember { Animatable(1f) }
    LaunchedEffect(on) {
        if (on) {
            pop.snapTo(0.84f)
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 420f))
        }
    }
    // The orbit only exists while starting, so an idle Home draws no frames.
    val orbit = if (state == MarkState.Starting) {
        val t by rememberInfiniteTransition(label = "zeroMarkOrbit").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
            label = "zeroMarkOrbitT",
        )
        t
    } else {
        null
    }

    // Height first: a caller that gives only leftover height (Home) gets a smaller mark, never an overflowing one.
    Canvas(
        modifier
            .aspectRatio(MARK_ASPECT, matchHeightConstraintsFirst = true)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            },
    ) {
        val stroke = size.width * STROKE
        if (glow && slash > 0f) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(mark.copy(alpha = 0.30f * slash), Color.Transparent),
                    center = center,
                    radius = size.height * 0.9f,
                ),
                radius = size.height * 0.9f,
            )
        }
        val ringPath = ringPath(stroke)
        if (orbit != null) {
            drawPath(ringPath, ring.copy(alpha = 0.18f), style = Stroke(stroke))
            drawOrbit(ringPath, orbit, ring, stroke)
        } else {
            val brush = if (state == MarkState.Off) {
                Brush.linearGradient(listOf(ring, ring))
            } else {
                Brush.linearGradient(listOf(Brand.LeafLight.copy(alpha = ring.alpha), ring), Offset(size.width, 0f), Offset(0f, size.height))
            }
            drawPath(ringPath, brush, style = Stroke(stroke))
        }
        if (slash > 0f) {
            val from = Offset(size.width * 0.36f, size.height * 0.64f)
            val to = Offset(size.width * 0.64f, size.height * 0.36f)
            drawLine(ring, from, from + (to - from) * slash, stroke, StrokeCap.Round)
        }
    }
}

/**
 * The mark as a faint background watermark: thin, rotated, always in the mark colour.
 * Pass [faded] when protection is off.
 */
@Composable
fun ZeroMarkWatermark(modifier: Modifier = Modifier, faded: Boolean = false) {
    val color = if (faded) MaterialTheme.colorScheme.outline.copy(alpha = 0.06f) else AdZero.colors.mark.copy(alpha = 0.13f)
    val tint by animateColorAsState(color, tween(Motion.SLOW), label = "watermark")
    Canvas(
        modifier
            .aspectRatio(MARK_ASPECT, matchHeightConstraintsFirst = true)
            .graphicsLayer { rotationZ = -8f },
    ) {
        val stroke = size.width * 0.075f
        drawPath(ringPath(stroke), tint, style = Stroke(stroke))
        drawLine(
            tint,
            Offset(size.width * 0.36f, size.height * 0.64f),
            Offset(size.width * 0.64f, size.height * 0.36f),
            stroke,
            StrokeCap.Round,
        )
    }
}

private fun DrawScope.ringPath(stroke: Float): Path {
    val inset = stroke / 2
    val w = size.width - stroke
    return Path().apply {
        addRoundRect(RoundRect(inset, inset, inset + w, inset + size.height - stroke, CornerRadius(w / 2)))
    }
}

/** A 30% arc travelling around the ring. */
private fun DrawScope.drawOrbit(ring: Path, t: Float, color: Color, stroke: Float) {
    val measure = PathMeasure().apply { setPath(ring, false) }
    val length = measure.length
    val start = t * length
    val end = start + length * 0.3f
    val arc = Path()
    measure.getSegment(start, minOf(end, length), arc, true)
    if (end > length) measure.getSegment(0f, end - length, arc, true)
    drawPath(arc, color, style = Stroke(stroke, cap = StrokeCap.Round))
}

private const val MARK_ASPECT = 0.74f
private const val STROKE = 0.15f
