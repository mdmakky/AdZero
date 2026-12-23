package app.adzero.feature.network

import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.data.DayUsage
import app.adzero.design.Space
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The ranges every M6 screen offers; [days] includes today. */
enum class NetRange(val days: Int) { TODAY(1), WEEK(7), MONTH(30) }

/** UIDs Android reports without an app behind them (NetworkStats.Bucket.UID_REMOVED, UID_TETHERING). */
private const val UID_REMOVED = -4
private const val UID_TETHERING = -5

@Composable
internal fun bytes(n: Long): String = Formatter.formatShortFileSize(LocalContext.current, n)

/** The app's label, or what the UID is when no app owns it. Never a guess at an app. */
@Composable
internal fun uidLabel(uid: Int, appName: (Int) -> String?): String = appName(uid) ?: when (uid) {
    UID_REMOVED -> stringResource(R.string.net_uid_removed)
    UID_TETHERING -> stringResource(R.string.net_uid_tethering)
    1000 -> stringResource(R.string.net_uid_system)
    0 -> stringResource(R.string.net_uid_root)
    -1 -> stringResource(R.string.net_uid_unknown)
    else -> stringResource(R.string.net_uid_other, uid)
}

@Composable
internal fun RangeChips(range: NetRange, onChange: (NetRange) -> Unit) {
    Row(Modifier.padding(horizontal = Space.l, vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        for (r in NetRange.entries) {
            val label = when (r) {
                NetRange.TODAY -> R.string.net_range_today
                NetRange.WEEK -> R.string.net_range_week
                NetRange.MONTH -> R.string.net_range_month
            }
            FilterChip(selected = r == range, onClick = { onChange(r) }, label = { Text(stringResource(label)) })
        }
    }
}

/** Download stacked under upload, one bar per day. */
@Composable
internal fun DayBars(days: List<DayUsage>) =
    Bars(days.map { it.epochDay }, days.map { it.rx }, days.map { it.tx }, stringResource(R.string.net_legend)) { bytes(it) }

/** [lower] in the accent, [upper] stacked on it, one bar per day. Read out as one sentence for TalkBack. */
@Composable
internal fun Bars(epochDays: List<Long>, lower: List<Long>, upper: List<Long>, legend: String, format: @Composable (Long) -> String) {
    if (epochDays.size < 2) return
    val c = MaterialTheme.colorScheme
    val totals = lower.indices.map { lower[it] + upper[it] }
    val max = totals.max().coerceAtLeast(1)
    val peak = totals.indices.maxBy { totals[it] }
    val description = stringResource(R.string.net_chart_description, epochDays.size, format(totals[peak]), day(epochDays[peak]))
    Column(Modifier.padding(horizontal = Space.l, vertical = Space.s)) {
        Canvas(Modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = description }) {
            val slot = size.width / epochDays.size
            val w = (slot * 0.6f).coerceAtLeast(2f)
            for (i in epochDays.indices) {
                val x = i * slot + (slot - w) / 2
                val low = size.height * lower[i] / max
                val up = size.height * upper[i] / max
                drawRoundRect(c.surfaceContainerHighest, Offset(x, 0f), Size(w, size.height), CornerRadius(w / 4))
                drawRect(c.primary, Offset(x, size.height - low), Size(w, low))
                drawRect(c.tertiary, Offset(x, size.height - low - up), Size(w, up))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Space.xs), horizontalArrangement = Arrangement.SpaceBetween) {
            Small(day(epochDays.first()))
            Small(legend)
            Small(day(epochDays.last()))
        }
    }
}

internal fun day(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

@Composable
internal fun Small(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Body(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(horizontal = Space.l, vertical = Space.xs),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** A number with its label under it; [value] in the display style. */
@Composable
internal fun Figure(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Small(label)
    }
}

/** A full-width tappable row: title, detail and a value at the end, merged for TalkBack. */
@Composable
internal fun ValueRow(title: String, detail: String?, value: String, onClick: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .heightIn(min = 56.dp)
            .padding(horizontal = Space.l, vertical = Space.s)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            detail?.let { Small(it) }
        }
        Text(value, style = MaterialTheme.typography.labelLarge)
    }
}

/** A thin proportion bar under a list row. */
@Composable
internal fun Share(fraction: Float) {
    val c = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(4.dp).padding(horizontal = Space.l)) {
        drawRoundRect(c.surfaceContainerHighest, cornerRadius = CornerRadius(size.height / 2))
        drawRoundRect(c.primary, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height), cornerRadius = CornerRadius(size.height / 2))
    }
}
