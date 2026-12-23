package app.adzero.feature.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.adzero.data.InstalledPackage
import app.adzero.data.Settings
import app.adzero.design.AdZero
import app.adzero.design.AzBanner
import app.adzero.design.AzGroup
import app.adzero.design.AzGroupLabel
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzNote
import app.adzero.design.AzPowerRow
import app.adzero.design.AzRow
import app.adzero.design.AzSwitchRow
import app.adzero.design.AzTips
import app.adzero.design.Radius
import app.adzero.design.ScreenHeader
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.design.R as DesignR

object BankingTags {
    const val SWITCH = "banking_switch"
    const val SEARCH = "banking_search"
    const val GRACE = "banking_grace"
    const val PICKER = "banking_picker"
    fun pick(packageName: String) = "banking_pick_$packageName"
}

private val GRACE_CHOICES = listOf(5, 8, 15, 30)

/**
 * Banking Mode: pick apps, and the VPN is taken down while one of them is open.
 *
 * @param apps every installed app; empty while loading.
 * @param usageAccess whether the user granted Usage access. Without it nothing ever pauses.
 * @param pausedFor the app protection is paused for right now, or null.
 */
@Composable
fun BankingScreen(
    settings: Settings,
    apps: List<InstalledPackage>,
    usageAccess: Boolean,
    pausedFor: String?,
    icon: suspend (packageName: String) -> ImageBitmap?,
    onEnabledChange: (Boolean) -> Unit,
    onSelect: (packageName: String, selected: Boolean) -> Unit,
    onGraceChange: (seconds: Int) -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenVpnSettings: () -> Unit,
    onBack: () -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val byName = remember(apps) { apps.associateBy { it.packageName } }
    val selected = remember(settings.bankingPackages, byName) {
        settings.bankingPackages.sortedBy { (byName[it]?.label ?: it).lowercase() }
    }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(bottom = Space.l)) {
        item {
            ScreenHeader(stringResource(R.string.banking_title), onBack) {
                AzTips(
                    listOf(R.string.banking_tip_off, R.string.banking_tip_access, R.string.banking_tip_reopen, R.string.banking_tip_limit)
                        .map { stringResource(it) },
                )
            }
            Text(
                stringResource(R.string.banking_lede),
                Modifier.padding(start = Space.l, end = Space.l, bottom = Space.m),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AzPowerRow(
                stringResource(R.string.banking_title),
                status(settings, usageAccess, pausedFor),
                settings.bankingEnabled,
                onEnabledChange,
                Modifier.testTag(BankingTags.SWITCH),
            )
        }
        if (!usageAccess) {
            item {
                AzBanner(
                    stringResource(R.string.banking_access_title),
                    stringResource(R.string.banking_access_body),
                    Modifier.padding(top = Space.m),
                    icon = painterResource(DesignR.drawable.ic_alert),
                    actionLabel = stringResource(R.string.banking_access_open),
                    onAction = onOpenUsageAccess,
                )
            }
        }
        // Only a running tunnel can read this setting, so without one the last answer may be out of date.
        if (settings.lockdownSeen && settings.bankingEnabled && settings.protectionWanted) {
            item {
                AzBanner(
                    stringResource(R.string.banking_lockdown_title),
                    stringResource(R.string.banking_lockdown_body),
                    Modifier.padding(top = Space.m),
                    icon = painterResource(DesignR.drawable.ic_lock),
                    actionLabel = stringResource(R.string.banking_lockdown_open),
                    onAction = onOpenVpnSettings,
                )
            }
        }
        item { AzGroupLabel(stringResource(R.string.banking_apps)) }
        itemsIndexed(selected, key = { _, it -> it }) { i, pkg ->
            val label = byName[pkg]?.label ?: pkg
            AzRow(
                label,
                Modifier.azGroupItem(i, selected.size + 1, dividerInset = 70.dp),
                detail = if (apps.isNotEmpty() && pkg !in byName) stringResource(R.string.banking_not_installed) else null,
                lead = { AppIcon(pkg, icon) },
                trailing = {
                    IconButton({ onSelect(pkg, false) }) {
                        Icon(painterResource(DesignR.drawable.ic_close), stringResource(R.string.banking_remove, label), Modifier.size(20.dp))
                    }
                },
            )
        }
        item(key = "add") {
            AzRow(
                stringResource(R.string.banking_add),
                Modifier.azGroupItem(selected.size, selected.size + 1),
                lead = { AzLeadIcon(painterResource(DesignR.drawable.ic_plus), tint = AdZero.colors.accentText) },
                onClick = { picking = true },
            )
        }
        item(key = "grace") { Grace(settings.bankingGraceSeconds, onGraceChange) }
    }
    if (picking) Picker(apps, settings.bankingPackages, icon, onSelect) { picking = false }
}

