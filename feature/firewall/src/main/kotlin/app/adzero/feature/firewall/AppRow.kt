package app.adzero.feature.firewall

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.adzero.data.AppGroup
import app.adzero.design.AdZero
import app.adzero.design.Space
import app.adzero.engine.Mask

/** Loads app icons off the main thread; null while loading or when the app has none. */
typealias IconLoader = suspend (packageName: String) -> ImageBitmap?

/** The group's resolved effect in words; never colour alone. */
@Composable
internal fun stateText(group: AppGroup, unruled: Int): String {
    if (!group.blockable) return stringResource(R.string.firewall_system_allowed)
    val words = summary(group.mask ?: unruled).map { stringResource(it) }.joinToString(" · ")
    return if (group.mask == null && unruled != 0) stringResource(R.string.firewall_by_default, words) else words
}

@Composable
internal fun groupLabel(group: AppGroup) =
    if (group.shared) stringResource(R.string.firewall_shared, group.label, group.packages.size - 1) else group.label

/**
 * One app (UID group). Tap opens the detail screen; long press, or the TalkBack custom action, toggles
 * complete blocking. There is no per-row switch: one switch cannot say "Wi-Fi only".
 */
@Composable
internal fun AppRow(
    group: AppGroup,
    unruled: Int,
    icon: IconLoader,
    onClick: () -> Unit,
    onSetRule: (mask: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val blockedEverywhere = group.effective(unruled) and Mask.ALL_NETWORKS == Mask.ALL_NETWORKS
    // Allow is an explicit rule (mask 0), so it also overrides a blocking default.
    val toggle = when {
        !group.blockable -> null
        blockedEverywhere -> stringResource(R.string.firewall_allow_all) to 0
        else -> stringResource(R.string.firewall_block_all) to Mask.ALL_NETWORKS
    }
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = toggle?.first,
                onLongClick = toggle?.let { { onSetRule(it.second) } },
            )
            .semantics {
                if (toggle != null) customActions = listOf(CustomAccessibilityAction(toggle.first) { onSetRule(toggle.second); true })
            }
            .heightIn(min = 60.dp)
            .padding(horizontal = Space.m, vertical = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(group.packages.first().packageName, icon, 40.dp)
        // FlowRow puts the state under the title when both do not fit, e.g. at 200 % font.
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(groupLabel(group), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = Space.s))
            Text(
                stateText(group, unruled),
                style = MaterialTheme.typography.bodySmall,
                color = if (group.effective(unruled) != 0) AdZero.colors.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Decorative: the app's name is always next to it. */
@Composable
internal fun AppIcon(packageName: String, icon: IconLoader, size: Dp) {
    val bitmap by produceState<ImageBitmap?>(null, packageName) { value = icon(packageName) }
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}
