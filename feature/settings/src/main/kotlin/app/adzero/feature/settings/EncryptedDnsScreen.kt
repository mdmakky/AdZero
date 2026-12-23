package app.adzero.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.DnsProtocol
import app.adzero.engine.Resolver
import app.adzero.engine.ResolverHealth
import app.adzero.engine.ResolverStatus

/** The custom-resolver check: idle, running, or the plain failure message. */
sealed interface ResolverCheckState {
    data object Idle : ResolverCheckState
    data object Checking : ResolverCheckState
    data class Failed(val message: String) : ResolverCheckState
}

object EncryptedDnsTags {
    const val ADDRESS = "dns_address"
    const val IPS = "dns_ips"
    const val USE_MAIN = "dns_use_main"
    const val USE_FALLBACK = "dns_use_fallback"
    const val ERROR = "dns_error"
}

/**
 * Primary and fallback resolver, their live health, and a custom DoH or DoT endpoint.
 *
 * @param status null while protection is off.
 * @param onCheck checks [protocol] [address] (with optional pinned [ips]) and saves it as main or fallback on success.
 */
@Composable
fun EncryptedDnsScreen(
    primary: Resolver,
    fallback: Resolver?,
    status: ResolverStatus?,
    check: ResolverCheckState,
    onChoose: (primary: Resolver, fallback: Resolver?) -> Unit,
    onCheck: (protocol: DnsProtocol, address: String, ips: String, asFallback: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        ScreenHeader(stringResource(R.string.dns_title), onBack)

        SectionTitle(stringResource(R.string.dns_status))
        if (status == null) {
            Note(stringResource(R.string.dns_status_off))
        } else {
            HealthRow(stringResource(R.string.dns_primary), status.primary, inUse = !status.usingFallback)
            status.fallback?.let { HealthRow(stringResource(R.string.dns_fallback), it, inUse = status.usingFallback) }
        }
        Note(stringResource(R.string.dns_strict))

        SectionTitle(stringResource(R.string.dns_primary))
        val mains = (Resolver.PRESETS + listOfNotNull(primary.takeIf { it.preset == null })).distinct()
        Column(Modifier.selectableGroup()) {
            for (r in mains) Choice(r, r == primary) { onChoose(r, fallback?.takeIf { it != r }) }
        }

        SectionTitle(stringResource(R.string.dns_fallback))
        Note(stringResource(R.string.dns_fallback_body))
        val fallbacks = listOf<Resolver?>(null) + (Resolver.PRESETS + listOfNotNull(fallback?.takeIf { it.preset == null })).distinct().filter { it != primary }
        Column(Modifier.selectableGroup()) {
            for (r in fallbacks) Choice(r, r == fallback) { onChoose(primary, r) }
        }

        SectionTitle(stringResource(R.string.dns_custom))
        CustomForm(check, onCheck)
        Spacer(Modifier.padding(Space.l))
    }
}

@Composable
private fun HealthRow(role: String, h: ResolverHealth, inUse: Boolean) {
    val state = when (h.ok) {
        null -> stringResource(R.string.dns_health_unused)
        true -> stringResource(R.string.dns_health_ok)
        false -> stringResource(R.string.dns_health_failing, h.error ?: "")
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = Space.l, vertical = Space.xs).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("$role · ${h.label}", style = MaterialTheme.typography.bodyLarge)
            Text(state, style = MaterialTheme.typography.bodySmall, color = if (h.ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (inUse) Text(stringResource(R.string.dns_in_use), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun Choice(r: Resolver?, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 56.dp).padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Spacer(Modifier.width(Space.m))
        Column {
            Text(r?.label ?: stringResource(R.string.dns_no_fallback), style = MaterialTheme.typography.bodyLarge)
            r?.let {
                Text(
                    it.protocol.label + " · " + (it.url ?: "${it.host}:${it.port}"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CustomForm(check: ResolverCheckState, onCheck: (DnsProtocol, String, String, Boolean) -> Unit) {
    var protocol by rememberSaveable { mutableStateOf(DnsProtocol.DOH) }
    var address by rememberSaveable { mutableStateOf("") }
    var ips by rememberSaveable { mutableStateOf("") }
    val busy = check == ResolverCheckState.Checking
    Row(Modifier.padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        for (p in DnsProtocol.entries) FilterChip(p == protocol, { protocol = p }, { Text(p.label) })
    }
    OutlinedTextField(
        address, { address = it },
        Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs).testTag(EncryptedDnsTags.ADDRESS),
        label = { Text(stringResource(if (protocol == DnsProtocol.DOH) R.string.dns_custom_doh else R.string.dns_custom_dot)) },
        singleLine = true,
    )
    OutlinedTextField(
        ips, { ips = it },
        Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs).testTag(EncryptedDnsTags.IPS),
        label = { Text(stringResource(R.string.dns_custom_ips)) },
        singleLine = true,
    )
    Note(stringResource(R.string.dns_custom_body))
    Row(Modifier.padding(horizontal = Space.l, vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
        Button({ onCheck(protocol, address, ips, false) }, Modifier.testTag(EncryptedDnsTags.USE_MAIN), enabled = !busy && address.isNotBlank()) {
            Text(stringResource(R.string.dns_use_main))
        }
        OutlinedButton({ onCheck(protocol, address, ips, true) }, Modifier.testTag(EncryptedDnsTags.USE_FALLBACK), enabled = !busy && address.isNotBlank()) {
            Text(stringResource(R.string.dns_use_fallback))
        }
        if (busy) CircularProgressIndicator(Modifier.padding(start = Space.s))
    }
    if (check is ResolverCheckState.Failed) {
        Text(
            check.message,
            Modifier.padding(horizontal = Space.l).testTag(EncryptedDnsTags.ERROR),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun Note(text: String) = Text(
    text,
    Modifier.padding(horizontal = Space.l, vertical = Space.xs),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
