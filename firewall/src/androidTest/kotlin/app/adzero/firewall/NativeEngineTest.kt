package app.adzero.firewall

import android.system.Os
import android.system.OsConstants
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.adzero.engine.IpPacket
import app.adzero.engine.Protocol
import app.adzero.engine.transportChecksum
import app.adzero.engine.u16
import app.adzero.engine.u8
import java.io.FileDescriptor
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** The real libadzfwd through JNI, with a socketpair as the tun and a loopback server upstream. No VPN needed. */
@RunWith(AndroidJUnit4::class)
class NativeEngineTest {
    private val tun = FileDescriptor()
    private val app = FileDescriptor()
    private val flows = LinkedBlockingQueue<Pair<Long, InetSocketAddress>>()
    private val dnsPackets = LinkedBlockingQueue<ByteArray>()
    private val closed = LinkedBlockingQueue<Long>()
    private lateinit var engine: NativeEngine
    private lateinit var runner: Thread
    private val client = InetAddress.getByName("10.215.173.1")
    private val dns4 = InetAddress.getByName("10.215.173.2")

    private fun start(allow: Boolean) {
        Os.socketpair(OsConstants.AF_UNIX, OsConstants.SOCK_DGRAM, 0, tun, app)
        engine = NativeEngine(tunFd(), 1500, dns4, InetAddress.getByName("fd4a:6f3c:91d2::2"), object : NativeEngine.Listener {
            override fun onNewFlow(id: Long, protocol: Int, src: InetSocketAddress, dst: InetSocketAddress, fd: Int) {
                flows.add(id to dst)
                engine.verdict(id, allow, 10_123)
            }
            override fun onDns(packet: ByteArray) { dnsPackets.add(packet) }
            override fun onFlowClosed(id: Long, bytesIn: Long, bytesOut: Long) { closed.add(id) }
            override fun onFlowBytes(triples: LongArray) = Unit
        })
        runner = thread(name = "engine") { engine.run() }
    }

    @After fun tearDown() {
        engine.close()
        runner.join(2_000)
        Os.close(app)
        Os.close(tun)
    }

    @Test fun allowedTcpReachesTheServerThroughTheEngine() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 5_000 }
        start(allow = true)
        send(tcp(server.localPort, seq = 1000, flags = SYN))
        val (_, dst) = flows.poll(5, TimeUnit.SECONDS)!!
        assertEquals(server.localPort, dst.port)
        val accepted = server.accept()
        val synAck = nextTcp()
        assertEquals(SYN or ACK, u8(synAck.payload, 13) and 0x3F)
        val serverSeq = ByteBuffer.wrap(synAck.payload, 4, 4).int
        send(tcp(server.localPort, seq = 1001, ack = serverSeq + 1, flags = ACK or PSH, data = "hello".toByteArray()))
        val got = ByteArray(5)
        accepted.getInputStream().read(got)
        assertEquals("hello", String(got))
        accepted.close()
        server.close()
    }

    @Test fun refusedTcpGetsRst() {
        start(allow = false)
        send(tcp(9, seq = 5, flags = SYN))
        assertNotNull(flows.poll(5, TimeUnit.SECONDS))
        val rst = nextTcp()
        assertEquals(RST or ACK, u8(rst.payload, 13) and 0x3F)
        assertEquals(6, ByteBuffer.wrap(rst.payload, 8, 4).int)
    }

    @Test fun dnsGoesToTheListener() {
        start(allow = true)
        val query = ByteArray(20) { 1 }
        val seg = ByteBuffer.allocate(8 + query.size).putShort(40_053.toShort()).putShort(53)
            .putShort((8 + query.size).toShort()).putShort(0).put(query).array()
        send(IpPacket(client.address, dns4.address, Protocol.UDP, seg).encode())
        val p = dnsPackets.poll(5, TimeUnit.SECONDS)!!
        assertEquals(53, u16(IpPacket.parse(p, p.size)!!.payload, 2))
        assertEquals(0L, engine.counters()[NativeEngine.Counter.MALFORMED.ordinal])
    }

    // Decisions and network callbacks run on other threads and can still call in as the session ends (seen on
    // a Galaxy S20 as a crash on a destroyed mutex). Once closed, every call must be a no-op.
    @Test fun callsAfterCloseDoNothing() {
        start(allow = true)
        val query = ByteArray(20) { 1 }
        val seg = ByteBuffer.allocate(8 + query.size).putShort(40_053.toShort()).putShort(53)
            .putShort((8 + query.size).toShort()).putShort(0).put(query).array()
        send(IpPacket(client.address, dns4.address, Protocol.UDP, seg).encode())
        dnsPackets.poll(5, TimeUnit.SECONDS)!! // running
        engine.close()
        engine.verdict(1, true, 10_123)
        engine.setNetwork(0)
        engine.resetUpstream()
        engine.abortUids(intArrayOf(10_123))
        assertEquals(0L, engine.counters().sum())
    }

    private fun tunFd(): Int = android.os.ParcelFileDescriptor.dup(tun).detachFd()

    private fun send(packet: ByteArray) {
        Os.write(app, packet, 0, packet.size)
    }

    private fun nextTcp(): IpPacket {
        val deadline = System.currentTimeMillis() + 5_000
        val buf = ByteArray(65_535)
        Os.fcntlInt(app, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)
        while (System.currentTimeMillis() < deadline) {
            val n = try { Os.read(app, buf, 0, buf.size) } catch (_: android.system.ErrnoException) { Thread.sleep(10); continue }
            val ip = IpPacket.parse(buf, n) ?: continue
            if (ip.protocol == Protocol.TCP) return ip
        }
        throw AssertionError("no TCP packet from the engine")
    }

    private fun tcp(port: Int, seq: Int, ack: Int = 0, flags: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val local = InetAddress.getByName("127.0.0.1")
        val seg = ByteBuffer.allocate(20 + data.size).putShort(40_000.toShort()).putShort(port.toShort())
            .putInt(seq).putInt(ack).put(0x50).put(flags.toByte()).putShort(-1).putInt(0).put(data)
        seg.putShort(16, transportChecksum(client.address, local.address, Protocol.TCP, seg.array()).toShort())
        return IpPacket(client.address, local.address, Protocol.TCP, seg.array()).encode()
    }

    private companion object {
        const val SYN = 0x02
        const val RST = 0x04
        const val PSH = 0x08
        const val ACK = 0x10
    }
}
