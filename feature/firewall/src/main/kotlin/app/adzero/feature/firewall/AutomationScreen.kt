package app.adzero.feature.firewall

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.data.AutomationRule
import app.adzero.data.ProfileSummary
import app.adzero.design.AdZero
import app.adzero.design.AzPillButton
import app.adzero.design.AzTips
import app.adzero.design.ScreenHeader
import app.adzero.design.azGroupItem
import app.adzero.design.Space
import app.adzero.engine.Automation
import app.adzero.engine.NetworkKind
import app.adzero.engine.Signals
import app.adzero.engine.Trigger
import app.adzero.engine.TriggerRule

object AutomationTags {
    const val ROW = "automation_row"
    const val NOW = "automation_now"
}

/**
 * One row per condition, in precedence order; each picks a profile or "Off".
 *
 * @param signals what the running service sees; null while protection is off.
 * @param onSet null profile removes the condition's rule.
 */
@Composable
fun AutomationScreen(
    rules: List<AutomationRule>?,
    profiles: List<ProfileSummary>,
    signals: Signals?,
    onSet: (Trigger, profileId: Long?) -> Unit,
    onBack: () -> Unit,
) {
    val engineRules = rules.orEmpty().map { TriggerRule(it.id, it.condition, it.profileId, it.enabled) }
    val shadowed = Automation.shadowed(engineRules)
    val applying = Automation.match(engineRules, signals)
    val name = { id: Long -> profiles.find { it.id == id }?.name.orEmpty() }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(stringResource(R.string.automation_title), onBack) {
                AzTips(listOf(R.string.automation_body, R.string.automation_order, R.string.automation_limits).map { stringResource(it) })
            }
            Body(stringResource(R.string.automation_lede))
            Text(
                when {
                    // RC1: the service reads signals only while an enabled rule exists, so null alone does not mean protection is off.
                    signals == null && engineRules.none { it.enabled } -> stringResource(R.string.automation_unset)
                    signals == null -> stringResource(R.string.automation_off)
                    applying == null -> stringResource(R.string.automation_now_none, describe(signals))
                    else -> stringResource(R.string.automation_now, describe(signals), name(applying.profileId))
                },
                Modifier.padding(start = Space.l, end = Space.l, top = Space.s, bottom = Space.m).testTag(AutomationTags.NOW),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        if (rules != null) itemsIndexed(Trigger.entries, key = { _, it -> it.name }) { i, t ->
            val rule = rules.find { it.condition == t }
            ConditionRow(
                t,
                Modifier.azGroupItem(i, Trigger.entries.size),
                rule?.profileId?.let(name),
                hint = when {
                    rule != null && rule.id in shadowed -> stringResource(R.string.automation_shadowed)
                    rule != null && rule.id == applying?.id -> stringResource(R.string.automation_applies)
                    else -> null
                },
                profiles,
            ) { onSet(t, it) }
        }
        item { Spacer(Modifier.height(Space.l)) }
    }
}

@Composable
private fun describe(s: Signals): String {
    val net = when (s.network) {
        NetworkKind.WIFI, NetworkKind.OTHER -> stringResource(R.string.automation_c_wifi)
        NetworkKind.MOBILE -> stringResource(R.string.automation_c_mobile)
        NetworkKind.NONE -> stringResource(R.string.automation_no_network)
    }
    val screen = stringResource(if (s.screenOn) R.string.automation_screen_on else R.string.automation_c_screen_off)
    val metered = if (s.network == NetworkKind.NONE) null else stringResource(if (s.metered) R.string.automation_c_metered else R.string.automation_c_unmetered)
    return listOfNotNull(screen, net, metered).joinToString(" · ")
}

private val Trigger.label
    get() = when (this) {
        Trigger.SCREEN_OFF -> R.string.automation_c_screen_off
        Trigger.MOBILE -> R.string.automation_c_mobile
        Trigger.WIFI -> R.string.automation_c_wifi
        Trigger.METERED -> R.string.automation_c_metered
        Trigger.UNMETERED -> R.string.automation_c_unmetered
    }

@Composable
private fun ConditionRow(t: Trigger, modifier: Modifier, profile: String?, hint: String?, profiles: List<ProfileSummary>, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = Space.m, end = Space.sm, top = Space.xs, bottom = Space.xs)
            .semantics(mergeDescendants = true) {}.testTag(AutomationTags.ROW),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(t.label), style = MaterialTheme.typography.titleMedium)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AdZero.colors.accentText) }
        }
        Box {
            if (profile != null) {
                AzPillButton(profile, { open = true })
            } else {
                TextButton({ open = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
                    Text(stringResource(R.string.automation_none))
                }
            }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem({ Text(stringResource(R.string.automation_none)) }, { open = false; onPick(null) })
                for (p in profiles) DropdownMenuItem({ Text(p.name) }, { open = false; onPick(p.id) })
            }
        }
    }
}
