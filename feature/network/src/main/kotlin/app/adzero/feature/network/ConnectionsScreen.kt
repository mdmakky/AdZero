package app.adzero.feature.network

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.design.AzButton
import app.adzero.design.ScreenHeader
import app.adzero.design.Space
import app.adzero.design.azFilterChipColors
import app.adzero.design.azGroupItem
import app.adzero.engine.NetworkKind
import app.adzero.firewall.LiveConnection
import java.text.DateFormat
import java.util.Date
import app.adzero.design.AzDialog
import app.adzero.design.Tone
import app.adzero.design.R as DesignR
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.verticalScroll

/** Why the list can be empty: only firewall mode routes app traffic through AdZero. */
enum class ConnectionsMode { LIVE, FIREWALL_OFF, PROTECTION_OFF, BLOCKED }

enum class VerdictFilter { ALL, ALLOWED, BLOCKED }
enum class ProtocolFilter { ALL, TCP, UDP }

object ConnectionTags {
    const val SEARCH = "conn_search"
    const val ROW = "conn_row"
    const val ACTIVE = "conn_active"
}

/** Applies the screen's filters; [label] is the app name for a UID. Pure, so it is unit-testable. */
fun filterConnections(
    all: List<LiveConnection>,
    verdict: VerdictFilter,
    protocol: ProtocolFilter,
    query: String,
    label: (Int) -> String,
): List<LiveConnection> {
    val q = query.trim().lowercase()
    return all.filter { c ->
        (verdict == VerdictFilter.ALL || (verdict == VerdictFilter.BLOCKED) == c.verdict.blocked) &&
            (protocol == ProtocolFilter.ALL || (protocol == ProtocolFilter.TCP) == (c.protocol == 6)) &&
            (
                q.isEmpty() || label(c.uid).lowercase().contains(q) || c.remote.hostString.contains(q) ||
                    c.domain?.contains(q) == true || c.remote.port.toString() == q
                )
    }
}

@Composable
fun ConnectionsScreen(
    connections: List<LiveConnection>,
    mode: ConnectionsMode,
    appName: (uid: Int) -> String?,
    packageOf: (uid: Int) -> String?,
    icon: suspend (packageName: String) -> ImageBitmap?,
    onOpenFirewall: () -> Unit,
    onBack: () -> Unit,
) {
    var verdict by rememberSaveable { mutableStateOf(VerdictFilter.ALL) }
    var protocol by rememberSaveable { mutableStateOf(ProtocolFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableLongStateOf(-1L) }
    val label = @Composable { uid: Int -> uidLabel(uid, appName) }
    val names = connections.map { it.uid }.distinct().associateWith { label(it) }
    val shown = filterConnections(connections, verdict, protocol, query) { names[it].orEmpty() }

    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.conn_title), onBack) }
        when (mode) {
            ConnectionsMode.PROTECTION_OFF -> item { Body(stringResource(R.string.conn_protection_off)) }
            ConnectionsMode.BLOCKED -> item { Body(stringResource(R.string.conn_kill_switch)) }
            ConnectionsMode.FIREWALL_OFF -> item {
                Body(stringResource(R.string.conn_firewall_off))
                AzButton(stringResource(R.string.conn_open_firewall), onOpenFirewall, Modifier.padding(horizontal = Space.l, vertical = Space.m))
            }
            ConnectionsMode.LIVE -> {
                item {
                    val active = connections.count { it.open }
                    Text(
                        stringResource(R.string.conn_active, active),
                        Modifier.padding(horizontal = Space.l, vertical = Space.s).testTag(ConnectionTags.ACTIVE),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Small(stringResource(R.string.conn_live_note), Modifier.padding(horizontal = Space.l))
                }
                item {
                    OutlinedTextField(
                        query, { query = it },
                        Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s).testTag(ConnectionTags.SEARCH),
                        label = { Text(stringResource(R.string.conn_search)) },
                        singleLine = true,
                    )
                }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        for (v in VerdictFilter.entries) {
                            FilterChip(v == verdict, { verdict = v }, { Text(stringResource(v.label)) }, colors = azFilterChipColors())
                        }
                        for (p in ProtocolFilter.entries.drop(1)) {
                            FilterChip(p == protocol, { protocol = if (protocol == p) ProtocolFilter.ALL else p }, { Text(p.name) }, colors = azFilterChipColors())
                        }
                    }
                }
                if (shown.isEmpty()) {
                    item { Body(stringResource(if (connections.isEmpty()) R.string.conn_empty else R.string.conn_no_match), Modifier.padding(vertical = Space.m)) }
                }
                if (shown.isNotEmpty()) item { Spacer(Modifier.height(Space.sm)) }
                itemsIndexed(shown, key = { _, it -> it.id }) { i, c ->
                    ConnectionRow(c, names[c.uid].orEmpty(), packageOf(c.uid), icon, Modifier.azGroupItem(i, shown.size, 68.dp)) { selected = c.id }
                }
            }
        }
    }
    connections.find { it.id == selected }?.let { c ->
        ConnectionDetail(c, names[c.uid].orEmpty(), packageOf(c.uid)) { selected = -1 }
    }
}

