package app.adzero.engine

import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DohUpstreamTest {
    private val cert = HeldCertificate.Builder().addSubjectAlternativeName("doh.test").build()
    private val serverTls = HandshakeCertificates.Builder().heldCertificate(cert).build()
    private val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
    private val server = MockWebServer().apply { useHttps(serverTls.sslSocketFactory()); start() }
    private val sockets = AtomicInteger()

    private val counting = object : SocketFactory() {
        override fun createSocket() = Socket().also { sockets.incrementAndGet() }
        override fun createSocket(h: String?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: String?, p: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
    }

    // "doh.test" only resolves because the address is pinned.
    private fun upstream(host: String = "doh.test") =
        DohUpstream("https://$host:${server.port}/dns-query", listOf(InetAddress.getLoopbackAddress()), counting, 600) {
            sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
        }

    private fun ok(body: ByteArray) = MockResponse.Builder().code(200).body(Buffer().write(body))
    private val slow get() = ok(byteArrayOf(9)).headersDelay(2, TimeUnit.SECONDS).build()

    @After fun stop() = server.close()

    @Test fun postsDnsMessageOverSuppliedSocket() = runBlocking {
        server.enqueue(ok(byteArrayOf(7, 8)).build())
        assertArrayEquals(byteArrayOf(7, 8), upstream().query(byteArrayOf(1, 2, 3)))
        val sent = server.takeRequest()
        assertEquals("application/dns-message", sent.headers["Content-Type"])
        assertArrayEquals(byteArrayOf(1, 2, 3), sent.body!!.toByteArray())
        assertEquals(1, sockets.get())
    }

    @Test fun timeoutRecoversOnRetry() = runBlocking {
        server.enqueue(slow)
        server.enqueue(ok(byteArrayOf(5)).build())
        assertArrayEquals(byteArrayOf(5), upstream().query(byteArrayOf(1)))
    }

    @Test fun givesUpAfterTwoTimeouts() {
        server.enqueue(slow)
        server.enqueue(slow)
        val started = System.nanoTime()
        assertThrows(IOException::class.java) { runBlocking { upstream().query(byteArrayOf(1)) } }
        assertTrue(System.nanoTime() - started < 2_000_000_000)
    }

    @Test fun reconnectsAfterNetworkReset() = runBlocking {
        val up = upstream()
        repeat(2) { server.enqueue(ok(byteArrayOf(1)).build()) }
        up.query(byteArrayOf(1))
        up.reset()
        up.query(byteArrayOf(1))
        assertEquals(2, sockets.get())
    }

    @Test fun rejectsHttpErrorsOversizedRepliesAndWrongHost() {
        repeat(2) { server.enqueue(MockResponse.Builder().code(502).build()) }
        assertThrows(IOException::class.java) { runBlocking { upstream().query(byteArrayOf(1)) } }
        repeat(2) { server.enqueue(ok(ByteArray(70_000)).build()) }
        assertThrows(IOException::class.java) { runBlocking { upstream().query(byteArrayOf(1)) } }
        assertThrows(IOException::class.java) { runBlocking { upstream("evil.test").query(byteArrayOf(1)) } }
    }
}
