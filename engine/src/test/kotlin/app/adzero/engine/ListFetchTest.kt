package app.adzero.engine

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ListFetchTest {
    private val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val serverTls = HandshakeCertificates.Builder().heldCertificate(cert).build()
    private val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
    private val server = MockWebServer().apply { useHttps(serverTls.sslSocketFactory()); start() }
    private val client = OkHttpClient.Builder()
        .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
        .readTimeout(1, TimeUnit.SECONDS)
        .build()
    private val dir = Files.createTempDirectory("listfetch").toFile()
    private val url get() = server.url("/hosts").toString()

    @After fun stop() {
        server.close()
        dir.deleteRecursively()
    }

    private fun fetch(etag: String? = null, lastModified: String? = null, max: Long = 1024) =
        ListFetch.fetch(client, url, etag, lastModified, dir, max)

    private fun sha256(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun noTempFiles() = assertEquals(emptyList<String>(), dir.list()!!.toList())

    @Test fun notModifiedSendsBothValidators() {
        server.enqueue(MockResponse.Builder().code(304).build())
        assertSame(FetchResult.NotModified, fetch("\"abc\"", "Tue, 22 Dec 2026 10:00:00 GMT"))
        val sent = server.takeRequest()
        assertEquals("\"abc\"", sent.headers["If-None-Match"])
        assertEquals("Tue, 22 Dec 2026 10:00:00 GMT", sent.headers["If-Modified-Since"])
        noTempFiles()
    }

    @Test fun okWithValidatorsReturnsFileHashAndValidators() {
        val body = "0.0.0.0 ads.example\n"
        server.enqueue(MockResponse.Builder().body(body).setHeader("ETag", "\"v2\"").setHeader("Last-Modified", "Wed, 23 Dec 2026 10:00:00 GMT").build())
        val result = fetch("\"v1\"") as FetchResult.Fetched
        assertEquals(body, result.file.readText())
        assertEquals(dir, result.file.parentFile)
        assertEquals(sha256(body), result.sha256)
        assertEquals("\"v2\"", result.etag)
        assertEquals("Wed, 23 Dec 2026 10:00:00 GMT", result.lastModified)
    }

    @Test fun okWithoutValidatorsSendsNoneAndReturnsNulls() {
        server.enqueue(MockResponse.Builder().body("ads.example\n").build())
        val result = fetch() as FetchResult.Fetched
        assertNull(result.etag)
        assertNull(result.lastModified)
        val sent = server.takeRequest()
        assertNull(sent.headers["If-None-Match"])
        assertNull(sent.headers["If-Modified-Since"])
    }

    @Test fun clientAndServerErrorsThrowAndKeepNothing() {
        for (code in listOf(404, 500)) {
            server.enqueue(MockResponse.Builder().code(code).body("error page with ads.example").build())
            val e = assertThrows(IOException::class.java) { fetch() }
            assertEquals("HTTP $code", e.message)
            noTempFiles()
        }
    }

    @Test fun timeoutThrows() {
        server.enqueue(MockResponse.Builder().body("ads.example\n").headersDelay(3, TimeUnit.SECONDS).build())
        assertThrows(InterruptedIOException::class.java) { fetch() }
        noTempFiles()
    }

    @Test fun oversizeIsRejectedByLengthAndByStream() {
        val big = "a".repeat(2048)
        server.enqueue(MockResponse.Builder().body(big).build()) // Content-Length 2048
        assertThrows(ListTooLargeException::class.java) { fetch() }
        noTempFiles()
        server.enqueue(MockResponse.Builder().chunkedBody(big, 100).build()) // no length: the stream count stops it
        assertThrows(ListTooLargeException::class.java) { fetch() }
        noTempFiles()
    }

    @Test fun truncatedBodyThrows() {
        server.enqueue(
            MockResponse.Builder().body(Buffer().writeUtf8("ads.example\n")).setHeader("Content-Length", 100)
                .onResponseEnd(SocketEffect.ShutdownConnection).build(),
        )
        assertThrows(IOException::class.java) { fetch() }
        noTempFiles()
    }

    @Test fun copyHashesAndCaps() {
        val to = File(dir, "x")
        assertEquals(sha256("abc"), ListFetch.copy("abc".byteInputStream(), to, 3))
        assertTrue(to.exists())
        assertThrows(ListTooLargeException::class.java) { ListFetch.copy("abcd".byteInputStream(), to, 3) }
    }
}
