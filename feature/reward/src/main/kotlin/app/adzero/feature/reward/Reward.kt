package app.adzero.feature.reward

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.data.DomainStat
import app.adzero.design.AdZero
import app.adzero.design.Space
import app.adzero.engine.AdFinding
import app.adzero.engine.AdRole
import app.adzero.engine.Confidence
import app.adzero.engine.Verdict
import app.adzero.design.AzDialog
import app.adzero.design.R as DesignR
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.RadioButtonDefaults

/** Loads an app icon off the main thread; the same shape as the privacy and firewall screens' loader. */
typealias AppIconLoader = suspend (packageName: String) -> ImageBitmap?

/**
 * One catalog host in the ad network lab, with the verdict the current filter gives it for the picked app.
 *
 * @param allowedUntil wall clock end of an allowance that lifts this block for the picked app, else null.
 */
data class LabRow(val family: String, val role: AdRole, val host: String, val verdict: Verdict, val allowedUntil: Long?)

/** Allowance durations in minutes (decision R4). */
val ALLOW_MINUTES = listOf(5, 15, 60)
const val DEFAULT_ALLOW_MINUTES = 15

/** Stable test tags for the reward screens (`docs/m4/ui-plan.md`). */
object RewardTags {
    const val EMPTY = "reward_empty"
    const val ACTIVITY_OFF = "reward_activity_off"
    const val NOT_RECORDED = "reward_not_recorded"
    const val HOW = "reward_how"
    const val LAB = "reward_lab"
    const val MONITOR = "reward_monitor"
    const val NOTIFY = "reward_notify"
    const val RETRY_NOTICE = "reward_retry_notice"
    const val INFERENCE = "reward_inference"
    const val CONFIDENCE = "reward_confidence"
    const val APP_PICKER = "reward_lab_app"
    const val LAB_SUMMARY = "reward_lab_summary"
    fun allow(packageName: String) = "reward_allow_$packageName"
    fun allowance(packageName: String) = "reward_allowance_$packageName"
    fun app(uid: Int) = "reward_app_$uid"
    fun session(id: Long) = "reward_session_$id"
    fun labRow(host: String) = "reward_lab_row_$host"
}

/** Whole minutes left, rounded up, so "1 min left" shows until the allowance really ends. */
internal fun minutesLeft(until: Long, now: Long): Int = ((until - now + 59_999) / 60_000).toInt().coerceAtLeast(1)

internal fun relative(time: Long, now: Long): String =
    DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS).toString()

/** Never guesses: an unrecorded UID and a removed app have their own names. */
@Composable
internal fun appLabel(uid: Int, packageName: String?, appName: (packageName: String) -> String?): String = when {
    uid == DomainStat.NO_UID -> stringResource(R.string.reward_app_not_recorded)
    packageName == null -> stringResource(R.string.reward_app_unknown, uid)
    else -> appName(packageName) ?: packageName
}

/** "AppLovin, Unity Ads", or "Unlisted ad host" when only an ads list matched. */
@Composable
internal fun networks(families: Collection<String>, familyName: (id: String) -> String): String =
    families.filter { it.isNotEmpty() }.map(familyName).ifEmpty { listOf(stringResource(R.string.reward_unlisted_host)) }
        .joinToString(", ")

internal fun familiesOf(csv: String) = csv.split(',').filter { it.isNotEmpty() }

@Composable
internal fun findingLabel(f: AdFinding) = stringResource(
    when (f) {
        AdFinding.NOT_LOADED_PROBABLY -> R.string.reward_finding_not_loaded
        AdFinding.PARTLY_BLOCKED -> R.string.reward_finding_partly
        AdFinding.ALLOWED -> R.string.reward_finding_allowed
    },
)

@Composable
internal fun confidenceLabel(c: Confidence) = stringResource(
    when (c) {
        Confidence.HIGH -> R.string.reward_confidence_high
        Confidence.MEDIUM -> R.string.reward_confidence_medium
        Confidence.LOW -> R.string.reward_confidence_low
    },
)

/** A text chip: the label carries the meaning, so colour is never the only signal. */
@Composable
internal fun Chip(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = AdZero.colors.accentText,
        modifier = modifier
            .clip(CircleShape)
            .background(AdZero.colors.accentSoft)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 32.dp) else Modifier)
            .padding(horizontal = Space.sm, vertical = 6.dp),
    )
}

/** Decorative: the app's name is always next to it. */
@Composable
internal fun AppIcon(packageName: String?, icon: AppIconLoader, size: Int = 40) {
    val bitmap by produceState<ImageBitmap?>(null, packageName) { value = packageName?.let { icon(it) } }
    Box(Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
internal fun Body(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = Space.l, vertical = Space.xs),
    )
}

/** A row with a title and a detail line, merged so TalkBack reads them together; a trailing button stays its own node. */
@Composable
internal fun InfoRow(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier.semantics(mergeDescendants = true) {})
            .heightIn(min = 56.dp)
            .padding(horizontal = Space.m, vertical = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

/**
 * Asks for how long to allow ads in one app. With the firewall off, it says first that the allowance
 * covers every app (decision R2(b)).
 */
@Composable
internal fun AllowDialog(app: String, firewallOn: Boolean, onAllow: (minutes: Int) -> Unit, onDismiss: () -> Unit) {
    var minutes by rememberSaveable { mutableIntStateOf(DEFAULT_ALLOW_MINUTES) }
    AzDialog(
        title = stringResource(R.string.reward_allow_title, app),
        confirmLabel = stringResource(R.string.reward_allow_confirm, minutes),
        onConfirm = { onAllow(minutes) },
        onDismiss = onDismiss,
        icon = painterResource(DesignR.drawable.ic_play),
        dismissLabel = stringResource(R.string.reward_cancel),
    ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!firewallOn) {
                    Text(
                        stringResource(R.string.reward_allow_all_apps),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = Space.s),
                    )
                }
                Column(Modifier.selectableGroup()) {
                    ALLOW_MINUTES.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().selectable(m == minutes, role = Role.RadioButton) { minutes = m }.heightIn(min = 48.dp),
                            horizontalArrangement = Arrangement.spacedBy(Space.m),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = m == minutes, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = AdZero.colors.accentText))
                            Text(stringResource(R.string.reward_minutes, m), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                Text(
                    stringResource(R.string.reward_allow_own_ad),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Space.s),
                )
            }
    }
}
