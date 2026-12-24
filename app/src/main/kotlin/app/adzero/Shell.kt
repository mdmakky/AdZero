package app.adzero

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.design.AdZero
import app.adzero.design.AzBadge
import app.adzero.design.AzSegmented
import app.adzero.design.Tone
import app.adzero.design.AzGroup
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzRow
import app.adzero.design.AzSwitchRow
import app.adzero.design.Space
import app.adzero.design.azNavigationItemColors
import app.adzero.design.R as D

/** The four destinations of the navigation bar. Settings opens from Home. */
enum class Tab(val root: String, @param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    Home(MainActivity.HOME, D.drawable.ic_home, R.string.tab_home),
    Blocking(MainActivity.PROTECTION, D.drawable.ic_shield, R.string.tab_blocking),
    Activity(MainActivity.INSIGHTS, D.drawable.ic_insights, R.string.tab_activity),
    Advanced(MainActivity.ADVANCED, D.drawable.ic_sliders, R.string.tab_advanced),
}

/** Which tab a route belongs to, so the bar shows where you are. Route strings never change (links, tiles). */
fun tabOf(route: String?): Tab {
    val r = route ?: return Tab.Home
    return when {
        r == MainActivity.PROTECTION || r.startsWith(MainActivity.FILTERS) || r == MainActivity.ENCRYPTED_DNS -> Tab.Blocking
        r == MainActivity.INSIGHTS || r.startsWith(MainActivity.PRIVACY) || r == MainActivity.ACTIVITY -> Tab.Activity
        r == MainActivity.ADVANCED || r.startsWith(MainActivity.FIREWALL) || r.startsWith(MainActivity.PROFILES) ||
            r == MainActivity.SCHEDULES || r == MainActivity.AUTOMATION || r.startsWith(MainActivity.NETWORK) ||
            r.startsWith(MainActivity.REWARD) || r == MainActivity.HEALTH || r == MainActivity.BANKING || r == MainActivity.KILL_SWITCH -> Tab.Advanced
        else -> Tab.Home
    }
}

@Composable
fun AdZeroNavBar(current: Tab, onSelect: (Tab) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.background) {
        Tab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == current,
                onClick = { onSelect(tab) },
                icon = { Icon(painterResource(tab.icon), null) },
                label = { Text(stringResource(tab.label)) },
                colors = azNavigationItemColors(),
            )
        }
    }
}

/** A tab's root: large title over a faint watermark of the tab icon. */
@Composable
private fun TabRoot(@StringRes title: Int, @DrawableRes mark: Int, @StringRes lede: Int, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = Space.l),
    ) {
        TabTitle(title, mark, Modifier.statusBarsPadding()) {
            Text(
                stringResource(lede),
                Modifier.padding(start = Space.l, end = Space.l, top = Space.s),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        content()
    }
}

/** The tab title and its watermark; [below] sits under the title. */
@Composable
private fun TabTitle(@StringRes title: Int, @DrawableRes mark: Int, modifier: Modifier = Modifier, below: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Icon(
            painterResource(mark),
            null,
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 40.dp, y = (-10).dp)
                .size(168.dp)
                .rotate(-8f)
                .alpha(0.10f),
            tint = AdZero.colors.mark,
        )
        Column(modifier.padding(top = 64.dp)) {
            Text(
                stringResource(title),
                Modifier.padding(horizontal = Space.l).semantics { heading() },
                style = MaterialTheme.typography.displaySmall,
            )
            below()
        }
    }
}

/** The Activity tab header: title, then the Report · Log switch. */
@Composable
fun ActivityHeader(segment: Int, onSegment: (Int) -> Unit) =
    TabTitle(R.string.tab_activity, D.drawable.ic_insights) {
        AzSegmented(
            listOf(stringResource(R.string.activity_report), stringResource(R.string.insights_log)),
            segment,
            onSegment,
            Modifier.padding(start = Space.m, end = Space.m, top = Space.m, bottom = Space.s),
        )
    }

@Composable
private fun HubRow(@StringRes title: Int, detail: String, @DrawableRes icon: Int, onClick: () -> Unit) = AzRow(
    stringResource(title),
    detail = detail,
    lead = { AzLeadIcon(painterResource(icon), tint = AdZero.colors.accentText) },
    chevron = true,
    onClick = onClick,
)

