package app.adzero.feature.firewall

import app.adzero.data.AppKind
import app.adzero.data.TemplateRules
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.adzero.data.ProfileSummary
import app.adzero.data.ProfileTemplate
import app.adzero.design.AzLoading
import app.adzero.design.AdZero
import app.adzero.design.AzDialog
import app.adzero.design.AzGroup
import app.adzero.design.AzPickCard
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzPillButton
import app.adzero.design.AzRow
import app.adzero.design.Radius
import app.adzero.design.AzTips
import app.adzero.design.ScreenHeader
import app.adzero.design.azGroupItem
import app.adzero.design.Space
import kotlinx.coroutines.launch
import app.adzero.design.R as DesignR

/** Stable tags for Compose UI tests (ui-plan.md "Accessibility and testing hooks"). */
object ProfileTags {
    const val CHIP = "profile_chip"
    const val SHEET = "profile_sheet"
    const val NEW = "profile_new"
    const val RENAME = "profile_rename"
    const val DUPLICATE = "profile_duplicate"
    const val DELETE = "profile_delete"
    const val APP_RULES = "profile_app_rules"
    fun row(id: Long) = "profile_row_$id"
}

private const val NAME_MAX = 40

/**
 * The profile list. Tapping a row switches to it; the trailing button opens the editor.
 *
 * @param profiles null until loaded, so the list never flashes empty.
 */
