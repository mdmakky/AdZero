package app.adzero.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import app.adzero.design.AdZero
import app.adzero.design.AzGroup
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzPowerRow
import app.adzero.design.AzRow
import app.adzero.design.AzTips
import app.adzero.design.ScreenHeader
import app.adzero.design.Space
import app.adzero.design.R as DesignR

const val KILL_SWITCH_TAG = "kill_switch"

/**
 * The kill switch, which works while AdZero runs, and Android's own setting, which also works when it does not. The
 * screen keeps the two apart: the first never stands in for the second.
 *
 * @param on whether protection is on.
 * @param blocked whether the internet is blocked right now because protection broke.
 * @param lockdown Android's "Block connections without VPN"; null when it cannot be read, which is without a tunnel.
 * @param fullTunnel false on a 32-bit-only phone, where that setting would cut every app off.
 */
@Composable
fun KillSwitchScreen(
    enabled: Boolean,
    on: Boolean,
    blocked: Boolean,
    lockdown: Boolean?,
    bankingEnabled: Boolean,
    fullTunnel: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onOpenVpnSettings: () -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(bottom = Space.l)) {
        ScreenHeader(stringResource(R.string.kill_title), onBack) {
            AzTips(listOf(R.string.kill_tip_limit, R.string.kill_tip_off, R.string.kill_tip_system).map { stringResource(it) })
        }
        Text(
            stringResource(R.string.kill_lede),
            Modifier.padding(start = Space.l, end = Space.l, bottom = Space.m),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AzPowerRow(
            stringResource(R.string.kill_title),
            stringResource(
                when {
                    !enabled -> R.string.kill_off
                    blocked -> R.string.kill_blocking
                    on -> R.string.kill_ready
                    else -> R.string.kill_protection_off
                },
            ),
            enabled,
            onEnabledChange,
            Modifier.testTag(KILL_SWITCH_TAG),
        )
        AzGroup(Modifier.padding(top = Space.m), label = stringResource(R.string.kill_android)) {
            row {
                AzRow(
                    stringResource(R.string.kill_lockdown),
                    detail = stringResource(
                        when {
                            !fullTunnel -> R.string.kill_lockdown_unsupported
                            bankingEnabled -> R.string.kill_lockdown_banking
                            else -> R.string.kill_lockdown_detail
                        },
                    ),
                    lead = { AzLeadIcon(painterResource(DesignR.drawable.ic_lock), tint = AdZero.colors.accentText) },
                    value = stringResource(
                        when (lockdown) {
                            true -> R.string.kill_on
                            false -> R.string.kill_off
                            null -> R.string.kill_unknown
                        },
                    ),
                    chevron = true,
                    onClick = onOpenVpnSettings, // also on a 32-bit phone: it may have to be turned off there
                )
            }
        }
    }
}
