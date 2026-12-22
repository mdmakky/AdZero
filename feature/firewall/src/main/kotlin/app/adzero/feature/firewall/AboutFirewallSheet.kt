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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.adzero.design.Space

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
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.l).padding(bottom = Space.l)) {
            Text(
                stringResource(R.string.firewall_about),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            limits.forEach {
                Text(
                    stringResource(it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Space.m),
                )
            }
        }
    }
}
