package app.adzero.feature.activity

import androidx.compose.foundation.layout.Spacer
import app.adzero.design.R as DesignR
import androidx.compose.ui.res.painterResource
import app.adzero.design.Tone
import app.adzero.design.AzIconTile
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.adzero.data.Event
import app.adzero.design.AdZero
import app.adzero.design.ScreenHeader
import app.adzero.design.Space
import app.adzero.design.azFilterChipColors
import app.adzero.design.azGroupItem
import app.adzero.engine.Outcome
import java.text.DateFormat
import java.util.Date
import app.adzero.design.AzDialog
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind

@Composable
fun ActivityScreen(
    events: List<Event>,
    loggingEnabled: Boolean,
    blockedOnly: Boolean,
    onBlockedOnlyChange: (Boolean) -> Unit,
    onSetRule: (domain: String, allow: Boolean) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    /** Replaces the screen header; Clear then moves next to the filter chips. */
    top: (@Composable () -> Unit)? = null,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val time = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        val clear: @Composable () -> Unit = {
            if (events.isNotEmpty()) TextButton(onClear, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
                Text(stringResource(R.string.activity_clear))
            }
        }
        if (top != null) top() else ScreenHeader(stringResource(R.string.activity_title), onBack) { clear() }
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(!blockedOnly, { onBlockedOnlyChange(false) }, { Text(stringResource(R.string.activity_all)) }, colors = azFilterChipColors())
            FilterChip(blockedOnly, { onBlockedOnlyChange(true) }, { Text(stringResource(R.string.activity_blocked_only)) }, colors = azFilterChipColors())
            if (top != null) {
                Spacer(Modifier.weight(1f))
                clear()
            }
        }
        if (!loggingEnabled || events.isEmpty()) {
            Text(
                stringResource(if (loggingEnabled) R.string.activity_empty else R.string.activity_logging_off),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Space.l, vertical = Space.m),
            )
        }
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(top = Space.s, bottom = Space.l)) {
            itemsIndexed(events, key = { _, it -> it.id }) { i, event ->
                EventRow(event, time.format(Date(event.time)), Modifier.azGroupItem(i, events.size, 64.dp)) { selected = event.domain }
            }
        }
    }

    selected?.let { domain ->
        AzDialog(
            title = domain,
            confirmLabel = stringResource(R.string.activity_allow),
            onConfirm = { onSetRule(domain, true); selected = null },
            onDismiss = { selected = null },
            text = stringResource(R.string.activity_rule_body),
            icon = painterResource(DesignR.drawable.ic_shield),
        ) {
            AzButton(stringResource(R.string.activity_block), { onSetRule(domain, false); selected = null }, Modifier.fillMaxWidth(), kind = AzButtonKind.Tonal)
        }
    }
}

@Composable
private fun EventRow(event: Event, time: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp)
            .padding(horizontal = Space.m, vertical = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Decorative: the outcome is written out under the name.
        AzIconTile(
            painterResource(
                when {
                    event.outcome.blocked -> DesignR.drawable.ic_shield
                    event.outcome == Outcome.FAILED -> DesignR.drawable.ic_alert
                    else -> DesignR.drawable.ic_globe
                },
            ),
            tone = when {
                event.outcome.blocked -> Tone.Accent
                event.outcome == Outcome.FAILED -> Tone.Bad
                else -> Tone.Neutral
            },
            size = 36.dp,
        )
        Column(Modifier.weight(1f)) {
            Text(event.domain, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(event.outcome.label),
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    event.outcome.blocked -> AdZero.colors.accentText
                    event.outcome == Outcome.FAILED -> colors.error
                    else -> colors.onSurfaceVariant
                },
            )
        }
        Text(
            time,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant,
        )
    }
}

private val Outcome.label: Int
    @StringRes get() = when (this) {
        Outcome.ALLOWED -> R.string.activity_allowed
        Outcome.ALLOWED_BY_RULE -> R.string.activity_allowed_rule
        Outcome.ALLOWED_BY_ALLOWANCE -> R.string.activity_allowed_allowance
        Outcome.BLOCKED_BY_RULE -> R.string.activity_blocked_rule
        Outcome.BLOCKED_BY_LIST -> R.string.activity_blocked_list
        Outcome.BLOCKED_ALIAS -> R.string.activity_blocked_alias
        Outcome.FAILED -> R.string.activity_failed
    }
