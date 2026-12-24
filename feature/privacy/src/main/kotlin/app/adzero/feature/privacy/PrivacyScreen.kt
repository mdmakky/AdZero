package app.adzero.feature.privacy

import app.adzero.design.R as DesignR
import androidx.compose.ui.res.painterResource
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzRow
import app.adzero.design.LedgerItem
import app.adzero.design.AzLedger
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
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
    /** Protection is wanted but Banking Mode has the VPN down. */
    paused: Boolean = false,
    /** The kill switch has the internet blocked. */
    blocked: Boolean = false,
) {
    val lookups = data?.totals?.sumOf { it.count } ?: 0
    val history = activityOn && data != null && lookups > 0
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { top?.invoke() ?: ScreenHeader(stringResource(R.string.privacy_title), onBack) }
        if (activityOn) item { RangeChips(range, onRangeChange) }
        if (!protectionOn) item { Notice(
            when {
                paused -> R.string.privacy_protection_paused
                blocked -> R.string.privacy_protection_blocked
                else -> R.string.privacy_protection_off
            },
            PrivacyTags.PROTECTION_OFF,
        ) }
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
    // The blocked figure leads, big and in the accent; the lookups it came from sit under it.
    Column(Modifier.padding(top = Space.l, bottom = Space.m).testTag(PrivacyTags.HERO).semantics(mergeDescendants = true) {}) {
        Row(Modifier.padding(horizontal = Space.l), verticalAlignment = Alignment.Bottom) {
            Text(split.sum().formatted(), style = MaterialTheme.typography.displaySmall, color = AdZero.colors.accentText)
            Text(
                " " + stringResource(R.string.privacy_hero_blocked),
                Modifier.padding(bottom = Space.xs),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        Text(
            atLeast(lookups),
            Modifier.padding(start = Space.l, end = Space.l, bottom = Space.s),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        // Collapse whenever two or more could not run; name the reason only when they share it.
        val collapse = waiting.size > 1
        val reason = if (collapse) waiting.map { it.reason }.distinct().singleOrNull() else null
        val open = result.checks.filter { it is CheckResult.Failed || (it is CheckResult.CouldNotCheck && !collapse) }
        val points = result.points
        if (open.isEmpty() && waiting.isEmpty() && points != null) {
            // All good: one tappable row, the score and a tick, instead of a number, a sentence and a button.
            AzGroup {
                row {
                    AzRow(
                        stringResource(R.string.privacy_score, points, result.outOf),
                        Modifier.testTag(PrivacyTags.SCORE),
                        detail = stringResource(R.string.privacy_all_passed),
                        lead = { AzLeadIcon(painterResource(DesignR.drawable.ic_check), AdZero.colors.accentText) },
                        chevron = true,
                        onClick = onOpenChecks,
                    )
                }
            }
            return@Column
        }
        when {
            !collapse -> ScoreLine(result)
            reason != null -> Body(pluralStringResource(R.plurals.privacy_checks_waiting, waiting.size, waiting.size, reason), Modifier.testTag(PrivacyTags.SCORE))
            else -> Body(pluralStringResource(R.plurals.privacy_checks_waiting_mixed, waiting.size, waiting.size), Modifier.testTag(PrivacyTags.SCORE))
        }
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
        // Three figures side by side read faster than one long sentence.
        AzGroup {
            row {
                AzLedger(
                    listOf(
                        LedgerItem(now.openFlows.toLong(), stringResource(R.string.privacy_flows_open_label)),
                        LedgerItem(now.allowed, stringResource(R.string.privacy_flows_allowed_label)),
                        LedgerItem(now.refused, stringResource(R.string.privacy_flows_refused_label), accent = true),
                    ),
                    Modifier.padding(vertical = Space.m).semantics(mergeDescendants = true) {}.testTag(PrivacyTags.FIREWALL_FIGURES),
                )
            }
        }
        if (now.notAttributed > 0) Body(stringResource(R.string.privacy_flows_unattributed, now.notAttributed.formatted()), Modifier.padding(top = Space.xs))
    }
}
