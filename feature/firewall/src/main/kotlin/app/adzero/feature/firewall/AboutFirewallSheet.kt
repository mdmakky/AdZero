package app.adzero.feature.firewall

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.adzero.design.AzGroup
import app.adzero.design.AzSheetHeader
import app.adzero.design.Space
import app.adzero.design.R as DesignR

/** The firewall's limits, in the words of ui-plan.md "Honest limitation copy". */
internal val limits = listOf(
    R.string.firewall_limit_experimental,
    R.string.firewall_limit_one_vpn,
    R.string.firewall_limit_fail_open,
    R.string.firewall_limit_shared,
    R.string.firewall_limit_icmp,
    R.string.firewall_limit_private_dns,
    R.string.firewall_limit_os,
    R.string.firewall_limit_unknown,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutFirewallSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Space.l)) {
            AzSheetHeader(
                stringResource(R.string.firewall_about),
                Modifier.semantics { heading() },
                icon = painterResource(DesignR.drawable.ic_info),
            )
            AzGroup(dividerInset = Space.m) {
                limits.forEach {
                    row {
                        Text(
                            stringResource(it),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Space.m, vertical = Space.sm),
                        )
                    }
                }
            }
        }
    }
}
