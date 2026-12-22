// DRAFT for review. Not compiled, not referenced by any Gradle build. See docs/m2/data-model.md.
//
// Part 1 belongs in :engine (pure JVM, like Filter and DomainSet): the snapshot the forwarder evaluates.
// Part 2 belongs in :core:data (like FilterRepository): concrete classes, no interfaces, as in M1.

// ===================== Part 1: :engine, package app.adzero.engine =====================
package app.adzero.engine

/** The network that protected sockets use for a flow. Wi-Fi rules also cover OTHER (open question N1). */
enum class NetworkKind { WIFI, MOBILE, OTHER, NONE }

/** Block-mask bits, shared by AppRule flags and FirewallProfile.blockUnruled. */
object Mask {
    const val WIFI = 1
    const val MOBILE = 2
    const val ROAMING = 4
    const val SCREEN_OFF = 8
    const val ALL_NETWORKS = WIFI or MOBILE
}

/** Inputs that change while the tunnel runs. Updated by the service from NetworkCallback and the screen receiver. */
data class DeviceState(val network: NetworkKind, val roaming: Boolean, val interactive: Boolean)

enum class FlowVerdict(val blocked: Boolean = false) {
    ALLOWED,

    /** Android could not attribute the flow (UID -1) and the user allows unknown traffic. */
    ALLOWED_UNKNOWN,
    BLOCKED_BY_RULE(true),

    /** The app has no rule and the profile blocks apps without one. */
    BLOCKED_BY_DEFAULT(true),
    BLOCKED_SCREEN_OFF(true),
    BLOCKED_UNKNOWN(true),
}

/**
 * Immutable per-UID policy. Built off the forwarding thread; read on it without locks or I/O.
 *
 * @param masks UID to block mask; shared-UID groups are already merged (union of bits: strictest wins).
 * @param unruled mask for UIDs with no entry, including apps installed after the snapshot was built.
 */
class FirewallPolicy(
    private val masks: Map<Int, Int>,
    private val unruled: Int,
    private val blockUnknown: Boolean,
) {
    fun decide(uid: Int, state: DeviceState): FlowVerdict {
        if (uid < 0) return if (blockUnknown) FlowVerdict.BLOCKED_UNKNOWN else FlowVerdict.ALLOWED_UNKNOWN
        // ponytail: system UIDs (< 10000, e.g. 1000 system, 1051 dns) are never blocked in M2; open question S1.
        if (uid % PER_USER_RANGE < FIRST_APPLICATION_UID) return FlowVerdict.ALLOWED
        val own = masks[uid]
        val mask = own ?: unruled
        val netBit = when (state.network) {
            NetworkKind.MOBILE -> Mask.MOBILE or (if (state.roaming) Mask.ROAMING else 0)
            NetworkKind.WIFI, NetworkKind.OTHER -> Mask.WIFI
            NetworkKind.NONE -> 0
        }
        return when {
            (mask and netBit) != 0 -> if (own != null) FlowVerdict.BLOCKED_BY_RULE else FlowVerdict.BLOCKED_BY_DEFAULT
            !state.interactive && (mask and Mask.SCREEN_OFF) != 0 -> FlowVerdict.BLOCKED_SCREEN_OFF
            else -> FlowVerdict.ALLOWED
        }
    }

    companion object {
        /**
         * Blocks nothing. Used only between a "firewall off" change and the tunnel being re-established in
         * M1's DNS-only mode (proposed: firewall off means no full tunnel, so no forwarding cost and no ICMP loss).
         */
        val OPEN = FirewallPolicy(emptyMap(), 0, blockUnknown = false)

        // android.os.Process values; repeated here because :engine has no Android imports.
        private const val FIRST_APPLICATION_UID = 10_000
        private const val PER_USER_RANGE = 100_000
    }
}

// The spike's Forwarder takes `allowed: (uid: Int) -> Boolean`. In M2 it becomes
//   policy: () -> FirewallPolicy, state: () -> DeviceState
// and stores uid + verdict per flow, so a new snapshot or DeviceState can abort flows that became blocked.

