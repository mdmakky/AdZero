package app.adzero.feature.firewall

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import app.adzero.data.ProfileSchedule
import app.adzero.data.ProfileSummary
import app.adzero.design.AdZero
import app.adzero.design.AzDialog
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzPickCard
import app.adzero.design.AzRow
import app.adzero.design.AzPillButton
import app.adzero.design.AzSwitch
import app.adzero.design.ScreenHeader
import app.adzero.design.azFilterChipColors
import app.adzero.design.azGroupItem
import app.adzero.design.Space
import app.adzero.engine.Schedules
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import app.adzero.design.R as DesignR

/** Stable tags for Compose UI tests. */
object ScheduleTags {
    const val ADD = "schedule_add"
    const val EMPTY = "schedule_empty"
    const val SAVE = "schedule_save"
    const val DELETE = "schedule_delete"
    const val START = "schedule_start"
    const val END = "schedule_end"
    fun row(id: Long) = "schedule_row_$id"
    fun day(day: DayOfWeek) = "schedule_day_${day.name}"
}

/** A link for the Profiles screen (integration places it). */
@Composable
fun SchedulesLink(onClick: () -> Unit, modifier: Modifier = Modifier) {
    AzRow(
        stringResource(R.string.schedules_link),
        modifier,
        lead = { AzLeadIcon(painterResource(DesignR.drawable.ic_clock), AdZero.colors.accentText) },
        chevron = true,
        onClick = onClick,
    )
}

/**
 * Time schedules, under Profiles. Every change goes through [onSave] or [onDelete]; the caller saves through
 * `ScheduleRepository` and then calls `ScheduleAlarm.sync()`, which applies and re-arms.
 *
 * @param schedules null until loaded, so the list never flashes empty.
 * @param profiles every profile, for names and the picker.
 */
@Composable
fun SchedulesScreen(
    schedules: List<ProfileSchedule>?,
    profiles: List<ProfileSummary>,
    onSave: (ProfileSchedule) -> Unit,
    onDelete: (id: Long) -> Unit,
    onBack: () -> Unit,
) {
    // The id being edited; 0 adds a new one.
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val name = { id: Long -> profiles.find { it.id == id }?.name.orEmpty() }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(stringResource(R.string.schedules_title), onBack)
            Body(stringResource(R.string.schedules_lateness), Modifier.padding(bottom = Space.s))
        }
        when {
            schedules == null -> item {
                Box(Modifier.fillMaxWidth().padding(Space.xl), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            schedules.isEmpty() -> item { Body(stringResource(R.string.schedules_empty), Modifier.padding(vertical = Space.m).testTag(ScheduleTags.EMPTY)) }
            else -> itemsIndexed(schedules, key = { _, it -> it.id }) { i, s ->
                ScheduleRow(s, name(s.profileId), Modifier.azGroupItem(i, schedules.size), onToggle = { onSave(s.copy(enabled = !s.enabled)) }, onEdit = { editing = s.id })
            }
        }
        if (schedules != null) item {
            AzPillButton(stringResource(R.string.schedule_add), { editing = 0 }, Modifier.padding(start = Space.l, top = Space.sm).testTag(ScheduleTags.ADD))
            Body(stringResource(R.string.schedules_rules), Modifier.padding(top = Space.m, bottom = Space.l))
        }
    }
    val id = editing
    if (id != null && profiles.isNotEmpty()) {
        val initial = schedules?.find { it.id == id }
            ?: ProfileSchedule(profileId = profiles.first().id, days = 0b1_1111, startMinute = 9 * 60, endMinute = 17 * 60)
        ScheduleDialog(
            initial = initial,
            profiles = profiles,
            onSave = { editing = null; onSave(it) },
            onDelete = if (id != 0L) ({ editing = null; onDelete(id) }) else null,
            onDismiss = { editing = null },
        )
    }
}

