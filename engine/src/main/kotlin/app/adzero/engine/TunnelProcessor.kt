package app.adzero.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Handles packets addressed to AdZero's virtual DNS servers, the only addresses routed into the tunnel.
 * DNS on port 53 is answered; every other port is actively refused so callers fail fast.
 *
 * @param write sends one IP packet back into the tunnel; called from several threads.
 */
class TunnelProcessor(
    private val scope: CoroutineScope,
    private val engine: DnsEngine,
    clock: () -> Long,
    private val write: (ByteArray) -> Unit,
) {
    private val tcp = TcpDnsServer(scope, engine, clock, write)

    /** True while [tick] needs to be called about twice a second. */
    val needsTicks get() = tcp.hasConnections

    fun tick() = tcp.tick()

    fun onPacket(buffer: ByteArray, length: Int) {
        val ip = IpPacket.parse(buffer, length) ?: return
        when (ip.protocol) {
            Protocol.TCP -> tcp.onSegment(ip)
            Protocol.UDP -> onUdp(ip)
        }
    }

    private fun onUdp(ip: IpPacket) {
        val seg = ip.payload
        if (seg.size < 8) return
        val length = u16(seg, 4)
        if (length !in 8..seg.size) return
        if (u16(seg, 2) != DNS_PORT) return write(portUnreachable(ip))
        scope.launch {
            val message = seg.copyOfRange(8, length)
            val reply = engine.resolve(message) ?: return@launch
            write(udpReply(ip, fitToUdp(message, reply)))
        }
    }

    private fun fitToUdp(message: ByteArray, reply: ByteArray): ByteArray {
        if (reply.size <= 512) return reply
        val query = Dns.parseQuery(message)
        return if (reply.size <= minOf(query.udpSize, Dns.MAX_UDP)) reply else Dns.truncated(query, reply)
    }

    internal companion object {
        const val DNS_PORT = 53
    }
}
