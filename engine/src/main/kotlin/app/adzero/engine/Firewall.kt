package app.adzero.engine

/** Android's DNS resolver UID (AID_DNS). Its flows are only allowed to the virtual DNS addresses (checked in :firewall). */
const val AID_DNS = 1051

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

    /** The system resolver tried to reach a DNS server other than AdZero's: Private DNS, which would bypass the filter. */
    BLOCKED_PRIVATE_DNS(true),

    /** Allowed, but VpnService.protect failed, so the flow could not leave without looping into the tunnel. */
    FAILED(true),
}

/**
 * Immutable per-UID policy. Built off the forwarding thread; read on it without locks, I/O or allocation.
 *
 * @param masks UID to block mask; shared-UID groups are already merged (union of bits: strictest wins).
 * @param unruled mask for UIDs with no entry, including apps installed after the snapshot was built.
 */
class FirewallPolicy(masks: Map<Int, Int>, private val unruled: Int, private val blockUnknown: Boolean) {
    // Sorted primitive arrays rather than a Map: a Map lookup boxes the UID on every flow.
    private val uids = masks.keys.sorted().toIntArray()
    private val bits = IntArray(uids.size) { masks.getValue(uids[it]) }

    fun decide(uid: Int, state: DeviceState): FlowVerdict {
        if (uid < 0) return if (blockUnknown) FlowVerdict.BLOCKED_UNKNOWN else FlowVerdict.ALLOWED_UNKNOWN
        // ponytail: system UIDs (< 10000 per user, e.g. 1000 system, 1051 dns) are never blocked in M2; open question S1.
        if (uid % PER_USER_RANGE < FIRST_APPLICATION_UID) return FlowVerdict.ALLOWED
        val i = uids.binarySearch(uid)
        val mask = if (i >= 0) bits[i] else unruled
        val netBit = when (state.network) {
            NetworkKind.MOBILE -> Mask.MOBILE or (if (state.roaming) Mask.ROAMING else 0)
            NetworkKind.WIFI, NetworkKind.OTHER -> Mask.WIFI
            // Unknown, as in the tunnel's first moments: fail closed, as any network it turns out to be.
            NetworkKind.NONE -> Mask.WIFI or Mask.MOBILE or Mask.ROAMING
        }
        return when {
            (mask and netBit) != 0 -> if (i >= 0) FlowVerdict.BLOCKED_BY_RULE else FlowVerdict.BLOCKED_BY_DEFAULT
            !state.interactive && (mask and Mask.SCREEN_OFF) != 0 -> FlowVerdict.BLOCKED_SCREEN_OFF
            else -> FlowVerdict.ALLOWED
        }
    }

    /** UIDs that [decide] blocks in [state]; used to abort open flows when the state or the policy changes. */
    fun blockedUids(state: DeviceState, among: IntArray): IntArray = among.filter { decide(it, state).blocked }.toIntArray()

    companion object {
        /**
         * Blocks nothing. Emitted while the firewall is off; the service then runs M1's DNS-only tunnel and never
         * consults it, but it keeps "off" from ever blocking during the switch.
         */
        val OPEN = FirewallPolicy(emptyMap(), 0, blockUnknown = false)

        // android.os.Process values; repeated here because :engine has no Android imports.
        private const val FIRST_APPLICATION_UID = 10_000
        private const val PER_USER_RANGE = 100_000
    }
}
