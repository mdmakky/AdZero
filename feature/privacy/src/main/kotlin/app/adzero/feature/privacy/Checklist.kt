package app.adzero.feature.privacy

import app.adzero.design.R as DesignR
import androidx.compose.ui.res.painterResource
import app.adzero.design.Tone
import app.adzero.design.AzIconTile
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.design.AdZero
import app.adzero.design.AzGroup
import app.adzero.design.AzPillButton
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult
import app.adzero.engine.PrivacyScore
import app.adzero.engine.ScoreResult

/** Hairline inset for check rows: past the glyph (16 padding + 20 glyph + 16 gap). */
internal val CHECK_INSET = 64.dp

@Composable
internal fun checkTitle(id: CheckId): String = stringResource(
    when (id) {
        CheckId.SELF_TEST -> R.string.check_self_test
        CheckId.UPSTREAM -> R.string.check_upstream
        CheckId.PRIVATE_DNS -> R.string.check_private_dns
        CheckId.ALWAYS_ON -> R.string.check_always_on
        CheckId.LOCKDOWN -> R.string.check_lockdown
        CheckId.IPV6 -> R.string.check_ipv6
        CheckId.LIST_AGE -> R.string.check_list_age
        CheckId.TRACKER_LIST -> R.string.check_tracker_list
        CheckId.OWN_DNS_APPS -> R.string.check_own_dns_apps
    },
)

/** "72 / 100", or why there is no number (decision D5). Never called a security score. */
@Composable
internal fun ScoreLine(result: ScoreResult) {
    val points = result.points
    Text(
        if (points != null) stringResource(R.string.privacy_score, points, result.outOf) else stringResource(R.string.privacy_no_score),
        style = if (points != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Space.l).testTag(PrivacyTags.SCORE),
    )
}

/**
 * One check: a glyph, its title, the state in words with the measured detail, the weight lost when it failed,
 * and the fix when there is one. An unmet check is amber advice, not a red alarm (new-user IA).
 */
@Composable
internal fun CheckRow(result: CheckResult, onFix: (CheckId) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val (glyph, state, detail) = when (result) {
        is CheckResult.Passed -> Triple(DesignR.drawable.ic_check to Tone.Accent, R.string.check_passed, result.detail)
        is CheckResult.Failed -> Triple(DesignR.drawable.ic_alert to Tone.Warn, R.string.check_failed, result.detail)
        is CheckResult.CouldNotCheck -> Triple(DesignR.drawable.ic_info to Tone.Warn, R.string.check_could_not, result.reason)
        is CheckResult.NotApplicable -> Triple(DesignR.drawable.ic_info to Tone.Neutral, R.string.check_not_applicable, null)
    }
    val failed = result is CheckResult.Failed
    Column(modifier.fillMaxWidth().testTag(PrivacyTags.check(result.id))) {
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = 56.dp)
                .padding(horizontal = Space.m, vertical = Space.s),
            horizontalArrangement = Arrangement.spacedBy(Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Decorative: the state is written out below.
            AzIconTile(painterResource(glyph.first), Modifier.clearAndSetSemantics {}, tone = glyph.second, size = 32.dp)
            Column(Modifier.weight(1f)) {
                Text(checkTitle(result.id), style = MaterialTheme.typography.titleMedium)
                Text(
                    listOfNotNull(stringResource(state), detail).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) AdZero.colors.warn else c.onSurfaceVariant,
                )
            }
            if (failed) {
                Text(
                    stringResource(R.string.check_points_lost, PrivacyScore.WEIGHTS.getValue(result.id)),
                    style = MaterialTheme.typography.labelMedium,
                    color = c.onSurfaceVariant,
                )
            }
        }
        val fix = (result as? CheckResult.Failed)?.fix
        if (fix != null) AzPillButton(fix, { onFix(result.id) }, Modifier.padding(start = CHECK_INSET, bottom = Space.sm))
    }
}

/**
 * Diagnostics: one row per check with its state, the measured detail and a fix, then how the checklist is scored.
 *
 * @param checklist the last run; null before the first one finishes.
 * @param running a run is in progress: "Run again" waits for it.
 * @param onFix the caller opens the matching settings screen (Android VPN or Private DNS, or AdZero's own).
 */
@Composable
fun ChecksScreen(
    checklist: ScoreResult?,
    running: Boolean,
    onRunAgain: () -> Unit,
    onFix: (CheckId) -> Unit,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(stringResource(R.string.privacy_checklist), onBack)
            Body(stringResource(R.string.checks_intro))
        }
        if (checklist == null) {
            if (running) item { CircularProgressIndicator(Modifier.padding(Space.l)) }
        } else {
            item { Column(Modifier.padding(vertical = Space.s).testTag(PrivacyTags.CHECKLIST)) { ScoreLine(checklist) } }
            itemsIndexed(checklist.checks, key = { _, it -> it.id }) { i, it -> CheckRow(it, onFix, Modifier.azGroupItem(i, checklist.checks.size, CHECK_INSET)) }
        }
        item {
            AzPillButton(
                stringResource(if (running) R.string.checks_running else R.string.checks_run_again),
                onRunAgain,
                Modifier.padding(start = Space.l, top = Space.m),
                enabled = !running,
            )
        }
        item {
            Column(Modifier.testTag(PrivacyTags.WEIGHTS)) {
                SectionTitle(stringResource(R.string.checks_how))
                Body(stringResource(R.string.checks_how_body))
                // CheckId order is the on-screen order; the table itself lives in the engine.
                AzGroup(Modifier.padding(top = Space.s, bottom = Space.l), dividerInset = Space.m) {
                    CheckId.entries.forEach { id ->
                        row {
                            Row(
                                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = 48.dp)
                                    .padding(horizontal = Space.m),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(checkTitle(id), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(
                                    stringResource(R.string.checks_points, PrivacyScore.WEIGHTS.getValue(id)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
