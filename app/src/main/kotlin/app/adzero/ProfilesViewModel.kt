package app.adzero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.FirewallRepository
import app.adzero.data.ProfileRepository
import app.adzero.data.ProfileTemplate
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
) : ViewModel() {
    private val whileShown = SharingStarted.WhileSubscribed(5_000)

    /** Null until loaded. */
    val all = profiles.profiles().stateIn(viewModelScope, whileShown, null)

    fun domainRules(id: Long) = profiles.domainRules(id)

    fun create(name: String, template: ProfileTemplate) = run { profiles.create(name, template) }
    fun rename(id: Long, name: String) = run { profiles.rename(id, name) }
    fun duplicate(id: Long, name: String) = run { profiles.duplicate(id, name) }
    fun delete(id: Long) = run { profiles.delete(id) }
    fun setActive(id: Long) = run { profiles.setActive(id) }
    fun setUnruledDefault(id: Long, mask: Int) = run { firewall.setUnruledDefault(mask, id) }
    fun putDomainRule(id: Long, domain: String, allow: Boolean) = run { profiles.putDomainRule(id, domain, allow) }
    fun removeDomainRule(id: Long, domain: String) = run { profiles.removeDomainRule(id, domain) }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
