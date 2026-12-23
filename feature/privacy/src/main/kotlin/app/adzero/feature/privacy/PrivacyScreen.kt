package app.adzero.feature.privacy

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import app.adzero.design.AzLoading
import app.adzero.design.AdZero
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import app.adzero.design.AzGroup
import app.adzero.design.AzPillButton
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.azGroupItem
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
    /** Replaces the screen header, e.g. the Insights tab title and switch. */
    top: (@Composable () -> Unit)? = null,
    /** Extra content after the screen's own. */
    bottom: (@Composable () -> Unit)? = null,
) {
    val lookups = data?.totals?.sumOf { it.count } ?: 0
    val history = activityOn && data != null && lookups > 0
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { top?.invoke() ?: ScreenHeader(stringResource(R.string.privacy_title), onBack) }
        if (activityOn) item { RangeChips(range, onRangeChange) }
        if (!protectionOn) item { Notice(R.string.privacy_protection_off, PrivacyTags.PROTECTION_OFF) }
        when {
            !activityOn -> item { Notice(R.string.privacy_activity_off, PrivacyTags.ACTIVITY_OFF) }
            data == null -> item { AzLoading() }
            lookups == 0L -> item { Notice(R.string.privacy_empty, PrivacyTags.EMPTY) }
            else -> item { Hero(data.totals) }
        }
        if (history) {
            val trackers = byDomain(data!!.trackers.filter { it.category == Category.TRACKERS })
            if (trackers.isNotEmpty()) {
                item { Section(R.string.privacy_top_trackers, PrivacyTags.TRACKERS) }
                itemsIndexed(trackers, key = { _, it -> "t-${it.domain}" }) { i, it -> DomainRow(it, onOpenDomain, Modifier.azGroupItem(i, trackers.size)) }
            }
            val apps = data.apps.filter { it.uid != DomainStat.NO_UID && it.trackers > 0 }.sortedByDescending { it.trackers }.take(TOP)
            if (apps.isNotEmpty()) {
                item { Section(R.string.privacy_tracker_apps, PrivacyTags.APPS) }
                itemsIndexed(apps, key = { _, it -> "a-${it.uid}" }) { i, app ->
                    LinkRow(
                        appLabel(app.uid, appName),
                        pluralStringResource(R.plurals.privacy_tracker_lookups, app.trackers.toInt(), app.trackers.formatted()),
                        { onOpenApp(app.uid) },
                        Modifier.azGroupItem(i, apps.size),
                    )
                }
            }
        }
        firewall?.let { item { FirewallSection(it) } }
        checklist?.let { item { ChecklistSummary(it, onOpenChecks, onFix) } }
        bottom?.let { item { it() } }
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
internal fun DomainRow(row: DomainTotal, onOpenDomain: (String) -> Unit, modifier: Modifier = Modifier) {
    val verdict = stringResource(
        when (row.verdicts) {
            setOf(true) -> R.string.privacy_blocked
            setOf(false) -> R.string.privacy_allowed
            else -> R.string.privacy_blocked_and_allowed
        },
    )
    LinkRow(row.domain, "${atLeast(row.count)} · $verdict", { onOpenDomain(row.domain) }, modifier)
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
    val count = split.sum().formatted()
    val line = stringResource(R.string.privacy_hero, atLeast(lookups), count)
    val accent = AdZero.colors.accentText
    // The blocked figure in the accent, as in the prototype; the sentence itself is unchanged.
    val styled = buildAnnotatedString {
        append(line)
        val at = line.lastIndexOf(count)
        if (at >= 0) addStyle(SpanStyle(color = accent), at, at + count.length)
    }
    Column(Modifier.padding(top = Space.l, bottom = Space.m).testTag(PrivacyTags.HERO).semantics(mergeDescendants = true) {}) {
        Text(
            styled,
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(horizontal = Space.l, vertical = Space.s),
        )
        if (split.sum() > 0) {
            CategoryBar(split)
            val parts = SPLIT_ORDER.zip(split).map { (c, n) -> blockedBy(c) to n }
            CategoryLegend(parts, parts.filter { it.second > 0 }.joinToString(" · ") { (l, n) -> "$l ${n.formatted()}" })
        }
    }
}

@Composable
private fun ChecklistSummary(result: ScoreResult, onOpenChecks: () -> Unit, onFix: (CheckId) -> Unit) {
    Column(Modifier.testTag(PrivacyTags.CHECKLIST)) {
        SectionTitle(stringResource(R.string.privacy_checklist_summary))
        // Several checks that could not run for one reason (usually: protection is off) read as one line, not a row
        // each; that line also says why there is no number. The full list is on the checks screen.
        val waiting = result.checks.filterIsInstance<CheckResult.CouldNotCheck>()
        val reason = waiting.map { it.reason }.distinct().singleOrNull()?.takeIf { waiting.size > 1 }
        if (reason == null) ScoreLine(result)
        else Body(pluralStringResource(R.plurals.privacy_checks_waiting, waiting.size, waiting.size, reason), Modifier.testTag(PrivacyTags.SCORE))
        val open = result.checks.filter { it is CheckResult.Failed || (it is CheckResult.CouldNotCheck && reason == null) }
        if (open.isEmpty() && waiting.isEmpty()) Body(stringResource(R.string.privacy_all_passed))
        if (open.isNotEmpty()) {
            AzGroup(Modifier.padding(top = Space.sm), dividerInset = CHECK_INSET) { open.forEach { row { CheckRow(it, onFix) } } }
        }
        AzPillButton(stringResource(R.string.privacy_see_checks), onOpenChecks, Modifier.padding(start = Space.l, top = Space.sm))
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
