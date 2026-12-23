package app.adzero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.FilterRepository
import app.adzero.data.ScheduleRepository
import app.adzero.data.SettingsRepository
import app.adzero.engine.Category
import app.adzero.firewall.FirewallSupport
import app.adzero.vpn.Health
import app.adzero.vpn.HealthInputs
import app.adzero.vpn.Protection
import app.adzero.vpn.ProtectionHealth
import app.adzero.vpn.ThreatList
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Backs the protection overview: every input is what the service, the settings and the database report. */
@HiltViewModel
class HealthViewModel @Inject constructor(
    protection: Protection,
    settings: SettingsRepository,
    filters: FilterRepository,
    schedules: ScheduleRepository,
) : ViewModel() {
    val health = combine(protection.status, protection.resolvers, settings.settings, filters.blocklists, schedules.automation) { s, r, set, lists, rules ->
        HealthInputs(
            state = s.state,
            privateDnsHost = s.privateDnsHost,
            failuresInARow = s.failuresInARow,
            enabledLists = lists.count { it.enabled },
            resolvers = r,
            protocol = set.primary.protocol.label,
            primary = set.primary.label,
            fallback = set.fallback?.label,
            firewallSupported = FirewallSupport.available,
            firewallOn = set.firewallEnabled,
            firewallRunning = s.firewall != null,
            threats = lists.filter { it.category == Category.MALWARE }.map { ThreatList(it.enabled, it.updatedAt, it.lastError) },
            automationRules = rules.count { it.enabled },
            now = System.currentTimeMillis(),
        )
    }
        .map(ProtectionHealth::assess)
        // The status changes on every lookup; only a different overview redraws.
        .distinctUntilChanged()
        .stateIn<Health?>(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
