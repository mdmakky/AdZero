package app.adzero.engine

import java.nio.ByteBuffer
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The smallest TCP endpoint that can serve DNS (RFC 7766) to apps on this device.
 *
 * Both ends sit on one kernel queue, so there is no congestion control and lost segments are recovered
 * by going back to the last acknowledged byte once a second. All state is guarded by this object's lock.
 */
internal class TcpDnsServer(
    private val scope: CoroutineScope,
    private val engine: DnsEngine,
    private val clock: () -> Long,
    private val write: (ByteArray) -> Unit,
) {
    private data class Peer(val address: List<Byte>, val server: List<Byte>, val port: Int)

    private class Connection(val src: ByteArray, val dst: ByteArray, val port: Int, val clientStart: Int, val mss: Int) {
        val serverStart = Random.nextInt()
        var established = false
        var received = clientStart + 1 // next byte expected from the client
        var acked = serverStart + 1 // first byte the client has not acknowledged
        var sent = serverStart + 1 // next byte to send
        var window = 0
        var input = ByteArray(0)
        var output = ByteArray(0) // unacknowledged bytes, starting at [acked]
        var pending = 0
        var clientDone = false
        var finSent = false
        var lastActivity = 0L
        var lastSend = 0L
    }

    private val connections = HashMap<Peer, Connection>()

    val hasConnections @Synchronized get() = connections.isNotEmpty()

    @Synchronized fun onSegment(ip: IpPacket) {
        val s = ip.payload
        if (s.size < 20) return
        val dataAt = (u8(s, 12) shr 4) * 4
        if (dataAt !in 20..s.size) return
        val flags = u8(s, 13)
        val seq = i32(s, 4)
        val ack = i32(s, 8)
        val peer = Peer(ip.src.asList(), ip.dst.asList(), u16(s, 0))
        var c = connections[peer]

        if (flags and RST != 0) {
            connections.remove(peer)
            return
        }
        if (flags and SYN != 0) {
            if (c == null || c.clientStart != seq) {
                connections.remove(peer)
                if (flags and ACK != 0 || u16(s, 2) != TunnelProcessor.DNS_PORT || connections.size >= MAX_CONNECTIONS) {
                    return refuse(ip, s, flags, seq, ack, 0)
                }
                c = Connection(ip.src, ip.dst, peer.port, seq, mssOf(s, dataAt, ip.isV6))
                connections[peer] = c
            }
            c.window = u16(s, 14)
            c.lastActivity = clock()
            return sendSynAck(c)
        }
        if (c == null || flags and ACK == 0) return refuse(ip, s, flags, seq, ack, s.size - dataAt)

        c.lastActivity = clock()
        c.established = true
        c.window = u16(s, 14)
        onAck(c, ack)
        if (c.finSent && c.output.isEmpty() && ack == c.sent) {
            connections.remove(peer)
            return
        }

        val length = s.size - dataAt
        val overlap = c.received - seq // bytes of this segment already received
        if (length > 0 && overlap in 0 until length && !c.clientDone) {
            c.input += s.copyOfRange(dataAt + overlap, s.size)
            c.received += length - overlap
            if (!readMessages(c)) {
                connections.remove(peer)
                return send(c, RST or ACK)
            }
        }
        if (flags and FIN != 0 && seq + length == c.received && !c.clientDone) {
            c.received++
            c.clientDone = true
        }
        if (length > 0 || flags and FIN != 0) send(c, ACK)
        pump(c)
    }

    /** Resends lost data and drops idle connections. */
    @Synchronized fun tick() {
        val now = clock()
        val idle = connections.values.filter { now - it.lastActivity > IDLE_MS }
        idle.forEach { send(it, RST or ACK) }
        connections.values.removeAll(idle.toSet())
        for (c in connections.values) {
            if (c.sent != c.acked && now - c.lastSend >= RESEND_MS) {
                c.sent = c.acked
                c.finSent = false
                pump(c)
            }
        }
    }

    private fun onAck(c: Connection, ack: Int) {
        val advanced = ack - c.acked
        if (advanced <= 0 || ack - c.sent > 0) return
        val data = minOf(advanced, c.output.size) // the FIN also takes a sequence number
        c.output = c.output.copyOfRange(data, c.output.size)
        c.acked += data
    }

    /** Answers every complete length-prefixed message. False if the client is misbehaving. */
    private fun readMessages(c: Connection): Boolean {
        while (c.input.size >= 2) {
            val length = u16(c.input, 0)
            if (length < Dns.HEADER || c.pending >= MAX_PENDING) return false
            if (c.input.size < 2 + length) break
            val message = c.input.copyOfRange(2, 2 + length)
            c.input = c.input.copyOfRange(2 + length, c.input.size)
            c.pending++
            scope.launch {
                val reply = engine.resolve(message)
                synchronized(this@TcpDnsServer) {
                    c.pending--
                    if (reply != null && reply.size <= Dns.MAX_MESSAGE) {
                        c.output += byteArrayOf((reply.size shr 8).toByte(), reply.size.toByte()) + reply
                    }
                    if (connections.containsValue(c)) pump(c)
                }
            }
        }
        return true
    }

    private fun pump(c: Connection) {
        if (!c.established) return
        while (true) {
            val offset = c.sent - c.acked
            val room = minOf(c.output.size - offset, c.window - offset, c.mss)
            if (room <= 0 || c.finSent) break
            send(c, ACK or PSH, c.output.copyOfRange(offset, offset + room))
            c.sent += room
        }
        val drained = c.sent - c.acked == c.output.size
        if (c.clientDone && c.pending == 0 && drained && !c.finSent) {
            send(c, FIN or ACK)
            c.sent++
            c.finSent = true
        }
    }

    private fun sendSynAck(c: Connection) {
        // Only MSS is offered, so window scaling, SACK and timestamps stay off for the connection.
        val mss = MTU - 20 - if (c.src.size == 16) IpPacket.V6_HEADER else IpPacket.V4_HEADER
        val options = byteArrayOf(2, 4, (mss shr 8).toByte(), mss.toByte())
        write(segment(c.dst, c.src, TunnelProcessor.DNS_PORT, c.port, c.serverStart, c.received, SYN or ACK, options))
    }

    private fun send(c: Connection, flags: Int, data: ByteArray = ByteArray(0)) {
        c.lastSend = clock()
        write(segment(c.dst, c.src, TunnelProcessor.DNS_PORT, c.port, c.sent, c.received, flags, data = data))
    }

    private fun refuse(ip: IpPacket, s: ByteArray, flags: Int, seq: Int, ack: Int, length: Int) {
        val consumed = length + (if (flags and SYN != 0) 1 else 0) + (if (flags and FIN != 0) 1 else 0)
        val reply = if (flags and ACK != 0) {
            segment(ip.dst, ip.src, u16(s, 2), u16(s, 0), ack, 0, RST)
        } else {
            segment(ip.dst, ip.src, u16(s, 2), u16(s, 0), 0, seq + consumed, RST or ACK)
        }
        write(reply)
    }

    private fun segment(
        src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int, seq: Int, ack: Int, flags: Int,
        options: ByteArray = ByteArray(0), data: ByteArray = ByteArray(0),
    ): ByteArray {
        val header = 20 + options.size
        val out = ByteBuffer.allocate(header + data.size)
        out.putShort(srcPort.toShort()).putShort(dstPort.toShort()).putInt(seq).putInt(ack)
        out.put((header / 4 shl 4).toByte()).put(flags.toByte()).putShort(0xFFFF.toShort()).putInt(0)
        out.put(options).put(data)
        out.putShort(16, transportChecksum(src, dst, Protocol.TCP, out.array()).toShort())
        return IpPacket(src, dst, Protocol.TCP, out.array()).encode()
    }

    private fun mssOf(s: ByteArray, end: Int, v6: Boolean): Int {
        var i = 20
        while (i + 1 < end && u8(s, i) != 0) {
            if (u8(s, i) == 1) {
                i++
                continue
            }
            if (u8(s, i) == 2 && i + 3 < end) return u16(s, i + 2).coerceIn(536, if (v6) MTU - 60 else MTU - 40)
            i += u8(s, i + 1).coerceAtLeast(2)
        }
        return 536
    }

    private fun i32(b: ByteArray, i: Int) = u16(b, i) shl 16 or u16(b, i + 2)

    private companion object {
        const val FIN = 1
        const val SYN = 2
        const val RST = 4
        const val PSH = 8
        const val ACK = 16
        const val MTU = 1500
        const val MAX_CONNECTIONS = 128
        const val MAX_PENDING = 32
        const val IDLE_MS = 15_000L
        const val RESEND_MS = 1_000L
    }
}