@Composable
fun ProfilesScreen(
    profiles: List<ProfileSummary>?,
    onSwitch: (id: Long) -> Unit,
    onOpen: (id: Long) -> Unit,
    onCreate: (name: String, template: ProfileTemplate) -> Unit,
    onBack: () -> Unit,
    /** M5: opens the schedules; null hides the link. */
    onOpenSchedules: (() -> Unit)? = null,
    onOpenAutomation: (() -> Unit)? = null,
    /** How many installed apps a template's starter rules block. */
    templateApps: (ProfileTemplate) -> Int = { 0 },
) {
    val snackbar = remember { SnackbarHostState() }
    val switch = switchWithNotice(snackbar, onSwitch)
    var creating by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        LazyColumn(Modifier.fillMaxSize().selectableGroup()) {
            item {
                ScreenHeader(stringResource(R.string.profiles_title), onBack) {
                    AzTips(listOf(stringResource(R.string.profiles_holds), stringResource(R.string.profiles_global)))
                }
            }
            if (profiles == null) {
                item {
                    AzLoading()
                }
            } else {
                itemsIndexed(profiles, key = { _, it -> it.id }) { i, p ->
                    ProfileRow(p, { switch(p) }, Modifier.azGroupItem(i, profiles.size, dividerInset = 104.dp), onEdit = { onOpen(p.id) })
                }
                item {
                    AzPillButton(stringResource(R.string.profile_new), { creating = true }, Modifier.padding(start = Space.l, top = Space.sm).testTag(ProfileTags.NEW))
                    if (onOpenSchedules != null || onOpenAutomation != null) {
                        AzGroup(Modifier.padding(top = Space.l)) {
                            onOpenSchedules?.let { row { SchedulesLink(it) } }
                            onOpenAutomation?.let { open ->
                                row {
                                    AzRow(
                                        stringResource(R.string.automation_link),
                                        lead = { AzLeadIcon(painterResource(DesignR.drawable.ic_bolt), AdZero.colors.accentText) },
                                        chevron = true,
                                        onClick = open,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(Space.l))
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    if (creating) NewProfileDialog(templateApps, onCreate = { name, template -> creating = false; onCreate(name, template) }, onDismiss = { creating = false })
}

/** One profile: name, state and counts in one selectable node, so TalkBack reads the numbers with the name. */
@Composable
internal fun ProfileRow(profile: ProfileSummary, onSelect: () -> Unit, modifier: Modifier = Modifier, onEdit: (() -> Unit)? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .testTag(ProfileTags.row(profile.id))
            .selectable(profile.active, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 60.dp)
            .padding(start = Space.m, end = Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = profile.active, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = AdZero.colors.accentText))
        Icon(painterResource(profile.template.icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(vertical = Space.s)) {
            Text(profile.name, style = MaterialTheme.typography.titleMedium)
            Text(
                counts(profile),
                style = MaterialTheme.typography.bodySmall,
                color = if (profile.active) AdZero.colors.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        onEdit?.let {
            IconButton(it) {
                Icon(painterResource(DesignR.drawable.ic_next), stringResource(R.string.profile_edit, profile.name), tint = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/** "Active · 12 app rules · 3 domain rules"; domain rules only when there are some. */
@Composable
internal fun counts(p: ProfileSummary) = listOfNotNull(
    if (p.active) stringResource(R.string.profile_active) else null,
    pluralStringResource(R.plurals.profile_app_rules, p.appRules, p.appRules),
    if (p.domainRules > 0) pluralStringResource(R.plurals.profile_domain_rules, p.domainRules, p.domainRules) else null,
).joinToString(" · ")

internal val ProfileTemplate.icon
    get() = when (this) {
        ProfileTemplate.HOME -> R.drawable.ic_profile_home
        ProfileTemplate.WORK -> R.drawable.ic_profile_work
        ProfileTemplate.STUDY -> R.drawable.ic_profile_study
        ProfileTemplate.SLEEP -> DesignR.drawable.ic_moon
        ProfileTemplate.GAMING -> R.drawable.ic_profile_gaming
        ProfileTemplate.CUSTOM -> R.drawable.ic_profile_custom
    }

private val ProfileTemplate.label
    get() = when (this) {
        ProfileTemplate.HOME -> R.string.profile_template_home
        ProfileTemplate.WORK -> R.string.profile_template_work
        ProfileTemplate.STUDY -> R.string.profile_template_study
        ProfileTemplate.SLEEP -> R.string.profile_template_sleep
        ProfileTemplate.GAMING -> R.string.profile_template_gaming
        ProfileTemplate.CUSTOM -> R.string.profile_template_custom
    }

/** The template sets the icon, the suggested name and starter app rules by kind of app ([TemplateRules]). */
@Composable
private fun NewProfileDialog(templateApps: (ProfileTemplate) -> Int, onCreate: (String, ProfileTemplate) -> Unit, onDismiss: () -> Unit) {
    val res = LocalResources.current
    var template by rememberSaveable { mutableStateOf(ProfileTemplate.HOME) }
    var name by rememberSaveable { mutableStateOf(res.getString(R.string.profile_template_home)) }
    fun suggested(t: ProfileTemplate) = if (t == ProfileTemplate.CUSTOM) "" else res.getString(t.label)
    AzDialog(
        title = stringResource(R.string.profile_new),
        confirmLabel = stringResource(R.string.profile_create),
        onConfirm = { onCreate(name.trim(), template) },
        onDismiss = onDismiss,
        icon = painterResource(DesignR.drawable.ic_user),
        dismissLabel = stringResource(R.string.firewall_cancel),
        confirmEnabled = name.isNotBlank(),
    ) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                ProfileTemplate.entries.forEach { t ->
                    AzPickCard(
                        title = stringResource(t.label),
                        selected = t == template,
                        onClick = {
                            // Keep a name the user typed; replace only the previous suggestion.
                            if (name.isBlank() || name == suggested(template)) name = suggested(t)
                            template = t
                        },
                        icon = painterResource(t.icon),
                        detail = kindsText(t),
                        inset = 0.dp,
                    )
                }
            }
            NameField(name) { name = it }
            val apps = templateApps(template)
            Text(
                if (TemplateRules.kinds(template).isEmpty()) stringResource(R.string.profile_new_empty)
                else pluralStringResource(R.plurals.profile_new_blocks, apps, apps),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Space.s),
            )
        }
    }
}

/** "Blocks games, social, video", or null for a template without starter rules. */
@Composable
private fun kindsText(t: ProfileTemplate): String? {
    val kinds = TemplateRules.kinds(t).map {
        stringResource(
            when (it) {
                AppKind.GAMES -> R.string.kind_games
                AppKind.SOCIAL -> R.string.kind_social
                AppKind.VIDEO -> R.string.kind_video
                AppKind.NEWS -> R.string.kind_news
            },
        )
    }
    return if (kinds.isEmpty()) null else stringResource(R.string.profile_blocks_kinds, kinds.joinToString(", "))
}

@Composable
internal fun NameField(name: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = name,
        onValueChange = { onChange(it.take(NAME_MAX)) },
        label = { Text(stringResource(R.string.profile_name)) },
        singleLine = true,
        shape = RoundedCornerShape(Radius.m),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AdZero.colors.accentText,
            focusedLabelColor = AdZero.colors.accentText,
            cursorColor = AdZero.colors.accentText,
        ),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth().padding(top = Space.s),
    )
}

/** Calls [onSwitch] for an inactive profile, then explains what happens to open connections (ui-plan.md). */
@Composable
internal fun switchWithNotice(snackbar: SnackbarHostState, onSwitch: (Long) -> Unit): (ProfileSummary) -> Unit {
    val scope = rememberCoroutineScope()
    val res = LocalResources.current
    return { p ->
        if (!p.active) {
            onSwitch(p.id)
            scope.launch {
                snackbar.currentSnackbarData?.dismiss() // a single snackbar, even after quick switches
                snackbar.showSnackbar(res.getString(R.string.profile_switched, p.name))
            }
        }
    }
}
