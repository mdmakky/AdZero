package app.adzero.feature.privacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.design.Space
import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult
import app.adzero.engine.PrivacyScore
import app.adzero.engine.ScoreResult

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
 * and the fix when there is one. Violet marks state; only a failed check uses the error colour.
 */
@Composable
internal fun CheckRow(result: CheckResult, onFix: (CheckId) -> Unit) {
    val c = MaterialTheme.colorScheme
    val (glyph, state, detail) = when (result) {
        is CheckResult.Passed -> Triple("✓", R.string.check_passed, result.detail)
        is CheckResult.Failed -> Triple("✕", R.string.check_failed, result.detail)
        is CheckResult.CouldNotCheck -> Triple("!", R.string.check_could_not, result.reason)
        is CheckResult.NotApplicable -> Triple("–", R.string.check_not_applicable, null)
    }
    val failed = result is CheckResult.Failed
    Column(Modifier.fillMaxWidth().testTag(PrivacyTags.check(result.id))) {
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = 56.dp)
                .padding(horizontal = Space.l, vertical = Space.s),
            horizontalArrangement = Arrangement.spacedBy(Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Decorative: the state is written out below.
            Text(
                glyph,
                style = MaterialTheme.typography.titleMedium,
                color = if (failed) c.error else c.primary,
                modifier = Modifier.width(20.dp).clearAndSetSemantics {},
            )
            Column(Modifier.weight(1f)) {
                Text(checkTitle(result.id), style = MaterialTheme.typography.bodyLarge)
                Text(
                    listOfNotNull(stringResource(state), detail).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) c.error else c.onSurfaceVariant,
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
        if (fix != null) TextButton({ onFix(result.id) }, Modifier.padding(start = Space.xl)) { Text(fix) }
    }
}
