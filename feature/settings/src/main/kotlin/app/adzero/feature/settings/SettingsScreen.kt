package app.adzero.feature.settings

import androidx.annotation.StringRes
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.adzero.data.Backup
import app.adzero.data.EventLog
import app.adzero.data.Settings
import app.adzero.data.ThemeMode
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.DnsProtocol
import app.adzero.engine.DnsProvider
import androidx.compose.foundation.clickable

@Composable
fun SettingsScreen(
    settings: Settings,
    onDnsProviderChange: (DnsProvider) -> Unit,
    onLogActivityChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    versionName: String,
    onBack: () -> Unit,
    // M5 (LB): defaults keep the app building until the routes wire them (I5).
    backupPrompt: BackupPrompt? = null,
    onExport: (CharArray?) -> Unit = {},
    onRestore: () -> Unit = {},
    onConfirmRestore: (Backup) -> Unit = {},
    onDismissBackup: () -> Unit = {},
    onOpenEncryptedDns: () -> Unit = {},
    onUnlock: (ByteArray, CharArray) -> Unit = { _, _ -> },
    /** M8: asks Android to add a tile (Android 13 and later; firewall = true for the firewall tile). Null: explain instead. */
    onAddTile: ((firewall: Boolean) -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        ScreenHeader(stringResource(R.string.settings_title), onBack)

        SectionTitle(stringResource(R.string.settings_dns))
        Body(stringResource(R.string.settings_dns_body))
        val preset: DnsProvider? = settings.primary.takeIf { it.protocol == DnsProtocol.DOH }?.preset
        Choices(DnsProvider.entries, preset, { it?.label.orEmpty() }) { it?.let(onDnsProviderChange) }
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpenEncryptedDns).heightIn(min = 56.dp).padding(horizontal = Space.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_dns_advanced), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.settings_dns_current, settings.primary.protocol.label, settings.primary.label) +
                        (settings.fallback?.let { " · " + stringResource(R.string.settings_dns_with_fallback, it.label) } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SectionTitle(stringResource(R.string.settings_privacy))
        Row(
            Modifier.fillMaxWidth()
                .toggleable(settings.logActivity, role = Role.Switch, onValueChange = onLogActivityChange)
                .heightIn(min = 56.dp)
                .padding(horizontal = Space.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.settings_log),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Switch(settings.logActivity, onCheckedChange = null)
        }
        Body(stringResource(R.string.settings_log_body, EventLog.MAX_ROWS, EventLog.MAX_AGE_DAYS))

        SectionTitle(stringResource(R.string.settings_appearance))
        Choices(ThemeMode.entries, settings.themeMode, { stringResource(it.label) }, onThemeModeChange)

        SectionTitle(stringResource(R.string.settings_tiles))
        Body(stringResource(if (onAddTile != null) R.string.settings_tiles_body else R.string.settings_tiles_manual))
        if (onAddTile != null) {
            Link(stringResource(R.string.settings_tiles_protection)) { onAddTile(false) }
            Link(stringResource(R.string.settings_tiles_firewall)) { onAddTile(true) }
        }

        SectionTitle(stringResource(R.string.settings_backup))
        Body(stringResource(R.string.settings_backup_body))
        BackupSection(backupPrompt, onExport, onRestore, onConfirmRestore, onDismissBackup, onUnlock)

        SectionTitle(stringResource(R.string.settings_about))
        Body(stringResource(R.string.settings_version, versionName))
        Spacer(Modifier.height(Space.l))
    }
}

@Composable
private fun <T> Choices(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.selectableGroup()) {
        options.forEach { option ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(option == selected, role = Role.RadioButton) { onSelect(option) }
                    .heightIn(min = 56.dp)
                    .padding(horizontal = Space.l),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option == selected, onClick = null)
                Spacer(Modifier.width(Space.m))
                Text(label(option), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

private val ThemeMode.label: Int
    @StringRes get() = when (this) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
    }

@Composable
private fun Link(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
            .padding(horizontal = Space.l, vertical = Space.m),
    )
}

@Composable
private fun Body(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Space.l),
    )
}