// ===================== Part 2: :core:data, package app.adzero.data =====================
// (Shown in the same file for review only.)

/** One installed package as PackageManager reports it. */
data class InstalledPackage(val packageName: String, val uid: Int, val label: String, val system: Boolean)

/**
 * What the user sees as one app: every package that shares a UID. Rules are per UID, so a group
 * can only be blocked or allowed as a whole.
 */
data class AppGroup(
    val uid: Int,
    val packages: List<InstalledPackage>,
    /** The rule that applies, merged across packages; null when the group follows the profile default. */
    val rule: AppRule?,
    /** True when packages in the group carry different rules (after a restore, or a package joining the group). */
    val conflicting: Boolean,
) {
    val shared get() = packages.size > 1
    val system get() = packages.all { it.system }
}

/**
 * Installed apps, from PackageManager. Needs QUERY_ALL_PACKAGES to see packages without a launcher
 * activity (data-model.md, "Package visibility"). `changes` is a callbackFlow over a runtime receiver
 * for ACTION_PACKAGE_ADDED / REMOVED / REPLACED (data scheme "package"), collected only while needed.
 */
// @Singleton
// class InstalledApps @Inject constructor(@ApplicationContext context: Context) {
//     val packages: Flow<List<InstalledPackage>>   // emits on start and after every change, flowOn(IO)
// }

/**
 * Per-app rules, profiles and the compiled policy. Mirrors FilterRepository: Room flows in, one
 * immutable snapshot out, compiled off the main thread.
 */
// @Singleton
// class FirewallRepository @Inject constructor(
//     private val dao: FirewallDao,
//     private val apps: InstalledApps,
//     private val settings: SettingsRepository,
// ) {
//     val profiles: Flow<List<FirewallProfile>>
//     val activeProfile: Flow<FirewallProfile>               // settings.activeProfileId, falling back to 1
//
//     /** Installed apps grouped by UID with the active profile's rules; backs the app list. */
//     val groups: Flow<List<AppGroup>>
//
//     /** Rules whose package is not installed; shown under "Not installed". */
//     val orphans: Flow<List<AppRule>>
//
//     /** Emits a new snapshot whenever rules, the active profile, installed apps or firewall settings change. */
//     val policy: Flow<FirewallPolicy>                      // OPEN while settings.firewallEnabled is false (see OPEN)
//
//     /** Writes the same flags to every package in the group; all flags false clears the rule. */
//     suspend fun setRule(group: AppGroup, mask: Int)
//     suspend fun setUnruledDefault(mask: Int)
//     suspend fun setActiveProfile(id: Long)
//     suspend fun addProfile(name: String, copyFrom: Long?): Long
//     suspend fun renameProfile(id: Long, name: String)
//     suspend fun deleteProfile(id: Long)                    // not 1; active falls back to 1
//     suspend fun forget(packageName: String)                // remove an orphan's rules in every profile
// }

/** Same as EventLog: Channel(1024, DROP_OLDEST), 500 ms batches, 5,000 rows / 7 days, obeys logActivity. */
// @Singleton
// class FlowLog @Inject constructor(private val dao: FlowEventDao, private val settings: SettingsRepository) {
//     fun record(event: FlowEvent)        // non-blocking; called from the forwarding thread
//     suspend fun writeQueued()
//     fun recentFor(uid: Int): Flow<List<FlowEvent>>
//     fun lastActive(): Flow<Map<Int, Long>>
//     suspend fun clear()
// }

// Settings gains: firewallEnabled = false, blockUnknownTraffic = false, activeProfileId = 1L.
// ProtectionStatus gains: alwaysOn, lockdown (VpnService.isAlwaysOn() / isLockdownEnabled(), API 29,
// readable only inside the service) and per-run counts: flowsAllowed, flowsBlocked, flowsUnknown.
