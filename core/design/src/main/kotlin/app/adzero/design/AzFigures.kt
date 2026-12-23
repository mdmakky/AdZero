package app.adzero.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import java.text.NumberFormat

/**
 * A number that rolls up from 0 the first time it is shown, then eases to new values.
 * Screen readers get the final value only.
 */
@Composable
fun AzCountUp(
    value: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.headlineLarge,
    color: Color = Color.Unspecified,
    format: (Long) -> String = { NumberFormat.getIntegerInstance().format(it) },
) {
    val shown = remember { Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(value) {
        shown.animateTo(value.toFloat(), tween(if (first) Motion.COUNT_UP else Motion.MEDIUM, easing = Motion.Settle))
        first = false
    }
    Text(
        format(shown.value.toLong()),
        modifier.semantics { contentDescription = format(value) },
        style = style,
        color = color,
    )
}

/** One figure in an [AzLedger]. */
data class LedgerItem(val value: Long, val label: String, val accent: Boolean = false)

/** Two or three figures side by side, split by hairlines. */
@Composable
fun AzLedger(items: List<LedgerItem>, modifier: Modifier = Modifier) {
    Row(
        modifier
            .padding(horizontal = Space.l)
            .height(IntrinsicSize.Min),
    ) {
        items.forEachIndexed { i, item ->
            if (i > 0) VerticalHairline()
            Column {
                AzCountUp(item.value, color = if (item.accent) AdZero.colors.accentText else MaterialTheme.colorScheme.onSurface)
                Text(item.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun VerticalHairline() {
    val c = AdZero.colors.hairlineStrong
    Canvas(
        Modifier
            .padding(horizontal = Space.l)
            .width(1.dp)
            .fillMaxHeight(),
    ) { drawRect(c) }
}

/**
 * Today at a glance: one bar per hour, the current hour in full accent, the rest of the day as faint dashes.
 * Bars rise into place the first time they are shown.
 *
 * @param perHour counts for the hours elapsed so far (index 0 = midnight); at most 24.
 * @param description what a screen reader should hear, e.g. "Blocked per hour today, busiest at 8 am".
 * @param axis five labels under the bars: midnight, 6, noon, 6, now.
 */
@Composable
fun AzDayStrip(perHour: List<Long>, description: String, axis: List<String>, modifier: Modifier = Modifier) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(560, easing = Motion.Settle)) }
    val fill = AdZero.colors.accentFill
    val later = AdZero.colors.hairlineStrong
    val max = (perHour.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Space.l)
            .semantics { contentDescription = description },
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(36.dp),
        ) {
            val gap = 3.dp.toPx()
            val w = (size.width - gap * 23) / 24
            val r = CornerRadius(2.dp.toPx())
            for (h in 0 until 24) {
                val x = h * (w + gap)
                if (h < perHour.size) {
                    val frac = (perHour[h].toFloat() / max).coerceAtLeast(0.08f) * rise.value
                    val bh = size.height * frac
                    val color = if (h == perHour.lastIndex) fill else fill.copy(alpha = 0.55f)
                    drawRoundRect(color, Offset(x, size.height - bh), Size(w, bh), r)
                } else {
                    val bh = 3.dp.toPx()
                    drawRoundRect(later, Offset(x, size.height - bh), Size(w, bh), r)
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            axis.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline) }
        }
    }
}
