package app.adzero.engine

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ResolverTest {
    @Test fun codecRoundTripsPresetsAndCustom() {
        for (r in Resolver.PRESETS + listOf(
            Resolver.parse(DnsProtocol.DOH, "https://dns.example/dns-query", listOf("192.0.2.1", "2001:db8::1")).getOrThrow(),
            Resolver.parse(DnsProtocol.DOT, "dns.example:8853", listOf("192.0.2.1")).getOrThrow(),
        )) {
            assertEquals(r, Resolver.decode(Resolver.encode(r)))
        }
        assertNull(Resolver.decode(""))
        assertNull(Resolver.decode("plain:8.8.8.8"))
        assertEquals("Quad9 (DoT)", Resolver.preset(DnsProvider.QUAD9, DnsProtocol.DOT).label)
    }

    @Test fun parseRejectsWhatWouldNotBeEncryptedOrIsMalformed() {
        assertTrue(Resolver.parse(DnsProtocol.DOH, "http://dns.example/dns-query").exceptionOrNull()!!.message!!.contains("https://"))
        assertTrue(Resolver.parse(DnsProtocol.DOH, "dns.example").isFailure)
        assertTrue(Resolver.parse(DnsProtocol.DOT, "dns.example:99999").isFailure)
        assertTrue(Resolver.parse(DnsProtocol.DOT, "not a host").isFailure)
        assertTrue(Resolver.parse(DnsProtocol.DOH, "https://dns.example/q", listOf("dns.google")).isFailure)
        assertEquals(853, Resolver.parse(DnsProtocol.DOT, "tls://dns.example").getOrThrow().port)
    }

    @Test fun dotFramesQueriesAndReusesTheConnection() = runBlocking {
        val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        var accepted = 0
        thread(isDaemon = true) {
            while (true) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                accepted++
                thread(isDaemon = true) {
                    runCatching {
                        val input = DataInputStream(s.getInputStream())
                        while (true) {
                            val n = input.readUnsignedShort()
                            val msg = ByteArray(n).also(input::readFully)
                            s.getOutputStream().write(byteArrayOf(0, n.toByte()) + msg.reversedArray())
                        }
                    }
                }
            }
        }
        val dot = DotUpstream("dns.example", server.localPort, listOf(InetAddress.getLoopbackAddress()), wrap = { it })
        assertArrayEquals(byteArrayOf(3, 2, 1), dot.query(byteArrayOf(1, 2, 3)))
        assertArrayEquals(byteArrayOf(5, 4), dot.query(byteArrayOf(4, 5)))
        assertEquals(1, accepted)
        dot.reset()
        assertArrayEquals(byteArrayOf(6), dot.query(byteArrayOf(6)))
        assertEquals(2, accepted)
        server.close()
    }

    private class Fake(var fail: Boolean, val answer: Byte) : EncryptedUpstream {
        var calls = 0
        override suspend fun query(message: ByteArray): ByteArray {
            calls++
            if (fail) throw IOException("down")
            return byteArrayOf(answer)
        }
        override fun reset() = Unit
        override fun close() = Unit
    }

    @Test fun fallbackTakesOverThenPrimaryIsRetriedAfterCooldown() = runBlocking {
        var now = 0L
        val statuses = mutableListOf<ResolverStatus>()
        val p = Fake(fail = true, 1)
        val f = Fake(fail = false, 2)
        val up = FallbackUpstream("P", p, "F", f, { now }, statuses::add)
        assertArrayEquals(byteArrayOf(2), up.query(byteArrayOf()))
        assertTrue(statuses.last().usingFallback)
        assertEquals("down", statuses.last().primary.error)
        up.query(byteArrayOf())
        assertEquals(1, p.calls) // in cooldown: straight to the fallback
        p.fail = false
        now += FallbackUpstream.COOLDOWN_MS
        assertArrayEquals(byteArrayOf(1), up.query(byteArrayOf()))
        assertEquals(false, statuses.last().usingFallback)
        val published = statuses.size
        up.query(byteArrayOf())
        assertEquals(published, statuses.size) // nothing changed, nothing published
    }

    @Test fun bothDownFailsTheLookupAndNoFallbackMeansPrimaryOnly() = runBlocking {
        val up = FallbackUpstream("P", Fake(true, 1), "F", Fake(true, 2), { 0 })
        try {
            up.query(byteArrayOf())
            fail()
        } catch (_: IOException) {
        }
        val single = FallbackUpstream("P", Fake(true, 1), null, null, { 0 })
        try {
            single.query(byteArrayOf())
            fail()
        } catch (_: IOException) {
        }
    }
}
