package app.adzero.feature.network

import androidx.compose.foundation.layout.Column
import app.adzero.design.AzGroup
import app.adzero.design.AzTips
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import app.adzero.data.DayTotal
import app.adzero.data.DomainCount
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.engine.Category
import app.adzero.engine.FlowVerdict

/**
 * One range's report. Each part is null when it is not recorded, never zero-filled.
 *
 * @param dns lookups per day and category from `domain_stat`; null when "Keep activity" is off.
 * @param connections logged connections per verdict; null when the firewall is off or activity is off.
 */
data class NetReport(
    val from: Long,
    val to: Long,
    val usage: UsageState,
    val dns: List<DayTotal>?,
    val allowedDomains: List<DomainCount>,
    val blockedDomains: List<DomainCount>,
    val connections: Map<FlowVerdict, Long>?,
)

/** Blocked lookups per category over [dns]. Pure, so the JVM tests pin it. */
fun blockedBy(dns: List<DayTotal>): Map<Category?, Long> =
    dns.filter { it.blocked }.groupBy { it.category }.mapValues { (_, v) -> v.sumOf { it.count } }

object ReportTags {
    const val SUMMARY = "report_summary"
}

@Composable
fun ReportsScreen(
    report: NetReport?,
    range: NetRange,
    appName: (uid: Int) -> String?,
    onRangeChange: (NetRange) -> Unit,
    onOpenUsage: () -> Unit,
    onOpenDomain: (String) -> Unit,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(stringResource(R.string.report_title), onBack) {
                AzTips(listOf(R.string.report_local, R.string.report_malware_note, R.string.report_connections_note).map { stringResource(it) })
            }
        }
        item { RangeChips(range, onRangeChange) }
        if (report == null) {
            item { Loading() }
            return@LazyColumn
        }
        item { Summary(report, Modifier.testTag(ReportTags.SUMMARY)) }

        item { SectionTitle(stringResource(R.string.usage_title)) }
        when (val u = report.usage) {
            UsageState.NoAccess -> item { ValueRow(stringResource(R.string.report_usage_off), null, "", onOpenUsage, Modifier.azGroupItem(0, 1)) }
            UsageState.Loading -> item { Loading() }
            is UsageState.Ready -> {
                item {
                    ValueRow(
                        stringResource(R.string.usage_total),
                        stringResource(R.string.report_usage_split, bytes(u.usage.total.rx), bytes(u.usage.total.tx)),
                        bytes(u.usage.total.total),
                        onOpenUsage,
                        Modifier.azGroupItem(0, 1),
                    )
                }
                if (range != NetRange.TODAY) item { DayBars(u.usage.days()) }
                val top = u.usage.apps.take(5)
                if (top.isNotEmpty()) item { Spacer(Modifier.height(Space.sm)) }
                itemsIndexed(top, key = { _, it -> "u${it.uid}" }) { i, it ->
                    ValueRow(uidLabel(it.uid, appName), null, bytes(it.total), modifier = Modifier.azGroupItem(i, top.size))
                }
            }
        }

        val dns = report.dns
        item { SectionTitle(stringResource(R.string.report_dns)) }
        if (dns == null) {
            item { Body(stringResource(R.string.report_activity_off)) }
        } else {
            val by = blockedBy(dns)
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
                    Figure(count(by[Category.ADS] ?: 0), stringResource(R.string.report_ads), Modifier.weight(1f), accent = true)
                    Figure(count(by[Category.TRACKERS] ?: 0), stringResource(R.string.report_trackers), Modifier.weight(1f))
                    Figure(count(by[Category.MALWARE] ?: 0), stringResource(R.string.report_malware), Modifier.weight(1f))
                }
            }
            if (range != NetRange.TODAY) {
                item {
                    val days = (report.from..report.to).toList()
                    val blocked = days.map { d -> dns.filter { it.day.toLong() == d && it.blocked }.sumOf { it.count } }
                    val allowed = days.map { d -> dns.filter { it.day.toLong() == d && !it.blocked }.sumOf { it.count } }
                    Bars(days, blocked, allowed, stringResource(R.string.report_trend_legend)) { pluralStringResource(R.plurals.report_lookups, it.toInt(), count(it)) }
                }
            }
            if (report.allowedDomains.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.report_top_domains)) }
                itemsIndexed(report.allowedDomains, key = { _, it -> "a${it.domain}" }) { i, it ->
                    DomainRow(it, onOpenDomain, Modifier.azGroupItem(i, report.allowedDomains.size))
                }
            }
            if (report.blockedDomains.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.report_top_blocked)) }
                itemsIndexed(report.blockedDomains, key = { _, it -> "b${it.domain}" }) { i, it ->
                    DomainRow(it, onOpenDomain, Modifier.azGroupItem(i, report.blockedDomains.size))
                }
            }
        }

        item { SectionTitle(stringResource(R.string.report_connections)) }
        val c = report.connections
        if (c == null) {
            item { Body(stringResource(R.string.report_connections_off)) }
        } else {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
                    Figure(count(c.filterKeys { !it.blocked }.values.sum()), stringResource(R.string.report_allowed), Modifier.weight(1f))
                    Figure(count(c.filterKeys { it.blocked && it != FlowVerdict.FAILED }.values.sum()), stringResource(R.string.report_blocked), Modifier.weight(1f), accent = true)
                    Figure(count(c[FlowVerdict.FAILED] ?: 0), stringResource(R.string.report_failed), Modifier.weight(1f))
                }
            }
        }
        item { Spacer(Modifier.height(Space.l)) }
    }
}

/** The period at a glance: up to four figures in a card, instead of a paragraph. */
@Composable
private fun Summary(r: NetReport, modifier: Modifier) {
    val lookups = r.dns?.sumOf { it.count }?.takeIf { it > 0 }
    val blocked = r.dns?.filter { it.blocked }?.sumOf { it.count }
    val usage = (r.usage as? UsageState.Ready)?.usage
    val conns = r.connections?.takeIf { it.isNotEmpty() }
    val figures = buildList<@Composable (Modifier) -> Unit> {
        lookups?.let { n -> add { m -> Figure(count(n), stringResource(R.string.report_fig_lookups), m) } }
        lookups?.let { add { m -> Figure(count(blocked ?: 0), stringResource(R.string.report_fig_blocked), m, accent = true) } }
        usage?.let { u -> add { m -> Figure(bytes(u.total.total), pluralStringResource(R.plurals.report_fig_data, u.apps.size, u.apps.size), m) } }
        conns?.let { c -> add { m -> Figure(count(c.values.sum()), stringResource(R.string.report_fig_conns, count(c.filterKeys { it.blocked && it != FlowVerdict.FAILED }.values.sum())), m) } }
    }
    if (figures.isEmpty()) {
        Text(
            stringResource(R.string.report_sum_empty),
            modifier.padding(horizontal = Space.l, vertical = Space.s),
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }
    AzGroup(modifier.padding(top = Space.s)) {
        row {
            Column(Modifier.padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.m)) {
                figures.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                        pair.forEach { it(Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DomainRow(d: DomainCount, onOpen: (String) -> Unit, modifier: Modifier = Modifier) =
    ValueRow(d.domain, d.category?.let { stringResource(it.label) }, count(d.count), { onOpen(d.domain) }, modifier)

private val Category.label
    get() = when (this) {
        Category.GENERAL -> R.string.report_c_general
        Category.ADS -> R.string.report_ads
        Category.TRACKERS -> R.string.report_trackers
        Category.MALWARE -> R.string.report_malware
    }

internal fun count(n: Long): String = java.text.NumberFormat.getIntegerInstance().format(n)
