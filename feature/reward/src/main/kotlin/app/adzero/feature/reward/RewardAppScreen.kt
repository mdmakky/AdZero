package app.adzero.feature.reward

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.adzero.data.AdAllowance
import app.adzero.data.AdSession
import app.adzero.data.RewardApp
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space

/** How long the "wait 10 s and try again" line stays after allowing (`architecture.md`, S2 Q3). */
private const val RETRY_NOTICE_MS = 2 * 60_000L

/**
 * One app: its allowance, its ad activity and its settings.
 *
 * @param settings the stored row, or the defaults (`RewardApp(packageName)`) when there is none.
 * @param allowance the active one, or null.
 * @param sessions the last 30 days, newest first; null while loading.
 * @param userBlocks domains of this app's ad networks that a user or profile rule blocks; an allowance never lifts them.
 * @param now wall clock for the countdown; the caller ticks it every minute.
 */
@Composable
fun RewardAppScreen(
    packageName: String,
    settings: RewardApp,
    allowance: AdAllowance?,
    sessions: List<AdSession>?,
    userBlocks: List<String>,
    firewallOn: Boolean,
    now: Long,
    appName: (packageName: String) -> String?,
    familyName: (id: String) -> String,
    icon: AppIconLoader,
    onAllow: (minutes: Int) -> Unit,
    onEndAllowance: () -> Unit,
    onMonitorChange: (Boolean) -> Unit,
    onNotifyChange: (Boolean) -> Unit,
    onOpenSession: (id: Long) -> Unit,
    onBack: () -> Unit,
) {
    val name = appName(packageName) ?: packageName
    var allowing by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(name, onBack)
            Box(Modifier.padding(horizontal = Space.l)) { AppIcon(packageName, icon, 56) }
            if (allowance == null) {
                Body(stringResource(R.string.reward_state_blocked), Modifier.padding(vertical = Space.s))
                Button({ allowing = true }, Modifier.padding(horizontal = Space.l).testTag(RewardTags.allow(packageName))) {
                    Text(stringResource(R.string.reward_allow_15))
                }
            } else {
                val left = minutesLeft(allowance.until, now)
                InfoRow(
                    pluralStringResource(if (firewallOn) R.plurals.reward_state_allowed else R.plurals.reward_state_allowed_all, left, left),
                    stringResource(R.string.reward_allow_own_ad),
                    Modifier.testTag(RewardTags.allowance(packageName)),
                    trailing = { OutlinedButton(onEndAllowance) { Text(stringResource(R.string.reward_end_now)) } },
                )
                if (now - allowance.createdAt < RETRY_NOTICE_MS) Notice(R.string.reward_retry_notice, RewardTags.RETRY_NOTICE)
            }
        }
        item { SectionTitle(stringResource(R.string.reward_app_activity)) }
        when {
            sessions == null -> Unit
            sessions.isEmpty() -> item { Notice(R.string.reward_app_empty, RewardTags.EMPTY) }
            else -> items(sessions, key = { it.id }) { s -> SessionRow(s, now, familyName) { onOpenSession(s.id) } }
        }
        item {
            SectionTitle(stringResource(R.string.reward_settings))
            SwitchRow(stringResource(R.string.reward_monitor), settings.monitor, onMonitorChange, RewardTags.MONITOR)
            SwitchRow(stringResource(R.string.reward_notify), settings.notify, onNotifyChange, RewardTags.NOTIFY)
            SectionTitle(stringResource(R.string.reward_lifts))
            Body(stringResource(R.string.reward_lifts_yes))
            Body(stringResource(R.string.reward_lifts_never))
            userBlocks.forEach { Body(stringResource(R.string.reward_rule_wins, it)) }
        }
    }
    if (allowing) AllowDialog(name, firewallOn, { allowing = false; onAllow(it) }, { allowing = false })
}

/** Networks, finding, count and time, with the confidence as a text chip. */
@Composable
internal fun SessionRow(s: AdSession, now: Long, familyName: (String) -> String, onOpen: () -> Unit) {
    InfoRow(
        networks(familiesOf(s.families), familyName),
        stringResource(R.string.reward_session_line, findingLabel(s.finding), s.blocked, relative(s.lastAt, now)),
        Modifier.testTag(RewardTags.session(s.id)),
        onClick = onOpen,
        trailing = { Chip(confidenceLabel(s.confidence), Modifier.testTag(RewardTags.CONFIDENCE)) },
    )
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, tag: String) {
    Row(
        Modifier.fillMaxWidth().testTag(tag)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = Space.l, vertical = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}
