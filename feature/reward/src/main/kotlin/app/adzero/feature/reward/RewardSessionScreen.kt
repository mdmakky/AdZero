package app.adzero.feature.reward

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.adzero.data.AdSession
import app.adzero.data.AdSessionDomain
import app.adzero.design.AzGroup
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.engine.AdFinding
import app.adzero.design.AzDialog
import app.adzero.design.Tone
import app.adzero.design.R as DesignR
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

/**
 * One ad activity: facts first, then each domain with its verdict, then one inference with its confidence.
 * Never shows playback, completion or a reward: AdZero cannot see them.
 *
 * @param session null while loading.
 * @param domains blocked rows first; null while loading.
 * @param blockedBy the list or rule that blocks a domain, such as "HaGeZi Light (ads)"; null when unknown.
 */
@Composable
fun RewardSessionScreen(
    session: AdSession?,
    domains: List<AdSessionDomain>?,
    appName: (packageName: String) -> String?,
    familyName: (id: String) -> String,
    blockedBy: (domain: String) -> String?,
    onBack: () -> Unit,
) {
    var rules by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.reward_session_title), onBack) }
        if (session == null) return@LazyColumn
        item {
            SectionTitle(stringResource(R.string.reward_facts))
            AzGroup(dividerInset = 16.dp) {
                row { InfoRow(stringResource(R.string.reward_fact_started), time(session.startedAt)) }
                row { InfoRow(stringResource(R.string.reward_fact_last), time(session.lastAt)) }
                row { InfoRow(stringResource(R.string.reward_fact_app), appLabel(session.uid, session.packageName, appName)) }
                row { InfoRow(stringResource(R.string.reward_fact_networks), networks(familiesOf(session.families), familyName)) }
            }
        }
        if (!domains.isNullOrEmpty()) {
            item { SectionTitle(stringResource(R.string.reward_domains)) }
            itemsIndexed(domains, key = { _, it -> "${it.domain}-${it.blocked}" }) { i, d ->
                InfoRow(
                    d.domain,
                    stringResource(
                        R.string.reward_domain_line,
                        d.family?.let(familyName) ?: stringResource(R.string.reward_unlisted_host),
                        pluralStringResource(R.plurals.reward_lookups, d.count, d.count),
                        when {
                            !d.blocked -> stringResource(R.string.reward_allowed)
                            else -> blockedBy(d.domain)?.let { stringResource(R.string.reward_blocked_by, it) }
                                ?: stringResource(R.string.reward_blocked)
                        },
                    ),
                    Modifier.azGroupItem(i, domains.size),
                )
            }
        }
        item {
            SectionTitle(stringResource(R.string.reward_inference))
            Column(
                Modifier.padding(start = Space.l, end = Space.l, top = Space.xs, bottom = Space.l).testTag(RewardTags.INFERENCE),
                verticalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                Text(
                    stringResource(
                        when (session.finding) {
                            AdFinding.NOT_LOADED_PROBABLY -> R.string.reward_inference_not_loaded
                            AdFinding.PARTLY_BLOCKED -> R.string.reward_inference_partly
                            AdFinding.ALLOWED -> R.string.reward_inference_allowed
                        },
                        networks(familiesOf(session.families), familyName),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Chip(
                    stringResource(R.string.reward_confidence_chip, confidenceLabel(session.confidence)),
                    Modifier.testTag(RewardTags.CONFIDENCE),
                ) { rules = true }
            }
        }
    }
    if (rules) {
        AzDialog(
            title = stringResource(R.string.reward_rules_title),
            confirmLabel = stringResource(R.string.reward_ok),
            onConfirm = { rules = false },
            onDismiss = { rules = false },
            icon = painterResource(DesignR.drawable.ic_info),
            tone = Tone.Neutral,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                listOf(R.string.reward_rule_high, R.string.reward_rule_medium, R.string.reward_rule_low)
                    .forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun time(t: Long) = DateUtils.formatDateTime(
    LocalContext.current, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
)
