package app.adzero.feature.filters

import app.adzero.design.AzSnackbar
import app.adzero.data.Download
import androidx.compose.ui.platform.LocalResources
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import app.adzero.design.AzSegmented
import app.adzero.design.AzSheetHeader
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.adzero.data.Blocklist
import app.adzero.data.ImportError
import app.adzero.data.Rule
import app.adzero.data.Settings
import app.adzero.design.AdZero
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzGroup
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzPillButton
import app.adzero.design.AzRow
import app.adzero.design.AzSwitch
import app.adzero.design.AzSwitchRow
import app.adzero.design.Radius
import app.adzero.design.ScreenHeader
import app.adzero.design.azFilterChipColors
import app.adzero.design.azGroupItem
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.Category
import app.adzero.engine.RuleNote
import app.adzero.engine.Domains
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import app.adzero.design.R as DesignR
import app.adzero.design.AzDialog
import app.adzero.design.Tone
import androidx.compose.material3.OutlinedTextFieldDefaults

/**
 * A list the user can download (decision D1). Never bundled: the app fetches [url] only when the user adds it,
 * and the row shows [source] and [licence] before that.
 */
data class ListPreset(
    val name: String,
    val url: String,
    val category: Category,
    val source: String,
    val licence: String,
    val size: String = "",
)

/**
 * @param presets downloadable lists; a preset whose URL is already a list is not offered again.
 * @param onAddUrlAs and [onAddFileAs] carry the category picked for the new list.
 * @param settings the automatic update choices shown (M5); [onAutoUpdate], [onUpdateInterval] (hours) and
 *   [onUnmeteredOnly] change them. The caller reschedules the job.
 * @param onAcceptSmaller re-downloads list id and installs it even though it shrank (D4); offered only after a
 *   [ImportError.SHRANK] check, and only after the user confirms.
 */
