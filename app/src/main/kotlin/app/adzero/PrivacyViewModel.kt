package app.adzero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.FilterRepository
import app.adzero.data.FirewallRepository
import app.adzero.data.FlowLog
import app.adzero.data.InstalledApps
import app.adzero.data.PrivacyStats
import app.adzero.data.ProfileRepository
import app.adzero.engine.Category
import app.adzero.engine.CheckId
import app.adzero.engine.PrivacyScore
import app.adzero.engine.ScoreResult
import app.adzero.feature.privacy.AppConnections
import app.adzero.feature.privacy.PrivacyApp
import app.adzero.feature.privacy.PrivacyData
import app.adzero.feature.privacy.PrivacyRange
import app.adzero.vpn.Diagnostics
import app.adzero.vpn.Protection
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Backs the privacy dashboard, domain and app detail, and the checklist. Every number comes from the database or the service. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PrivacyViewModel @Inject constructor(
    private val stats: PrivacyStats,
    private val filters: FilterRepository,
    private val profiles: ProfileRepository,
    private val firewall: FirewallRepository,
    private val flows: FlowLog,
    private val diagnostics: Diagnostics,
    private val protection: Protection,
    apps: InstalledApps,
) : ViewModel() {
    private val whileShown = SharingStarted.WhileSubscribed(5_000)

    val range = MutableStateFlow(PrivacyRange.TODAY)

    /** First and last day of [range], as `domain_stat.day`. */
    private val days = range.map { val to = stats.today(); to - it.days + 1 to to }

    val packages = apps.packages

    /** Null while loading. */
    val data = days.flatMapLatest { (from, to) ->
        combine(
            stats.dayTotals(from, to),
            stats.topDomains(from, to, category = Category.TRACKERS),
            stats.appCounts(from, to),
            ::PrivacyData,
        )
    }.stateIn<PrivacyData?>(viewModelScope, whileShown, null)

    val activeProfile = firewall.activeProfile.map { it.name }.stateIn(viewModelScope, whileShown, null)

    val checklist = MutableStateFlow<ScoreResult?>(null)
    val running = MutableStateFlow(false)

    init {
        // Android has no callback for its VPN settings, so the running service rereads them and may answer after a run
        // has finished: redo the two checks that depend on them whenever the answer or the results change.
        viewModelScope.launch {
            combine(protection.status.map { it.alwaysOn to it.lockdown }.distinctUntilChanged(), checklist.filterNotNull()) { _, shown -> shown }
                .collect { shown ->
                    val fresh = listOf(CheckId.ALWAYS_ON, CheckId.LOCKDOWN).map { diagnostics.guarded(it) }
                    checklist.value = PrivacyScore.score(shown.checks.map { old -> fresh.find { it.id == old.id } ?: old })
                }
        }
    }

    /** Runs the checks unless a run is in progress. */
    fun runChecks() {
        if (running.value) return
        running.value = true
        viewModelScope.launch {
            try {
                checklist.value = PrivacyScore.score(diagnostics.run())
            } finally {
                running.value = false
            }
        }
    }

    /** The first run, when a screen showing the checklist opens. */
    fun ensureChecks() {
        if (checklist.value == null) runChecks()
    }

    /** Called when a screen showing the checklist resumes: the user may have changed an Android setting meanwhile. */
    fun onReturn() {
        if (checklist.value != null) runChecks()
    }

    /** What the filter decides for [domain] now, with the active profile's rules. */
    fun verdict(domain: String) = filters.filter.map { it.decide(domain) }

    /** M7: which enabled lists name [domain]; read once per screen, off the lookup path. */
    fun listedIn(domain: String) = kotlinx.coroutines.flow.flow { emit(filters.listsContaining(domain).map { it.name }) }

    fun domainDays(domain: String) = combine(days, stats.domainHistory(domain)) { (from, to), all -> all.filter { it.day in from..to } }

    fun appDomains(uid: Int) = days.flatMapLatest { (from, to) -> stats.topDomains(from, to, uid = uid) }

    // ponytail: counted from the app's last 200 flows (FlowLog.recentFor), so a busy app reads low over 7 or 30 days;
    // add a COUNT query on flow_event if that matters.
    fun connections(uid: Int) = combine(days, flows.recentFor(uid)) { (from, _), rows ->
        val since = LocalDate.ofEpochDay(from.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val inRange = rows.filter { it.time >= since }
        AppConnections(allowed = inRange.count { !it.verdict.blocked }.toLong(), refused = inRange.count { it.verdict.blocked }.toLong())
    }

    /** True once the app was seen connecting to port 853 (DNS over TLS); null otherwise, as DoH on 443 cannot be told apart here. */
    fun ownDns(uid: Int) = flows.recentFor(uid).map { rows -> rows.any { it.remotePort == DOT_PORT }.takeIf { it } }

    fun setDomainRule(domain: String, allow: Boolean, profileOnly: Boolean) {
        viewModelScope.launch {
            if (profileOnly) profiles.putDomainRule(firewall.activeProfile.first().id, domain, allow) else filters.setRule(domain, allow)
        }
    }

    private companion object {
        const val DOT_PORT = 853
    }
}

/** The installed app on [uid] as the privacy screens show it; null when no package has that UID. */
internal fun List<app.adzero.data.InstalledPackage>.privacyApp(uid: Int): PrivacyApp? =
    filter { it.uid == uid }.sortedBy { it.label.lowercase() }.takeIf { it.isNotEmpty() }
        ?.let { PrivacyApp(it.first().label, it.first().packageName, it.size) }
