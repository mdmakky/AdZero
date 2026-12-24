package app.adzero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.FlowLog
import app.adzero.data.InstalledApps
import app.adzero.data.NetworkUsage
import app.adzero.data.PrivacyStats
import app.adzero.data.SettingsRepository
import app.adzero.feature.network.ConnectionsMode
import app.adzero.feature.network.NetRange
import app.adzero.feature.network.NetReport
import app.adzero.feature.network.UsageState
import app.adzero.firewall.FirewallSupport
import app.adzero.vpn.NetCheckId
import app.adzero.vpn.NetStatus
import app.adzero.vpn.NetworkDiagnostics
import app.adzero.vpn.Protection
import app.adzero.vpn.ProtectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Backs the M6 Network screens. Nothing polls: usage loads when a screen asks or the range changes, live
 * connections flow only while a screen collects them, and diagnostics run only on request.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NetworkViewModel @Inject constructor(
    private val usage: NetworkUsage,
    private val stats: PrivacyStats,
    private val flows: FlowLog,
    private val protection: Protection,
    private val diagnostics: NetworkDiagnostics,
    settings: SettingsRepository,
    apps: InstalledApps,
) : ViewModel() {
    private val whileShown = SharingStarted.WhileSubscribed(5_000)
    val packages = apps.packages

    val range = MutableStateFlow(NetRange.TODAY)

    /** Bumped by [refresh], e.g. after returning from the Usage access page. */
    private val reload = MutableStateFlow(0)

    private fun usageFor(r: NetRange): Flow<UsageState> = reload.flatMapLatest {
        flow {
            if (!usage.hasAccess()) {
                emit(UsageState.NoAccess)
                return@flow
            }
            emit(UsageState.Loading)
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val from = today.minusDays(r.days - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
            emit(UsageState.Ready(usage.load(from, System.currentTimeMillis(), zone)))
        }
    }

    val rangeUsage = range.flatMapLatest(::usageFor).stateIn(viewModelScope, whileShown, UsageState.Loading)
    val todayUsage = usageFor(NetRange.TODAY).stateIn(viewModelScope, whileShown, UsageState.Loading)

    fun refresh() {
        reload.value++
    }

    private val shape = combine(protection.status, settings.settings) { s, set ->
        when {
            s.state == ProtectionState.BLOCKED -> ConnectionsMode.BLOCKED
            s.state != ProtectionState.ON -> ConnectionsMode.PROTECTION_OFF
            !(FirewallSupport.available && set.firewallEnabled) -> ConnectionsMode.FIREWALL_OFF
            else -> ConnectionsMode.LIVE
        } to set
    }.distinctUntilChanged()

    val mode = shape.map { it.first }.stateIn(viewModelScope, whileShown, ConnectionsMode.PROTECTION_OFF)

    /** Collecting this makes the firewall take byte snapshots, so only the screens that show it collect it. */
    val connections = protection.connections

    private fun midnight(daysBack: Long = 0) =
        LocalDate.now().minusDays(daysBack).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Null unless the firewall logs connections. */
    val connectionsToday = shape.flatMapLatest { (m, set) ->
        if (set.firewallEnabled && set.logActivity && m != ConnectionsMode.FIREWALL_OFF) flows.verdictCounts(midnight()) else flowOf(null)
    }.stateIn(viewModelScope, whileShown, null)

    val blockedLookupsToday = shape.flatMapLatest { (_, set) ->
        if (!set.logActivity) flowOf(null) else stats.today().let { d -> stats.dayTotals(d, d).map { rows -> rows.filter { it.blocked }.sumOf { it.count } } }
    }.stateIn(viewModelScope, whileShown, null)

    val recent = shape.flatMapLatest { (_, set) -> if (set.logActivity) flows.recent(RECENT) else flowOf(emptyList()) }
        .stateIn(viewModelScope, whileShown, emptyList())

    val report = combine(range, shape) { r, s -> r to s.second }.flatMapLatest { (r, set) ->
        val to = stats.today()
        val from = to - r.days + 1
        val dns = if (set.logActivity) stats.dayTotals(from, to) else flowOf(null)
        val conn = if (set.logActivity && set.firewallEnabled) flows.verdictCounts(midnight(r.days - 1L)) else flowOf(null)
        combine(
            usageFor(r),
            dns,
            stats.topDomains(from, to, blocked = false, limit = TOP),
            stats.topDomains(from, to, blocked = true, limit = TOP),
            conn,
        ) { u, d, allowed, blocked, c ->
            NetReport(from.toLong(), to.toLong(), u, d, if (d == null) emptyList() else allowed, if (d == null) emptyList() else blocked, c)
        }
    }.stateIn<NetReport?>(viewModelScope, whileShown, null)

    val checks = diagnostics.last
    val running = diagnostics.running

    /** All checks, or only the ones that did not pass. Read-only: diagnostics never change a setting. */
    fun runChecks(onlyProblems: Boolean = false) {
        val ids = if (onlyProblems) checks.value.filter { it.status == NetStatus.FAILED || it.status == NetStatus.WARNING }.map { it.id } else NetCheckId.entries
        // Bounded by each check's timeout, so it may outlive the screen.
        viewModelScope.launch { withContext(NonCancellable) { diagnostics.run(ids) } }
    }

    private companion object {
        const val RECENT = 5
        const val TOP = 10
    }
}
