package app.adzero.feature.settings

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.adzero.data.Backup
import app.adzero.data.EventLog
import app.adzero.data.Settings
import app.adzero.data.ThemeMode
import app.adzero.design.AdZero
import app.adzero.design.AzGroup
import app.adzero.design.AzGroupLabel
import app.adzero.design.AzIconTile
import app.adzero.design.AzNote
import app.adzero.design.AzRadioRow
import app.adzero.design.AzRow
import app.adzero.design.AzSwitchRow
import app.adzero.design.MarkState
import app.adzero.design.Motion
import app.adzero.design.Radius
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.ZeroMark
import app.adzero.engine.DnsProtocol
import app.adzero.engine.DnsProvider
import app.adzero.design.R as DesignR

@Composable
fun SettingsScreen(
    settings: Settings,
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
    onUnlock: (ByteArray, CharArray) -> Unit = { _, _ -> },
    /** M8: asks Android to add a tile (Android 13 and later; firewall = true for the firewall tile). Null: explain instead. */
    onAddTile: ((firewall: Boolean) -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        ScreenHeader(stringResource(R.string.settings_title), onBack)

        // Appearance first, as preview tiles (prototype).
        SectionTitle(stringResource(R.string.settings_appearance))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.m).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ThemeMode.entries.forEach { mode ->
                ThemeTile(mode, mode == settings.themeMode, Modifier.weight(1f)) { onThemeModeChange(mode) }
            }
        }

        Heading(R.string.settings_privacy)
        AzGroup(dividerInset = 66.dp, note = stringResource(R.string.settings_log_body, EventLog.MAX_ROWS, EventLog.MAX_AGE_DAYS)) {
            row {
                AzSwitchRow(
                    stringResource(R.string.settings_log),
                    settings.logActivity,
                    onLogActivityChange,
                    lead = { Tile(DesignR.drawable.ic_archive) },
                )
            }
        }

        Heading(R.string.settings_tiles)
        if (onAddTile != null) {
            AzGroup(dividerInset = 66.dp, note = stringResource(R.string.settings_tiles_body)) {
                row { TileRow(R.string.settings_tiles_protection, DesignR.drawable.ic_shield) { onAddTile(false) } }
                row { TileRow(R.string.settings_tiles_firewall, DesignR.drawable.ic_layers) { onAddTile(true) } }
            }
        } else {
            AzNote(stringResource(R.string.settings_tiles_manual))
        }

        BackupSection(backupPrompt, onExport, onRestore, onConfirmRestore, onDismissBackup, onUnlock)

        BrandFooter(versionName)
    }
}

/** DNS provider presets and the custom-server row. Lives on the Blocking tab. */
@Composable
fun DnsSection(settings: Settings, onDnsProviderChange: (DnsProvider) -> Unit, onOpenEncryptedDns: () -> Unit) = Column {
    AzGroupLabel(stringResource(R.string.settings_dns), Modifier.semantics { heading() })
    AzNote(stringResource(R.string.settings_dns_body), Modifier.padding(bottom = Space.s))
    val preset: DnsProvider? = settings.primary.takeIf { it.protocol == DnsProtocol.DOH }?.preset
    AzGroup(Modifier.selectableGroup(), dividerInset = 16.dp) {
        DnsProvider.entries.forEach { p -> row { AzRadioRow(p.label, p == preset, { onDnsProviderChange(p) }) } }
    }
    AzGroup(Modifier.padding(top = Space.sm), dividerInset = 66.dp) {
        row {
            AzRow(
                stringResource(R.string.settings_dns_advanced),
                detail = stringResource(R.string.settings_dns_current, settings.primary.protocol.label, settings.primary.label) +
                    (settings.fallback?.let { " · " + stringResource(R.string.settings_dns_with_fallback, it.label) } ?: ""),
                lead = { Tile(DesignR.drawable.ic_lock) },
                chevron = true,
                onClick = onOpenEncryptedDns,
            )
        }
    }
}

@Composable
private fun Heading(@StringRes text: Int) = SectionTitle(stringResource(text))

@Composable
private fun Tile(icon: Int) = AzIconTile(painterResource(icon), size = 36.dp)

@Composable
private fun TileRow(@StringRes title: Int, icon: Int, onClick: () -> Unit) = AzRow(
    stringResource(title),
    Modifier.semantics { role = Role.Button },
    lead = { Tile(icon) },
    chevron = true,
    onClick = onClick,
)

/** A small picture of the theme above its name, like the prototype's theme tiles. */
@Composable
private fun ThemeTile(mode: ThemeMode, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val c = AdZero.colors
    val edge by animateColorAsState(
        if (selected) c.accentFill else c.hairlineStrong,
        tween(Motion.MEDIUM, easing = Motion.Emphasized),
        label = "themeEdge",
    )
    val dark = Color(0xFF0D0D10)
    val light = Color(0xFFF4F3F7)
    val (bg, bar) = when (mode) {
        ThemeMode.DARK -> Brush.linearGradient(listOf(dark, dark)) to Color(0xFF2A2A30)
        ThemeMode.LIGHT -> Brush.linearGradient(listOf(light, light)) to Color(0xFFD9D7DF)
        ThemeMode.SYSTEM -> Brush.linearGradient(0.5f to dark, 0.5f to light) to Color(0xFF8A8892)
    }
    val shape = RoundedCornerShape(Radius.l)
    Column(
        modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f / 1.05f)
                .clip(shape)
                .background(bg)
                .border(if (selected) 2.dp else 1.dp, edge, shape)
                .padding(horizontal = Space.sm, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.fillMaxWidth(0.7f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(bar))
            Box(Modifier.fillMaxWidth(0.9f).height(7.dp).clip(RoundedCornerShape(4.dp)).background(bar))
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth(0.46f).height(16.dp).clip(RoundedCornerShape(8.dp)).background(c.accentFill))
        }
        Text(
            stringResource(mode.label),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Mark, name and version at the bottom of Settings. */
@Composable
private fun BrandFooter(versionName: String) {
    Column(
        Modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, top = Space.xl, bottom = Space.l),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        ZeroMark(MarkState.On, Modifier.height(36.dp))
        Text(
            stringResource(R.string.settings_brand),
            Modifier.padding(top = Space.s).semantics { heading() },
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        )
        Text(
            stringResource(R.string.settings_version, versionName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val ThemeMode.label: Int
    @StringRes get() = when (this) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
    }
