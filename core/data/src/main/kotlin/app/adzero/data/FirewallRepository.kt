package app.adzero.data

import app.adzero.engine.FirewallPolicy
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * What the user sees as one app: every package that shares a UID. Rules are enforced per UID, so a group
 * can only be blocked or allowed as a whole.
 */
data class AppGroup(
    val uid: Int,
    /** Sorted by label; never empty. */
    val packages: List<InstalledPackage>,
    /** Union of the packages' block bits; null when no package has a rule, so the group follows the profile default. */
    val mask: Int?,
    /** True when packages in the group carry different rules (after a restore, or a package joining the group). */
    val conflicting: Boolean,
) {
    val label get() = packages.first().label
    val shared get() = packages.size > 1
    val system get() = packages.all { it.system }
}

/** Per-app rules of the active profile (or of one named profile, for the editor), and the [FirewallPolicy] compiled from them. Mirrors [FilterRepository]. */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class FirewallRepository @Inject constructor(
    private val dao: FirewallDao,
    private val apps: InstalledApps,
    private val settings: SettingsRepository,
) {
    // An empty list means the first PackageManager load has not finished; compiling it would briefly
    // treat every ruled app as unruled.
    private val packages = apps.packages.filter { it.isNotEmpty() }

    /** The profile named by `activeProfileId`, or profile 1 when that row does not exist. */
    val activeProfile: Flow<FirewallProfile> = combine(
        dao.profiles(),
        settings.settings.map { it.activeProfileId }.distinctUntilChanged(),
    ) { all, id ->
        all.find { it.id == id } ?: all.find { it.id == FirewallProfile.DEFAULT_ID } ?: FirewallProfile(FirewallProfile.DEFAULT_ID, "Default")
    }.distinctUntilChanged()

    // The profile and its rules arrive as one value, so a switch never pairs one profile's default with
    // another profile's rules, and emits one policy instead of one per upstream.
    private val profileRules = activeProfile.flatMapLatest { p -> dao.rules(p.id).map { p to it } }
    private val rules = profileRules.map { it.second }

    /** Installed apps grouped by UID with the active profile's rules, sorted by label. */
    val groups: Flow<List<AppGroup>> = combine(packages, rules, ::groupsOf).flowOn(Dispatchers.Default)

    // Only the settings the policy reads; activeProfileId already arrives through profileRules.
    private val firewallSettings = settings.settings.distinctUntilChanged { a, b ->
        a.firewallEnabled == b.firewallEnabled && a.blockUnknownTraffic == b.blockUnknownTraffic
    }

    /** Rules whose package is not installed; shown under "Not installed". */
    val orphans: Flow<List<AppRule>> = combine(packages, rules, ::orphansOf)

    /** [groups] of profile [profileId], which need not be the active one (the profile editor's app list). */
    fun groupsIn(profileId: Long): Flow<List<AppGroup>> = combine(packages, dao.rules(profileId), ::groupsOf).flowOn(Dispatchers.Default)

    /** [orphans] of profile [profileId]. */
    fun orphansIn(profileId: Long): Flow<List<AppRule>> = combine(packages, dao.rules(profileId), ::orphansOf)

    /** The unruled default of profile [profileId]; emits nothing while that profile does not exist. */
    fun unruledIn(profileId: Long): Flow<Int> =
        dao.profiles().map { all -> all.find { it.id == profileId }?.blockUnruled }.filterNotNull().distinctUntilChanged()

    /** A new snapshot whenever rules, the profile, installed apps or firewall settings change; [FirewallPolicy.OPEN] while the firewall is off. */
    val policy: Flow<FirewallPolicy> = combine(packages, profileRules, firewallSettings) { installed, (profile, all), s ->
        policyOf(groupsOf(installed, all), profile, s)
    }.flowOn(Dispatchers.Default)

    /**
     * Writes [mask] to every package of [uid]'s group. 0 is an explicit "allow", which beats a blocking
     * profile default; [clearRule] makes the group follow the default again. No-op for a UID with no visible package.
     */
    suspend fun setRule(uid: Int, mask: Int, profileId: Long? = null) {
        val names = packagesOf(uid)
        if (names.isEmpty()) return
        val now = System.currentTimeMillis()
        val id = profileId ?: activeProfile.first().id
        dao.put(names.map { AppRule.of(id, it, mask, now) })
    }

    /** Removes [uid]'s rule, so its group follows the profile default. */
    suspend fun clearRule(uid: Int, profileId: Long? = null) {
        val names = packagesOf(uid)
        if (names.isNotEmpty()) dao.clear(profileId ?: activeProfile.first().id, names)
    }

    private fun packagesOf(uid: Int) = apps.packages.value.filter { it.uid == uid }.map { it.packageName }

    /** The block mask for apps without their own rule, in [profileId] or the active profile. Includes apps installed later. */
    suspend fun setUnruledDefault(mask: Int, profileId: Long? = null) =
        dao.setUnruledDefault(profileId ?: activeProfile.first().id, mask)

    /** How many apps [template] would block on this phone, for the new-profile preview. */
    fun templateApps(template: ProfileTemplate): Int = TemplateRules.uids(template, apps.packages.value).size

    /** Writes [template]'s starter rules into a new profile. */
    suspend fun seedTemplate(profileId: Long, template: ProfileTemplate) {
        val rules = TemplateRules.rules(profileId, template, apps.packages.value, System.currentTimeMillis())
        if (rules.isNotEmpty()) dao.put(rules)
    }

    /** Forgets an uninstalled package's rules in every profile. */
    suspend fun removeUninstalled(packageName: String) = dao.forget(packageName)
}

internal fun groupsOf(packages: List<InstalledPackage>, rules: List<AppRule>): List<AppGroup> {
    val masks = rules.associate { it.packageName to it.mask }
    return packages.groupBy { it.uid }.map { (uid, members) ->
        val own = members.map { masks[it.packageName] }
        val sorted = members.sortedBy { it.label.lowercase() }
        AppGroup(
            uid = uid,
            packages = sorted,
            // Strictest wins: a block bit on any package applies to the whole UID.
            mask = own.filterNotNull().takeIf { it.isNotEmpty() }?.reduce(Int::or),
            conflicting = own.distinct().size > 1,
        )
    }.sortedBy { it.label.lowercase() }
}

internal fun orphansOf(installed: List<InstalledPackage>, rules: List<AppRule>): List<AppRule> {
    val names = installed.mapTo(HashSet()) { it.packageName }
    return rules.filter { it.packageName !in names }
}

internal fun policyOf(groups: List<AppGroup>, profile: FirewallProfile, settings: Settings): FirewallPolicy {
    if (!settings.firewallEnabled) return FirewallPolicy.OPEN
    val masks = groups.mapNotNull { g -> g.mask?.let { g.uid to it } }.toMap()
    return FirewallPolicy(masks, profile.blockUnruled, settings.blockUnknownTraffic)
}
