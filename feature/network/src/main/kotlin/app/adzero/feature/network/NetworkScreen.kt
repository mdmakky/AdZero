package app.adzero.feature.network

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.adzero.data.FlowEvent
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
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
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.net_title), onBack) }

        item { SectionTitle(stringResource(R.string.net_today)) }
        when (usage) {
            UsageState.NoAccess -> item {
                Body(stringResource(R.string.net_usage_needs_access))
                TextButton(onGrant, Modifier.padding(horizontal = Space.m).testTag(UsageTags.GRANT)) { Text(stringResource(R.string.usage_access_button)) }
            }
            UsageState.Loading -> item { Loading() }
            is UsageState.Ready -> {
                val t = usage.usage.total
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s).testTag(NetworkTags.USAGE), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
                        Figure(bytes(t.total), stringResource(R.string.usage_total))
                        Figure(bytes(t.rx), stringResource(R.string.usage_down))
                        Figure(bytes(t.tx), stringResource(R.string.usage_up))
                    }
                }
                val top = usage.usage.apps.take(3)
                if (top.isNotEmpty()) {
                    items(top, key = { "top${it.uid}" }) { ValueRow(uidLabel(it.uid, appName), null, bytes(it.total), { onOpenApp(it.uid) }) }
                }
                item { ValueRow(stringResource(R.string.net_all_usage), null, "", onOpenUsage) }
            }
        }

        item { SectionTitle(stringResource(R.string.net_traffic)) }
        item {
            val detail = when (mode) {
                ConnectionsMode.LIVE -> null
                ConnectionsMode.FIREWALL_OFF -> stringResource(R.string.net_needs_firewall)
                ConnectionsMode.PROTECTION_OFF -> stringResource(R.string.conn_protection_off)
            }
            ValueRow(stringResource(R.string.conn_title), detail, active?.let { count(it.toLong()) } ?: "", onOpenConnections, Modifier.testTag(NetworkTags.CONNECTIONS))
            connectionsToday?.let { c ->
                ValueRow(stringResource(R.string.net_blocked_connections), null, count(c.filterKeys { it.blocked }.values.sum()))
            }
            blockedLookupsToday?.let { ValueRow(stringResource(R.string.net_blocked_lookups), null, count(it)) }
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
                Modifier.testTag(NetworkTags.HEALTH),
            )
            if (health.isEmpty() && !healthRunning) TextButton(onRunDiagnostics, Modifier.padding(horizontal = Space.m)) { Text(stringResource(R.string.diag_run)) }
        }

        if (recent.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.net_recent)) }
            items(recent, key = { "r${it.id}" }) { e ->
                ValueRow(
                    uidLabel(e.uid, appName),
                    e.domain?.let { stringResource(R.string.conn_looked_up, it) } ?: "${e.remoteAddress}:${e.remotePort}",
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(e.time)) +
                        if (e.verdict.blocked) " · " + stringResource(R.string.conn_blocked) else "",
                )
            }
        }

        item { SectionTitle(stringResource(R.string.net_more)) }
        item { ValueRow(stringResource(R.string.report_title), stringResource(R.string.net_reports_detail), "", onOpenReports) }
        item { Body(stringResource(R.string.report_local), Modifier.padding(vertical = Space.m)) }
    }
}