/** The switch toggles the schedule; the trailing button edits it. Name, days and times read as one node. */
@Composable
private fun ScheduleRow(s: ProfileSchedule, profile: String, modifier: Modifier, onToggle: () -> Unit, onEdit: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .testTag(ScheduleTags.row(s.id))
            .toggleable(s.enabled, role = Role.Switch, onValueChange = { onToggle() })
            .heightIn(min = 60.dp)
            .padding(start = Space.m, end = Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = Space.s)) {
            Text(profile, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.schedule_time, days(s.days), range(s.startMinute, s.endMinute)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AzSwitch(s.enabled, null)
        IconButton(onEdit) {
            Icon(painterResource(DesignR.drawable.ic_next), stringResource(R.string.schedule_edit, profile), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleDialog(
    initial: ProfileSchedule,
    profiles: List<ProfileSummary>,
    onSave: (ProfileSchedule) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var profileId by rememberSaveable { mutableStateOf(initial.profileId) }
    var days by rememberSaveable { mutableStateOf(initial.days) }
    var start by rememberSaveable { mutableStateOf(initial.startMinute) }
    var end by rememberSaveable { mutableStateOf(initial.endMinute) }
    // Which time is being picked: true for start, false for end.
    var picking by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val problem = when {
        days and Schedules.ALL_DAYS == 0 -> R.string.schedule_need_day
        start == end -> R.string.schedule_need_times
        else -> null
    }
    AzDialog(
        title = stringResource(if (initial.id == 0L) R.string.schedule_add else R.string.schedule_edit_title),
        confirmLabel = stringResource(R.string.schedule_save),
        onConfirm = { onSave(initial.copy(profileId = profileId, days = days, startMinute = start, endMinute = end)) },
        onDismiss = onDismiss,
        icon = painterResource(DesignR.drawable.ic_clock),
        dismissLabel = stringResource(R.string.firewall_cancel),
        confirmEnabled = problem == null,
        confirmModifier = Modifier.testTag(ScheduleTags.SAVE),
    ) {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
            Label(R.string.schedule_profile)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                profiles.forEach { p ->
                    AzPickCard(
                        title = p.name,
                        selected = p.id == profileId,
                        onClick = { profileId = p.id },
                        icon = painterResource(DesignR.drawable.ic_user),
                        inset = 0.dp,
                    )
                }
            }
            Label(R.string.schedule_days)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                DayOfWeek.entries.forEach { d ->
                    val bit = 1 shl d.ordinal
                    FilterChip(
                        selected = days and bit != 0,
                        onClick = { days = days xor bit },
                        label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.current.platformLocale)) },
                        modifier = Modifier.testTag(ScheduleTags.day(d)),
                        colors = azFilterChipColors(),
                    )
                }
            }
            TimeRow(R.string.schedule_start, start, ScheduleTags.START) { picking = true }
            TimeRow(R.string.schedule_end, end, ScheduleTags.END, nextDay = end < start) { picking = false }
            problem?.let {
                Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            onDelete?.let {
                TextButton(
                    it,
                    Modifier.testTag(ScheduleTags.DELETE).padding(top = Space.s),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(painterResource(DesignR.drawable.ic_trash), null, Modifier.size(18.dp))
                    Spacer(Modifier.size(Space.s))
                    Text(stringResource(R.string.schedule_delete))
                }
            }
        }
    }
    picking?.let { isStart ->
        val minute = if (isStart) start else end
        val state = rememberTimePickerState(minute / 60, minute % 60)
        AzDialog(
            title = stringResource(if (isStart) R.string.schedule_start else R.string.schedule_end),
            confirmLabel = stringResource(R.string.schedule_ok),
            onConfirm = {
                val m = state.hour * 60 + state.minute
                if (isStart) start = m else end = m
                picking = null
            },
            onDismiss = { picking = null },
            dismissLabel = stringResource(R.string.firewall_cancel),
        ) {
            val accent = AdZero.colors
            TimePicker(
                state,
                Modifier.align(Alignment.CenterHorizontally),
                colors = TimePickerDefaults.colors(
                    clockDialColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    selectorColor = accent.accentFill,
                    clockDialSelectedContentColor = accent.onAccentFill,
                    periodSelectorBorderColor = accent.hairlineStrong,
                    periodSelectorSelectedContainerColor = accent.accentSoft,
                    periodSelectorSelectedContentColor = accent.accentText,
                    timeSelectorSelectedContainerColor = accent.accentSoft,
                    timeSelectorSelectedContentColor = accent.accentText,
                ),
            )
        }
    }
}

@Composable
private fun Label(text: Int) = Text(
    stringResource(text),
    style = MaterialTheme.typography.titleSmall,
    modifier = Modifier.padding(top = Space.m, bottom = Space.xs).semantics { heading() },
)

@Composable
private fun TimeRow(label: Int, minute: Int, tag: String, nextDay: Boolean = false, onClick: () -> Unit) {
    val time = time(minute).let { if (nextDay) stringResource(R.string.schedule_next_day, it) else it }
    Row(
        Modifier.fillMaxWidth().testTag(tag).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(time, style = MaterialTheme.typography.bodyLarge, color = AdZero.colors.accentText)
    }
}

/** "Every day" or "Mon, Tue, Fri" in the device's language. */
@Composable
private fun days(mask: Int): String {
    if (mask and Schedules.ALL_DAYS == Schedules.ALL_DAYS) return stringResource(R.string.schedule_every_day)
    val locale = Locale.current.platformLocale
    return DayOfWeek.entries.filter { mask and (1 shl it.ordinal) != 0 }.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, locale) }
}

@Composable
private fun range(start: Int, end: Int): String {
    val to = time(end).let { if (end < start) stringResource(R.string.schedule_next_day, it) else it }
    return "${time(start)}–$to"
}

private fun time(minute: Int): String =
    LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
