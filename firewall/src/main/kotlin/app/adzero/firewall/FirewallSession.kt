package app.adzero.firewall

import android.net.ConnectivityManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import app.adzero.engine.DeviceState
import app.adzero.engine.FirewallPolicy
import app.adzero.engine.FlowVerdict
import app.adzero.engine.NetworkKind
import app.adzero.engine.TunnelProcessor
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Live numbers for the UI. */
data class FirewallStatus(val allowed: Long = 0, val refused: Long = 0, val unknownUid: Long = 0, val openFlows: Int = 0)

/** One decided flow, for the flow log. No payloads, no hostnames. */
data class FlowRecord(
    val time: Long,
    val uid: Int,
    val protocol: Int,
    val remote: InetSocketAddress,
    val network: NetworkKind,
    val verdict: FlowVerdict,
    /** M6: a name the same app looked [remote] up as, or null. */
    val domain: String? = null,
)

/**
 * Everything the firewall runs while the full tunnel is up (docs/m2/forwarding-engine.md): the native engine,
 * per-flow decisions, the DNS gate in front of M1's [processor], network tracking and policy re-evaluation.
 *
 * @param write writes one packet to the tun; the same writer M1's processor uses for its replies.
 * @param onFlow every decided flow, called on the decision thread. Must not block.
 * @param live M6 live connections. Published, with fresh byte counts every [SNAPSHOT_MS], only while it has
 *   subscribers: nobody watching means no snapshots and no wakeups.
 * @param domainOf M6 domain hint for a decided flow; must be quick, it runs on the decision thread.
 */
