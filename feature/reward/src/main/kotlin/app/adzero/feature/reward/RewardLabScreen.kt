package app.adzero.feature.reward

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
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzGroup
import app.adzero.design.AzPillButton
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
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
 * @param profile the active profile's name, read-only here.
 * @param rows null while computing.
 * @param now wall clock for allowance countdowns.
 */
@Composable
fun RewardLabScreen(
    apps: List<String>,
    selected: String?,
    profile: String,
    rows: List<LabRow>?,
    now: Long,
    appName: (packageName: String) -> String?,
    familyName: (id: String) -> String,
    onSelectApp: (packageName: String?) -> Unit,
    onSwitchProfile: () -> Unit,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(bottom = Space.l)) {
        item {
            ScreenHeader(stringResource(R.string.reward_lab_title), onBack)
            AppPicker(apps, selected, appName, onSelectApp)
            AzGroup {
                row {
                    InfoRow(
                        stringResource(R.string.reward_lab_profile),
                        profile,
                        trailing = { AzPillButton(stringResource(R.string.reward_lab_switch), onSwitchProfile) },
                    )
                }
            }
            Body(stringResource(R.string.reward_lab_limits), Modifier.padding(vertical = Space.s))
        }
        if (rows != null) {
            item { SectionTitle(stringResource(R.string.reward_lab_hosts)) }
            itemsIndexed(rows, key = { _, it -> it.host }) { i, r ->
                InfoRow(
                    r.host,
                    stringResource(R.string.reward_lab_line, familyName(r.family), roleLabel(r.role), verdictLabel(r, now)),
                    Modifier.azGroupItem(i, rows.size).testTag(RewardTags.labRow(r.host)),
                )
            }
        }
    }
}

@Composable
private fun AppPicker(apps: List<String>, selected: String?, appName: (String) -> String?, onSelect: (String?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val any = stringResource(R.string.reward_lab_any_app)
    Box(Modifier.padding(horizontal = Space.l, vertical = Space.s)) {
        AzButton(
            stringResource(R.string.reward_lab_app, selected?.let { appName(it) ?: it } ?: any),
            { open = true },
            Modifier.testTag(RewardTags.APP_PICKER),
            kind = AzButtonKind.Ghost,
        )
        DropdownMenu(open, { open = false }) {
            (listOf<String?>(null) + apps).forEach { p ->
                DropdownMenuItem({ Text(p?.let { appName(it) ?: it } ?: any) }, { open = false; onSelect(p) })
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
