package app.adzero.feature.reward

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.data.AdAllowance
import app.adzero.data.AdSession
import app.adzero.data.DomainStat
import app.adzero.design.AzLoading
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzPillButton
import app.adzero.design.ScreenHeader
import app.adzero.design.azGroupItem
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.engine.AdFinding
import app.adzero.engine.Confidence
import app.adzero.design.AzDialog
import app.adzero.design.Tone
import app.adzero.design.R as DesignR

/**
 * "Ads & rewards": active allowances, then the last 24 hours of ad activity by app.
 *
 * @param allowances active ones, soonest end first; null while loading.
 * @param sessions the last 24 hours, newest first; null while loading.
 * @param activityOn "Keep activity on this phone"; off means there is no history to explain.
 * @param firewallOn off means an allowance covers every app (decision R2(b)).
 * @param now wall clock for the countdowns; the caller ticks it every minute.
 * @param onOpenApp only for rows with a package name: an app removed before it was recorded has no app screen.
 * @param familyName catalog family id to its display name, such as "applovin" to "AppLovin".
 */
@Composable
fun RewardScreen(
    allowances: List<AdAllowance>?,
    sessions: List<AdSession>?,
    activityOn: Boolean,
    firewallOn: Boolean,
    now: Long,
    appName: (packageName: String) -> String?,
    familyName: (id: String) -> String,
    icon: AppIconLoader,
    onAllow: (packageName: String, minutes: Int) -> Unit,
    onEndAllowance: (packageName: String) -> Unit,
    onOpenApp: (uid: Int) -> Unit,
    onOpenHow: () -> Unit,
    onOpenLab: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
) {
    var allowing by rememberSaveable { mutableStateOf<String?>(null) }
    var notRecorded by rememberSaveable { mutableStateOf(false) }
    val allowed = allowances.orEmpty().map { it.packageName }.toSet()
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.reward_title), onBack) { Overflow(onOpenLab) } }
        if (!allowances.isNullOrEmpty()) {
            item { SectionTitle(stringResource(R.string.reward_active)) }
            itemsIndexed(allowances, key = { _, it -> "al-${it.packageName}" }) { i, a ->
                AllowanceRow(a, appName(a.packageName) ?: a.packageName, firewallOn, now, icon, Modifier.azGroupItem(i, allowances.size, 72.dp)) {
                    onEndAllowance(a.packageName)
                }
            }
        }
        when {
            !activityOn -> item {
                Notice(R.string.reward_activity_off, RewardTags.ACTIVITY_OFF)
                AzPillButton(stringResource(R.string.reward_open_settings), onOpenSettings, Modifier.padding(horizontal = Space.l))
            }
            sessions == null -> item { AzLoading() }
            sessions.isEmpty() -> item { Notice(R.string.reward_empty, RewardTags.EMPTY) }
            else -> {
                val (unknown, known) = sessions.partition { it.uid == DomainStat.NO_UID }
                val apps = known.groupBy { it.uid }.values.toList() // keeps newest first
                if (apps.isNotEmpty()) item { SectionTitle(stringResource(R.string.reward_recent)) }
                val count = apps.size + if (unknown.isNotEmpty()) 1 else 0
                itemsIndexed(apps, key = { _, it -> "app-${it.first().uid}" }) { i, group ->
                    Column(Modifier.azGroupItem(i, count, 72.dp)) {
                        val last = group.first()
                        val pkg = last.packageName
                        val name = appLabel(last.uid, pkg, appName)
                        InfoRow(
                            name,
                            stringResource(
                                R.string.reward_app_line,
                                networks(group.flatMap { familiesOf(it.families) }.distinct(), familyName),
                                group.sumOf { it.blocked },
                                relative(last.lastAt, now),
                            ),
                            Modifier.testTag(RewardTags.app(last.uid)),
                            onClick = pkg?.let { { onOpenApp(last.uid) } },
                            leading = { AppIcon(pkg, icon) },
                        )
                        val offer = pkg != null && pkg !in allowed &&
                            last.finding == AdFinding.NOT_LOADED_PROBABLY && last.confidence == Confidence.HIGH
                        if (offer) {
                            AzPillButton(
                                stringResource(R.string.reward_allow_15),
                                { allowing = pkg },
                                Modifier.padding(start = 72.dp, end = Space.m, bottom = Space.s).testTag(RewardTags.allow(pkg!!)),
                            )
                        }
                    }
                }
                if (unknown.isNotEmpty()) {
                    item {
                        InfoRow(
                            stringResource(R.string.reward_app_not_recorded),
                            pluralStringResource(R.plurals.reward_activities, unknown.size, unknown.size),
                            Modifier.azGroupItem(apps.size, count, 72.dp).testTag(RewardTags.NOT_RECORDED),
                            onClick = { notRecorded = true },
                            leading = { AppIcon(null, icon) },
                        )
                    }
                }
            }
        }
        item {
            AzPillButton(
                stringResource(R.string.reward_how_title),
                onOpenHow,
                Modifier.padding(horizontal = Space.l, vertical = Space.m).testTag(RewardTags.HOW),
            )
        }
    }
    allowing?.let { pkg ->
        AllowDialog(appName(pkg) ?: pkg, firewallOn, { allowing = null; onAllow(pkg, it) }, { allowing = null })
    }
    if (notRecorded) {
        AzDialog(
            title = stringResource(R.string.reward_app_not_recorded),
            confirmLabel = stringResource(R.string.reward_ok),
            onConfirm = { notRecorded = false },
            onDismiss = { notRecorded = false },
            text = stringResource(R.string.reward_not_recorded_why),
            icon = painterResource(DesignR.drawable.ic_info),
            tone = Tone.Neutral,
        )
    }
}

