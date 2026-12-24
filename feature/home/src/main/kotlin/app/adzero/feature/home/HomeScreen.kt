package app.adzero.feature.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.design.AzBanner
import app.adzero.design.AzGroup
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzLedger
import app.adzero.design.AzPillButton
import app.adzero.design.AzPowerRow
import app.adzero.design.AzRow
import app.adzero.design.AzSnackbar
import app.adzero.design.LedgerItem
import app.adzero.design.MarkState
import app.adzero.design.Space
import app.adzero.design.ZeroMark
import app.adzero.design.ZeroMarkWatermark
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ProtectionStatus
import app.adzero.design.R as DesignR

/**
 * Answers "am I protected?" at a glance, then the controls people reach for most.
 * Everything shown here is reported by the running VPN service.
 *
 * @param profileChip the profile chip (`:feature:firewall` ProfileChip) in the top bar. It gets this screen's
 *   snackbar host for the switch notice. Hidden when null.
 * @param onOpenActivity shows "See what was blocked" under the counts while on.
 */
@Composable
fun HomeScreen(
    status: ProtectionStatus,
    consentDenied: Boolean,
    dnsProvider: String,
    onTurnOn: () -> Unit,
    onTurnOff: () -> Unit,
    onOpenSettings: () -> Unit,
    profileChip: (@Composable (SnackbarHostState) -> Unit)? = null,
    onOpenActivity: (() -> Unit)? = null,
    /** Android's "Block connections without VPN" as last seen: while protection is off, nobody can read it. */
    lockdownSeen: Boolean = false,
    onRetry: () -> Unit = {},
    onOpenVpnSettings: () -> Unit = {},
) {
    val state = status.state
    val on = state == ProtectionState.ON
    val running = on || state == ProtectionState.RECOVERING || state == ProtectionState.BLOCKED || state == ProtectionState.STARTING || state == ProtectionState.PAUSED
    val snackbar = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = Space.l),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(start = Space.l, end = Space.s),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Text(stringResource(R.string.home_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                profileChip?.invoke(snackbar)
                IconButton(onClick = onOpenSettings) {
                    Icon(painterResource(DesignR.drawable.ic_settings), stringResource(R.string.home_open_settings))
                }
            }

            Box(Modifier.fillMaxWidth()) {
                ZeroMarkWatermark(
                    Modifier
                        .height(266.dp)
                        .align(Alignment.TopEnd)
                        .offset(x = 46.dp, y = (-34).dp),
                    faded = !on,
                )
                Column(
                    Modifier
                        .padding(start = Space.l, end = Space.l, top = 28.dp)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                ) {
                    ZeroMark(markState(state), Modifier.height(56.dp), glow = true)
                    Spacer(Modifier.height(22.dp))
                    Text(
                        if (state == ProtectionState.PAUSED) stringResource(R.string.home_paused, status.pausedFor.orEmpty()) else stringResource(title(state)),
                        style = MaterialTheme.typography.displayMedium,
                        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { heading() },
                    )
                    body(status, consentDenied, dnsProvider)?.let {
                        Text(
                            it,
                            Modifier.padding(top = 10.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            problem(status, dnsProvider)?.let { (title, body) ->
                Spacer(Modifier.height(Space.ml))
                AzBanner(title, body, icon = painterResource(DesignR.drawable.ic_alert))
            }

            if (state == ProtectionState.BLOCKED) {
                AzPillButton(stringResource(R.string.home_try_now), onRetry, Modifier.padding(start = Space.l, top = Space.m))
            }
            // Not after OFF_REVOKED: another VPN could only take over without that setting.
            if (lockdownSeen && (state == ProtectionState.OFF || state == ProtectionState.OFF_FAILED)) {
                AzBanner(
                    stringResource(R.string.home_lockdown_title),
                    stringResource(R.string.home_lockdown_body),
                    Modifier.padding(top = Space.ml),
                    icon = painterResource(DesignR.drawable.ic_lock),
                    actionLabel = stringResource(R.string.home_lockdown_open),
                    onAction = onOpenVpnSettings,
                )
            }

            Spacer(Modifier.height(26.dp))
            AzPowerRow(
                stringResource(R.string.home_power),
                stringResource(powerDetail(state)),
                checked = running,
                onCheckedChange = { if (it) onTurnOn() else onTurnOff() },
                modifier = Modifier.testTag(POWER_TAG),
                enabled = state != ProtectionState.STOPPING,
            )

            if (on) {
                Spacer(Modifier.height(28.dp))
                AzLedger(
                    listOf(
                        LedgerItem(status.blocked, stringResource(R.string.home_blocked), accent = true),
                        LedgerItem(status.checked, stringResource(R.string.home_checked)),
                    ),
                )
            }

            if (on && onOpenActivity != null) {
                AzGroup(Modifier.padding(top = Space.m)) {
                    row {
                        AzRow(
                            stringResource(R.string.home_see_blocked),
                            lead = { AzLeadIcon(painterResource(DesignR.drawable.ic_insights)) },
                            chevron = true,
                            onClick = onOpenActivity,
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)) { AzSnackbar(it) }
    }
}

/** Test tag of the protection switch row. */
const val POWER_TAG = "power"

private fun markState(state: ProtectionState) = when (state) {
    ProtectionState.ON -> MarkState.On
    ProtectionState.STARTING, ProtectionState.RECOVERING -> MarkState.Starting
    // Not the starting look: that one moves, and a pause can last half an hour.
    else -> MarkState.Off
}

@StringRes
private fun title(state: ProtectionState) = when (state) {
    ProtectionState.OFF, ProtectionState.OFF_REVOKED, ProtectionState.OFF_FAILED -> R.string.home_off
    ProtectionState.STARTING -> R.string.home_starting
    ProtectionState.ON -> R.string.home_on
    ProtectionState.RECOVERING -> R.string.home_recovering
    ProtectionState.BLOCKED -> R.string.home_internet_blocked
    ProtectionState.PAUSED -> R.string.home_paused
    ProtectionState.STOPPING -> R.string.home_stopping
}

@StringRes
private fun powerDetail(state: ProtectionState) = when (state) {
    ProtectionState.ON -> R.string.home_power_on
    ProtectionState.STARTING -> R.string.home_power_starting
    ProtectionState.RECOVERING -> R.string.home_recovering
    ProtectionState.BLOCKED -> R.string.home_recovering
    ProtectionState.PAUSED -> R.string.home_power_paused
    ProtectionState.STOPPING -> R.string.home_stopping
    else -> R.string.home_power_off
}

@Composable
private fun body(status: ProtectionStatus, consentDenied: Boolean, dnsProvider: String): String? = when (status.state) {
    ProtectionState.OFF -> stringResource(if (consentDenied) R.string.home_denied_body else R.string.home_off_body)
    ProtectionState.OFF_REVOKED -> stringResource(R.string.home_revoked_body)
    ProtectionState.OFF_FAILED -> stringResource(R.string.home_failed_body)
    ProtectionState.RECOVERING -> stringResource(R.string.home_recovering_body)
    ProtectionState.ON -> stringResource(R.string.home_on_body, dnsProvider)
    ProtectionState.STARTING -> stringResource(if (status.blocking) R.string.home_starting_blocked_body else R.string.home_starting_body)
    ProtectionState.BLOCKED -> stringResource(R.string.home_internet_blocked_body)
    ProtectionState.PAUSED -> stringResource(R.string.home_paused_body)
    ProtectionState.STOPPING -> null
}

/** A degraded state while on, as a banner: never a modal. */
@Composable
private fun problem(status: ProtectionStatus, dnsProvider: String): Pair<String, String>? {
    if (status.state != ProtectionState.ON) return null
    val privateDns = status.privateDnsHost
    return when {
        privateDns != null -> stringResource(R.string.home_private_dns_title) to stringResource(R.string.home_private_dns, privateDns)
        status.failuresInARow >= 3 -> stringResource(R.string.home_upstream_title, dnsProvider) to stringResource(R.string.home_upstream_down, dnsProvider)
        else -> null
    }
}
