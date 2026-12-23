package app.adzero.feature.network

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.adzero.design.AdZero
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzPillButton
import app.adzero.design.ScreenHeader
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.vpn.NetAction
import app.adzero.vpn.NetCheck
import app.adzero.vpn.NetCheckId
import app.adzero.vpn.NetStatus

object DiagnosticsTags {
    const val RUN = "diag_run"
    const val RERUN_FAILED = "diag_rerun_failed"
    const val OVERALL = "diag_overall"
    const val ROW = "diag_row"
}

/** Worst status wins; Unsupported never lowers the result. Null when nothing ran. */
fun overall(checks: List<NetCheck>): NetStatus? = when {
    checks.isEmpty() -> null
    checks.any { it.status == NetStatus.FAILED } -> NetStatus.FAILED
    checks.any { it.status == NetStatus.WARNING } -> NetStatus.WARNING
    checks.any { it.status == NetStatus.PASSED } -> NetStatus.PASSED
    else -> NetStatus.UNSUPPORTED
}

@Composable
fun NetworkDiagnosticsScreen(
    checks: List<NetCheck>,
    running: Boolean,
    onRun: () -> Unit,
    onRerunFailed: () -> Unit,
    onAction: (NetAction) -> Unit,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.diag_title), onBack) }
        item {
            val result = overall(checks)
            Column(Modifier.padding(horizontal = Space.l, vertical = Space.s).testTag(DiagnosticsTags.OVERALL)) {
                Text(
                    stringResource(
                        when {
                            running && checks.isEmpty() -> R.string.diag_running
                            result == null -> R.string.diag_not_run
                            else -> result.overallText
                        },
                    ),
                    style = MaterialTheme.typography.titleLarge,
                )
                Small(stringResource(R.string.diag_read_only))
            }
            Row(Modifier.padding(start = Space.l, end = Space.l, top = Space.s, bottom = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                AzButton(
                    stringResource(if (running) R.string.diag_running_short else if (checks.isEmpty()) R.string.diag_run else R.string.diag_run_again),
                    onRun,
                    Modifier.testTag(DiagnosticsTags.RUN),
                    enabled = !running,
                )
                if (!running && checks.any { it.status == NetStatus.FAILED || it.status == NetStatus.WARNING }) {
                    AzButton(stringResource(R.string.diag_rerun_failed), onRerunFailed, Modifier.testTag(DiagnosticsTags.RERUN_FAILED), AzButtonKind.Ghost)
                }
            }
        }
        itemsIndexed(checks, key = { _, it -> it.id }) { i, c -> CheckRow(c, onAction, Modifier.azGroupItem(i, checks.size)) }
    }
}

@Composable
private fun CheckRow(c: NetCheck, onAction: (NetAction) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable(c.id) { mutableStateOf(c.status == NetStatus.FAILED) }
    val status = stringResource(c.status.label)
    Column(
        modifier.fillMaxWidth().animateContentSize().clickable { open = !open }.heightIn(min = 56.dp)
            .padding(horizontal = Space.m, vertical = Space.sm).testTag(DiagnosticsTags.ROW),
    ) {
        Row(Modifier.semantics(mergeDescendants = true) { stateDescription = status }, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            Text(status, style = MaterialTheme.typography.labelLarge, color = c.status.color())
            Column(Modifier.weight(1f)) {
                Text(stringResource(c.id.label), style = MaterialTheme.typography.titleMedium)
                Small(c.summary)
            }
        }
        if (open) {
            Small(c.detail, Modifier.padding(top = Space.xs))
            c.action?.let { a -> AzPillButton(stringResource(a.label), { onAction(a) }, Modifier.padding(top = Space.s)) }
        }
    }
}

@Composable
internal fun NetStatus.color(): Color = when (this) {
    NetStatus.PASSED -> AdZero.colors.ok
    NetStatus.WARNING -> AdZero.colors.warn
    NetStatus.FAILED -> MaterialTheme.colorScheme.error
    NetStatus.UNSUPPORTED -> MaterialTheme.colorScheme.onSurfaceVariant
}

internal val NetStatus.label
    get() = when (this) {
        NetStatus.PASSED -> R.string.diag_passed
        NetStatus.WARNING -> R.string.diag_warning
        NetStatus.FAILED -> R.string.diag_failed
        NetStatus.UNSUPPORTED -> R.string.diag_unsupported
    }

internal val NetStatus.overallText
    get() = when (this) {
        NetStatus.PASSED -> R.string.diag_all_passed
        NetStatus.WARNING -> R.string.diag_some_warnings
        NetStatus.FAILED -> R.string.diag_some_failed
        NetStatus.UNSUPPORTED -> R.string.diag_none_ran
    }

private val NetCheckId.label
    get() = when (this) {
        NetCheckId.INTERNET -> R.string.diag_internet
        NetCheckId.DNS_RESOLUTION -> R.string.diag_dns
        NetCheckId.ENCRYPTED_DNS -> R.string.diag_encrypted
        NetCheckId.UPSTREAM -> R.string.diag_upstream
        NetCheckId.VPN_STATE -> R.string.diag_vpn
        NetCheckId.VPN_CONFLICT -> R.string.diag_conflict
        NetCheckId.IPV4 -> R.string.diag_ipv4
        NetCheckId.IPV6 -> R.string.diag_ipv6
        NetCheckId.NETWORK_CHANGE -> R.string.diag_change
        NetCheckId.PROTECTION -> R.string.diag_protection
    }

private val NetAction.label
    get() = when (this) {
        NetAction.TURN_ON -> R.string.diag_a_turn_on
        NetAction.VPN_SETTINGS -> R.string.diag_a_vpn
        NetAction.PRIVATE_DNS_SETTINGS -> R.string.diag_a_private_dns
        NetAction.NETWORK_SETTINGS -> R.string.diag_a_network
        NetAction.DNS_PROVIDER -> R.string.diag_a_provider
    }
