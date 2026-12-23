package app.adzero.feature.reward

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.adzero.data.AdAllowance
import app.adzero.data.AdSession
import app.adzero.data.RewardApp
import app.adzero.design.AzLoading
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzGroup
import app.adzero.design.AzSwitchRow
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.azGroupItem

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
                AzButton(
                    stringResource(R.string.reward_allow_15),
                    { allowing = true },
                    Modifier.padding(horizontal = Space.l, vertical = Space.s).testTag(RewardTags.allow(packageName)),
                )
            } else {
                val left = minutesLeft(allowance.until, now)
                AzGroup(Modifier.padding(top = Space.m)) {
                    row {
                        InfoRow(
                            pluralStringResource(if (firewallOn) R.plurals.reward_state_allowed else R.plurals.reward_state_allowed_all, left, left),
                            stringResource(R.string.reward_allow_own_ad),
                            Modifier.testTag(RewardTags.allowance(packageName)),
                            trailing = { AzButton(stringResource(R.string.reward_end_now), onEndAllowance, kind = AzButtonKind.Ghost) },
                        )
                    }
                }
                if (now - allowance.createdAt < RETRY_NOTICE_MS) Notice(R.string.reward_retry_notice, RewardTags.RETRY_NOTICE)
            }
        }
        item { SectionTitle(stringResource(R.string.reward_app_activity)) }
        when {
            sessions == null -> item { AzLoading() }
            sessions.isEmpty() -> item { Notice(R.string.reward_app_empty, RewardTags.EMPTY) }
            else -> itemsIndexed(sessions, key = { _, it -> it.id }) { i, s ->
                SessionRow(s, now, familyName, Modifier.azGroupItem(i, sessions.size)) { onOpenSession(s.id) }
            }
        }
        item {
            SectionTitle(stringResource(R.string.reward_settings))
            AzGroup(dividerInset = 16.dp) {
                row { AzSwitchRow(stringResource(R.string.reward_monitor), settings.monitor, onMonitorChange, Modifier.testTag(RewardTags.MONITOR)) }
                row { AzSwitchRow(stringResource(R.string.reward_notify), settings.notify, onNotifyChange, Modifier.testTag(RewardTags.NOTIFY)) }
            }
            SectionTitle(stringResource(R.string.reward_lifts))
            Body(stringResource(R.string.reward_lifts_yes))
            Body(stringResource(R.string.reward_lifts_never))
            userBlocks.forEach { Body(stringResource(R.string.reward_rule_wins, it)) }
            Spacer(Modifier.height(Space.l))
        }
    }
    if (allowing) AllowDialog(name, firewallOn, { allowing = false; onAllow(it) }, { allowing = false })
}

/** Networks, finding, count and time, with the confidence as a text chip. */
@Composable
internal fun SessionRow(s: AdSession, now: Long, familyName: (String) -> String, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    InfoRow(
        networks(familiesOf(s.families), familyName),
        stringResource(R.string.reward_session_line, findingLabel(s.finding), s.blocked, relative(s.lastAt, now)),
        modifier.testTag(RewardTags.session(s.id)),
        onClick = onOpen,
        trailing = { Chip(confidenceLabel(s.confidence), Modifier.testTag(RewardTags.CONFIDENCE)) },
    )
}
