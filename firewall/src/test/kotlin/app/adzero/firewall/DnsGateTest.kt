package app.adzero.firewall

import app.adzero.engine.DnsEngine
import app.adzero.engine.Filter
import app.adzero.engine.IpPacket
import app.adzero.engine.Protocol
import app.adzero.engine.TunnelProcessor
import app.adzero.engine.u16
import app.adzero.engine.u8
import java.io.IOException
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DnsGateTest {
    private val app = InetAddress.getByName("10.215.173.1").address
    private val dns = InetAddress.getByName("10.215.173.2").address
    private val blockedUid = 10_666
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = DnsEngine({ throw IOException("offline") }, Filter(mapOf("ad.example" to false)), { System.nanoTime() / 1_000_000 })
    private val out = LinkedBlockingQueue<ByteArray>()
    private var ipv6 = true
    private val gate = DnsGate(
        processor = TunnelProcessor(scope, engine, { System.nanoTime() / 1_000_000 }, write = out::add),
        ownerUid = { _, src, _ -> if (src.port in 40_000..40_999) blockedUid else 10_100 },
        blocked = { it == blockedUid },
        ipv6Upstream = { ipv6 },
        write = out::add,
    )

    @After fun tearDown() {
        gate.close()
        scope.cancel()
    }

    @Test fun blockedAppGetsRefusedWithItsQueryId() {
        gate.submit(udp(40_001, query("example.com", id = 0x1234)))
        val reply = next()
        assertEquals(0x1234, u16(reply, 0))
        assertEquals(0x80, u8(reply, 2) and 0x80) // a response
        assertEquals(5, u8(reply, 3) and 0xF) // REFUSED, never a cacheable NXDOMAIN
    }

    @Test fun blockedAppTcpSynGetsRst() {
        gate.submit(tcpSyn(40_002, seq = 100))
        val reply = IpPacket.parse(out.poll(2, TimeUnit.SECONDS)!!, 1500)!!
        assertEquals(Protocol.TCP, reply.protocol)
        assertEquals(0x14, u8(reply.payload, 13)) // RST|ACK
        assertEquals(101, ByteBuffer.wrap(reply.payload, 8, 4).int) // ack = seq + 1
    }

    @Test fun allowedAppIsFilteredByM1() {
        gate.submit(udp(50_001, query("ad.example")))
        val reply = next()
        assertEquals(0, u8(reply, 3) and 0xF)
        assertEquals(1, u16(reply, 6)) // M1 answers a blocked domain with 0.0.0.0
    }

    @Test fun aaaaIsAnsweredEmptyWithoutIpv6Underneath() {
        ipv6 = false
        gate.submit(udp(50_002, query("example.com", type = 28)))
        val reply = next()
        assertEquals(0, u8(reply, 3) and 0xF) // NOERROR
        assertEquals(0, u16(reply, 6)) // no answers
        gate.submit(udp(50_003, query("ad.example"))) // A still goes to the filter
        assertEquals(1, u16(next(), 6))
    }

    @Test fun aaaaGoesToTheFilterWithIpv6Underneath() {
        gate.submit(udp(50_004, query("ad.example", type = 28)))
        assertEquals(1, u16(next(), 6))
    }

    @Test fun garbageIsIgnoredWithoutAReply() {
        gate.submit(byteArrayOf(0x45, 0))
        assertNull(out.poll(300, TimeUnit.MILLISECONDS))
    }

    /** The DNS message inside the next UDP reply. */
    private fun next(): ByteArray {
        val ip = IpPacket.parse(out.poll(2, TimeUnit.SECONDS)!!, 1500)!!
        assertEquals(Protocol.UDP, ip.protocol)
        return ip.payload.copyOfRange(8, ip.payload.size)
    }

    private fun udp(port: Int, data: ByteArray): ByteArray {
        val seg = ByteBuffer.allocate(8 + data.size).putShort(port.toShort()).putShort(53).putShort((8 + data.size).toShort()).putShort(0).put(data)
        return IpPacket(app, dns, Protocol.UDP, seg.array()).encode()
    }

    private fun tcpSyn(port: Int, seq: Int): ByteArray {
        val seg = ByteBuffer.allocate(20).putShort(port.toShort()).putShort(53).putInt(seq).putInt(0)
            .put(0x50).put(0x02).putShort(-1).putInt(0)
        return IpPacket(app, dns, Protocol.TCP, seg.array()).encode()
    }

    private fun query(name: String, id: Int = 1, type: Int = 1): ByteArray {
        val b = ByteBuffer.allocate(512).putShort(id.toShort()).putShort(0x0100).putShort(1).putShort(0).putInt(0)
        name.split('.').forEach { b.put(it.length.toByte()).put(it.toByteArray()) }
        b.put(0).putShort(type.toShort()).putShort(1)
        return b.array().copyOf(b.position())
    }
}
