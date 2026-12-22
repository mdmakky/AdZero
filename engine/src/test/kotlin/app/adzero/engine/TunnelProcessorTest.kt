package app.adzero.engine

import java.nio.ByteBuffer
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FIN = 1
private const val SYN = 2
private const val RST = 4
private const val ACK = 16

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TunnelProcessorTest {
    private class Net(val scope: TestScope, val v6: Boolean, records: Int = 1) {
        val client = if (v6) ByteArray(16) { 1 } else byteArrayOf(10, 0, 0, 1)
        val server = if (v6) ByteArray(16) { 2 } else byteArrayOf(10, 0, 0, 2)
        var now = 0L
        val out = ArrayDeque<ByteArray>()
        val engine = DnsEngine(
            { q -> reply(q, List(records) { a(Dns.parseQuery(q).name, it) }) },
            Filter(lists = mapOf(Category.GENERAL to DomainSet.of(sequenceOf("ads.com")))), { now },
        )
        val tunnel = TunnelProcessor(scope.backgroundScope, engine, { now }) { out += it }

        fun send(protocol: Int, payload: ByteArray) {
            val p = IpPacket(client, server, protocol, payload).encode()
            tunnel.onPacket(p.copyOf(1500 + p.size), p.size)
            scope.runCurrent()
        }

        /** Next packet out, with its checksums verified. */
        fun next(): IpPacket {
            val raw = out.removeFirst()
            assertTrue("fits the MTU", raw.size <= 1500)
            if (!v6) assertEquals(0, checksum(raw, 0, 20))
            val p = IpPacket.parse(raw, raw.size)!!
            assertArrayEquals(server, p.src)
            assertArrayEquals(client, p.dst)
            if (p.protocol == Protocol.ICMP) assertEquals(0, checksum(p.payload, 0, p.payload.size))
            else assertEquals(0, transportChecksum(p.src, p.dst, p.protocol, p.payload))
            return p
        }

        fun udp(port: Int, data: ByteArray) =
            send(Protocol.UDP, ByteBuffer.allocate(8 + data.size).putShort(4000).putShort(port.toShort()).putShort((8 + data.size).toShort()).putShort(0).put(data).array())

        fun tcp(flags: Int, seq: Int, ack: Int = 0, data: ByteArray = ByteArray(0), port: Int = 53, window: Int = 65535) =
            send(Protocol.TCP, ByteBuffer.allocate(24 + data.size).putShort(5000).putShort(port.toShort()).putInt(seq).putInt(ack)
                .put(0x60).put(flags.toByte()).putShort(window.toShort()).putInt(0).put(2).put(4).putShort(1400).put(data).array())

        /** Handshake; returns the server's first data sequence number. */
        fun connect(seq: Int, window: Int = 65535): Int {
            tcp(SYN, seq, window = window)
            val s = next().payload
            assertEquals(SYN or ACK, u8(s, 13))
            assertEquals(seq + 1, ByteBuffer.wrap(s).getInt(8))
            val start = ByteBuffer.wrap(s).getInt(4) + 1
            tcp(ACK, seq + 1, start, window = window)
            return start
        }
    }

    private fun seqOf(p: IpPacket) = ByteBuffer.wrap(p.payload).getInt(4)
    private fun flagsOf(p: IpPacket) = u8(p.payload, 13)
    private fun dataOf(p: IpPacket) = p.payload.copyOfRange((u8(p.payload, 12) shr 4) * 4, p.payload.size)
    private fun framed(m: ByteArray) = byteArrayOf((m.size shr 8).toByte(), m.size.toByte()) + m

    private fun both(records: Int = 1, block: suspend Net.() -> Unit) {
        for (v6 in listOf(false, true)) runTest { Net(this, v6, records).block() }
    }

    @Test fun udpAllowedAndBlocked() = both {
        for ((name, ttl) in listOf("ok.com" to Dns.MAX_CLIENT_TTL, "ads.com" to Dns.BLOCKED_TTL.toLong())) {
            udp(53, query(name))
            val p = next()
            assertEquals(53, u16(p.payload, 0))
            assertEquals(4000, u16(p.payload, 2))
            assertEquals(ttl, Dns.parseReply(p.payload.copyOfRange(8, p.payload.size)).ttlSeconds)
        }
    }

    @Test fun oversizedUdpIsTruncated() = both(records = 60) {
        udp(53, query("big.com", edns = 4096))
        val dns = next().payload.let { it.copyOfRange(8, it.size) }
        assertTrue(dns[2].toInt() and 0x02 != 0)
        assertEquals(0, dns.answerCount())
    }

    @Test fun otherPortsAreRefused() = both {
        udp(443, ByteArray(20))
        val icmp = next()
        assertEquals(if (v6) Protocol.ICMP6 else Protocol.ICMP, icmp.protocol)
        assertEquals(if (v6) 1 else 3, u8(icmp.payload, 0))
        tcp(SYN, 100, port = 853)
        assertEquals(RST or ACK, flagsOf(next()))
        assertFalse(tunnel.needsTicks)
    }

    @Test fun tcpQuerySplitAcrossSegmentsThenClose() = both {
        val start = connect(-10) // the sequence number wraps during the exchange
        val msg = framed(query("ok.com"))
        tcp(ACK, -9, start, msg.copyOf(5))
        assertEquals(ACK, flagsOf(next()))
        tcp(ACK, -9, start, msg) // retransmission that overlaps and carries the rest
        next()
        val answer = dataOf(next())
        assertEquals(answer.size - 2, u16(answer, 0))
        assertEquals("ok.com", Dns.parseReply(answer.copyOfRange(2, answer.size)).name)

        tcp(FIN or ACK, -9 + msg.size, start + answer.size)
        next()
        assertEquals(FIN or ACK, flagsOf(next()))
        tcp(ACK, -8 + msg.size, start + answer.size + 1)
        assertFalse(tunnel.needsTicks)
    }

    @Test fun tcpLargeReplyRespectsWindowAndRecoversLoss() = both(records = 200) {
        val start = connect(1, window = 2000)
        tcp(ACK, 2, start, framed(query("big.com")), window = 2000)
        next()
        var received = ByteArray(0)
        assertEquals("only one window in flight", 2000, out.sumOf { dataOf(IpPacket.parse(it, it.size)!!).size })
        out.clear() // lose it all
        now += 1000
        tunnel.tick()
        val seqEnd = 2 + framed(query("big.com")).size
        while (out.isNotEmpty()) {
            val p = next()
            assertEquals(start + received.size, seqOf(p))
            received += dataOf(p)
            if (out.isEmpty()) tcp(ACK, seqEnd, start + received.size, window = 2000)
        }
        assertEquals(received.size - 2, u16(received, 0))
        assertEquals(200, received.copyOfRange(2, received.size).answerCount())
    }

    @Test fun tcpIdleAndUnknownConnections() = both {
        connect(1)
        now += 20_000
        tunnel.tick()
        assertTrue(flagsOf(next()) and RST != 0)
        assertFalse(tunnel.needsTicks)
        tcp(ACK, 50, 60)
        assertEquals(RST, flagsOf(next()))
    }

    @Test fun ignoresJunkPackets() = both {
        for (n in 0..60) tunnel.onPacket(ByteArray(60) { if (it == 0) 0x45 else (it * n).toByte() }, n)
        for (n in 0..60) tunnel.onPacket(ByteArray(60) { if (it == 0) 0x60 else (it * n).toByte() }, n)
        send(Protocol.TCP, ByteArray(19)); send(Protocol.UDP, ByteArray(7))
    }
}
