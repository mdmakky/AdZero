package app.adzero.firewall

import app.adzero.engine.AID_DNS
import app.adzero.engine.DeviceState
import app.adzero.engine.FirewallPolicy
import app.adzero.engine.FlowVerdict
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Decides each new flow on one thread: owner lookup, policy, then protect for flows that may leave.
 * The packet engine only queues work here. The owner lookup is a Binder call (up to 16 ms on an S20),
 * so it must never run on the engine's thread.
 *
 * @param ownerUid ConnectivityManager.getConnectionOwnerUid; -1 or an exception means unknown.
 * @param protect VpnService.protect for the flow's upstream socket.
 * @param decided the verdict for the engine and the flow log. Called on the decision thread, in submit order.
 */
class Decisions(
    private val ownerUid: (protocol: Int, src: InetSocketAddress, dst: InetSocketAddress) -> Int,
    private val protect: (fd: Int) -> Boolean,
    private val policy: () -> FirewallPolicy,
    private val state: () -> DeviceState,
    private val dnsServers: Set<InetAddress>,
    private val decided: (id: Long, uid: Int, verdict: FlowVerdict) -> Unit,
) : AutoCloseable {
    private class Request(val id: Long, val protocol: Int, val src: InetSocketAddress, val dst: InetSocketAddress, val fd: Int)

    // ponytail: unbounded, but the engine caps open flows (1,024 TCP + 512 UDP), so pending requests are too.
    private val queue = LinkedBlockingQueue<Request>()
    private val worker = thread(name = "firewall-decisions", isDaemon = true) { work() }

    /** Never blocks. */
    fun submit(id: Long, protocol: Int, src: InetSocketAddress, dst: InetSocketAddress, fd: Int) {
        queue.add(Request(id, protocol, src, dst, fd))
    }

    override fun close() {
        worker.interrupt()
        worker.join(1_000)
    }

    private fun work() {
        try {
            while (true) {
                val r = queue.take()
                val uid = try {
                    ownerUid(r.protocol, r.src, r.dst)
                } catch (_: RuntimeException) {
                    -1
                }
                decided(r.id, uid, verdict(uid, r))
            }
        } catch (_: InterruptedException) {
            // closed
        }
    }

    private fun verdict(uid: Int, r: Request): FlowVerdict {
        // The system resolver only talks to AdZero's DNS. Anywhere else is Private DNS (DoT, DoH),
        // which would carry every app's lookups past the filter.
        val verdict = when {
            uid == AID_DNS && r.dst.address !in dnsServers -> FlowVerdict.BLOCKED_PRIVATE_DNS
            else -> policy().decide(uid, state())
        }
        if (verdict.blocked) return verdict
        return if (protect(r.fd)) verdict else FlowVerdict.FAILED
    }
}