@Composable
fun FiltersScreen(
    blocklists: List<Blocklist>,
    rules: List<Rule>,
    working: Boolean,
    error: ImportError?,
    onToggleList: (id: Long, enabled: Boolean) -> Unit,
    onUpdateList: (id: Long) -> Unit,
    onRemoveList: (id: Long) -> Unit,
    onAddUrlAs: (url: String, category: Category) -> Unit,
    onAddFileAs: (category: Category) -> Unit,
    onSetRule: (domain: String, allow: Boolean) -> Unit,
    onDeleteRule: (domain: String) -> Unit,
    onBack: () -> Unit,
    onBrowse: () -> Unit = {},
    settings: Settings = Settings(),
    onAutoUpdate: (Boolean) -> Unit = {},
    onUpdateInterval: (hours: Long) -> Unit = {},
    onUnmeteredOnly: (Boolean) -> Unit = {},
    onAcceptSmaller: (id: Long) -> Unit = {},
    ruleNotes: Map<String, RuleNote> = emptyMap(),
    overlap: Map<Long, Int>? = null,
    onCheckOverlap: (() -> Unit)? = null,
    onUpdateAll: (ids: List<Long>) -> Unit = { ids -> ids.forEach(onUpdateList) },
    progress: Download? = null,
) {
    var askUrl by rememberSaveable { mutableStateOf(false) }
    var acceptSmaller by rememberSaveable { mutableStateOf<Long?>(null) }
    var category by rememberSaveable { mutableStateOf(Category.GENERAL) }
    var segment by rememberSaveable { mutableIntStateOf(0) }
    var about by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var askFile by rememberSaveable { mutableStateOf(false) }

    // A failed add or update is news, not a state: a snackbar, while the row keeps the short status.
    val snackbar = remember { SnackbarHostState() }
    val res = LocalResources.current
    LaunchedEffect(error) { error?.let { snackbar.showSnackbar(res.getString(it.message)) } }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(stringResource(R.string.filters_title), onBack) {
                IconButton({ about = true }) { Icon(painterResource(DesignR.drawable.ic_info), stringResource(R.string.filters_about)) }
            }
            Note(stringResource(R.string.filters_lede))
            AzSegmented(
                listOf(stringResource(R.string.filters_tab_lists), stringResource(R.string.filters_tab_rules)),
                segment,
                { segment = it },
                Modifier.padding(start = Space.m, end = Space.m, top = Space.sm, bottom = Space.s),
            )
        }
        if (segment == 0) {
            if (blocklists.isNotEmpty()) item { Summary(blocklists, working, onUpdateAll) }
            itemsIndexed(blocklists, key = { _, it -> "list-${it.id}" }) { i, list ->
                BlocklistRow(list, working, overlap?.get(list.id), Modifier.azGroupItem(i, blocklists.size), { onToggleList(list.id, it) }, { details = list.id }, onAcceptSmaller = {
                    acceptSmaller = list.id
                })
            }
            if (onCheckOverlap != null && blocklists.count { it.enabled } > 1) {
                item {
                    AzPillButton(stringResource(R.string.filters_overlap_check), onCheckOverlap, Modifier.padding(start = Space.l, top = Space.sm), enabled = !working)
                }
            }
            item {
                AzButton(
                    stringResource(R.string.filters_add_list),
                    { adding = true },
                    Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.sm),
                    kind = AzButtonKind.Tonal,
                    enabled = !working,
                )
                if (working) DownloadProgress(progress)
            }
            item { AutoUpdate(settings, onAutoUpdate, onUpdateInterval, onUnmeteredOnly) }
        } else {
            item { RuleEditor(onSetRule) }
            if (rules.isNotEmpty()) item { Note(stringResource(R.string.filters_rules_separate)) }
            itemsIndexed(rules, key = { _, it -> "rule-${it.domain}" }) { i, rule ->
                RuleRow(rule, ruleNotes[rule.domain], Modifier.azGroupItem(i, rules.size)) { onDeleteRule(rule.domain) }
            }
            item { Spacer(Modifier.height(Space.l)) }
        }
    }
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = Space.l)) { AzSnackbar(it) }
    }

    if (adding) {
        AddSheet(
            onBrowse = { adding = false; onBrowse() },
            onUrl = { adding = false; askUrl = true },
            onFile = { adding = false; askFile = true },
            onDismiss = { adding = false },
        )
    }
    if (askUrl) UrlDialog(category, { category = it }, onAdd = { askUrl = false; onAddUrlAs(it, category) }, onDismiss = { askUrl = false })
    if (askFile) {
        AzDialog(
            title = stringResource(R.string.filters_file_title),
            confirmLabel = stringResource(R.string.filters_choose_file),
            onConfirm = { askFile = false; onAddFileAs(category) },
            onDismiss = { askFile = false },
            icon = painterResource(DesignR.drawable.ic_archive),
            dismissLabel = stringResource(R.string.filters_cancel),
        ) { CategoryPicker(category) { category = it } }
    }
    acceptSmaller?.let { id ->
        AzDialog(
            title = stringResource(R.string.filters_smaller_title),
            confirmLabel = stringResource(R.string.filters_smaller_confirm),
            onConfirm = { acceptSmaller = null; onAcceptSmaller(id) },
            onDismiss = { acceptSmaller = null },
            text = stringResource(R.string.filters_smaller_body),
            icon = painterResource(DesignR.drawable.ic_alert),
            tone = Tone.Warn,
            dismissLabel = stringResource(R.string.filters_cancel),
        )
    }
    if (about) {
        AzDialog(
            title = stringResource(R.string.filters_about),
            confirmLabel = stringResource(R.string.filters_ok),
            onConfirm = { about = false },
            onDismiss = { about = false },
            text = stringResource(R.string.filters_coverage),
            icon = painterResource(DesignR.drawable.ic_info),
        )
    }
    blocklists.find { it.id == details }?.let { list ->
        ListSheet(
            list,
            working,
            onUpdate = { details = null; onUpdateList(list.id) }, // close, so the progress shows
            onRemove = { details = null; onRemoveList(list.id) },
            onDismiss = { details = null },
        )
    }
}

