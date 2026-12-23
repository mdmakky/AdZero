package app.adzero.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/**
 * Profiles: list, create, rename, duplicate, delete, switch, and their domain rules. Which profile is active
 * comes from [FirewallRepository.activeProfile] (stored `activeProfileId`, falling back to profile 1).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ProfileRepository @Inject constructor(
    private val dao: ProfileDao,
    private val firewall: FirewallRepository,
    private val settings: SettingsRepository,
    private val schedules: ScheduleRepository,
) {
    private val activeId = firewall.activeProfile.map { it.id }.distinctUntilChanged()

    /** Every profile, oldest first, with the active one marked. */
    fun profiles(): Flow<List<ProfileSummary>> = activeId.flatMapLatest(dao::summaries)

    /** The active profile's domain rules: domain to true (allow) or false (block). Beats the global rules. */
    val activeDomainRules: Flow<Map<String, Boolean>> = activeId.flatMapLatest(dao::domainRules)
        .map { rules -> rules.associate { it.domain to it.allow } }

    /** A new profile with its template's starter app rules (none for Home and Custom). */
    suspend fun create(name: String, template: ProfileTemplate): Long =
        dao.insert(FirewallProfile(name = name, template = template, createdAt = System.currentTimeMillis()))
            .also { firewall.seedTemplate(it, template) }

    suspend fun rename(id: Long, name: String) = dao.rename(id, name)

    /** Copies the profile, its unruled default, app rules and domain rules in one transaction. */
    suspend fun duplicate(id: Long, name: String): Long = dao.duplicate(id, name, System.currentTimeMillis())

    /** No-op for profile 1. Deleting the active profile switches to profile 1 first. */
    suspend fun delete(id: Long) {
        if (id == FirewallProfile.DEFAULT_ID) return
        if (activeId.first() == id) settings.setActiveProfileId(FirewallProfile.DEFAULT_ID)
        dao.delete(id)
    }

    /**
     * A [manual] choice (app, Quick Settings tile) holds until the next schedule boundary (D6); with no schedule
     * there is no hold. The scheduler passes `manual = false` through [ScheduleRepository.apply] instead.
     */
    suspend fun setActive(id: Long, manual: Boolean = true) {
        // The hold first: if the process dies between the writes, the old profile stays rather than being overridden.
        if (manual) {
            // M7: with automation on, the hold also lasts until the applying rule changes (no schedule: only that).
            val boundary = schedules.state().nextBoundary?.toEpochMilli()
            val until = boundary ?: if (schedules.automationEnabled()) Long.MAX_VALUE else 0
            settings.setManualHold(until, schedules.automationKey())
        }
        settings.setActiveProfileId(id)
    }

    fun domainRules(profileId: Long): Flow<List<ProfileRule>> = dao.domainRules(profileId)

    suspend fun putDomainRule(profileId: Long, domain: String, allow: Boolean) = dao.putDomainRule(ProfileRule(profileId, domain, allow))

    suspend fun removeDomainRule(profileId: Long, domain: String) = dao.removeDomainRule(profileId, domain)
}
