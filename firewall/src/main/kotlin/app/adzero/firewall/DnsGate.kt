package app.adzero.firewall

import app.adzero.engine.Asker
import app.adzero.engine.IpPacket
import app.adzero.engine.Protocol
import app.adzero.engine.TunnelProcessor
import app.adzero.engine.transportChecksum
import app.adzero.engine.u16
import app.adzero.engine.u8
import app.adzero.engine.udpReply
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Sits in front of M1's [TunnelProcessor] in firewall mode: refuses DNS for blocked apps and hides AAAA
 * answers while the network underneath has no IPv6. Everything else goes to the processor unchanged.
 *
 * It runs on its own thread, because the owner lookup is a Binder call (up to 16 ms measured on an S20)
 * and must never stall the packet engine that calls [submit].
 *
 * @param ownerUid ConnectivityManager.getConnectionOwnerUid; -1 when unknown.
 * @param blocked whether the firewall blocks this UID right now.
 * @param write writes one packet to the tun.
 */
class DnsGate(
    private val processor: TunnelProcessor,
    private val ownerUid: (protocol: Int, src: InetSocketAddress, dst: InetSocketAddress) -> Int,
    private val blocked: (uid: Int) -> Boolean,
    private val ipv6Upstream: () -> Boolean,
    private val write: (ByteArray) -> Unit,
) : AutoCloseable {
    private val queue = LinkedBlockingQueue<ByteArray>(QUEUE)
    private val worker = thread(name = "dns-gate", isDaemon = true) { work() }

    /** Packets refused because the queue was full: a flood, counted rather than buffered without bound. */
    val overflow = AtomicLong()
    val refused = AtomicLong()
    val aaaaHidden = AtomicLong()

    /** Never blocks. */
    fun submit(packet: ByteArray) {
        if (!queue.offer(packet)) overflow.incrementAndGet()
    }

    override fun close() {
        worker.interrupt()
        worker.join(1_000)
    }

    private fun work() {
        try {
            while (true) handle(queue.take())
        } catch (_: InterruptedException) {
            // closed
        }
    }

    private fun handle(packet: ByteArray) {
        val ip = IpPacket.parse(packet, packet.size) ?: return
        val s = ip.payload
        var asker: Asker? = null
        when {
            ip.protocol == Protocol.UDP && s.size >= 8 + HEADER -> {
                val uid = uid(ip)
                asker = Asker(uid)
                if (blocked(uid)) {
                    refused.incrementAndGet()
                    return write(udpReply(ip, answer(s, rcode = REFUSED)))
                }
                if (!ipv6Upstream() && isAaaaQuery(s)) {
                    aaaaHidden.incrementAndGet()
                    return write(udpReply(ip, answer(s, rcode = 0)))
                }
            }
            // Only a SYN starts a connection; the rest of it belongs to M1's TCP DNS server.
            ip.protocol == Protocol.TCP && s.size >= 20 && u8(s, 13) and (SYN or ACK) == SYN && blocked(uid(ip)) -> {
                refused.incrementAndGet()
                return write(rst(ip))
            }
        }
        processor.onPacket(packet, packet.size, asker)
    }

    private fun uid(ip: IpPacket): Int = try {
        ownerUid(
            ip.protocol,
            InetSocketAddress(InetAddress.getByAddress(ip.src), u16(ip.payload, 0)),
            InetSocketAddress(InetAddress.getByAddress(ip.dst), u16(ip.payload, 2)),
        )
    } catch (_: RuntimeException) {
        -1
    }

    private companion object {
        const val QUEUE = 1_024
        const val HEADER = 12
        const val REFUSED = 5
        const val SYN = 0x02
        const val ACK = 0x10
        const val RST = 0x04

        /** The query in a UDP segment turned into an empty answer with [rcode]; the question is kept. */
        fun answer(s: ByteArray, rcode: Int): ByteArray {
            val msg = s.copyOfRange(8, s.size)
            msg[2] = (u8(msg, 2) or 0x80).toByte() // QR: a response, opcode and RD kept
            msg[3] = (0x80 or rcode).toByte() // RA
            msg.fill(0, 6, HEADER) // no answer, authority or additional records
            return msg
        }

        /** A single-question query for type AAAA. */
        fun isAaaaQuery(s: ByteArray): Boolean {
            if (u8(s, 8 + 2) and 0x80 != 0 || u16(s, 8 + 4) != 1) return false
            var i = 8 + HEADER
            while (i < s.size && u8(s, i) != 0) {
                if (u8(s, i) and 0xC0 != 0) return false // no compression in a question
                i += u8(s, i) + 1
            }
            return i + 2 < s.size && u16(s, i + 1) == 28
        }

        /** RST|ACK answering a SYN: ack = seq + 1, so the app fails at once. */
        fun rst(ip: IpPacket): ByteArray {
            val s = ip.payload
            val seg = ByteBuffer.allocate(20)
                .putShort(u16(s, 2).toShort()).putShort(u16(s, 0).toShort())
                .putInt(0).putInt(ByteBuffer.wrap(s, 4, 4).int + 1)
                .put(0x50).put((RST or ACK).toByte()).putShort(0).putInt(0)
            seg.putShort(16, transportChecksum(ip.dst, ip.src, Protocol.TCP, seg.array()).toShort())
            return IpPacket(ip.dst, ip.src, Protocol.TCP, seg.array()).encode()
        }
    }
}
