package app.adzero.feature.privacy

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.adzero.data.AppCount
import app.adzero.data.DayTotal
import app.adzero.data.DomainCount
import app.adzero.data.DomainStat
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.Category
import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult
import app.adzero.engine.ScoreResult

/**
 * What the dashboard reads from `domain_stat` for the selected range.
 *
 * @param totals per day and category, summed by the screen.
 * @param trackers top domains; only TRACKERS rows are shown.
 * @param apps per-app counts; only recorded apps with tracker lookups are shown.
 */
data class PrivacyData(val totals: List<DayTotal>, val trackers: List<DomainCount>, val apps: List<AppCount>)

/**
 * The privacy dashboard. Every number comes from the database or the running service.
 *
 * @param data null while loading: the screen then shows no numbers at all.
 * @param activityOn the "Keep activity on this phone" switch; off means there is no history to show.
 * @param checklist the last diagnostics run, or null before the first.
 * @param firewall null when the firewall is off or not running.
 */
@Composable
fun PrivacyScreen(
    data: PrivacyData?,
    range: PrivacyRange,
    activityOn: Boolean,
    protectionOn: Boolean,
    checklist: ScoreResult?,
    firewall: FirewallNow?,
    appName: (uid: Int) -> String?,
    onRangeChange: (PrivacyRange) -> Unit,
    onOpenDomain: (domain: String) -> Unit,
    onOpenApp: (uid: Int) -> Unit,
    onOpenChecks: () -> Unit,
    onFix: (CheckId) -> Unit,
    onBack: () -> Unit,
) {
    val lookups = data?.totals?.sumOf { it.count } ?: 0
    val history = activityOn && data != null && lookups > 0
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.privacy_title), onBack) }
        if (activityOn) item { RangeChips(range, onRangeChange) }
        if (!protectionOn) item { Notice(R.string.privacy_protection_off, PrivacyTags.PROTECTION_OFF) }
        when {
            !activityOn -> item { Notice(R.string.privacy_activity_off, PrivacyTags.ACTIVITY_OFF) }
            data == null -> Unit
            lookups == 0L -> item { Notice(R.string.privacy_empty, PrivacyTags.EMPTY) }
            else -> item { Hero(data.totals) }
        }
        checklist?.let { item { ChecklistSummary(it, onOpenChecks, onFix) } }
        if (history) {
            val trackers = byDomain(data!!.trackers.filter { it.category == Category.TRACKERS })
            if (trackers.isNotEmpty()) {
                item { Section(R.string.privacy_top_trackers, PrivacyTags.TRACKERS) }
                items(trackers, key = { "t-${it.domain}" }) { DomainRow(it, onOpenDomain) }
            }
            val apps = data.apps.filter { it.uid != DomainStat.NO_UID && it.trackers > 0 }.sortedByDescending { it.trackers }.take(TOP)
            if (apps.isNotEmpty()) {
                item { Section(R.string.privacy_tracker_apps, PrivacyTags.APPS) }
                items(apps, key = { "a-${it.uid}" }) { app ->
                    LinkRow(
                        appLabel(app.uid, appName),
                        pluralStringResource(R.plurals.privacy_tracker_lookups, app.trackers.toInt(), app.trackers.formatted()),
                        { onOpenApp(app.uid) },
                    )
                }
            }
        }
        firewall?.let { item { FirewallSection(it) } }
        if (history) {
            item {
                Text(
                    stringResource(R.string.privacy_footnote),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(Space.l).testTag(PrivacyTags.FOOTNOTE),
                )
            }
        }
    }
}

private const val TOP = 10

/** One domain over the range: its rows for blocked and allowed lookups summed. */
internal class DomainTotal(val domain: String, val count: Long, val verdicts: Set<Boolean>)

internal fun byDomain(rows: List<DomainCount>): List<DomainTotal> = rows.groupBy { it.domain }
    .map { (domain, rows) -> DomainTotal(domain, rows.sumOf { it.count }, rows.map { it.blocked }.toSet()) }
    .sortedByDescending { it.count }
    .take(TOP)

@Composable
internal fun DomainRow(row: DomainTotal, onOpenDomain: (String) -> Unit) {
    val verdict = stringResource(
        when (row.verdicts) {
            setOf(true) -> R.string.privacy_blocked
            setOf(false) -> R.string.privacy_allowed
            else -> R.string.privacy_blocked_and_allowed
        },
    )
    LinkRow(row.domain, "${atLeast(row.count)} · $verdict", { onOpenDomain(row.domain) })
}

@Composable
internal fun atLeast(count: Long) = pluralStringResource(R.plurals.privacy_at_least_lookups, count.toInt(), count.formatted())

@Composable
internal fun Section(title: Int, tag: String) = Column(Modifier.testTag(tag)) { SectionTitle(stringResource(title)) }

@Composable
internal fun Notice(text: Int, tag: String) {
    Body(
        stringResource(text),
        Modifier.padding(vertical = Space.s).testTag(tag).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
internal fun Hero(totals: List<DayTotal>) {
    val blocked = totals.filter { it.blocked }
    val split = SPLIT_ORDER.map { c -> blocked.filter { it.category == c }.sumOf { it.count } }
    val lookups = totals.sumOf { it.count }
    Column(Modifier.padding(vertical = Space.m).testTag(PrivacyTags.HERO).semantics(mergeDescendants = true) {}) {
        Text(
            stringResource(R.string.privacy_hero, atLeast(lookups), split.sum().formatted()),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = Space.l),
        )
        if (split.sum() > 0) {
            Text(
                SPLIT_ORDER.zip(split).filter { it.second > 0 }.map { (c, n) -> "${blockedBy(c)} ${n.formatted()}" }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Space.l, vertical = Space.s),
            )
            CategoryBar(split)
        }
    }
}

@Composable
private fun ChecklistSummary(result: ScoreResult, onOpenChecks: () -> Unit, onFix: (CheckId) -> Unit) {
    Column(Modifier.testTag(PrivacyTags.CHECKLIST)) {
        SectionTitle(stringResource(R.string.privacy_checklist))
        ScoreLine(result)
        val open = result.checks.filter { it is CheckResult.Failed || it is CheckResult.CouldNotCheck }
        if (open.isEmpty()) Body(stringResource(R.string.privacy_all_passed))
        open.forEach { CheckRow(it, onFix) }
        TextButton(onOpenChecks, Modifier.padding(horizontal = Space.s)) { Text(stringResource(R.string.privacy_see_checks)) }
    }
}

@Composable
private fun FirewallSection(now: FirewallNow) {
    Column(Modifier.testTag(PrivacyTags.FIREWALL)) {
        SectionTitle(stringResource(R.string.privacy_firewall_now))
        Body(
            listOf(
                pluralStringResource(R.plurals.privacy_open_flows, now.openFlows, now.openFlows.toLong().formatted()),
                stringResource(R.string.privacy_flows_allowed, now.allowed.formatted()),
                stringResource(R.string.privacy_flows_refused, now.refused.formatted()),
                stringResource(R.string.privacy_flows_unattributed, now.notAttributed.formatted()),
            ).joinToString(" · "),
            Modifier.semantics(mergeDescendants = true) {},
        )
    }
}