/** "Downloading HaGeZi Light · 45%" with a bar; "Checking the list…" once the download is in. */
@Composable
internal fun DownloadProgress(progress: Download?) {
    val total = progress?.total ?: -1
    val done = progress != null && total > 0 && progress.read >= total
    val text = when {
        progress == null -> stringResource(R.string.filters_working)
        done -> stringResource(R.string.filters_checking, progress.name)
        total > 0 -> stringResource(R.string.filters_downloading_percent, progress.name, (progress.read * 100 / total).toInt())
        else -> stringResource(R.string.filters_downloading_size, progress.name, "%.1f".format(progress.read / 1_048_576.0))
    }
    Column(Modifier.padding(horizontal = Space.l, vertical = Space.s).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val bar = Modifier.fillMaxWidth().padding(top = Space.s)
        if (total > 0 && !done) {
            LinearProgressIndicator({ progress!!.read.toFloat() / total }, bar, color = AdZero.colors.accentFill)
        } else {
            LinearProgressIndicator(bar, color = AdZero.colors.accentFill)
        }
    }
}

@Composable
private fun StatusLine(@StringRes message: Int, working: Boolean) = Text(
    stringResource(message),
    style = MaterialTheme.typography.bodyMedium,
    color = if (working) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
    modifier = Modifier.padding(horizontal = Space.l).semantics { liveRegion = LiveRegionMode.Polite },
)

/** The three ways to add a list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSheet(onBrowse: () -> Unit, onUrl: () -> Unit, onFile: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(bottom = Space.l)) {
            AzSheetHeader(stringResource(R.string.filters_add_list), Modifier.semantics { heading() }, icon = painterResource(DesignR.drawable.ic_plus))
            AzGroup(dividerInset = 66.dp) {
                listOf(
                    Triple(R.string.filters_browse, R.string.filters_browse_detail, DesignR.drawable.ic_list) to onBrowse,
                    Triple(R.string.filters_from_url, R.string.filters_from_url_detail, DesignR.drawable.ic_globe) to onUrl,
                    Triple(R.string.filters_from_file, R.string.filters_from_file_detail, DesignR.drawable.ic_archive) to onFile,
                ).forEach { (text, open) ->
                    row {
                        AzRow(
                            stringResource(text.first),
                            detail = stringResource(text.second),
                            lead = { AzLeadIcon(painterResource(text.third), AdZero.colors.accentText) },
                            chevron = true,
                            onClick = open,
                        )
                    }
                }
            }
        }
    }
}

/** Lists you can download, filtered by type; each shows its source and licence before Add. */
@Composable
fun CatalogScreen(
    blocklists: List<Blocklist>,
    presets: List<ListPreset>,
    working: Boolean,
    error: ImportError?,
    onAdd: (ListPreset) -> Unit,
    onBack: () -> Unit,
    progress: Download? = null,
) {
    var type by rememberSaveable { mutableStateOf<Category?>(null) } // null: all types
    val offered = presets.filter { p -> blocklists.none { it.url == p.url } }
    val shown = offered.filter { type == null || it.category == type }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(stringResource(R.string.filters_presets), onBack)
            Note(stringResource(R.string.filters_presets_body))
            // Only the types on offer; "All" first.
            // One line that scrolls sideways: with a large font, wrapped chips pushed the lists down.
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.l, vertical = Space.s).testTag(PRESET_TYPES_TAG),
                horizontalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                (listOf(null) + Category.entries.filter { c -> offered.any { it.category == c } }).forEach { c ->
                    FilterChip(
                        selected = type == c,
                        onClick = { type = c },
                        label = { Text(stringResource(c?.label ?: R.string.filters_all_types)) },
                        colors = azFilterChipColors(),
                    )
                }
            }
            if (working) DownloadProgress(progress) else error?.let { StatusLine(it.message, false) }
        }
        if (offered.isEmpty()) item { Note(stringResource(R.string.filters_presets_none)) }
        itemsIndexed(shown, key = { _, it -> "preset-${it.url}" }) { i, p -> PresetRow(p, working, Modifier.azGroupItem(i, shown.size)) { onAdd(p) } }
        item { Spacer(Modifier.height(Space.l)) }
    }
}

