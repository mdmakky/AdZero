package app.adzero.feature.filters

import app.adzero.design.R as DesignR
import app.adzero.design.AzDialog
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.adzero.data.Blocklist
import app.adzero.data.Download
import app.adzero.design.AzPillButton
import app.adzero.design.AzRow
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.engine.Category
import java.util.concurrent.TimeUnit

object ThreatTags {
    const val LIST = "threat_list"
    const val ADD = "threat_add"
}

/** Days after which a threat list counts as out of date (health and this screen agree). */
const val THREAT_STALE_DAYS = 3L

/**
 * M7 threat intelligence: the malware and phishing lists and the presets not yet added. Every list is downloaded
 * from its publisher, none ships in the app. Rows say only what matters now; source, licence, version and the last
 * check are in the details sheet a row opens.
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
    onRemove: (id: Long) -> Unit = {},
    progress: Download? = null,
) {
    val threats = lists.filter { it.category == Category.MALWARE }
    val available = presets.filter { p -> p.category == Category.MALWARE && threats.none { it.url == p.url } }
    var details by rememberSaveable { mutableStateOf<Long?>(null) }
    var about by rememberSaveable { mutableStateOf(false) }
    val recommended = presets.firstOrNull { it.category == Category.MALWARE } // the lightest, listed first
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(stringResource(R.string.threats_title), onBack) {
                IconButton({ about = true }) { Icon(painterResource(DesignR.drawable.ic_info), stringResource(R.string.threats_about)) }
            }
            Note(stringResource(R.string.threats_body))
            // Only the problem case: threat lists change daily, so say so when updates are off.
            if (!autoUpdate) Note(stringResource(R.string.threats_auto_off))
            if (working) DownloadProgress(progress)
        }
        if (threats.isNotEmpty()) item { SectionTitle(stringResource(R.string.threats_installed)) }
        itemsIndexed(threats, key = { _, l -> l.id }) { i, l ->
            val stale = l.enabled && l.updatedAt > 0 && now - l.updatedAt > TimeUnit.DAYS.toMillis(THREAT_STALE_DAYS)
            BlocklistRow(l, working, null, Modifier.azGroupItem(i, threats.size).testTag(ThreatTags.LIST), { onToggle(l.id, it) }, { details = l.id }, stale)
        }
        if (available.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.threats_available)) }
            itemsIndexed(available, key = { _, p -> p.url }) { i, p ->
                // Size first: it stands in for the old "bigger lists take more memory" note. Source and licence stay visible before adding.
                val size = if (p.size.isNotEmpty()) stringResource(R.string.filters_preset_size, p.size) + " · " else ""
                AzRow(
                    p.name,
                    Modifier.azGroupItem(i, available.size),
                    detail = size + "${p.source.removePrefix("https://").removePrefix("github.com/").substringBefore("/")} · ${p.licence.substringBefore(",")}",
                    value = if (p == recommended) stringResource(R.string.threats_recommended) else null,
                    trailing = { AzPillButton(stringResource(R.string.threats_add), { onAdd(p) }, Modifier.testTag(ThreatTags.ADD), enabled = !working) },
                )
            }
        }
        item { Spacer(Modifier.height(Space.l)) }
    }
    if (about) {
        AzDialog(
            title = stringResource(R.string.threats_about),
            confirmLabel = stringResource(R.string.filters_ok),
            onConfirm = { about = false },
            onDismiss = { about = false },
            text = listOf(R.string.threats_source, R.string.threats_memory, R.string.threats_not_proof).map { stringResource(it) }.joinToString("\n\n"),
            icon = painterResource(DesignR.drawable.ic_info),
        )
    }
    details?.let { id -> threats.find { it.id == id } }?.let { l ->
        ListSheet(
            l,
            working,
            onUpdate = { details = null; onUpdate(l.id) }, // close, so the progress shows
            onRemove = { details = null; onRemove(l.id) },
            onDismiss = { details = null },
            licence = presets.find { it.url == l.url }?.licence,
        )
    }
}

/** The publisher's validator, else the first 12 hex digits of the installed file's SHA-256. */
internal fun version(l: Blocklist): String = l.etag?.trim('"')?.removePrefix("W/")?.trim('"')
    ?: l.lastModified
    ?: l.sha256?.take(12)
    ?: "—"

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(horizontal = Space.l, vertical = Space.xs),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