class FirewallSession(
    private val tun: ParcelFileDescriptor,
    private val processor: TunnelProcessor,
    private val write: (ByteArray) -> Unit,
    private val vpn: VpnService,
    private val connectivity: ConnectivityManager,
    private val policy: StateFlow<FirewallPolicy>,
    private val interactive: StateFlow<Boolean>,
    private val dns4: InetAddress,
    private val dns6: InetAddress,
    private val live: MutableStateFlow<List<LiveConnection>> = MutableStateFlow(emptyList()),
    private val domainOf: (uid: Int, address: InetAddress) -> String? = { _, _ -> null },
    private val onFlow: (FlowRecord) -> Unit,
) {
    private val connections = Connections()

    private val mutableStatus = MutableStateFlow(FirewallStatus())
    val status: StateFlow<FirewallStatus> = mutableStatus.asStateFlow()

    private val allowed = AtomicLong()
    private val refused = AtomicLong()
    private val unknown = AtomicLong()
    private val open = OpenFlows()
    private val pending = ConcurrentHashMap<Long, Pair<Int, InetSocketAddress>>() // id to (protocol, remote)

    @Volatile private var upstream = Upstream.NONE

    private fun state() = DeviceState(upstream.kind, upstream.roaming, interactive.value)

    private fun ownerUid(protocol: Int, src: InetSocketAddress, dst: InetSocketAddress) =
        connectivity.getConnectionOwnerUid(protocol, src, dst)

    /** Runs until cancelled. Throws [IOException] when the tun fails, so the service's recovery loop restarts it. */
    suspend fun run(): Unit = coroutineScope {
        lateinit var engine: NativeEngine
        val decisions = Decisions(
            ownerUid = ::ownerUid,
            protect = { fd -> vpn.protect(fd) },
            policy = { policy.value },
            state = ::state,
            dnsServers = setOf(dns4, dns6),
            decided = { id, uid, verdict -> decided(engine, id, uid, verdict) },
        )
        val gate = DnsGate(
            processor = processor,
            ownerUid = ::ownerUid,
            blocked = { uid -> policy.value.decide(uid, state()).blocked },
            ipv6Upstream = { upstream.ipv6 },
            write = write,
        )
        engine = NativeEngine(tun.fd, MTU, dns4, dns6, object : NativeEngine.Listener {
            override fun onNewFlow(id: Long, protocol: Int, src: InetSocketAddress, dst: InetSocketAddress, fd: Int) {
                pending[id] = protocol to dst
                decisions.submit(id, protocol, src, dst, fd)
            }

            override fun onDns(packet: ByteArray) = gate.submit(packet)

            override fun onFlowClosed(id: Long, bytesIn: Long, bytesOut: Long) {
                open.closed(id)
                connections.closed(id, bytesIn, bytesOut)
                publish()
            }

            override fun onFlowBytes(triples: LongArray) = connections.bytes(triples)
        })
        val network = UnderlyingNetwork(
            connectivity,
            onChange = { up ->
                upstream = up
                engine.setNetwork(up.network?.networkHandle ?: 0)
                vpn.setUnderlyingNetworks(up.network?.let { arrayOf(it) })
                reevaluate(engine)
            },
            onLost = { engine.resetUpstream() },
        )
        val running = async(Dispatchers.IO) { engine.run() }
        try {
            launch { combine(policy, interactive) { _, _ -> }.collect { reevaluate(engine) } }
            launch {
                live.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { watched ->
                    while (watched) {
                        live.value = connections.list()
                        engine.snapshot()
                        delay(SNAPSHOT_MS)
                    }
                }
            }
            val result = running.await()
            if (result != 0) throw IOException("Firewall engine stopped: errno ${-result}")
        } finally {
            withContext(NonCancellable) {
                live.value = emptyList()
                network.close()
                decisions.close() // no verdicts arrive while the engine is freed
                engine.close() // stops run() first
                gate.close()
            }
        }
    }

    private fun decided(engine: NativeEngine, id: Long, uid: Int, verdict: FlowVerdict) {
        engine.verdict(id, !verdict.blocked, uid)
        if (verdict.blocked) refused.incrementAndGet() else allowed.incrementAndGet()
        if (uid < 0) unknown.incrementAndGet()
        if (!verdict.blocked) open.opened(id, uid)
        pending.remove(id)?.let { (protocol, remote) ->
            val now = System.currentTimeMillis()
            val domain = if (uid >= 0) domainOf(uid, remote.address) else null
            connections.decided(LiveConnection(id, uid, protocol, remote, upstream.kind, verdict, domain, now, now))
            onFlow(FlowRecord(now, uid, protocol, remote, upstream.kind, verdict, domain))
        }
        publish()
    }

    /** Closes open flows the current policy and device state now block: "block when screen off" must reach old sockets. */
    private fun reevaluate(engine: NativeEngine) {
        val blocked = policy.value.blockedUids(state(), open.uids())
        if (blocked.isNotEmpty()) engine.abortUids(blocked)
    }

    private fun publish() {
        mutableStatus.value = FirewallStatus(allowed.get(), refused.get(), unknown.get(), open.size)
    }

    companion object {
        /** The tun is virtual, so a large MTU means fewer packets per MiB: 11 ms/MiB on an S20 against 17 at 1500. */
        const val MTU = 65_535

        /** How often live byte counts refresh while someone watches. */
        const val SNAPSHOT_MS = 2_000L
    }
}

/** UIDs of allowed flows still open, so a policy change can abort exactly the flows it now blocks. */
class OpenFlows {
    private val uidById = HashMap<Long, Int>()
    private val countByUid = HashMap<Int, Int>()

    val size @Synchronized get() = uidById.size

    @Synchronized fun opened(id: Long, uid: Int) {
        uidById[id] = uid
        countByUid[uid] = (countByUid[uid] ?: 0) + 1
    }

    @Synchronized fun closed(id: Long) {
        val uid = uidById.remove(id) ?: return
        val left = countByUid.getValue(uid) - 1
        if (left == 0) countByUid.remove(uid) else countByUid[uid] = left
    }

    @Synchronized fun uids(): IntArray = countByUid.keys.toIntArray()
}
