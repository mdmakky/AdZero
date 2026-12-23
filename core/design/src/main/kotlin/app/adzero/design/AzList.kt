package app.adzero.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Collects the rows of an [AzGroup] so the group can draw hairlines between them. */
class AzGroupScope internal constructor() {
    internal val rows = mutableListOf<@Composable () -> Unit>()

    fun row(content: @Composable () -> Unit) {
        rows += content
    }
}

/** Small heading above a group. Sentence case, never all caps. */
@Composable
fun AzGroupLabel(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(start = Space.l, end = Space.l, top = Space.l, bottom = Space.s),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Footnote under a group. */
@Composable
fun AzNote(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(horizontal = Space.l, vertical = Space.s),
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/**
 * A grouped inset list: rounded surface, hairlines between rows inset past the leading slot.
 * Use 56 dp inset for icon rows, 66 dp for [AzIconTile] rows, 16 dp for rows without a lead.
 */
@Composable
fun AzGroup(
    modifier: Modifier = Modifier,
    label: String? = null,
    note: String? = null,
    dividerInset: Dp = 56.dp,
    rows: AzGroupScope.() -> Unit,
) {
    val scope = AzGroupScope().apply(rows)
    Column(modifier.fillMaxWidth()) {
        if (label != null) AzGroupLabel(label)
        Surface(
            Modifier.padding(horizontal = Space.m),
            shape = RoundedCornerShape(Radius.l),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column {
                scope.rows.forEachIndexed { i, row ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = dividerInset), thickness = 1.dp, color = AdZero.colors.hairline)
                    row()
                }
            }
        }
        if (note != null) AzNote(note)
    }
}

/**
 * Makes one LazyColumn item a slice of a grouped surface, so a lazy list looks like an [AzGroup]:
 * the first item rounds the top, the last rounds the bottom, and every item after the first draws a hairline.
 */
fun Modifier.azGroupItem(index: Int, count: Int, dividerInset: Dp = 16.dp): Modifier = composed {
    val top = if (index == 0) Radius.l else 0.dp
    val bottom = if (index == count - 1) Radius.l else 0.dp
    val line = AdZero.colors.hairline
    padding(horizontal = Space.m)
        .clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(MaterialTheme.colorScheme.surfaceContainerLow)
        .drawBehind { if (index > 0) drawLine(line, Offset(dividerInset.toPx(), 0f), Offset(size.width, 0f), 1.dp.toPx()) }
}

/**
 * One list row: optional lead, title, optional detail, then a value, a trailing slot and/or a chevron.
 * Tappable when [onClick] is set.
 */
@Composable
fun AzRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    detailColor: Color = Color.Unspecified,
    lead: (@Composable () -> Unit)? = null,
    value: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    chevron: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val click = if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier
    AzRowLayout(modifier.then(click), title, detail, detailColor, lead, value, trailing, chevron, enabled)
}

/** A row whose whole surface toggles [checked]; the switch is a visual only, so talkback hears one control. */
@Composable
fun AzSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    lead: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    AzRowLayout(
        modifier.toggleable(checked, interaction, null, enabled, Role.Switch, onCheckedChange),
        title,
        detail,
        Color.Unspecified,
        lead,
        null,
        { AzSwitch(checked, null, enabled = enabled, interactionSource = interaction) },
        false,
        enabled,
    )
}

/** A radio option. Put the options in an [AzGroup] whose modifier has `selectableGroup()`. */
@Composable
fun AzRadioRow(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    enabled: Boolean = true,
) = AzRowLayout(
    modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
    title,
    detail,
    Color.Unspecified,
    { RadioButton(selected, null, enabled = enabled, colors = RadioButtonDefaults.colors(selectedColor = AdZero.colors.accentText)) },
    null,
    null,
    false,
    enabled,
)

@Composable
private fun AzRowLayout(
    modifier: Modifier,
    title: String,
    detail: String?,
    detailColor: Color,
    lead: (@Composable () -> Unit)?,
    value: String?,
    trailing: (@Composable () -> Unit)?,
    chevron: Boolean,
    enabled: Boolean,
) {
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .graphicsLayer { this.alpha = alpha }
            .padding(horizontal = Space.m, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (lead != null) lead()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (detailColor == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else detailColor,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        if (value != null) {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) trailing()
        if (chevron) {
            Icon(painterResource(R.drawable.ic_next), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/** A plain leading icon, 26 dp slot. */
@Composable
fun AzLeadIcon(painter: Painter, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) { Icon(painter, null, Modifier.size(22.dp), tint = tint) }

/** The switch in AdZero colours. M3 geometry, so the thumb grows while pressed. */
@Composable
fun AzSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val c = AdZero.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        interactionSource = interactionSource,
        colors = SwitchDefaults.colors(
            checkedTrackColor = c.accentFill,
            checkedThumbColor = c.onAccentFill,
            checkedBorderColor = c.accentFill,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
            uncheckedBorderColor = c.hairlineStrong,
        ),
    )
}

/**
 * A master switch: large rounded row, tinted with the accent while on, presses in slightly.
 * The whole row is one switch for accessibility.
 */
@Composable
fun AzPowerRow(
    title: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(140, easing = Motion.Emphasized), label = "powerScale")
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    val c = AdZero.colors
    val fill by animateColorAsState(
        if (checked) c.mark.copy(alpha = 0.10f).compositeOver(base) else base,
        tween(Motion.SLOW, easing = Motion.Emphasized),
        label = "powerFill",
    )
    val edge by animateColorAsState(
        if (checked) c.mark.copy(alpha = 0.28f) else Color.Transparent,
        tween(Motion.SLOW, easing = Motion.Emphasized),
        label = "powerEdge",
    )
    Surface(
        modifier
            .padding(horizontal = Space.l)
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .toggleable(checked, interaction, null, enabled, Role.Switch, onCheckedChange),
        shape = RoundedCornerShape(Radius.xl),
        color = fill,
        border = BorderStroke(1.dp, edge),
    ) {
        Row(
            Modifier
                .heightIn(min = 64.dp)
                .padding(start = Space.ml, end = Space.sm, top = Space.sm, bottom = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AzSwitch(checked, null, enabled = enabled, interactionSource = interaction)
        }
    }
}
