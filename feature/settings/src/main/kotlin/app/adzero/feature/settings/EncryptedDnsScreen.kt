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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.design.AdZero
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzGroup
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzRadioRow
import app.adzero.design.AzRow
import app.adzero.design.Radius
import app.adzero.design.ScreenHeader
import app.adzero.design.azFilterChipColors
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.DnsProtocol
import app.adzero.engine.Resolver
import app.adzero.engine.ResolverHealth
import app.adzero.engine.ResolverStatus
import app.adzero.design.R as DesignR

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

        if (status == null) {
            SectionTitle(stringResource(R.string.dns_status))
            Note(stringResource(R.string.dns_status_off))
        } else {
            AzGroup(label = stringResource(R.string.dns_status)) {
                row { HealthRow(stringResource(R.string.dns_primary), status.primary, inUse = !status.usingFallback) }
                status.fallback?.let { row { HealthRow(stringResource(R.string.dns_fallback), it, inUse = status.usingFallback) } }
            }
        }
        Note(stringResource(R.string.dns_strict))

        val mains = (Resolver.PRESETS + listOfNotNull(primary.takeIf { it.preset == null })).distinct()
        AzGroup(Modifier.selectableGroup(), label = stringResource(R.string.dns_primary)) {
            for (r in mains) row { Choice(r, r == primary) { onChoose(r, fallback?.takeIf { it != r }) } }
        }

        val fallbacks = listOf<Resolver?>(null) + (Resolver.PRESETS + listOfNotNull(fallback?.takeIf { it.preset == null })).distinct().filter { it != primary }
        AzGroup(Modifier.selectableGroup(), label = stringResource(R.string.dns_fallback), note = stringResource(R.string.dns_fallback_body)) {
            for (r in fallbacks) row { Choice(r, r == fallback) { onChoose(primary, r) } }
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
    val tint = when (h.ok) {
        true -> AdZero.colors.ok
        false -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.outline
    }
    AzRow(
        "$role · ${h.label}",
        Modifier.semantics(mergeDescendants = true) {},
        detail = state,
        detailColor = if (h.ok == false) MaterialTheme.colorScheme.error else Color.Unspecified,
        lead = { AzLeadIcon(painterResource(DesignR.drawable.ic_lock), tint) },
        trailing = if (inUse) {
            { Text(stringResource(R.string.dns_in_use), style = MaterialTheme.typography.labelLarge, color = AdZero.colors.accentText) }
        } else {
            null
        },
    )
}

@Composable
private fun Choice(r: Resolver?, selected: Boolean, onSelect: () -> Unit) = AzRadioRow(
    r?.label ?: stringResource(R.string.dns_no_fallback),
    selected,
    onSelect,
    detail = r?.let { it.protocol.label + " · " + (it.url ?: "${it.host}:${it.port}") },
)

@Composable
private fun CustomForm(check: ResolverCheckState, onCheck: (DnsProtocol, String, String, Boolean) -> Unit) {
    var protocol by rememberSaveable { mutableStateOf(DnsProtocol.DOH) }
    var address by rememberSaveable { mutableStateOf("") }
    var ips by rememberSaveable { mutableStateOf("") }
    val busy = check == ResolverCheckState.Checking
    Row(Modifier.padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        for (p in DnsProtocol.entries) FilterChip(p == protocol, { protocol = p }, { Text(p.label) }, colors = azFilterChipColors())
    }
    OutlinedTextField(
        address, { address = it },
        Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs).testTag(EncryptedDnsTags.ADDRESS),
        label = { Text(stringResource(if (protocol == DnsProtocol.DOH) R.string.dns_custom_doh else R.string.dns_custom_dot)) },
        singleLine = true,
        shape = RoundedCornerShape(Radius.m),
    )
    OutlinedTextField(
        ips, { ips = it },
        Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs).testTag(EncryptedDnsTags.IPS),
        label = { Text(stringResource(R.string.dns_custom_ips)) },
        singleLine = true,
        shape = RoundedCornerShape(Radius.m),
    )
    Note(stringResource(R.string.dns_custom_body))
    Row(Modifier.padding(horizontal = Space.l, vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
        AzButton(stringResource(R.string.dns_use_main), { onCheck(protocol, address, ips, false) }, Modifier.testTag(EncryptedDnsTags.USE_MAIN), enabled = !busy && address.isNotBlank())
        AzButton(
            stringResource(R.string.dns_use_fallback), { onCheck(protocol, address, ips, true) }, Modifier.testTag(EncryptedDnsTags.USE_FALLBACK),
            kind = AzButtonKind.Tonal, enabled = !busy && address.isNotBlank(),
        )
        if (busy) CircularProgressIndicator(Modifier.padding(start = Space.s), color = AdZero.colors.accentText)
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
