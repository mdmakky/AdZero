package app.adzero.feature.firewall

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.adzero.data.FirewallProfile
import app.adzero.data.ProfileRule
import app.adzero.data.ProfileSummary
import app.adzero.design.AdZero
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzGroup
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzPillButton
import app.adzero.design.AzRow
import app.adzero.design.Radius
import app.adzero.design.ScreenHeader
import app.adzero.design.azGroupItem
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.Domains
import app.adzero.design.R as DesignR

/**
 * One profile: name, the default for apps without a rule, a link to its app rules and its domain rules.
 * Default ([FirewallProfile.DEFAULT_ID]) has no rename or delete action, and says why.
 *
 * @param profile null while loading or after the profile was deleted: only the header shows.
 */
@Composable
fun ProfileEditorScreen(
    profile: ProfileSummary?,
    domainRules: List<ProfileRule>,
    onRename: (name: String) -> Unit,
    onUnruledChange: (mask: Int) -> Unit,
    onOpenAppRules: () -> Unit,
    onSetDomainRule: (domain: String, allow: Boolean) -> Unit,
    onDeleteDomainRule: (domain: String) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val isDefault = profile?.id == FirewallProfile.DEFAULT_ID

    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(profile?.name ?: stringResource(R.string.profiles_title), onBack) {
                if (profile != null) Icon(painterResource(profile.template.icon), null, Modifier.padding(Space.m))
            }
        }
        if (profile == null) return@LazyColumn
        item {
            if (!isDefault) {
                AzPillButton(stringResource(R.string.profile_rename), { renaming = true }, Modifier.padding(start = Space.l).testTag(ProfileTags.RENAME))
            }
            SectionTitle(stringResource(R.string.firewall_section_unruled))
            Choices(unruledChoices, profile.blockUnruled, onUnruledChange)
            Body(stringResource(R.string.firewall_unruled_body))
            AzGroup(Modifier.padding(top = Space.m)) {
                row {
                    AzRow(
                        stringResource(R.string.profile_app_rules_link),
                        Modifier.testTag(ProfileTags.APP_RULES),
                        detail = pluralStringResource(R.plurals.profile_app_rules, profile.appRules, profile.appRules),
                        lead = { AzLeadIcon(painterResource(DesignR.drawable.ic_apps), AdZero.colors.accentText) },
                        chevron = true,
                        onClick = onOpenAppRules,
                    )
                }
            }
            SectionTitle(stringResource(R.string.profile_domain_rules_title))
            DomainRuleEditor(onSetDomainRule)
        }
        itemsIndexed(domainRules, key = { _, it -> "rule-${it.domain}" }) { i, rule ->
            DomainRuleRow(rule, Modifier.azGroupItem(i, domainRules.size)) { onDeleteDomainRule(rule.domain) }
        }
        item {
            Spacer(Modifier.height(Space.l))
            Row(Modifier.padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                AzButton(stringResource(R.string.profile_duplicate), onDuplicate, Modifier.testTag(ProfileTags.DUPLICATE), kind = AzButtonKind.Tonal)
                if (!isDefault) {
                    AzButton(stringResource(R.string.profile_delete), { deleting = true }, Modifier.testTag(ProfileTags.DELETE), kind = AzButtonKind.Ghost)
                }
            }
            if (isDefault) Body(stringResource(R.string.profile_default_kept), Modifier.padding(top = Space.s))
            Spacer(Modifier.height(Space.l))
        }
    }

    if (profile == null) return
    if (renaming) RenameDialog(profile.name, onSave = { renaming = false; onRename(it) }, onDismiss = { renaming = false })
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.profile_delete_title, profile.name)) },
            text = {
                val body = stringResource(R.string.profile_delete_body)
                Text(if (profile.active) stringResource(R.string.profile_delete_active, profile.name) + " " + body else body)
            },
            confirmButton = { TextButton({ deleting = false; onDelete() }) { Text(stringResource(R.string.profile_delete_confirm)) } },
            dismissButton = { TextButton({ deleting = false }) { Text(stringResource(R.string.firewall_cancel)) } },
        )
    }
}

@Composable
private fun RenameDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_rename)) },
        text = { NameField(name) { name = it } },
        confirmButton = { TextButton({ onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.profile_save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.firewall_cancel)) } },
    )
}

/** The pattern of FiltersScreen.RuleEditor, for this profile's rules. */
@Composable
private fun DomainRuleEditor(onSetRule: (String, Boolean) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    fun submit(allow: Boolean) {
        val domain = Domains.fromUserInput(text)
        invalid = domain == null
        if (domain != null) {
            onSetRule(domain, allow)
            text = ""
            focus.clearFocus()
        }
    }

    Column(Modifier.padding(horizontal = Space.l)) {
        Text(
            stringResource(R.string.profile_domain_rules_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; invalid = false },
            label = { Text(stringResource(R.string.profile_domain_label)) },
            isError = invalid,
            supportingText = if (invalid) {
                { Text(stringResource(R.string.profile_domain_invalid)) }
            } else {
                null
            },
            singleLine = true,
            shape = RoundedCornerShape(Radius.m),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().padding(top = Space.s),
        )
        Row(Modifier.padding(vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            AzButton(stringResource(R.string.profile_allow), { submit(true) }, Modifier.weight(1f), kind = AzButtonKind.Tonal)
            AzButton(stringResource(R.string.profile_block), { submit(false) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun DomainRuleRow(rule: ProfileRule, modifier: Modifier, onDelete: () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = Space.m, end = Space.xs, top = Space.s, bottom = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(rule.domain, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (rule.allow) R.string.firewall_allowed else R.string.firewall_blocked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onDelete) {
            Icon(painterResource(DesignR.drawable.ic_trash), stringResource(R.string.profile_delete_rule, rule.domain), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
