package app.adzero.vpn

import app.adzero.engine.Dns
import app.adzero.engine.MalformedDns
import app.adzero.engine.Resolver
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A checked resolver: its addresses are now pinned. */
data class CheckedResolver(val resolver: Resolver, val latencyMs: Long)

/**
 * Proves a resolver works before it is saved: finds its addresses once (the tunnel cannot look up its own
 * resolver later), then sends a real encrypted query. Changes no setting.
 */
@Singleton
class ResolverCheck @Inject constructor() {
    suspend fun check(r: Resolver): Result<CheckedResolver> = withContext(Dispatchers.IO) {
        try {
            val addresses = r.addresses.ifEmpty {
                InetAddress.getAllByName(r.host).map { it.hostAddress!! }.distinct().take(MAX_ADDRESSES)
            }
            val pinned = r.copy(addresses = addresses)
            val upstream = pinned.upstream(javax.net.SocketFactory.getDefault())
            try {
                val started = System.nanoTime()
                val reply = Dns.parseReply(upstream.query(Diagnostics.probeQuery(Diagnostics.PROBE_NAME)))
                if (reply.name != Diagnostics.PROBE_NAME) throw MalformedDns("reply is for another name")
                Result.success(CheckedResolver(pinned, (System.nanoTime() - started) / 1_000_000))
            } finally {
                upstream.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IOException(explain(r, e), e))
        }
    }

    internal companion object {
        const val MAX_ADDRESSES = 4

        /** One plain sentence per failure; the technical cause goes after it. */
        fun explain(r: Resolver, e: Exception): String = when (e) {
            is UnknownHostException -> "${r.host} could not be found. Check the spelling, or enter its IP addresses."
            is SSLPeerUnverifiedException -> "The certificate is not valid for ${r.host}, so the connection was refused."
            is SSLHandshakeException -> "The secure connection failed (${e.message}). The server may not support ${r.protocol.label}."
            is SSLException -> "The secure connection broke: ${e.message}"
            is SocketTimeoutException -> "No answer within 4 seconds. The server or this network may block port ${r.port}."
            is ConnectException -> "The connection to port ${r.port} was refused."
            is MalformedDns -> "The server answered, but not with DNS: ${e.message}"
            is IOException -> if (e.message?.startsWith("HTTP ") == true) "The server answered ${e.message}; this is not a DNS-over-HTTPS address." else "The query failed: ${e.message}"
            else -> "The check failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}
