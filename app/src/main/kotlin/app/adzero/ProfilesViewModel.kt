package app.adzero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.FirewallRepository
import app.adzero.data.ProfileRepository
import app.adzero.data.ProfileSchedule
import app.adzero.data.ProfileTemplate
import app.adzero.data.ScheduleRepository
import app.adzero.vpn.ScheduleAlarm
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Backs the profile list, the profile editor and the profile chip. */
@HiltViewModel
class ProfilesViewModel @Inject constructor(
    private val profiles: ProfileRepository,
    private val firewall: FirewallRepository,
    private val scheduleRows: ScheduleRepository,
    private val alarm: ScheduleAlarm,
) : ViewModel() {
    private val whileShown = SharingStarted.WhileSubscribed(5_000)

    /** Null until loaded. */
    val all = profiles.profiles().stateIn(viewModelScope, whileShown, null)

    fun domainRules(id: Long) = profiles.domainRules(id)

    /** Null until loaded. */
    val schedules = scheduleRows.schedules.stateIn(viewModelScope, whileShown, null)

    /** Every edit re-arms the alarm at once, from scratch (M5 LA). */
    fun saveSchedule(s: ProfileSchedule) = run { scheduleRows.put(s); alarm.sync() }
    fun deleteSchedule(id: Long) = run { scheduleRows.delete(id); alarm.sync() }

    /** M7. Null until loaded. */
    val automation = scheduleRows.automation.stateIn(viewModelScope, whileShown, null)
    val signals = app.adzero.data.AutomationSignals.current

    /** A null profile removes the condition's rule. Applies at once, like a schedule edit. */
    fun setAutomation(t: app.adzero.engine.Trigger, profileId: Long?) = run {
        val existing = automation.value?.find { it.condition == t }
        if (profileId == null) existing?.let { scheduleRows.deleteAutomation(it.id) } else scheduleRows.putAutomation(app.adzero.data.AutomationRule(condition = t, profileId = profileId))
        alarm.sync()
    }

    fun create(name: String, template: ProfileTemplate) = run { profiles.create(name, template) }
    fun templateApps(template: ProfileTemplate) = firewall.templateApps(template)
    fun rename(id: Long, name: String) = run { profiles.rename(id, name) }
    fun duplicate(id: Long, name: String) = run { profiles.duplicate(id, name) }
    // Deleting a profile deletes its schedules (foreign key), so the alarm follows.
    fun delete(id: Long) = run { profiles.delete(id); alarm.sync() }
    fun setActive(id: Long) = run { profiles.setActive(id) }
    fun setUnruledDefault(id: Long, mask: Int) = run { firewall.setUnruledDefault(mask, id) }
    fun putDomainRule(id: Long, domain: String, allow: Boolean) = run { profiles.putDomainRule(id, domain, allow) }
    fun removeDomainRule(id: Long, domain: String) = run { profiles.removeDomainRule(id, domain) }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
