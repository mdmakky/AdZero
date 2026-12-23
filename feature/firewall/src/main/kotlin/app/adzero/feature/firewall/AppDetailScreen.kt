package app.adzero.feature.firewall

import androidx.compose.ui.res.painterResource
import app.adzero.design.R as DesignR
import androidx.annotation.DrawableRes
import androidx.compose.foundation.lazy.itemsIndexed
import app.adzero.design.AdZero
import app.adzero.design.AzGroup
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzPillButton
import app.adzero.design.AzSwitch
import app.adzero.design.azGroupItem
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.data.AppGroup
import app.adzero.data.FlowEvent
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.Mask
import app.adzero.engine.NetworkKind
import java.text.DateFormat
import java.util.Date

/**
 * One UID group's rule and its recent connections.
 *
 * @param group null when the UID is no longer installed (or not yet loaded, see [loading]).
 */
@Composable
fun AppDetailScreen(
    group: AppGroup?,
    loading: Boolean,
    unruled: Int,
    flows: List<FlowEvent>,
    loggingEnabled: Boolean,
    icon: IconLoader,
    onSetRule: (mask: Int) -> Unit,
    onUseDefault: () -> Unit,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(group?.label ?: stringResource(R.string.firewall_title), onBack) }
        when {
            loading -> item {
                Box(Modifier.fillMaxWidth().padding(Space.xl), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            group == null -> item { Body(stringResource(R.string.firewall_gone)) }
            else -> {
                item { Header(group, unruled, icon) }
                item { Rule(group, unruled, onSetRule, onUseDefault) }
                item { SectionTitle(stringResource(R.string.firewall_recent)) }
                if (flows.isEmpty()) {
                    item { Body(stringResource(if (loggingEnabled) R.string.firewall_recent_empty else R.string.firewall_recent_off)) }
                } else {
                    itemsIndexed(flows, key = { _, it -> it.id }) { i, f -> ConnectionRow(f, Modifier.azGroupItem(i, flows.size)) }
                }
                if (group.shared) item { SharedNotice(group) }
            }
        }
    }
}

@Composable
private fun Header(group: AppGroup, unruled: Int, icon: IconLoader) {
    Column(Modifier.padding(horizontal = Space.l)) {
        StatusRing(group.effective(unruled)) { AppIcon(group.packages.first().packageName, icon, 56.dp) }
        SelectionContainer(Modifier.padding(top = Space.s)) {
            Text(
                group.packages.first().packageName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stateText(group, unruled),
            style = MaterialTheme.typography.bodyMedium,
            color = AdZero.colors.accentText,
            modifier = Modifier.padding(top = Space.s),
        )
    }
}

/**
 * The ZeroMark gradient as a ring: full when allowed, a partial arc for conditional rules, and a dim ring
 * with a slash when blocked everywhere. Decorative; the same state is always in the text beside it.
 */
@Composable
private fun StatusRing(mask: Int, content: @Composable () -> Unit) {
    val blocked = mask and Mask.ALL_NETWORKS == Mask.ALL_NETWORKS
    val sweep by animateFloatAsState(
        when {
            mask == 0 -> 360f
            blocked -> 0f
            else -> 240f
        },
        tween(700),
        label = "ring",
    )
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 4.dp.toPx()
            val inset = Offset(stroke / 2, stroke / 2)
            val arc = Size(size.width - stroke, size.height - stroke)
            drawArc(colors.outlineVariant, 0f, 360f, false, inset, arc, style = Stroke(stroke))
            drawArc(
                Brush.sweepGradient(listOf(colors.primary, colors.primaryContainer, colors.primary)),
                -90f, sweep, false, inset, arc, style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (blocked) {
                drawLine(colors.primary, Offset(size.width * 0.15f, size.height * 0.85f), Offset(size.width * 0.85f, size.height * 0.15f), stroke, StrokeCap.Round)
            }
        }
        content()
    }
}

