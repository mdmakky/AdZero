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
import app.adzero.design.AzSegmented
import app.adzero.design.AzGroup
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzRow
import app.adzero.design.Space
import app.adzero.design.azNavigationItemColors
import app.adzero.design.R as D

/** The four destinations of the navigation bar. Settings opens from Home. */
enum class Tab(val root: String, @param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    Home(MainActivity.HOME, D.drawable.ic_home, R.string.tab_home),
    Protection(MainActivity.PROTECTION, D.drawable.ic_shield, R.string.tab_protection),
    Apps(MainActivity.FIREWALL, D.drawable.ic_apps, R.string.tab_apps),
    Insights(MainActivity.INSIGHTS, D.drawable.ic_insights, R.string.tab_insights),
}

/** Which tab a route belongs to, so the bar shows where you are. */
fun tabOf(route: String?): Tab {
    val r = route ?: return Tab.Home
    return when {
        r == MainActivity.PROTECTION || r.startsWith(MainActivity.FILTERS) || r == MainActivity.ENCRYPTED_DNS ||
            r.startsWith(MainActivity.PROFILES) || r == MainActivity.SCHEDULES || r == MainActivity.AUTOMATION -> Tab.Protection
        r.startsWith(MainActivity.FIREWALL) -> Tab.Apps
        r == MainActivity.INSIGHTS || r.startsWith(MainActivity.PRIVACY) || r.startsWith(MainActivity.NETWORK) ||
            r == MainActivity.ACTIVITY || r.startsWith(MainActivity.REWARD) || r == MainActivity.HEALTH -> Tab.Insights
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

/** The prototype's Insights header: title, then the Privacy · Network · Log switch. */
@Composable
fun InsightsHeader(segment: Int, onSegment: (Int) -> Unit) =
    TabTitle(R.string.tab_insights, D.drawable.ic_insights) {
        AzSegmented(
            listOf(stringResource(R.string.hub_privacy), stringResource(R.string.hub_network), stringResource(R.string.insights_log)),
            segment,
            onSegment,
            Modifier.padding(start = Space.m, end = Space.m, top = Space.m, bottom = Space.s),
        )
    }

/** Ads & rewards, under the Privacy segment. */
@Composable
fun InsightsRewardLink(onOpen: (String) -> Unit) = AzGroup(Modifier.padding(top = Space.l)) {
    row { HubRow(R.string.hub_reward, stringResource(R.string.hub_reward_detail), D.drawable.ic_play) { onOpen(MainActivity.REWARD) } }
}

/** Protection health, under the Network segment. */
@Composable
fun InsightsHealthLink(onOpen: (String) -> Unit) = AzGroup(Modifier.padding(top = Space.l)) {
    row { HubRow(R.string.hub_health, stringResource(R.string.hub_health_detail), D.drawable.ic_check) { onOpen(MainActivity.HEALTH) } }
}

@Composable
private fun HubRow(@StringRes title: Int, detail: String, @DrawableRes icon: Int, onClick: () -> Unit) = AzRow(
    stringResource(title),
    detail = detail,
    lead = { AzLeadIcon(painterResource(icon), tint = AdZero.colors.accentText) },
    chevron = true,
    onClick = onClick,
)

/** Protection tab: what is blocked and how lookups leave, then when to switch. */
@Composable
fun ProtectionHub(dnsLabel: String, activeProfile: String?, onOpen: (String) -> Unit) =
    TabRoot(R.string.tab_protection, D.drawable.ic_shield, R.string.hub_protection_lede) {
        AzGroup(Modifier.padding(top = Space.m)) {
            row { HubRow(R.string.hub_dns, stringResource(R.string.hub_dns_detail, dnsLabel), D.drawable.ic_lock) { onOpen(MainActivity.ENCRYPTED_DNS) } }
            row { HubRow(R.string.hub_filters, stringResource(R.string.hub_filters_detail), D.drawable.ic_list) { onOpen(MainActivity.FILTERS) } }
            row { HubRow(R.string.hub_threats, stringResource(R.string.hub_threats_detail), D.drawable.ic_alert) { onOpen(MainActivity.THREATS) } }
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
    }
