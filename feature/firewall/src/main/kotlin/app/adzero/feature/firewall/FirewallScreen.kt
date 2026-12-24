package app.adzero.feature.firewall

import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.clip
import app.adzero.design.AzLoading
import app.adzero.design.AdZero
import app.adzero.design.AzBadge
import app.adzero.design.AzDialog
import app.adzero.design.AzPillButton
import app.adzero.design.Radius
import app.adzero.design.Tone
import app.adzero.design.azFilterChipColors
import app.adzero.design.azGroupItem
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.data.AppGroup
import app.adzero.data.AppRule
import app.adzero.data.ProfileSummary
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.firewall.FirewallSupport
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ProtectionStatus
import app.adzero.design.R as DesignR

/**
 * The app list. Everything comes from the repository or the running service; nothing here is sample data.
 *
 * @param groups null until the package catalogue has loaded, so the list never flashes empty.
 * @param profiles shown as the profile chip; empty hides it (before M3 wiring, or while loading).
 * @param editing set when the list edits one profile's app rules (from the profile editor): the header names
 *   it instead of showing the chip, and [groups] and [unruled] must be that profile's.
 */
@Composable
fun FirewallScreen(
    groups: List<AppGroup>?,
    orphans: List<AppRule>,
    unruled: Int,
    lastActive: Map<Int, Long>,
    firewallEnabled: Boolean,
    status: ProtectionStatus,
    icon: IconLoader,
    onOpenApp: (uid: Int) -> Unit,
    onSetRule: (uid: Int, mask: Int) -> Unit,
    onRemoveOrphan: (packageName: String) -> Unit,
    onFirewallEnabledChange: (Boolean) -> Unit,
    onOpenDefaults: () -> Unit,
    onBack: () -> Unit,
    profiles: List<ProfileSummary> = emptyList(),
    editing: ProfileSummary? = null,
    onSwitchProfile: (id: Long) -> Unit = {},
    onOpenProfiles: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(AppFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(AppSort.NAME) }
    var about by rememberSaveable { mutableStateOf(false) }
    val rows = remember(groups, unruled, lastActive, query, filter, sort) {
        groups?.let { visible(it, unruled, lastActive, query, filter, sort, System.currentTimeMillis()) }
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                ScreenHeader(stringResource(R.string.firewall_title), onBack) {
                    IconButton(onOpenDefaults) {
                        Icon(painterResource(DesignR.drawable.ic_settings), stringResource(R.string.firewall_defaults))
                    }
                }
                Row(
                    Modifier.padding(start = Space.l, end = Space.l, bottom = Space.s),
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AzBadge(stringResource(R.string.firewall_experimental), tone = Tone.Warn)
                    AzPillButton(stringResource(R.string.firewall_about), { about = true })
                }
                if (editing != null) {
                    Body(stringResource(R.string.profile_editing, editing.name), Modifier.padding(bottom = Space.s))
                } else {
                    ProfileChip(profiles, onSwitchProfile, onOpenProfiles, snackbar, Modifier.padding(horizontal = Space.l))
                }
                StatusBanner(firewallEnabled, status, onFirewallEnabledChange)
            }
            item { SearchField(query) { query = it } }
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.l),
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    AppFilter.entries.forEach {
                        FilterChip(selected = filter == it, onClick = { filter = it }, label = { Text(stringResource(it.label)) }, colors = azFilterChipColors())
                    }
                }
                SortButton(sort) { sort = it }
            }
            when {
                rows == null -> item {
                    AzLoading()
                }
                rows.isEmpty() -> item { EmptyState(query, filter) { query = "" } }
                else -> itemsIndexed(rows, key = { _, it -> it.uid }) { i, group ->
                    AppRow(group, unruled, icon, { onOpenApp(group.uid) }, { onSetRule(group.uid, it) }, Modifier.animateItem().azGroupItem(i, rows.size, 72.dp))
                }
            }
            // Orphans are rules, not apps: only shown in the unfiltered and blocked views.
            if (groups != null && query.isBlank() && filter in setOf(AppFilter.ALL, AppFilter.BLOCKED) && orphans.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.firewall_not_installed)) }
                itemsIndexed(orphans, key = { _, it -> "orphan-${it.packageName}" }) { i, rule ->
                    OrphanRow(rule, Modifier.azGroupItem(i, orphans.size)) { onRemoveOrphan(rule.packageName) }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    if (about) AboutFirewallSheet { about = false }
}

