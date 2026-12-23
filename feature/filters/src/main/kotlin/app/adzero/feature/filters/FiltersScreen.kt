package app.adzero.feature.filters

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.Category
import app.adzero.engine.RuleNote
import app.adzero.engine.Domains
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import app.adzero.design.R as DesignR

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
    presets: List<ListPreset> = emptyList(),
    onAddPreset: (ListPreset) -> Unit = {},
    settings: Settings = Settings(),
    onAutoUpdate: (Boolean) -> Unit = {},
    onUpdateInterval: (hours: Long) -> Unit = {},
    onUnmeteredOnly: (Boolean) -> Unit = {},
    onAcceptSmaller: (id: Long) -> Unit = {},
    onOpenThreats: (() -> Unit)? = null,
    ruleNotes: Map<String, RuleNote> = emptyMap(),
    overlap: Map<Long, Int>? = null,
    onCheckOverlap: (() -> Unit)? = null,
) {
    var askUrl by rememberSaveable { mutableStateOf(false) }
    var acceptSmaller by rememberSaveable { mutableStateOf<Long?>(null) }
    var category by rememberSaveable { mutableStateOf(Category.GENERAL) }
    val offered = presets.filter { p -> blocklists.none { it.url == p.url } }

    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.filters_title), onBack) }
        onOpenThreats?.let { open -> item { TextButton(open, Modifier.padding(horizontal = Space.s)) { Text(stringResource(R.string.threats_link)) } } }
        item {
            SectionTitle(stringResource(R.string.filters_lists))
            Note(stringResource(R.string.filters_coverage))
        }
        items(blocklists, key = { "list-${it.id}" }) { list ->
            BlocklistRow(list, working, overlap?.get(list.id), { onToggleList(list.id, it) }, { onUpdateList(list.id) }, { onRemoveList(list.id) }) {
                acceptSmaller = list.id
            }
        }
        if (onCheckOverlap != null && blocklists.count { it.enabled } > 1) {
            item {
                TextButton(onCheckOverlap, Modifier.padding(horizontal = Space.s), enabled = !working) {
                    Text(stringResource(R.string.filters_overlap_check))
                }
            }
        }
        item {
            CategoryPicker(category) { category = it }
            FlowRow(Modifier.padding(horizontal = Space.m)) {
                TextButton({ askUrl = true }, enabled = !working) { Text(stringResource(R.string.filters_add_url)) }
                TextButton({ onAddFileAs(category) }, enabled = !working) { Text(stringResource(R.string.filters_add_file)) }
            }
            val message = if (working) R.string.filters_working else error?.message
            if (message != null) {
                Text(
                    stringResource(message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (working) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = Space.l).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        // Rules come before the presets, so the rule field stays on the first screen as in M1.
        item {
            SectionTitle(stringResource(R.string.filters_rules))
            RuleEditor(onSetRule)
        }
        if (rules.isNotEmpty()) item { Note(stringResource(R.string.filters_rules_separate)) }
        items(rules, key = { "rule-${it.domain}" }) { rule -> RuleRow(rule, ruleNotes[rule.domain]) { onDeleteRule(rule.domain) } }
        item { AutoUpdate(settings, onAutoUpdate, onUpdateInterval, onUnmeteredOnly) }
        if (offered.isNotEmpty()) {
            item {
                SectionTitle(stringResource(R.string.filters_presets))
                Text(
                    stringResource(R.string.filters_presets_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.l),
                )
            }
            items(offered, key = { "preset-${it.url}" }) { PresetRow(it, working) { onAddPreset(it) } }
        }
    }

    if (askUrl) UrlDialog(onAdd = { askUrl = false; onAddUrlAs(it, category) }, onDismiss = { askUrl = false })
    acceptSmaller?.let { id ->
        AlertDialog(
            onDismissRequest = { acceptSmaller = null },
            title = { Text(stringResource(R.string.filters_smaller_title)) },
            text = { Text(stringResource(R.string.filters_smaller_body)) },
            confirmButton = {
                TextButton({ acceptSmaller = null; onAcceptSmaller(id) }) { Text(stringResource(R.string.filters_smaller_confirm)) }
            },
            dismissButton = { TextButton({ acceptSmaller = null }) { Text(stringResource(R.string.filters_cancel)) } },
        )
    }
}

/** D3: off until the user turns it on; weekly by default. */
@Composable
private fun AutoUpdate(settings: Settings, onAutoUpdate: (Boolean) -> Unit, onInterval: (Long) -> Unit, onUnmeteredOnly: (Boolean) -> Unit) {
    SectionTitle(stringResource(R.string.filters_auto_title))
    ToggleRow(R.string.filters_auto_update, R.string.filters_auto_body, settings.autoUpdate, onAutoUpdate)
    if (!settings.autoUpdate) return
    FlowRow(Modifier.padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        listOf(DAILY to R.string.filters_daily, WEEKLY to R.string.filters_weekly).forEach { (hours, label) ->
            FilterChip(selected = settings.updateIntervalHours == hours, onClick = { onInterval(hours) }, label = { Text(stringResource(label)) })
        }
    }
    ToggleRow(R.string.filters_unmetered, R.string.filters_unmetered_body, settings.updateUnmeteredOnly, onUnmeteredOnly)
}

private const val DAILY = 24L
private const val WEEKLY = Settings.DEFAULT_UPDATE_INTERVAL_HOURS

@Composable
private fun ToggleRow(@StringRes title: Int, @StringRes body: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 60.dp)
            .padding(horizontal = Space.l, vertical = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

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
private fun BlocklistRow(
    list: Blocklist,
    working: Boolean,
    overlap: Int?,
    onToggle: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onRemove: () -> Unit,
    onAcceptSmaller: () -> Unit,
) {
    val status = checkStatus(list)
    Column {
        Row(
            Modifier.fillMaxWidth()
                .toggleable(list.enabled, role = Role.Switch, onValueChange = onToggle)
                .heightIn(min = 60.dp)
                .padding(horizontal = Space.l, vertical = Space.s),
            horizontalArrangement = Arrangement.spacedBy(Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(list.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(list.category.label) + " · " + if (list.updatedAt == 0L) {
                        stringResource(R.string.filters_not_downloaded)
                    } else {
                        pluralStringResource(
                            R.plurals.filters_domains,
                            list.domains,
                            NumberFormat.getIntegerInstance().format(list.domains),
                            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(list.updatedAt)),
                        )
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
                if (status != null) {
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (list.lastError == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                }
            }
            Switch(checked = list.enabled, onCheckedChange = null)
        }
        Row(Modifier.padding(horizontal = Space.m)) {
            if (list.url != null) TextButton(onUpdate, enabled = !working) { Text(stringResource(R.string.filters_update)) }
            if (list.url != null && list.lastError == ImportError.SHRANK.name) {
                TextButton(onAcceptSmaller, enabled = !working) { Text(stringResource(R.string.filters_smaller_action)) }
            }
            TextButton(onRemove, enabled = !working) { Text(stringResource(R.string.filters_remove)) }
        }
    }
}

/** The category a new list gets, from a URL or a file. It decides what the privacy screens call its matches. */
@Composable
private fun CategoryPicker(category: Category, onChange: (Category) -> Unit) {
    Column(Modifier.padding(horizontal = Space.l).testTag("filters_category")) {
        Text(
            stringResource(R.string.filters_category_label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Space.s),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Category.entries.forEach {
                FilterChip(selected = category == it, onClick = { onChange(it) }, label = { Text(stringResource(it.label)) })
            }
        }
    }
}

/** Name, category, source and licence are all shown before anything is downloaded. */
@Composable
private fun PresetRow(preset: ListPreset, working: Boolean, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = Space.l, end = Space.s, top = Space.s, bottom = Space.s)
            .testTag("filters_preset"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(preset.name, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.filters_preset_detail, stringResource(preset.category.label), preset.source, preset.licence) +
                    if (preset.size.isNotEmpty()) " · " + stringResource(R.string.filters_preset_size, preset.size) else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onAdd, enabled = !working) { Text(stringResource(R.string.filters_add)) }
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
            shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().padding(top = Space.s),
        )
        Row {
            TextButton({ submit(true) }) { Text(stringResource(R.string.filters_allow)) }
            TextButton({ submit(false) }) { Text(stringResource(R.string.filters_block)) }
        }
    }
}

@Composable
private fun RuleRow(rule: Rule, note: RuleNote?, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = Space.l, end = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(rule.domain, style = MaterialTheme.typography.bodyLarge)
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
            Icon(painterResource(DesignR.drawable.ic_close), stringResource(R.string.filters_delete_rule, rule.domain))
        }
    }
}

@Composable
private fun UrlDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.filters_url_title)) },
        text = {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.filters_url_label)) },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                modifier = Modifier.focusRequester(focus),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton({ onAdd(url) }) { Text(stringResource(R.string.filters_add)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.filters_cancel)) } },
    )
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
    }
