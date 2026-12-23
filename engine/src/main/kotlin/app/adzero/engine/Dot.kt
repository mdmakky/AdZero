package app.adzero.engine

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.SocketFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * DNS over TLS (RFC 7858): a 2-byte length, then the message, on TLS to [port]. Connections are kept and reused,
 * one query at a time each, at most [MAX_CONNECTIONS] at once.
 *
 * @param wrap turns a connected socket into a verified TLS one; tests swap it for a plain socket.
 */
class DotUpstream(
    private val host: String,
    private val port: Int,
    private val addresses: List<InetAddress>,
    private val socketFactory: SocketFactory = SocketFactory.getDefault(),
    private val timeoutMs: Int = 4_000,
    private val wrap: (Socket) -> Socket = { tls(it, host, port) },
) : EncryptedUpstream {
    private val idle = ArrayDeque<Socket>()
    private val permits = Semaphore(MAX_CONNECTIONS)
    @Volatile private var generation = 0

    // ponytail: blocking socket I/O is not cancellable; each read is bounded by timeoutMs instead.
    override suspend fun query(message: ByteArray): ByteArray = permits.withPermit {
        withContext(Dispatchers.IO) {
            val pooled = take()
            if (pooled != null) {
                try {
                    return@withContext exchange(pooled, message)
                } catch (_: IOException) {
                    // The server closed an idle connection; one retry on a fresh one.
                }
            }
            exchange(open(), message)
        }
    }

    private fun exchange(s: Socket, message: ByteArray): ByteArray {
        val gen = generation
        try {
            val out = s.getOutputStream()
            out.write(byteArrayOf((message.size shr 8).toByte(), message.size.toByte()) + message)
            out.flush()
            val input = DataInputStream(s.getInputStream())
            val n = input.readUnsignedShort()
            if (n == 0 || n > Dns.MAX_MESSAGE) throw IOException("bad reply length $n")
            val reply = ByteArray(n).also(input::readFully)
            give(s, gen)
            return reply
        } catch (e: IOException) {
            runCatching { s.close() }
            throw e
        }
    }

    private fun open(): Socket {
        var last: IOException? = null
        for (a in addresses) {
            val raw = socketFactory.createSocket()
            try {
                raw.connect(InetSocketAddress(a, port), timeoutMs / 2)
                raw.soTimeout = timeoutMs
                return wrap(raw)
            } catch (e: IOException) {
                runCatching { raw.close() }
                last = e
            }
        }
        throw last ?: IOException("no address for $host")
    }

    @Synchronized private fun take(): Socket? = idle.removeFirstOrNull()

    @Synchronized private fun give(s: Socket, gen: Int) {
        if (gen != generation || idle.size >= MAX_CONNECTIONS) s.close() else idle.addLast(s)
    }

    @Synchronized override fun reset() {
        generation++
        idle.forEach { runCatching { it.close() } }
        idle.clear()
    }

    override fun close() = reset()

    companion object {
        const val MAX_CONNECTIONS = 8

        /** TLS with the platform's trust store; the certificate must name [host]. */
        fun tls(raw: Socket, host: String, port: Int): Socket {
            val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
            try {
                s.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.session)) {
                    throw SSLPeerUnverifiedException("certificate is not valid for $host")
                }
                return s
            } catch (e: IOException) {
                runCatching { s.close() }
                throw e
            }
        }
    }
}
