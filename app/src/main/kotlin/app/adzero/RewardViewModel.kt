package app.adzero

import kotlinx.coroutines.flow.flowOf
import app.adzero.data.FirewallRepository
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.AdAllowance
import app.adzero.data.AllowanceRepository
import app.adzero.data.FilterRepository
import app.adzero.data.InstalledApps
import app.adzero.data.RewardApp
import app.adzero.data.RewardAppSettings
import app.adzero.data.RewardDao
import app.adzero.data.RewardRepository
import app.adzero.engine.AdCatalog
import app.adzero.engine.Category
import app.adzero.engine.Filter
import app.adzero.engine.Outcome
import app.adzero.feature.reward.LabRow
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Backs the "Ads & rewards" screens. Sessions, allowances and verdicts all come from the database or the filter. */
@HiltViewModel
class RewardViewModel @Inject constructor(
    application: Application,
    private val rewards: RewardRepository,
    private val allowances: AllowanceRepository,
    private val appSettings: RewardAppSettings,
    private val catalog: AdCatalog,
    dao: RewardDao,
    filters: FilterRepository,
    private val firewall: FirewallRepository,
    apps: InstalledApps,
) : AndroidViewModel(application) {
    private val whileShown = SharingStarted.WhileSubscribed(5_000)
    private val since24h = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24)
    private val since30d = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)

    /** Wall clock, ticking every minute for the countdowns. */
    val now: StateFlow<Long> = flow { while (true) { emit(System.currentTimeMillis()); delay(60_000) } }
        .stateIn(viewModelScope, whileShown, System.currentTimeMillis())

    val packages = apps.packages

    /** Active allowances, as stored (with `createdAt` for the retry notice). Null while loading. */
    val allowanceRows: StateFlow<List<AdAllowance>?> = combine(dao.allowances(0), now) { rows, t -> rows.filter { it.until > t } }
        .stateIn(viewModelScope, whileShown, null)

    val recent = rewards.recent(since24h).stateIn(viewModelScope, whileShown, null)

    val appChoices = appSettings.apps.stateIn(viewModelScope, whileShown, emptyMap())

    // Compiled once while a screen that needs verdicts is shown, as the privacy screens do.
    val filter: StateFlow<Filter?> = filters.filter.stateIn(viewModelScope, whileShown, null)

    /** Global block rules that cover a catalog host: the app screen names them, because they beat an allowance. */
    // ponytail: global rules only; the active profile's block rules beat an allowance too but are not listed here.
    val userBlocks = filters.rules.map { rules ->
        val hosts = catalog.families.flatMap { it.hosts.keys }
        rules.filter { r -> !r.allow && hosts.any { it == r.domain || it.endsWith(".${r.domain}") || r.domain.endsWith(".$it") } }.map { it.domain }
    }.stateIn(viewModelScope, whileShown, emptyList())


    fun familyName(id: String): String = catalog.families.firstOrNull { it.id == id }?.name ?: id

    fun sessionsOf(uid: Int): Flow<List<app.adzero.data.AdSession>> = rewards.ofApp(uid, since30d)
    fun session(id: Long) = rewards.session(id)
    fun domains(id: Long) = rewards.domains(id)

    /** Why [filter] blocks [domain], or null if it does not. */
    fun blockedBy(filter: Filter, domain: String): String? {
        val v = filter.decide(domain)
        val res = getApplication<Application>()
        return when (v.outcome) {
            Outcome.BLOCKED_BY_RULE -> res.getString(R.string.reward_source_rule)
            Outcome.BLOCKED_BY_LIST, Outcome.BLOCKED_ALIAS -> res.getString(
                when (v.category) {
                    Category.ADS -> R.string.reward_source_ads
                    Category.TRACKERS -> R.string.reward_source_trackers
                    Category.MALWARE -> R.string.reward_source_malware
                    else -> R.string.reward_source_general
                },
            )
            else -> null
        }
    }

    val labApp = MutableStateFlow<String?>(null)

    /** Packages with ad activity in the last 30 days, for the lab's app picker. */
    val labApps = rewards.recent(since30d).map { s -> s.mapNotNull { it.packageName }.distinct().sorted() }
        .stateIn(viewModelScope, whileShown, emptyList())

    /**
     * One row per catalog host, with the verdict the filter gives now. With the firewall off, any allowance applies to
     * every app (R2(b)); with it on, only the chosen app's.
     */
    fun labRows(firewallOn: Boolean): Flow<List<LabRow>?> = combine(filter, allowanceRows, labApp) { f, rows, app ->
        if (f == null || rows == null) return@combine null
        val until = if (firewallOn) rows.firstOrNull { it.packageName == app }?.until else rows.maxOfOrNull { it.until }
        catalog.families.flatMap { fam ->
            fam.hosts.map { (host, role) ->
                val v = f.decide(host)
                LabRow(fam.id, role, host, v, until?.takeIf { v.liftable })
            }
        }
    }

    /** The firewall's block bits ([Mask]) for the picked app in the active profile; 0 with the firewall off or no app picked. */
    fun labFirewall(firewallOn: Boolean): Flow<Int> =
        if (!firewallOn) flowOf(0)
        else combine(firewall.groups, firewall.activeProfile, labApp) { groups, profile, app ->
            app?.let { p -> groups.find { g -> g.packages.any { it.packageName == p } } }?.let { it.mask ?: profile.blockUnruled } ?: 0
        }

    fun settingsOf(choices: Map<String, RewardApp>, packageName: String) = choices[packageName] ?: RewardApp(packageName)

    fun allow(packageName: String, minutes: Int) = viewModelScope.launch { allowances.allow(packageName, minutes) }
    fun revoke(packageName: String) = viewModelScope.launch { allowances.revoke(packageName) }
    fun setMonitor(packageName: String, on: Boolean) = viewModelScope.launch { appSettings.setMonitor(packageName, on) }
    fun setNotify(packageName: String, on: Boolean) = viewModelScope.launch { appSettings.setNotify(packageName, on) }
}