/** Lists on, names blocked and the newest copy, with one "Update all" for every URL list. */
@Composable
private fun Summary(lists: List<Blocklist>, working: Boolean, onUpdateAll: (List<Long>) -> Unit) {
    val on = lists.filter { it.enabled }
    val newest = on.maxOfOrNull { it.updatedAt } ?: 0L
    val urls = lists.filter { it.url != null }.map { it.id }
    AzGroup(Modifier.padding(bottom = Space.sm)) {
        row {
            AzRow(
                pluralStringResource(R.plurals.filters_summary, on.size, on.size),
                detail = listOfNotNull(
                    pluralStringResource(R.plurals.filters_summary_domains, on.sumOf { it.domains }, NumberFormat.getIntegerInstance().format(on.sumOf { it.domains })),
                    if (newest > 0) stringResource(R.string.filters_summary_updated, ago(newest).replaceFirstChar { it.lowercase() }) else null,
                ).joinToString(" · "),
                trailing = if (urls.isNotEmpty()) {
                    { AzPillButton(stringResource(R.string.filters_update_all), { onUpdateAll(urls) }, enabled = !working) }
                } else {
                    null
                },
            )
        }
    }
}

/** "5 days ago", "Today": the list rows' age, short enough for one line. */
private fun ago(time: Long): String =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()

/** A list's details and its rarer actions: the source, the last check, Update and Remove. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListSheet(list: Blocklist, working: Boolean, onUpdate: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit, licence: String? = null) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Space.l)) {
            AzSheetHeader(list.name, Modifier.semantics { heading() }, subtitle = stringResource(list.category.label), icon = painterResource(DesignR.drawable.ic_list))
            val checked = checkStatus(list)
            val errorColor = MaterialTheme.colorScheme.error
            AzGroup(dividerInset = Space.m) {
                list.url?.let { url -> row { AzRow(stringResource(R.string.filters_source), detail = url) } }
                licence?.let { row { AzRow(stringResource(R.string.filters_licence), detail = it) } }
                if (list.updatedAt > 0) row { AzRow(stringResource(R.string.filters_version), detail = version(list)) }
                checked?.let { status ->
                    row {
                        AzRow(
                            stringResource(R.string.filters_last_check),
                            detail = status,
                            detailColor = if (list.lastError == null) Color.Unspecified else errorColor,
                        )
                    }
                }
            }
            Row(Modifier.padding(horizontal = Space.l, vertical = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                if (list.url != null) AzButton(stringResource(R.string.filters_update), { onUpdate() }, Modifier.weight(1f), kind = AzButtonKind.Tonal, enabled = !working)
                AzButton(stringResource(R.string.filters_remove), onRemove, Modifier.weight(1f), kind = AzButtonKind.Danger, enabled = !working)
            }
        }
    }
}

/** D3: off until the user turns it on; weekly by default. */
@Composable
private fun AutoUpdate(settings: Settings, onAutoUpdate: (Boolean) -> Unit, onInterval: (Long) -> Unit, onUnmeteredOnly: (Boolean) -> Unit) {
    AzGroup(Modifier.padding(bottom = Space.l), label = stringResource(R.string.filters_auto_title), dividerInset = Space.m) {
        row { AzSwitchRow(stringResource(R.string.filters_auto_update), settings.autoUpdate, onAutoUpdate, detail = stringResource(R.string.filters_auto_body)) }
        if (settings.autoUpdate) {
            row {
                FlowRow(Modifier.padding(horizontal = Space.m, vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    listOf(DAILY to R.string.filters_daily, WEEKLY to R.string.filters_weekly).forEach { (hours, label) ->
                        FilterChip(
                            selected = settings.updateIntervalHours == hours,
                            onClick = { onInterval(hours) },
                            label = { Text(stringResource(label)) },
                            colors = azFilterChipColors(),
                        )
                    }
                }
            }
            row { AzSwitchRow(stringResource(R.string.filters_unmetered), settings.updateUnmeteredOnly, onUnmeteredOnly, detail = stringResource(R.string.filters_unmetered_body)) }
        }
    }
}

/** Test tag of the download list's type chips. */
const val PRESET_TYPES_TAG = "filters_preset_types"

private const val DAILY = 24L
private const val WEEKLY = Settings.DEFAULT_UPDATE_INTERVAL_HOURS

/**
 * The last check of a URL list, or null if it was never checked. "Up to date" only after a check that succeeded;
 * after a failure, the date of the copy still in use.
 */
@Composable
private fun checkStatus(list: Blocklist): String? {
    if (list.url == null || list.checkedAt == 0L) return null
    val checked = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(list.checkedAt))
    val inUse = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(list.updatedAt))
    val error = list.lastError ?: return stringResource(R.string.filters_checked_ok, checked)
    val reason = ImportError.entries.find { it.name == error }?.reason ?: R.string.filters_reason_other
    // Never downloaded (a restored URL list whose download failed): there is no older copy in use.
    if (list.updatedAt == 0L) return stringResource(R.string.filters_download_failed, checked, stringResource(reason))
    if (error == ImportError.SHRANK.name) return stringResource(R.string.filters_checked_shrank, checked, inUse)
    return stringResource(R.string.filters_checked_failed, checked, stringResource(reason), inUse)
}