@Composable
private fun Rule(group: AppGroup, unruled: Int, onSetRule: (Int) -> Unit, onUseDefault: () -> Unit) {
    if (!group.blockable) {
        Body(stringResource(R.string.firewall_system_note))
        return
    }
    val mask = group.effective(unruled)
    // Switches say "allowed" (on) per network; the model stores block bits, so each toggle flips one bit.
    // Following the default, the first change starts an own rule from the default's bits.
    fun allowed(bit: Int) = mask and bit == 0
    fun flip(bit: Int) = onSetRule(mask xor bit)
    val mobileBlocked = !allowed(Mask.MOBILE)

    Column(Modifier.animateContentSize()) {
        AzGroup(label = stringResource(R.string.firewall_network_access)) {
            row { SwitchRow(stringResource(R.string.firewall_net_wifi), allowed(Mask.WIFI), icon = DesignR.drawable.ic_wifi) { flip(Mask.WIFI) } }
            row { SwitchRow(stringResource(R.string.firewall_net_mobile), allowed(Mask.MOBILE), icon = DesignR.drawable.ic_cell) { flip(Mask.MOBILE) } }
            row {
                SwitchRow(
                    stringResource(R.string.firewall_net_roaming),
                    checked = !mobileBlocked && allowed(Mask.ROAMING),
                    enabled = !mobileBlocked,
                    indent = true,
                    supporting = if (mobileBlocked) stringResource(R.string.firewall_net_roaming_off) else null,
                ) { flip(Mask.ROAMING) }
            }
            row { SwitchRow(stringResource(R.string.firewall_net_screen_off), allowed(Mask.SCREEN_OFF), icon = DesignR.drawable.ic_moon) { flip(Mask.SCREEN_OFF) } }
        }
        Body(stringResource(R.string.firewall_takes_effect), Modifier.padding(top = Space.s))
        if (group.conflicting) Body(stringResource(R.string.firewall_conflicting), Modifier.padding(top = Space.s))
        if (group.mask == null) {
            Body(stringResource(R.string.firewall_follows_default), Modifier.padding(top = Space.s))
        } else {
            AzPillButton(stringResource(R.string.firewall_use_default), onUseDefault, Modifier.padding(start = Space.l, top = Space.sm))
        }
    }
}

/** The toggleable-row pattern of FiltersScreen.BlocklistRow. */
@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    indent: Boolean = false,
    supporting: String? = null,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    onToggle: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = { onToggle() })
            .heightIn(min = 56.dp)
            .padding(start = if (indent) 56.dp else Space.m, end = Space.m, top = Space.s, bottom = Space.s),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { AzLeadIcon(painterResource(it)) }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            supporting?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        AzSwitch(checked, null, enabled = enabled)
    }
}

@Composable
private fun ConnectionRow(flow: FlowEvent, modifier: Modifier) {
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(flow.time))
    val proto = if (flow.protocol == 6) "TCP" else "UDP"
    val host = if (':' in flow.remoteAddress) "[${flow.remoteAddress}]" else flow.remoteAddress
    val details = listOf(
        stringResource(flow.network.label),
        stringResource(if (flow.verdict.blocked) R.string.firewall_blocked else R.string.firewall_allowed),
        time,
    ).joinToString(" · ")
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = Space.m, vertical = Space.s)) {
        Text("$proto $host:${flow.remotePort}", style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"))
        Text(
            details,
            style = MaterialTheme.typography.bodySmall,
            color = if (flow.verdict.blocked) AdZero.colors.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val NetworkKind.label
    get() = when (this) {
        NetworkKind.WIFI -> R.string.firewall_kind_wifi
        NetworkKind.MOBILE -> R.string.firewall_kind_mobile
        NetworkKind.OTHER -> R.string.firewall_kind_other
        NetworkKind.NONE -> R.string.firewall_kind_none
    }

@Composable
private fun SharedNotice(group: AppGroup) {
    val others = group.packages.drop(1)
    Column(Modifier.padding(top = Space.l)) {
        Body(pluralStringResource(R.plurals.firewall_shared_notice, others.size, others.size))
        Body(others.joinToString(", ") { it.packageName })
        Body(stringResource(R.string.firewall_shared_why), Modifier.padding(top = Space.s))
    }
}

@Composable
internal fun Body(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = Space.l),
    )
}
