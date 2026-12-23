package app.adzero.feature.network

import androidx.compose.ui.Alignment
import app.adzero.design.R as DesignR
import androidx.compose.ui.res.painterResource
import app.adzero.design.Tone
import app.adzero.design.AzBadge
import app.adzero.design.AzIconTile
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.adzero.design.AdZero
import app.adzero.design.ScreenHeader
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.vpn.Health
import app.adzero.vpn.HealthAction
import app.adzero.vpn.HealthItem
import app.adzero.vpn.HealthLevel
import app.adzero.vpn.Overall

object HealthTags {
    const val OVERALL = "health_overall"
    const val ITEM = "health_item"
}

/** M7 protection overview. [health] null while loading. Each row opens the screen that can change it. */
@Composable
fun ProtectionHealthScreen(health: Health?, onAction: (HealthAction) -> Unit, onBack: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.health_title), onBack) }
        if (health == null) {
            item { Loading() }
            return@LazyColumn
        }
        item {
            val tone = when (health.overall) {
                Overall.PROTECTED -> Tone.Accent
                Overall.GAPS -> Tone.Warn
                Overall.NOT_PROTECTED -> Tone.Bad
            }
            Row(
                Modifier.padding(start = Space.l, end = Space.l, top = Space.s, bottom = Space.l),
                horizontalArrangement = Arrangement.spacedBy(Space.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            AzIconTile(painterResource(DesignR.drawable.ic_shield), tone = tone, size = 52.dp)
            Column(Modifier.weight(1f).testTag(HealthTags.OVERALL)) {
                Text(
                    stringResource(
                        when (health.overall) {
                            Overall.PROTECTED -> R.string.health_protected
                            Overall.GAPS -> R.string.health_gaps
                            Overall.NOT_PROTECTED -> R.string.health_not_protected
                        },
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    color = when (health.overall) {
                        Overall.PROTECTED -> AdZero.colors.ok
                        Overall.GAPS -> AdZero.colors.warn
                        Overall.NOT_PROTECTED -> MaterialTheme.colorScheme.error
                    },
                )
                Small(stringResource(R.string.health_scope))
            }
            }
        }
        itemsIndexed(health.items, key = { _, it -> it.part }) { i, h -> HealthRow(h, onAction, Modifier.azGroupItem(i, health.items.size, 64.dp)) }
    }
}

@Composable
private fun HealthRow(h: HealthItem, onAction: (HealthAction) -> Unit, modifier: Modifier = Modifier) {
    val level = stringResource(
        when (h.level) {
            HealthLevel.OK -> R.string.health_ok
            HealthLevel.WARNING -> R.string.diag_warning
            HealthLevel.OFF -> R.string.health_off
            HealthLevel.UNSUPPORTED -> R.string.diag_unsupported
        },
    )
    Row(
        modifier.fillMaxWidth().let { m -> h.action?.let { a -> m.clickable { onAction(a) } } ?: m }
            .heightIn(min = 64.dp).padding(horizontal = Space.m, vertical = Space.sm)
            .semantics(mergeDescendants = true) { stateDescription = level }.testTag(HealthTags.ITEM),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AzIconTile(painterResource(h.level.icon()), tone = h.level.tone(), size = 36.dp)
        Column(Modifier.weight(1f)) {
            Text(h.summary, style = MaterialTheme.typography.titleMedium)
            Small(h.detail)
        }
        AzBadge(level, tone = h.level.tone())
    }
}

private fun HealthLevel.tone(): Tone = when (this) {
    HealthLevel.OK -> Tone.Accent
    HealthLevel.WARNING -> Tone.Warn
    HealthLevel.OFF, HealthLevel.UNSUPPORTED -> Tone.Neutral
}

private fun HealthLevel.icon(): Int = when (this) {
    HealthLevel.OK -> DesignR.drawable.ic_check
    HealthLevel.WARNING -> DesignR.drawable.ic_alert
    HealthLevel.OFF, HealthLevel.UNSUPPORTED -> DesignR.drawable.ic_info
}