/** "Ads allowed · 12 min left". The name wraps rather than truncating at large font sizes. */
@Composable
private fun AllowanceRow(
    a: AdAllowance,
    name: String,
    firewallOn: Boolean,
    now: Long,
    icon: AppIconLoader,
    modifier: Modifier = Modifier,
    onEnd: () -> Unit,
) {
    InfoRow(
        name,
        stringResource(
            if (firewallOn) R.string.reward_allowed_left else R.string.reward_allowed_all_left,
            minutesLeft(a.until, now),
        ),
        modifier.testTag(RewardTags.allowance(a.packageName)).semantics { liveRegion = LiveRegionMode.Polite },
        leading = { AppIcon(a.packageName, icon) },
        trailing = { AzButton(stringResource(R.string.reward_end_now), onEnd, kind = AzButtonKind.Ghost) },
    )
}

@Composable
private fun Overflow(onOpenLab: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.reward_more)) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                { Text(stringResource(R.string.reward_lab_title)) },
                { open = false; onOpenLab() },
                Modifier.testTag(RewardTags.LAB),
            )
        }
    }
}

@Composable
internal fun Notice(text: Int, tag: String) {
    Body(stringResource(text), Modifier.padding(vertical = Space.s).testTag(tag).semantics { liveRegion = LiveRegionMode.Polite })
}

/** The short page behind "How this works": what AdZero can and cannot see. */
@Composable
fun RewardHowScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        ScreenHeader(stringResource(R.string.reward_how_title), onBack)
        listOf(
            R.string.reward_how_sees to R.string.reward_how_sees_body,
            R.string.reward_how_cannot to R.string.reward_how_cannot_body,
            R.string.reward_how_allow to R.string.reward_how_allow_body,
            R.string.reward_how_doh to R.string.reward_how_doh_body,
        ).forEach { (title, body) ->
            SectionTitle(stringResource(title))
            Body(stringResource(body))
        }
        Body(stringResource(R.string.reward_allow_own_ad), Modifier.padding(vertical = Space.l))
    }
}
