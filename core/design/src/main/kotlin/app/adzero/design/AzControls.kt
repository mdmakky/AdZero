package app.adzero.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

enum class AzButtonKind {
    /** The one main action: accent fill. */
    Primary,

    /** Secondary actions: hairline outline. */
    Ghost,

    /** Confirming a deletion: red fill. */
    Danger,

    /** Soft accent, for actions inside content. */
    Tonal,
}

/** Pill button, 48 dp tall. */
@Composable
fun AzButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: AzButtonKind = AzButtonKind.Primary,
    enabled: Boolean = true,
    icon: Painter? = null,
) {
    val c = AdZero.colors
    val content: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
    val m = modifier.heightIn(min = 48.dp)
    val pad = PaddingValues(horizontal = 22.dp)
    when (kind) {
        AzButtonKind.Ghost -> OutlinedButton(
            onClick, m, enabled, CircleShape,
            border = BorderStroke(1.dp, c.hairlineStrong),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            contentPadding = pad,
        ) { content() }
        else -> Button(
            onClick, m, enabled, CircleShape,
            colors = when (kind) {
                AzButtonKind.Danger -> ButtonDefaults.buttonColors(containerColor = c.dangerFill, contentColor = androidx.compose.ui.graphics.Color.White)
                AzButtonKind.Tonal -> ButtonDefaults.buttonColors(containerColor = c.accentSoft, contentColor = c.accentText)
                else -> ButtonDefaults.buttonColors(containerColor = c.accentFill, contentColor = c.onAccentFill)
            },
            contentPadding = pad,
        ) { content() }
    }
}

/** Small accent pill for in-row actions (Add, Fix, See). Keeps a 48 dp touch target. */
@Composable
fun AzPillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = AdZero.colors
    TextButton(
        onClick, modifier, enabled,
        shape = CircleShape,
        colors = ButtonDefaults.textButtonColors(containerColor = c.accentSoft, contentColor = c.accentText),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

/**
 * Confirmation dialog: icon tile, title, text or custom content, then a ghost dismiss and a filled confirm.
 * Long labels stack, confirm on top.
 */
@Composable
fun AzDialog(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: Painter? = null,
    tone: Tone = Tone.Accent,
    dismissLabel: String? = null,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    /** Extra modifier for the confirm button, e.g. a test tag. */
    confirmModifier: Modifier = Modifier,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(modifier, shape = RoundedCornerShape(Radius.xl), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(start = Space.l, end = Space.l, top = Space.l, bottom = Space.m)) {
                if (icon != null) {
                    AzIconTile(icon, tone = if (destructive) Tone.Bad else tone)
                    Spacer(Modifier.size(Space.m))
                }
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (text != null) {
                    Text(
                        text,
                        Modifier.padding(top = Space.s),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (content != null) {
                    Spacer(Modifier.size(Space.m))
                    content()
                }
                Spacer(Modifier.size(Space.l))
                val confirm: @Composable (Modifier) -> Unit = {
                    AzButton(confirmLabel, onConfirm, it.then(confirmModifier), if (destructive) AzButtonKind.Danger else AzButtonKind.Primary, confirmEnabled)
                }
                val dismiss: @Composable (Modifier) -> Unit = { AzButton(dismissLabel ?: "", onDismiss, it, AzButtonKind.Ghost) }
                val stack = (dismissLabel?.length ?: 0) + confirmLabel.length > STACK_AT
                when {
                    dismissLabel == null -> confirm(Modifier.fillMaxWidth())
                    stack -> Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                        confirm(Modifier.fillMaxWidth())
                        dismiss(Modifier.fillMaxWidth())
                    }
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        dismiss(Modifier.weight(1f))
                        confirm(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** Empty state: icon, what is missing, and at most one action. */
@Composable
fun AzEmpty(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    icon: Painter? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl, vertical = Space.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(28.dp).padding(bottom = 2.dp), tint = MaterialTheme.colorScheme.outline)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body != null) {
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onAction, colors = ButtonDefaults.textButtonColors(contentColor = AdZero.colors.accentText)) { Text(actionLabel) }
        }
    }
}

/** Inline banner for a degraded state, with an optional fix. Never a modal. */
@Composable
fun AzBanner(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    tone: Tone = Tone.Warn,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Space.m),
        shape = RoundedCornerShape(Radius.l),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, AdZero.colors.hairlineStrong),
    ) {
        Row(Modifier.padding(Space.m), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            if (icon != null) AzIconTile(icon, tone = tone, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (actionLabel != null && onAction != null) {
                    TextButton(onAction, contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.textButtonColors(contentColor = AdZero.colors.accentText)) {
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}

/** Snackbar for transient feedback; the action (Undo) uses the accent. */
@Composable
fun AzSnackbar(data: SnackbarData, modifier: Modifier = Modifier) = Snackbar(
    data,
    modifier.padding(horizontal = Space.sm),
    shape = RoundedCornerShape(Radius.m),
    containerColor = MaterialTheme.colorScheme.inverseSurface,
    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    actionColor = MaterialTheme.colorScheme.inversePrimary,
)

/** Navigation bar item colours: soft accent pill, accent icon. */
@Composable
fun azNavigationItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = AdZero.colors.accentText,
    selectedTextColor = MaterialTheme.colorScheme.onSurface,
    indicatorColor = AdZero.colors.accentSoft,
    unselectedIconColor = MaterialTheme.colorScheme.outline,
    unselectedTextColor = MaterialTheme.colorScheme.outline,
)

/** Filter chip colours: selected chips take the soft accent. */
@Composable
fun azFilterChipColors(): SelectableChipColors = FilterChipDefaults.filterChipColors(
    selectedContainerColor = AdZero.colors.accentSoft,
    selectedLabelColor = AdZero.colors.accentText,
    selectedLeadingIconColor = AdZero.colors.accentText,
)

private const val STACK_AT = 26

/** The prototype's segmented switch: equal segments in a pill track, the chosen one raised. */
@Composable
fun AzSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val bg by animateColorAsState(if (on) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, tween(Motion.FAST), label = "seg")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(bg)
                    .selectable(on, role = Role.Tab, onClick = { onSelect(i) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Centered spinner that waits 300 ms before showing, so quick local loads don't flash. */
@Composable
fun AzLoading(modifier: Modifier = Modifier) {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(300); show = true }
    Box(modifier.fillMaxWidth().padding(Space.xl), contentAlignment = Alignment.Center) {
        if (show) CircularProgressIndicator(color = AdZero.colors.accentText)
    }
}