/** One line under the switch: what Banking Mode is doing, or what it still needs. */
@Composable
private fun status(settings: Settings, usageAccess: Boolean, pausedFor: String?): String = when {
    !settings.bankingEnabled -> stringResource(R.string.banking_off)
    pausedFor != null -> stringResource(R.string.banking_paused, pausedFor)
    settings.bankingPackages.isEmpty() -> stringResource(R.string.banking_no_apps)
    !usageAccess -> stringResource(R.string.banking_waiting_access)
    !settings.protectionWanted -> stringResource(R.string.banking_protection_off)
    settings.lockdownSeen -> stringResource(R.string.banking_waiting_lockdown)
    else -> pluralStringResource(R.plurals.banking_ready, settings.bankingPackages.size, settings.bankingPackages.size)
}

@Composable
private fun Grace(seconds: Int, onChange: (Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    AzGroup(Modifier.padding(top = Space.m), note = stringResource(R.string.banking_grace_note)) {
        row {
            Box {
                AzRow(
                    stringResource(R.string.banking_grace),
                    Modifier.testTag(BankingTags.GRACE),
                    value = stringResource(R.string.banking_seconds, seconds),
                    chevron = true,
                    onClick = { open = true },
                )
                DropdownMenu(open, { open = false }) {
                    GRACE_CHOICES.forEach { s ->
                        DropdownMenuItem({ Text(stringResource(R.string.banking_seconds, s)) }, { open = false; onChange(s) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picker(
    apps: List<InstalledPackage>,
    selected: Set<String>,
    icon: suspend (String) -> ImageBitmap?,
    onSelect: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf(false) }
    val shown = remember(apps, query, system) {
        apps.filter { (system || !it.system) && it.label.contains(query.trim(), ignoreCase = true) }.sortedBy { it.label.lowercase() }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Full height, so the list does not jump while the keyboard is up.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.banking_search)) },
            singleLine = true,
            shape = RoundedCornerShape(Radius.l),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedBorderColor = Color.Transparent,
                focusedBorderColor = AdZero.colors.accentText,
                cursorColor = AdZero.colors.accentText,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.m, vertical = Space.s).testTag(BankingTags.SEARCH),
        )
        LazyColumn(Modifier.fillMaxSize().testTag(BankingTags.PICKER), contentPadding = PaddingValues(bottom = Space.l)) {
            item(key = "system") { AzSwitchRow(stringResource(R.string.banking_system_apps), system, { system = it }) }
            if (shown.isEmpty()) item(key = "none") { AzNote(stringResource(if (apps.isEmpty()) R.string.banking_loading else R.string.banking_no_match)) }
            itemsIndexed(shown, key = { _, it -> it.packageName }) { i, app ->
                val on = app.packageName in selected
                AzRow(
                    app.label,
                    Modifier.azGroupItem(i, shown.size, dividerInset = 70.dp)
                        .testTag(BankingTags.pick(app.packageName))
                        .toggleable(on, role = Role.Checkbox) { onSelect(app.packageName, it) },
                    lead = { AppIcon(app.packageName, icon) },
                    trailing = {
                        if (on) Icon(painterResource(DesignR.drawable.ic_check), null, Modifier.size(22.dp), tint = AdZero.colors.accentText)
                    },
                )
            }
        }
    }
}

/** Decorative: the app's name is always next to it. */
@Composable
private fun AppIcon(packageName: String, icon: suspend (String) -> ImageBitmap?) {
    val bitmap by produceState<ImageBitmap?>(null, packageName) { value = icon(packageName) }
    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}