private val VerdictFilter.label
    get() = when (this) {
        VerdictFilter.ALL -> R.string.conn_filter_all
        VerdictFilter.ALLOWED -> R.string.conn_filter_allowed
        VerdictFilter.BLOCKED -> R.string.conn_filter_blocked
    }

@Composable
private fun ConnectionRow(
    c: LiveConnection,
    name: String,
    pkg: String?,
    icon: suspend (String) -> ImageBitmap?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp)
            .padding(horizontal = Space.m, vertical = Space.s).semantics(mergeDescendants = true) {}.testTag(ConnectionTags.ROW),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        AppIcon(pkg, icon)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Small(c.domain?.let { stringResource(R.string.conn_looked_up, it) } ?: endpoint(c))
            Small(status(c))
        }
        if (c.bytesIn + c.bytesOut > 0) Small(stringResource(R.string.conn_bytes_short, bytes(c.bytesIn), bytes(c.bytesOut)))
    }
}

@Composable
private fun AppIcon(pkg: String?, icon: suspend (String) -> ImageBitmap?) {
    val bitmap by produceState<ImageBitmap?>(null, pkg) { value = pkg?.let { icon(it) } }
    Box(Modifier.size(36.dp)) { bitmap?.let { Image(it, contentDescription = null, Modifier.size(36.dp)) } }
}

private fun endpoint(c: LiveConnection) =
    (if (c.remote.hostString.contains(':')) "[${c.remote.hostString}]" else c.remote.hostString) + ":" + c.remote.port

@Composable
private fun status(c: LiveConnection): String {
    val proto = if (c.protocol == 6) "TCP" else "UDP"
    val state = when {
        c.verdict.blocked -> stringResource(R.string.conn_blocked)
        c.open -> stringResource(R.string.conn_open)
        c.bytesIn + c.bytesOut == 0L -> stringResource(R.string.conn_closed_empty)
        else -> stringResource(R.string.conn_closed)
    }
    return "$proto · $state"
}

@Composable
private fun ConnectionDetail(c: LiveConnection, name: String, pkg: String?, onDismiss: () -> Unit) {
    val time = { t: Long -> DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(t)) }
    AzDialog(
        title = name,
        confirmLabel = stringResource(R.string.conn_close),
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        icon = painterResource(DesignR.drawable.ic_pulse),
        tone = Tone.Neutral,
    ) {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                pkg?.let { Detail(R.string.conn_d_package, it) }
                Detail(R.string.conn_d_remote, endpoint(c))
                Detail(R.string.conn_d_protocol, if (c.protocol == 6) "TCP" else "UDP")
                Detail(R.string.conn_d_status, status(c))
                Detail(R.string.conn_d_verdict, stringResource(c.verdict.blocked.let { if (it) R.string.conn_blocked_by_rules else R.string.conn_allowed }))
                Detail(R.string.conn_d_network, stringResource(c.network.label))
                Detail(R.string.conn_d_first, time(c.firstSeen))
                Detail(R.string.conn_d_last, time(c.lastSeen))
                Detail(R.string.conn_d_bytes, stringResource(R.string.conn_bytes_long, bytes(c.bytesIn), bytes(c.bytesOut)))
                Detail(R.string.conn_d_domain, c.domain ?: stringResource(R.string.conn_no_domain))
                Small(stringResource(R.string.conn_domain_note))
            }
    }
}

@Composable
private fun Detail(label: Int, value: String) {
    Column { Small(stringResource(label)); Text(value, style = MaterialTheme.typography.bodyMedium) }
}

internal val NetworkKind.label
    get() = when (this) {
        NetworkKind.WIFI -> R.string.usage_wifi
        NetworkKind.MOBILE -> R.string.usage_mobile
        NetworkKind.OTHER -> R.string.conn_net_other
        NetworkKind.NONE -> R.string.conn_net_none
    }
