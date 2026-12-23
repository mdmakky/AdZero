package app.adzero.feature.reward

import app.adzero.engine.Mask
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.adzero.design.AzBadge
import app.adzero.design.AzGroup
import app.adzero.design.AzGroupLabel
import app.adzero.design.AzRow
import app.adzero.design.AzTips
import app.adzero.design.Tone
import app.adzero.design.ScreenHeader
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.engine.AdRole
import app.adzero.engine.Category
import app.adzero.engine.Outcome

/**
 * The ad network lab: what the current filter answers for each catalog host, for one app or any app.
 * The caller computes [rows] with `Filter.decide`; nothing here touches the network.
 *
 * @param apps package names the picker offers.
 * @param selected the picked package, or null for "Any app".
 * @param rows null while computing.
 * @param now wall clock for allowance countdowns.
 */
@Composable
fun RewardLabScreen(
    apps: List<String>,
    selected: String?,
    rows: List<LabRow>?,
    now: Long,
    appName: (packageName: String) -> String?,
    familyName: (id: String) -> String,
    onSelectApp: (packageName: String?) -> Unit,
    onBack: () -> Unit,
    /** The firewall's block bits ([Mask]) for the picked app; 0 when it does not block it. */
    firewallBlocks: Int = 0,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(bottom = Space.l)) {
        item {
            ScreenHeader(stringResource(R.string.reward_lab_title), onBack) {
                AzTips(listOf(R.string.reward_lab_how, R.string.reward_lab_how_app, R.string.reward_lab_limits).map { stringResource(it) })
            }
            Body(stringResource(R.string.reward_lab_lede))
            AppPicker(apps, selected, appName, onSelectApp)
        }
        if (rows != null) {
            item { Summary(rows, now, appPicked = selected != null, firewallBlocks) }
            // One group per ad network, so "is AdMob blocked?" is answered at a glance.
            rows.groupBy { it.family }.forEach { (family, hosts) ->
                item(key = "family-$family") { AzGroupLabel(familyName(family)) }
                itemsIndexed(hosts, key = { _, it -> it.host }) { i, r -> HostRow(r, now, Modifier.azGroupItem(i, hosts.size)) }
            }
        }
    }
}

private enum class State { BLOCKED, ALLOWED, UNKNOWN }

private fun state(r: LabRow, now: Long): State = when {
    r.allowedUntil != null && r.allowedUntil > now -> State.ALLOWED
    r.verdict.outcome == Outcome.FAILED -> State.UNKNOWN
    r.verdict.outcome in setOf(Outcome.BLOCKED_BY_LIST, Outcome.BLOCKED_ALIAS, Outcome.BLOCKED_BY_RULE) -> State.BLOCKED
    else -> State.ALLOWED
}

