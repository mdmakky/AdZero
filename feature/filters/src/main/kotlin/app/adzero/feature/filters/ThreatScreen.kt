package app.adzero.feature.filters

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.adzero.data.Blocklist
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.Category
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

object ThreatTags {
    const val LIST = "threat_list"
    const val ADD = "threat_add"
    const val NONE = "threat_none"
}

/** Days after which a threat list counts as out of date (health and this screen agree). */
const val THREAT_STALE_DAYS = 3L

/**
 * M7 threat intelligence: the malware and phishing lists, with where they come from, their licence, version and
 * update state, and the presets not yet added. Every list is downloaded from its publisher, none ships in the app.
 */
@Composable
fun ThreatScreen(
    lists: List<Blocklist>,
    presets: List<ListPreset>,
    working: Boolean,
    autoUpdate: Boolean,
    onToggle: (id: Long, enabled: Boolean) -> Unit,
    onUpdate: (id: Long) -> Unit,
    onAdd: (ListPreset) -> Unit,
    onBack: () -> Unit,
    now: Long = System.currentTimeMillis(),
) {
    val threats = lists.filter { it.category == Category.MALWARE }
    val available = presets.filter { p -> p.category == Category.MALWARE && threats.none { it.url == p.url } }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(stringResource(R.string.threats_title), onBack)
            Note(stringResource(R.string.threats_body))
            Note(stringResource(if (autoUpdate) R.string.threats_auto_on else R.string.threats_auto_off))
        }
        if (threats.isEmpty()) item { Note(stringResource(R.string.threats_none), Modifier.testTag(ThreatTags.NONE)) }
        items(threats, key = { it.id }) { l -> ThreatRow(l, presets.find { it.url == l.url }, working, now, { onToggle(l.id, it) }) { onUpdate(l.id) } }
        if (available.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.threats_available)) }
            items(available, key = { it.url }) { p ->
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Space.l, vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.bodyLarge)
                        Small("${p.licence} · ${p.source}")
                    }
                    TextButton({ onAdd(p) }, Modifier.testTag(ThreatTags.ADD), enabled = !working) { Text(stringResource(R.string.threats_add)) }
                }
            }
            item { Note(stringResource(R.string.threats_memory)) }
        }
        item { Note(stringResource(R.string.threats_not_proof), Modifier.padding(vertical = Space.m)) }
    }
}

@Composable
private fun ThreatRow(l: Blocklist, preset: ListPreset?, working: Boolean, now: Long, onToggle: (Boolean) -> Unit, onUpdate: () -> Unit) {
    val date = { t: Long -> DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(t)) }
    val stale = l.enabled && l.updatedAt > 0 && now - l.updatedAt > TimeUnit.DAYS.toMillis(THREAT_STALE_DAYS)
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s).testTag(ThreatTags.LIST)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(l.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(l.enabled, onToggle)
        }
        Small(preset?.let { "${it.licence} · ${it.source}" } ?: (l.url ?: stringResource(R.string.threats_own_file)))
        Small(stringResource(R.string.threats_version, version(l)))
        Small(
            if (l.updatedAt > 0) stringResource(R.string.threats_updated, java.text.NumberFormat.getIntegerInstance().format(l.domains), date(l.updatedAt))
            else stringResource(R.string.threats_never),
        )
        if (l.checkedAt > 0) Small(stringResource(R.string.threats_checked, date(l.checkedAt)))
        l.lastError?.let { Text(stringResource(R.string.threats_error, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (stale) Text(stringResource(R.string.threats_stale, THREAT_STALE_DAYS), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        if (l.url != null) TextButton(onUpdate, enabled = !working) { Text(stringResource(R.string.threats_update)) }
    }
}

/** The publisher's validator, else the first 12 hex digits of the installed file's SHA-256. */
internal fun version(l: Blocklist): String = l.etag?.trim('"')?.removePrefix("W/")?.trim('"')
    ?: l.lastModified
    ?: l.sha256?.take(12)
    ?: "—"

@Composable
private fun Small(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(horizontal = Space.l, vertical = Space.xs),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