/**
 * Only states the app can confirm: the saved setting and the service's protection state.
 * ponytail: live counts from ProtectionStatus.firewall (P8) belong here once the engine reports them.
 */
@Composable
private fun StatusBanner(firewallEnabled: Boolean, status: ProtectionStatus, onFirewallEnabledChange: (Boolean) -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val supported = FirewallSupport.available
    val text = when {
        !supported -> R.string.firewall_unsupported
        !firewallEnabled -> R.string.firewall_off
        status.state == ProtectionState.PAUSED -> R.string.firewall_paused
        status.state == ProtectionState.BLOCKED -> R.string.firewall_blocked_now
        status.state != ProtectionState.ON -> R.string.firewall_not_running
        else -> return
    }
    Column(
        Modifier.padding(horizontal = Space.m, vertical = Space.s)
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.l))
            .background(if (supported) MaterialTheme.colorScheme.surfaceContainerLow else AdZero.colors.warnSoft)
            .padding(Space.m)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!firewallEnabled && supported) {
            AzPillButton(
                stringResource(R.string.firewall_turn_on),
                { if (status.running) confirm = true else onFirewallEnabledChange(true) },
                Modifier.padding(top = Space.s),
            )
        }
    }
    if (confirm) ModeChangeDialog(onConfirm = { confirm = false; onFirewallEnabledChange(true) }, onDismiss = { confirm = false })
}

/** A tunnel is up, so changing firewall mode rebuilds it. */
internal val ProtectionStatus.running
    get() = state == ProtectionState.ON || state == ProtectionState.RECOVERING || state == ProtectionState.STARTING

/** Shown before any firewall on/off change while protection runs: the tunnel restarts and open connections reset. */
@Composable
internal fun ModeChangeDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AzDialog(
        title = stringResource(R.string.firewall_mode_title),
        confirmLabel = stringResource(R.string.firewall_mode_confirm),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        text = stringResource(R.string.firewall_mode_body),
        icon = painterResource(DesignR.drawable.ic_swap),
        tone = Tone.Warn,
        dismissLabel = stringResource(R.string.firewall_cancel),
    )
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(stringResource(R.string.firewall_search)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        singleLine = true,
        shape = RoundedCornerShape(Radius.l),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedBorderColor = Color.Transparent,
            focusedBorderColor = AdZero.colors.accentText,
            cursorColor = AdZero.colors.accentText,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.m, vertical = Space.s),
    )
}

@Composable
private fun SortButton(sort: AppSort, onSort: (AppSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = Space.m)) {
        TextButton({ open = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
            Text(stringResource(R.string.firewall_sort, stringResource(sort.label)))
        }
        DropdownMenu(open, { open = false }) {
            AppSort.entries.forEach {
                DropdownMenuItem(text = { Text(stringResource(it.label)) }, onClick = { open = false; onSort(it) })
            }
        }
    }
}

@Composable
private fun EmptyState(query: String, filter: AppFilter, onClear: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(Space.l), horizontalAlignment = Alignment.CenterHorizontally) {
        val text = when {
            query.isNotBlank() -> stringResource(R.string.firewall_empty_search, query.trim())
            filter == AppFilter.BLOCKED -> stringResource(R.string.firewall_empty_blocked)
            filter == AppFilter.ACTIVE -> stringResource(R.string.firewall_empty_active)
            else -> stringResource(R.string.firewall_empty_all)
        }
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (query.isNotBlank()) TextButton(onClear) { Text(stringResource(R.string.firewall_clear_search)) }
    }
}

@Composable
private fun OrphanRow(rule: AppRule, modifier: Modifier, onRemove: () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = Space.m, end = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(rule.packageName, style = MaterialTheme.typography.bodyLarge)
            Text(
                summary(rule.mask).map { stringResource(it) }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onRemove) {
            Icon(painterResource(DesignR.drawable.ic_trash), stringResource(R.string.firewall_remove_rule, rule.packageName), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val AppFilter.label
    get() = when (this) {
        AppFilter.ALL -> R.string.firewall_filter_all
        AppFilter.BLOCKED -> R.string.firewall_filter_blocked
        AppFilter.ACTIVE -> R.string.firewall_filter_active
        AppFilter.SYSTEM -> R.string.firewall_filter_system
    }

private val AppSort.label
    get() = when (this) {
        AppSort.NAME -> R.string.firewall_sort_name
        AppSort.ACTIVE -> R.string.firewall_sort_active
        AppSort.BLOCKED -> R.string.firewall_sort_blocked
    }
