package app.adzero.feature.home

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.adzero.design.Space
import app.adzero.design.ZeroMark
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ProtectionStatus
import java.text.NumberFormat
import app.adzero.design.R as DesignR

/**
 * Everything shown here is reported by the running VPN service.
 *
 * @param profileChip the profile chip (`:feature:firewall` ProfileChip), shown under the protection state. It
 *   gets this screen's snackbar host for the switch notice. Hidden when null.
 * @param onOpenPrivacy shows the "Privacy" row when set.
 * @param onOpenReward shows the "Ads & rewards" row when set.
 * @param onOpenNetwork shows the "Network" row when set.
 */
@Composable
fun HomeScreen(
    status: ProtectionStatus,
    consentDenied: Boolean,
    dnsProvider: String,
    onTurnOn: () -> Unit,
    onTurnOff: () -> Unit,
    onOpenActivity: () -> Unit,
    onOpenFilters: () -> Unit,
    onOpenFirewall: () -> Unit,
    onOpenSettings: () -> Unit,
    profileChip: (@Composable (SnackbarHostState) -> Unit)? = null,
    onOpenPrivacy: (() -> Unit)? = null,
    onOpenReward: (() -> Unit)? = null,
    onOpenNetwork: (() -> Unit)? = null,
    onOpenHealth: (() -> Unit)? = null,
) {
    val on = status.state == ProtectionState.ON
    val snackbar = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = Space.l, end = Space.s, top = Space.s),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.home_title), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onOpenSettings) {
                    Icon(painterResource(DesignR.drawable.ic_settings), stringResource(R.string.home_open_settings))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                // The mark only gets the height left after the state, counts and profile chip (RC1: with the M6 and
                // M7 links, the S20 hid the counts and chip below a scroll inside this box). It shrinks to nothing
                // before they do. ponytail: no scroll here, so a very large font can clip the body text.
                Column(
                    Modifier.fillMaxHeight().padding(horizontal = Space.l).widthIn(max = 400.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.weight(1f, fill = false).clipToBounds(), contentAlignment = Alignment.Center) {
                        ZeroMark(active = on, modifier = Modifier.heightIn(max = 176.dp))
                    }
                    Spacer(Modifier.height(Space.l))
                    Column(
                        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(title(status.state)),
                            style = MaterialTheme.typography.headlineMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { heading() },
                        )
                        body(status, consentDenied, dnsProvider)?.let {
                            Spacer(Modifier.height(Space.s))
                            Text(
                                it,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (on) {
                        Spacer(Modifier.height(Space.l))
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.xl)) {
                            Count(R.string.home_blocked, status.blocked)
                            Count(R.string.home_checked, status.checked)
                        }
                    }
                    profileChip?.let {
                        Spacer(Modifier.height(Space.m))
                        it(snackbar)
                    }
                }
            }
            PowerButton(status.state, onTurnOn, onTurnOff)
            Spacer(Modifier.height(Space.s))
            onOpenHealth?.let { LinkRow(R.string.home_health, it) }
            onOpenPrivacy?.let { LinkRow(R.string.home_privacy, it) }
            onOpenNetwork?.let { LinkRow(R.string.home_network, it) }
            onOpenReward?.let { LinkRow(R.string.home_reward, it) }
            LinkRow(R.string.home_activity, onOpenActivity)
            LinkRow(R.string.home_filters, onOpenFilters)
            LinkRow(R.string.home_firewall, onOpenFirewall)
            Spacer(Modifier.height(Space.s))
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@StringRes
private fun title(state: ProtectionState) = when (state) {
    ProtectionState.OFF, ProtectionState.OFF_REVOKED, ProtectionState.OFF_FAILED -> R.string.home_off
    ProtectionState.STARTING -> R.string.home_starting
    ProtectionState.ON -> R.string.home_on
    ProtectionState.RECOVERING -> R.string.home_recovering
    ProtectionState.STOPPING -> R.string.home_stopping
}

@Composable
private fun body(status: ProtectionStatus, consentDenied: Boolean, dnsProvider: String): String? {
    val privateDns = status.privateDnsHost
    return when (status.state) {
        ProtectionState.OFF -> stringResource(if (consentDenied) R.string.home_denied_body else R.string.home_off_body)
        ProtectionState.OFF_REVOKED -> stringResource(R.string.home_revoked_body)
        ProtectionState.OFF_FAILED -> stringResource(R.string.home_failed_body)
        ProtectionState.RECOVERING -> stringResource(R.string.home_recovering_body)
        ProtectionState.ON -> when {
            privateDns != null -> stringResource(R.string.home_private_dns, privateDns)
            status.failuresInARow >= 3 -> stringResource(R.string.home_upstream_down, dnsProvider)
            else -> stringResource(R.string.home_on_body)
        }
        ProtectionState.STARTING, ProtectionState.STOPPING -> null
    }
}

@Composable
private fun PowerButton(state: ProtectionState, onTurnOn: () -> Unit, onTurnOff: () -> Unit) {
    val running = state == ProtectionState.ON || state == ProtectionState.RECOVERING || state == ProtectionState.STARTING
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = if (running) onTurnOff else onTurnOn,
        enabled = state != ProtectionState.STOPPING,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.l).heightIn(min = 56.dp),
        shape = MaterialTheme.shapes.medium,
        colors = if (running) {
            ButtonDefaults.buttonColors(colors.secondaryContainer, colors.onSecondaryContainer)
        } else {
            ButtonDefaults.buttonColors(colors.primaryContainer, colors.onPrimaryContainer)
        },
    ) {
        Text(stringResource(if (running) R.string.home_turn_off else R.string.home_turn_on))
    }
}

@Composable
private fun Count(@StringRes label: Int, value: Long) {
    Column(
        Modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            NumberFormat.getIntegerInstance().format(value),
            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
        )
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LinkRow(@StringRes label: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = Space.l),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        Icon(painterResource(DesignR.drawable.ic_next), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
