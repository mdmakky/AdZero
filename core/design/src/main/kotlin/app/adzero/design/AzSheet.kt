package app.adzero.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What a tile, badge or header is about. Status colours carry meaning only. */
enum class Tone { Accent, Neutral, Warn, Bad }

@Composable
private fun Tone.colors(): Pair<Color, Color> {
    val c = AdZero.colors
    val s = MaterialTheme.colorScheme
    return when (this) {
        Tone.Accent -> c.accentSoft to c.accentText
        Tone.Neutral -> s.surfaceContainerHigh to s.onSurfaceVariant
        Tone.Warn -> c.warnSoft to c.warn
        Tone.Bad -> c.badSoft to s.error
    }
}

/** Icon in a rounded tile: sheet and dialog headers, settings rows, check results. */
@Composable
fun AzIconTile(painter: Painter, modifier: Modifier = Modifier, tone: Tone = Tone.Accent, size: Dp = 44.dp) {
    val (bg, fg) = tone.colors()
    Surface(modifier.size(size), shape = RoundedCornerShape(size * 0.32f), color = bg, contentColor = fg) {
        Box(contentAlignment = Alignment.Center) { Icon(painter, null, Modifier.size(size * 0.5f)) }
    }
}

/** Small status pill, e.g. Blocked / Allowed. */
@Composable
fun AzBadge(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Accent) {
    val (bg, fg) = tone.colors()
    Surface(modifier, shape = CircleShape, color = bg, contentColor = fg) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
    }
}

/**
 * Header for a bottom sheet: icon tile, title, one line under it.
 * [extra] sits under the subtitle (a badge row, for example).
 */
@Composable
fun AzSheetHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Painter? = null,
    tone: Tone = Tone.Accent,
    extra: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = Space.l, end = Space.l, top = 2.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) AzIconTile(icon, tone = tone)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (extra != null) extra()
        }
    }
}

/**
 * A selectable card in a picker sheet (profiles, automation targets).
 * Selection tints the card, fills the icon tile and pops in a check.
 */
@Composable
fun AzPickCard(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: Painter? = null,
    /** Side margin; 0 inside a dialog, which already pads its content. */
    inset: Dp = Space.m,
) {
    val c = AdZero.colors
    val s = MaterialTheme.colorScheme
    val spec = tween<Color>(Motion.MEDIUM, easing = Motion.Emphasized)
    val fill by animateColorAsState(if (selected) c.mark.copy(alpha = 0.12f) else Color.Transparent, spec, label = "pickFill")
    val edge by animateColorAsState(if (selected) c.mark.copy(alpha = 0.6f) else c.hairlineStrong, spec, label = "pickEdge")
    val tileBg by animateColorAsState(if (selected) c.accentFill else s.surfaceContainerHigh, spec, label = "pickTile")
    val tileFg by animateColorAsState(if (selected) c.onAccentFill else s.onSurfaceVariant, spec, label = "pickIcon")
    val check by animateFloatAsState(if (selected) 1f else 0f, tween(Motion.MEDIUM, easing = Motion.Settle), label = "pickCheck")
    Surface(
        modifier
            .fillMaxWidth()
            .padding(horizontal = inset)
            .selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(Radius.l),
        color = fill,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, edge),
    ) {
        Row(
            Modifier
                .heightIn(min = 68.dp)
                .padding(start = Space.sm, end = Space.m, top = Space.sm, bottom = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) {
                Surface(Modifier.size(44.dp), shape = RoundedCornerShape(14.dp), color = tileBg, contentColor = tileFg) {
                    Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp)) }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
            }
            Surface(
                Modifier
                    .size(28.dp)
                    .graphicsLayer {
                        alpha = check
                        scaleX = 0.5f + 0.5f * check
                        scaleY = 0.5f + 0.5f * check
                    },
                shape = CircleShape,
                color = c.accentFill,
                contentColor = c.onAccentFill,
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp)) }
            }
        }
    }
}
