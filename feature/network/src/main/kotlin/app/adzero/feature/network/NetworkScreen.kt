package app.adzero.feature.network

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.adzero.data.FlowEvent
import app.adzero.design.AzGroup
import app.adzero.design.AzPillButton
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.engine.FlowVerdict
import app.adzero.vpn.NetCheck
import java.text.DateFormat
import java.util.Date

object NetworkTags {
    const val USAGE = "net_usage"
    const val CONNECTIONS = "net_connections"
    const val HEALTH = "net_health"
}

/**
 * The Network Intelligence dashboard: today at a glance, with a link into each part.
 *
 * @param usage today's data usage from Android.
 * @param active open connections; null unless firewall mode runs ([mode]).
 * @param connectionsToday logged connections per verdict since midnight; null when not recorded.
 * @param blockedLookupsToday from `domain_stat`; null when "Keep activity" is off.
 * @param health the last diagnostics run; empty before the first.
 */
@Composable
fun NetworkScreen(
    usage: UsageState,
    mode: ConnectionsMode,
    active: Int?,
    connectionsToday: Map<FlowVerdict, Long>?,
    blockedLookupsToday: Long?,
    health: List<NetCheck>,
    healthRunning: Boolean,
    recent: List<FlowEvent>,
    appName: (uid: Int) -> String?,
    onGrant: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenApp: (uid: Int) -> Unit,
    onOpenConnections: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onOpenReports: () -> Unit,
    onBack: () -> Unit,
    /** Replaces the screen header, e.g. the Insights tab title and switch. */
    top: (@Composable () -> Unit)? = null,
    /** Extra content after the screen's own. */
    bottom: (@Composable () -> Unit)? = null,
    /** The current speed, ready to show; null while it is turned off. */
    speed: String? = null,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { top?.invoke() ?: ScreenHeader(stringResource(R.string.net_title), onBack) }

        item { SectionTitle(stringResource(R.string.net_today)) }
        when (usage) {
            UsageState.NoAccess -> item {
                Body(stringResource(R.string.net_usage_needs_access))
                AzPillButton(stringResource(R.string.usage_access_button), onGrant, Modifier.padding(horizontal = Space.l, vertical = Space.s).testTag(UsageTags.GRANT))
            }
            UsageState.Loading -> item { Loading() }
            is UsageState.Ready -> {
                val t = usage.usage.total
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s).testTag(NetworkTags.USAGE), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
                        Figure(bytes(t.total), stringResource(R.string.usage_total), Modifier.weight(1f), accent = true)
                        Figure(bytes(t.rx), stringResource(R.string.usage_down), Modifier.weight(1f))
                        Figure(bytes(t.tx), stringResource(R.string.usage_up), Modifier.weight(1f))
                    }
                }
                val top = usage.usage.apps.take(3)
                val run = top.size + 1
                if (top.isNotEmpty()) {
                    itemsIndexed(top, key = { _, it -> "top${it.uid}" }) { i, it ->
                        ValueRow(uidLabel(it.uid, appName), null, bytes(it.total), { onOpenApp(it.uid) }, Modifier.azGroupItem(i, run))
                    }
                }
                item { ValueRow(stringResource(R.string.net_all_usage), null, "", onOpenUsage, Modifier.azGroupItem(top.size, run)) }
            }
        }

        item { SectionTitle(stringResource(R.string.net_traffic)) }
        item {
            val detail = when (mode) {
                ConnectionsMode.LIVE -> null
                ConnectionsMode.FIREWALL_OFF -> stringResource(R.string.net_needs_firewall)
                ConnectionsMode.PROTECTION_OFF -> stringResource(R.string.conn_protection_off)
                ConnectionsMode.BLOCKED -> stringResource(R.string.conn_kill_switch)
            }
            val activeValue = active?.let { count(it.toLong()) } ?: ""
            val blockedConnections = connectionsToday?.let { c -> count(c.filterKeys { it.blocked }.values.sum()) }
            val blockedLookups = blockedLookupsToday?.let { count(it) }
            val speedLabel = stringResource(R.string.net_speed)
            val connectionsLabel = stringResource(R.string.conn_title)
            val blockedConnectionsLabel = stringResource(R.string.net_blocked_connections)
            val blockedLookupsLabel = stringResource(R.string.net_blocked_lookups)
            AzGroup(dividerInset = 16.dp) {
                speed?.let { v -> row { ValueRow(speedLabel, null, v) } }
                row { ValueRow(connectionsLabel, detail, activeValue, onOpenConnections, Modifier.testTag(NetworkTags.CONNECTIONS)) }
                blockedConnections?.let { v -> row { ValueRow(blockedConnectionsLabel, null, v) } }
                blockedLookups?.let { v -> row { ValueRow(blockedLookupsLabel, null, v) } }
            }
        }

        item { SectionTitle(stringResource(R.string.net_health)) }
        item {
            val result = overall(health)
            ValueRow(
                stringResource(R.string.diag_title),
                when {
                    healthRunning -> stringResource(R.string.diag_running)
                    result == null -> stringResource(R.string.diag_not_run)
                    else -> stringResource(result.overallText)
                },
                "",
                onOpenDiagnostics,
                Modifier.azGroupItem(0, 1).testTag(NetworkTags.HEALTH),
            )
            if (health.isEmpty() && !healthRunning) {
                AzPillButton(stringResource(R.string.diag_run), onRunDiagnostics, Modifier.padding(horizontal = Space.l, vertical = Space.s))
            }
        }

        if (recent.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.net_recent)) }
            itemsIndexed(recent, key = { _, it -> "r${it.id}" }) { i, e ->
                ValueRow(
                    uidLabel(e.uid, appName),
                    e.domain?.let { stringResource(R.string.conn_looked_up, it) } ?: "${e.remoteAddress}:${e.remotePort}",
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(e.time)) +
                        if (e.verdict.blocked) " · " + stringResource(R.string.conn_blocked) else "",
                    modifier = Modifier.azGroupItem(i, recent.size),
                )
            }
        }

        item { SectionTitle(stringResource(R.string.net_more)) }
        item { ValueRow(stringResource(R.string.report_title), stringResource(R.string.net_reports_detail), "", onOpenReports, Modifier.azGroupItem(0, 1)) }
        bottom?.let { item { it() } }
        item { Body(stringResource(R.string.report_local), Modifier.padding(vertical = Space.m)) }
    }
}
