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
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.Domains
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import app.adzero.design.R as DesignR

@Composable
fun FiltersScreen(
    blocklists: List<Blocklist>,
    rules: List<Rule>,
    working: Boolean,
    error: ImportError?,
    onToggleList: (id: Long, enabled: Boolean) -> Unit,
    onUpdateList: (id: Long) -> Unit,
    onRemoveList: (id: Long) -> Unit,
    onAddUrl: (String) -> Unit,
    onAddFile: () -> Unit,
    onSetRule: (domain: String, allow: Boolean) -> Unit,
    onDeleteRule: (domain: String) -> Unit,
    onBack: () -> Unit,
) {
    var askUrl by rememberSaveable { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.filters_title), onBack) }
        item { SectionTitle(stringResource(R.string.filters_lists)) }
        items(blocklists, key = { "list-${it.id}" }) { list ->
            BlocklistRow(list, working, { onToggleList(list.id, it) }, { onUpdateList(list.id) }, { onRemoveList(list.id) })
        }
        item {
            FlowRow(Modifier.padding(horizontal = Space.m)) {
                TextButton({ askUrl = true }, enabled = !working) { Text(stringResource(R.string.filters_add_url)) }
                TextButton(onAddFile, enabled = !working) { Text(stringResource(R.string.filters_add_file)) }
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
        item {
            SectionTitle(stringResource(R.string.filters_rules))
            RuleEditor(onSetRule)
        }
        items(rules, key = { "rule-${it.domain}" }) { rule -> RuleRow(rule) { onDeleteRule(rule.domain) } }
    }

    if (askUrl) UrlDialog(onAdd = { askUrl = false; onAddUrl(it) }, onDismiss = { askUrl = false })
}

@Composable
private fun BlocklistRow(
    list: Blocklist,
    working: Boolean,
    onToggle: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onRemove: () -> Unit,
) {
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
                    pluralStringResource(
                        R.plurals.filters_domains,
                        list.domains,
                        NumberFormat.getIntegerInstance().format(list.domains),
                        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(list.updatedAt)),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = list.enabled, onCheckedChange = null)
        }
        Row(Modifier.padding(horizontal = Space.m)) {
            if (list.url != null) TextButton(onUpdate, enabled = !working) { Text(stringResource(R.string.filters_update)) }
            TextButton(onRemove, enabled = !working) { Text(stringResource(R.string.filters_remove)) }
        }
    }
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
private fun RuleRow(rule: Rule, onDelete: () -> Unit) {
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
    }
