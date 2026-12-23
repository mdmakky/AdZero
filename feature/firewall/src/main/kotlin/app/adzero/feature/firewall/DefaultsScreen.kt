package app.adzero.feature.firewall

import app.adzero.design.R as DesignR
import app.adzero.design.AzPillButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.adzero.data.Settings
import app.adzero.design.AzGroup
import app.adzero.design.AzRadioRow
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.Mask
import app.adzero.firewall.FirewallSupport
import app.adzero.vpn.ProtectionStatus

/** Global firewall settings, the lockdown guidance and the firewall's limits. Profiles come in M3. */
@Composable
fun FirewallDefaultsScreen(
    settings: Settings,
    unruled: Int,
    status: ProtectionStatus,
    onFirewallEnabledChange: (Boolean) -> Unit,
    onUnruledChange: (mask: Int) -> Unit,
    onBlockUnknownChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVpnSettings: () -> Unit,
    onBack: () -> Unit,
    /** False on a 32-bit-only phone: the native forwarder is not built for it (M5 owner decision). */
    supported: Boolean = FirewallSupport.available,
) {
    var confirm by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var about by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        ScreenHeader(stringResource(R.string.firewall_defaults), onBack)

        AzGroup(label = stringResource(R.string.firewall_section_firewall)) {
            row {
                SwitchRow(
                    stringResource(R.string.firewall_switch),
                    settings.firewallEnabled && supported,
                    enabled = supported,
                    icon = DesignR.drawable.ic_layers,
                ) {
                    val wanted = !settings.firewallEnabled
                    if (status.running) confirm = wanted else onFirewallEnabledChange(wanted)
                }
            }
        }
        Body(stringResource(if (supported) R.string.firewall_switch_body else R.string.firewall_unsupported), Modifier.padding(top = Space.s))
        // Said before the change takes effect, not only in the dialog.
        Body(stringResource(R.string.firewall_mode_body), Modifier.padding(top = Space.s))

        SectionTitle(stringResource(R.string.firewall_section_unruled))
        Choices(unruledChoices, unruled, onUnruledChange)
        Body(stringResource(R.string.firewall_unruled_body))

        SectionTitle(stringResource(R.string.firewall_section_unknown))
        Choices(
            listOf(false to R.string.firewall_unknown_allow, true to R.string.firewall_unknown_block),
            settings.blockUnknownTraffic,
            onBlockUnknownChange,
        )
        // ponytail: ui-plan wants "N this session" here; it waits for FirewallStatus.unknownUid (P8).
        Body(stringResource(R.string.firewall_unknown_body))

        SectionTitle(stringResource(R.string.firewall_section_log))
        Body(stringResource(R.string.firewall_log_body))
        AzPillButton(stringResource(R.string.firewall_open_settings), onOpenSettings, Modifier.padding(start = Space.l, top = Space.s))

        SectionTitle(stringResource(R.string.firewall_section_keep_on))
        Body(stringResource(R.string.firewall_keep_on_body))
        Body(stringResource(R.string.firewall_keep_on_steps), Modifier.padding(top = Space.s))
        // Only the running service can read these, so the line is hidden rather than guessed while it is off.
        if (status.alwaysOn != null && status.lockdown != null) {
            val on = stringResource(R.string.firewall_setting_on)
            val off = stringResource(R.string.firewall_setting_off)
            Body(
                stringResource(R.string.firewall_keep_on_status, if (status.alwaysOn == true) on else off, if (status.lockdown == true) on else off),
                Modifier.padding(top = Space.s),
            )
        }
        AzPillButton(stringResource(R.string.firewall_open_vpn_settings), onOpenVpnSettings, Modifier.padding(start = Space.l, top = Space.s, bottom = Space.s))
        Body(stringResource(R.string.firewall_keep_on_note))

        AzPillButton(stringResource(R.string.firewall_about), { about = true }, Modifier.padding(start = Space.l, top = Space.l))
        Spacer(Modifier.height(Space.l))
    }

    confirm?.let { wanted ->
        ModeChangeDialog(onConfirm = { confirm = null; onFirewallEnabledChange(wanted) }, onDismiss = { confirm = null })
    }
    if (about) AboutFirewallSheet { about = false }
}

/** "Apps without their own rule": shared by these defaults and the profile editor. */
internal val unruledChoices = listOf(
    0 to R.string.firewall_unruled_allowed,
    Mask.MOBILE to R.string.firewall_unruled_mobile,
    Mask.ALL_NETWORKS to R.string.firewall_unruled_all,
)

/** A grouped radio list. */
@Composable
internal fun <T> Choices(options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    AzGroup(Modifier.selectableGroup().padding(bottom = Space.s)) {
        options.forEach { (value, label) -> row { AzRadioRow(stringResource(label), value == selected, { onSelect(value) }) } }
    }
}