/** "12 of 15 blocked" and what that means for ads in the picked app. */
@Composable
private fun Summary(rows: List<LabRow>, now: Long, appPicked: Boolean, firewallBlocks: Int) {
    val blocked = rows.count { state(it, now) == State.BLOCKED }
    val allowed = rows.count { state(it, now) == State.ALLOWED }
    AzGroup(Modifier.padding(top = Space.m)) {
        row {
            Column(Modifier.fillMaxWidth().padding(Space.m).semantics(mergeDescendants = true) {}.testTag(RewardTags.LAB_SUMMARY)) {
                Text(stringResource(R.string.reward_lab_count, blocked, rows.size), style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(
                        when {
                            allowed == 0 -> R.string.reward_lab_all_blocked
                            blocked == 0 -> R.string.reward_lab_none_blocked
                            else -> R.string.reward_lab_some_allowed
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Lists and rules are the same for every app; what makes one app differ is its ad allowance and
                // whether the firewall cuts its internet, which stops every ad whatever the lists say.
                val wifi = firewallBlocks and Mask.WIFI != 0
                val mobile = firewallBlocks and Mask.MOBILE != 0
                val note = when {
                    !appPicked -> null
                    wifi && mobile -> R.string.reward_lab_firewall_all
                    wifi -> R.string.reward_lab_firewall_wifi
                    mobile -> R.string.reward_lab_firewall_mobile
                    rows.none { it.allowedUntil != null && it.allowedUntil > now } -> R.string.reward_lab_same_as_any
                    else -> null
                }
                if (note != null) {
                    Text(
                        stringResource(note),
                        Modifier.padding(top = Space.xs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun HostRow(r: LabRow, now: Long, modifier: Modifier) {
    val st = state(r, now)
    AzRow(
        r.host,
        modifier.semantics(mergeDescendants = true) {}.testTag(RewardTags.labRow(r.host)), // read as one: host, role, verdict, badge
        detail = roleLabel(r.role) + " · " + verdictLabel(r, now),
        trailing = {
            AzBadge(
                stringResource(
                    when (st) {
                        State.BLOCKED -> R.string.reward_lab_blocked
                        State.ALLOWED -> R.string.reward_lab_allowed
                        State.UNKNOWN -> R.string.reward_lab_unknown
                    },
                ),
                tone = when (st) {
                    State.BLOCKED -> Tone.Accent
                    State.ALLOWED -> Tone.Warn
                    State.UNKNOWN -> Tone.Neutral
                },
            )
        },
    )
}

/**
 * Which app the answers are for. The active profile is not offered here: switching it would change the whole phone,
 * and its domain rules already show in the verdicts.
 */
@Composable
private fun AppPicker(apps: List<String>, selected: String?, appName: (String) -> String?, onSelect: (String?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val any = stringResource(R.string.reward_lab_any_app)
    AzGroup(Modifier.padding(top = Space.sm)) {
        row {
            Box {
                AzRow(
                    stringResource(R.string.reward_lab_app_label),
                    Modifier.testTag(RewardTags.APP_PICKER),
                    value = selected?.let { appName(it) ?: it } ?: any,
                    chevron = true,
                    onClick = { open = true },
                )
                DropdownMenu(open, { open = false }) {
                    (listOf<String?>(null) + apps).forEach { p ->
                        DropdownMenuItem({ Text(p?.let { appName(it) ?: it } ?: any) }, { open = false; onSelect(p) })
                    }
                }
            }
        }
    }
}

@Composable
private fun roleLabel(role: AdRole) = stringResource(
    when (role) {
        AdRole.CONFIG -> R.string.reward_role_config
        AdRole.AD_REQUEST -> R.string.reward_role_ad_request
        AdRole.MEDIA -> R.string.reward_role_media
        AdRole.TRACKING -> R.string.reward_role_tracking
    },
)

/** An allowance wins over the list it lifts; everything else is the filter's own verdict. */
@Composable
internal fun verdictLabel(r: LabRow, now: Long): String {
    if (r.allowedUntil != null && r.allowedUntil > now) return stringResource(R.string.reward_verdict_allowance, minutesLeft(r.allowedUntil, now))
    return stringResource(
        when (r.verdict.outcome) {
            Outcome.ALLOWED -> R.string.reward_verdict_not_listed
            Outcome.ALLOWED_BY_RULE -> R.string.reward_verdict_allowed_rule
            Outcome.BLOCKED_BY_RULE -> R.string.reward_verdict_blocked_rule
            Outcome.FAILED -> R.string.reward_verdict_failed
            Outcome.ALLOWED_BY_ALLOWANCE -> R.string.reward_verdict_allowed_app
            Outcome.BLOCKED_BY_LIST, Outcome.BLOCKED_ALIAS -> when (r.verdict.category) {
                Category.ADS -> R.string.reward_verdict_ads
                Category.GENERAL, null -> R.string.reward_verdict_general
                Category.TRACKERS -> R.string.reward_verdict_trackers
                Category.MALWARE -> R.string.reward_verdict_malware
            }
        },
    )
}