/** Blocking tab: what is blocked, then where lookups go ([dns], the Settings DNS section). */
@Composable
fun BlockingHub(onOpen: (String) -> Unit, dns: @Composable () -> Unit) =
    TabRoot(R.string.tab_blocking, D.drawable.ic_shield, R.string.hub_protection_lede) {
        AzGroup(Modifier.padding(top = Space.m), label = stringResource(R.string.hub_blocked)) {
            row { HubRow(R.string.hub_filters, stringResource(R.string.hub_filters_detail), D.drawable.ic_list) { onOpen(MainActivity.FILTERS) } }
            row { HubRow(R.string.hub_threats, stringResource(R.string.hub_threats_detail), D.drawable.ic_alert) { onOpen(MainActivity.THREATS) } }
        }
        dns()
    }

/** Advanced tab: optional power features, each with one line on what it does. */
@Composable
fun AdvancedHub(
    firewallOn: Boolean,
    activeProfile: String?,
    bankingOn: Boolean,
    pausedFor: String?,
    killSwitchOn: Boolean,
    blocked: Boolean,
    speedOn: Boolean,
    speed: String?,
    onSpeedChange: (Boolean) -> Unit,
    onOpen: (String) -> Unit,
) =
    TabRoot(R.string.tab_advanced, D.drawable.ic_sliders, R.string.hub_advanced_lede) {
        AzGroup(Modifier.padding(top = Space.m), label = stringResource(R.string.hub_per_app)) {
            row {
                AzRow(
                    stringResource(R.string.hub_firewall),
                    detail = stringResource(if (firewallOn) R.string.hub_on else R.string.hub_off),
                    lead = { AzLeadIcon(painterResource(D.drawable.ic_layers), tint = AdZero.colors.accentText) },
                    trailing = { AzBadge(stringResource(R.string.hub_experimental), tone = Tone.Warn) },
                    chevron = true,
                    onClick = { onOpen(MainActivity.FIREWALL) },
                )
            }
            row {
                val detail = when {
                    pausedFor != null -> stringResource(R.string.hub_banking_paused, pausedFor)
                    bankingOn -> stringResource(R.string.hub_on)
                    else -> stringResource(R.string.hub_banking_detail)
                }
                HubRow(R.string.hub_banking, detail, D.drawable.ic_lock) { onOpen(MainActivity.BANKING) }
            }
        }
        AzGroup(label = stringResource(R.string.hub_switch)) {
            row {
                HubRow(R.string.hub_profiles, activeProfile?.let { stringResource(R.string.hub_profiles_detail, it) } ?: stringResource(R.string.hub_profiles_detail_none), D.drawable.ic_user) {
                    onOpen(MainActivity.PROFILES)
                }
            }
            row { HubRow(R.string.hub_automation, stringResource(R.string.hub_automation_detail), D.drawable.ic_bolt) { onOpen(MainActivity.AUTOMATION) } }
            row { HubRow(R.string.hub_schedules, stringResource(R.string.hub_schedules_detail), D.drawable.ic_clock) { onOpen(MainActivity.SCHEDULES) } }
        }
        AzGroup(label = stringResource(R.string.hub_network)) {
            row {
                val detail = when {
                    blocked -> R.string.hub_kill_blocking
                    killSwitchOn -> R.string.hub_on
                    else -> R.string.hub_kill_detail
                }
                HubRow(R.string.hub_kill, stringResource(detail), D.drawable.ic_shield) { onOpen(MainActivity.KILL_SWITCH) }
            }
            row {
                AzSwitchRow(
                    stringResource(R.string.hub_speed),
                    speedOn,
                    onSpeedChange,
                    detail = speed ?: stringResource(R.string.hub_speed_detail),
                    lead = { AzLeadIcon(painterResource(D.drawable.ic_swap), tint = AdZero.colors.accentText) },
                )
            }
            row { HubRow(R.string.hub_network_usage, stringResource(R.string.hub_network_usage_detail), D.drawable.ic_pulse) { onOpen(MainActivity.NETWORK) } }
            row { HubRow(R.string.hub_health, stringResource(R.string.hub_health_detail), D.drawable.ic_check) { onOpen(MainActivity.HEALTH) } }
        }
        AzGroup(label = stringResource(R.string.hub_ads)) {
            row { HubRow(R.string.hub_reward, stringResource(R.string.hub_reward_detail), D.drawable.ic_play) { onOpen(MainActivity.REWARD) } }
        }
    }