private val ImportError.reason: Int
    @StringRes get() = when (this) {
        ImportError.BAD_URL -> R.string.filters_reason_url
        ImportError.DOWNLOAD_FAILED -> R.string.filters_reason_download
        ImportError.UNREADABLE -> R.string.filters_reason_unreadable
        ImportError.TOO_LARGE -> R.string.filters_reason_large
        ImportError.NO_DOMAINS -> R.string.filters_reason_empty
        ImportError.SHRANK -> R.string.filters_reason_other // has its own sentence in checkStatus
        ImportError.DUPLICATE -> R.string.filters_reason_other // only refuses an add; never stored on a list
        ImportError.REFUSED -> R.string.filters_reason_refused
    }

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Space.l, vertical = Space.xs),
    )
}

@Composable
internal fun BlocklistRow(
    list: Blocklist,
    working: Boolean,
    overlap: Int?,
    modifier: Modifier,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    stale: Boolean = false,
    onAcceptSmaller: (() -> Unit)? = null,
) {
    val failed = list.lastError != null
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.filters_details), onClick = onOpen)
                .heightIn(min = 60.dp)
                .padding(horizontal = Space.m, vertical = Space.s),
            horizontalArrangement = Arrangement.spacedBy(Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(list.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(list.category.label) + " · " + if (list.updatedAt == 0L) {
                        stringResource(R.string.filters_not_downloaded)
                    } else {
                        pluralStringResource(R.plurals.filters_domains, list.domains, NumberFormat.getIntegerInstance().format(list.domains), ago(list.updatedAt))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (overlap != null && list.enabled && list.domains > 0) {
                    Text(
                        if (overlap == 0) stringResource(R.string.filters_overlap_none)
                        else stringResource(R.string.filters_overlap, NumberFormat.getIntegerInstance().format(overlap), overlap * 100 / list.domains),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Only a problem shows on the row; "Up to date" lives in the details sheet.
                if (failed) {
                    Text(
                        when {
                            list.updatedAt == 0L -> stringResource(R.string.filters_row_not_downloaded)
                            list.lastError == ImportError.SHRANK.name -> stringResource(R.string.filters_row_shrank)
                            else -> stringResource(R.string.filters_row_failed)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = AdZero.colors.warn,
                    )
                } else if (stale) {
                    Text(stringResource(R.string.threats_stale, THREAT_STALE_DAYS), style = MaterialTheme.typography.bodySmall, color = AdZero.colors.warn)
                }
            }
            AzSwitch(list.enabled, onToggle, Modifier.semantics { contentDescription = list.name })
        }
        if (onAcceptSmaller != null && list.url != null && list.lastError == ImportError.SHRANK.name) {
            AzPillButton(stringResource(R.string.filters_smaller_action), onAcceptSmaller, Modifier.padding(start = Space.m, bottom = Space.sm), enabled = !working)
        }
    }
}

/** The category a new list gets, from a URL or a file. It decides what the privacy screens call its matches. */
@Composable
private fun CategoryPicker(category: Category, onChange: (Category) -> Unit) {
    Column(Modifier.testTag("filters_category")) {
        Text(
            stringResource(R.string.filters_category_label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Space.s),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Category.entries.forEach {
                FilterChip(selected = category == it, onClick = { onChange(it) }, label = { Text(stringResource(it.label)) }, colors = azFilterChipColors())
            }
        }
    }
}

/** Name, category, source and licence are all shown before anything is downloaded. */
@Composable
private fun PresetRow(preset: ListPreset, working: Boolean, modifier: Modifier, onAdd: () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = Space.m, end = Space.sm, top = Space.s, bottom = Space.s)
            .testTag("filters_preset"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(preset.name, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(preset.category.label) + if (preset.size.isNotEmpty()) " · " + stringResource(R.string.filters_preset_size, preset.size) else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.filters_preset_detail, preset.source.removePrefix("https://").removePrefix("github.com/"), preset.licence.substringBefore(",")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AzPillButton(stringResource(R.string.filters_add), onAdd, enabled = !working)
    }
}

private val Category.label: Int
    @StringRes get() = when (this) {
        Category.GENERAL -> R.string.filters_cat_general
        Category.ADS -> R.string.filters_cat_ads
        Category.TRACKERS -> R.string.filters_cat_trackers
        Category.MALWARE -> R.string.filters_cat_malware
    }

@Composable
private fun RuleEditor(onSetRule: (String, Boolean) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }

    val focus = LocalFocusManager.current

    fun submit(allow: Boolean) {
        val domain = Domains.fromUserInput(text)
        invalid = domain == null
        if (domain != null) {
            onSetRule(domain, allow)
            text = ""
            focus.clearFocus() // closes the keyboard, which would cover the new rule
        }
    }

    Column(Modifier.padding(horizontal = Space.l)) {
        Text(
            stringResource(R.string.filters_rules_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; invalid = false },
            label = { Text(stringResource(R.string.filters_domain_label)) },
            isError = invalid,
            supportingText = if (invalid) {
                { Text(stringResource(R.string.filters_domain_invalid)) }
            } else {
                null
            },
            singleLine = true,
            shape = RoundedCornerShape(Radius.m),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().padding(top = Space.s),
        )
        Row(Modifier.padding(vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            AzButton(stringResource(R.string.filters_allow), { submit(true) }, Modifier.weight(1f), kind = AzButtonKind.Tonal)
            AzButton(stringResource(R.string.filters_block), { submit(false) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun RuleRow(rule: Rule, note: RuleNote?, modifier: Modifier, onDelete: () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = Space.m, end = Space.xs, top = Space.s, bottom = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(rule.domain, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (rule.allow) R.string.filters_rule_allowed else R.string.filters_rule_blocked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (note != null) {
                Text(
                    stringResource(
                        when (note) {
                            RuleNote.ALREADY_LISTED -> R.string.filters_note_listed
                            RuleNote.ALLOWS_THREAT -> R.string.filters_note_threat
                            RuleNote.OVERRIDES_PARENT -> R.string.filters_note_parent
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (note == RuleNote.ALLOWS_THREAT) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("filters_rule_note"),
                )
            }
        }
        IconButton(onDelete) {
            Icon(painterResource(DesignR.drawable.ic_trash), stringResource(R.string.filters_delete_rule, rule.domain), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun UrlDialog(category: Category, onCategory: (Category) -> Unit, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    AzDialog(
        title = stringResource(R.string.filters_url_title),
        confirmLabel = stringResource(R.string.filters_add),
        onConfirm = { onAdd(url) },
        onDismiss = onDismiss,
        icon = painterResource(DesignR.drawable.ic_globe),
        dismissLabel = stringResource(R.string.filters_cancel),
    ) {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(stringResource(R.string.filters_url_label)) },
            singleLine = true,
            shape = RoundedCornerShape(Radius.m),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AdZero.colors.accentText,
                focusedLabelColor = AdZero.colors.accentText,
                cursorColor = AdZero.colors.accentText,
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        CategoryPicker(category, onCategory)
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

private val ImportError.message: Int
    @StringRes get() = when (this) {
        ImportError.BAD_URL -> R.string.filters_error_url
        ImportError.DOWNLOAD_FAILED -> R.string.filters_error_download
        ImportError.UNREADABLE -> R.string.filters_error_unreadable
        ImportError.TOO_LARGE -> R.string.filters_error_large
        ImportError.NO_DOMAINS -> R.string.filters_error_empty
        ImportError.SHRANK -> R.string.filters_error_shrank
        ImportError.DUPLICATE -> R.string.filters_error_duplicate
        ImportError.REFUSED -> R.string.filters_error_refused
    }
