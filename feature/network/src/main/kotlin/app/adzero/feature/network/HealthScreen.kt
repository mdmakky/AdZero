package app.adzero.feature.network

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
import androidx.compose.foundation.lazy.items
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
import app.adzero.design.ScreenHeader
import app.adzero.design.Space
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
            Column(Modifier.padding(horizontal = Space.l, vertical = Space.s).testTag(HealthTags.OVERALL)) {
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
                        Overall.PROTECTED -> MaterialTheme.colorScheme.primary
                        Overall.GAPS -> MaterialTheme.colorScheme.tertiary
                        Overall.NOT_PROTECTED -> MaterialTheme.colorScheme.error
                    },
                )
                Small(stringResource(R.string.health_scope))
            }
        }
        items(health.items, key = { it.part }) { HealthRow(it, onAction) }
    }
}

@Composable
private fun HealthRow(h: HealthItem, onAction: (HealthAction) -> Unit) {
    val level = stringResource(
        when (h.level) {
            HealthLevel.OK -> R.string.health_ok
            HealthLevel.WARNING -> R.string.diag_warning
            HealthLevel.OFF -> R.string.health_off
            HealthLevel.UNSUPPORTED -> R.string.diag_unsupported
        },
    )
    Row(
        Modifier.fillMaxWidth().let { m -> h.action?.let { a -> m.clickable { onAction(a) } } ?: m }
            .heightIn(min = 64.dp).padding(horizontal = Space.l, vertical = Space.s)
            .semantics(mergeDescendants = true) { stateDescription = level }.testTag(HealthTags.ITEM),
        horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Text(level, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelLarge, color = h.level.color())
        Column(Modifier.weight(1f)) {
            Text(h.summary, style = MaterialTheme.typography.bodyLarge)
            Small(h.detail)
        }
    }
}

@Composable
private fun HealthLevel.color(): Color = when (this) {
    HealthLevel.OK -> MaterialTheme.colorScheme.primary
    HealthLevel.WARNING -> MaterialTheme.colorScheme.tertiary
    HealthLevel.OFF, HealthLevel.UNSUPPORTED -> MaterialTheme.colorScheme.onSurfaceVariant
}
