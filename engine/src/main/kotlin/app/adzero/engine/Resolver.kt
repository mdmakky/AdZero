package app.adzero.engine

import java.io.IOException
import java.net.InetAddress
import java.net.URI
import javax.net.SocketFactory

enum class DnsProtocol(val label: String) { DOH("DNS over HTTPS"), DOT("DNS over TLS") }

/**
 * One encrypted resolver. [addresses] are pinned numeric IPs: finding the resolver must not itself need DNS.
 * TLS still verifies [host]. There is deliberately no plaintext variant.
 *
 * @param url the DoH endpoint; null for DoT.
 * @param preset set for the built-in Cloudflare and Quad9 resolvers.
 */
data class Resolver(
    val protocol: DnsProtocol,
    val host: String,
    val url: String?,
    val port: Int,
    val addresses: List<String>,
    val preset: DnsProvider? = null,
) {
    val label: String get() = (preset?.label ?: host) + if (protocol == DnsProtocol.DOT) " (DoT)" else ""

    fun upstream(sockets: SocketFactory): EncryptedUpstream {
        val ips = addresses.map(InetAddress::getByName)
        return when (protocol) {
            DnsProtocol.DOH -> DohUpstream(url!!, ips, sockets)
            DnsProtocol.DOT -> DotUpstream(host, port, ips, sockets)
        }
    }

    companion object {
        /** Certificates for these hosts cover the pinned addresses (checked against both resolvers' docs). */
        private val DOT_HOSTS = mapOf(DnsProvider.CLOUDFLARE to "one.one.one.one", DnsProvider.QUAD9 to "dns.quad9.net")

        fun preset(p: DnsProvider, protocol: DnsProtocol = DnsProtocol.DOH) = when (protocol) {
            DnsProtocol.DOH -> Resolver(protocol, URI(p.url).host, p.url, 443, p.addresses.toList(), p)
            DnsProtocol.DOT -> Resolver(protocol, DOT_HOSTS.getValue(p), null, 853, p.addresses.toList(), p)
        }

        val PRESETS: List<Resolver> = DnsProvider.entries.flatMap { p -> DnsProtocol.entries.map { preset(p, it) } }

        /** `preset:QUAD9:DOT`, `doh:<url>|ip,ip`, `dot:<host>:<port>|ip,ip`. Null for blank or unreadable text. */
        fun decode(text: String): Resolver? = runCatching {
            val (head, ips) = text.split('|', limit = 2).let { it[0] to it.getOrNull(1).orEmpty() }
            val addresses = ips.split(',').filter(String::isNotBlank)
            when {
                head.startsWith("preset:") -> head.split(':').let { preset(DnsProvider.valueOf(it[1]), DnsProtocol.valueOf(it[2])) }
                head.startsWith("doh:") -> parse(DnsProtocol.DOH, head.removePrefix("doh:"), addresses).getOrThrow()
                head.startsWith("dot:") -> parse(DnsProtocol.DOT, head.removePrefix("dot:"), addresses).getOrThrow()
                else -> null
            }
        }.getOrNull()

        fun encode(r: Resolver): String = when {
            r.preset != null -> "preset:${r.preset.name}:${r.protocol.name}"
            r.protocol == DnsProtocol.DOH -> "doh:${r.url}|${r.addresses.joinToString(",")}"
            else -> "dot:${r.host}:${r.port}|${r.addresses.joinToString(",")}"
        }

        /**
         * Parses what the user typed. DoH: an `https://` URL. DoT: `host` or `host:port` (853 by default).
         * [addresses] must be numeric IPs; empty means "resolve the host when checking". The failure message is shown as is.
         */
        fun parse(protocol: DnsProtocol, input: String, addresses: List<String> = emptyList()): Result<Resolver> {
            val text = input.trim()
            val bad = addresses.firstOrNull { !Ip.isLiteral(it.trim()) }
            if (bad != null) return Result.failure(IllegalArgumentException("\"$bad\" is not an IP address"))
            val ips = addresses.map(String::trim)
            return when (protocol) {
                DnsProtocol.DOH -> {
                    val uri = runCatching { URI(text) }.getOrNull()
                    when {
                        uri == null || uri.host.isNullOrBlank() -> Result.failure(IllegalArgumentException("Enter a full address, like https://dns.example/dns-query"))
                        uri.scheme != "https" -> Result.failure(IllegalArgumentException("Use https://; plain http would send lookups unencrypted"))
                        uri.userInfo != null || uri.fragment != null -> Result.failure(IllegalArgumentException("The address cannot contain a user name or #fragment"))
                        else -> Result.success(Resolver(protocol, uri.host, text, if (uri.port > 0) uri.port else 443, ips))
                    }
                }
                DnsProtocol.DOT -> {
                    val host = text.removePrefix("tls://").substringBefore(':').trimEnd('.')
                    val port = text.removePrefix("tls://").substringAfter(':', "853").toIntOrNull()
                    when {
                        port == null || port !in 1..65535 -> Result.failure(IllegalArgumentException("The port must be a number from 1 to 65535"))
                        Domains.normalize(host) == null && !Ip.isLiteral(host) -> Result.failure(IllegalArgumentException("Enter the resolver's host name, like dns.example"))
                        else -> Result.success(Resolver(protocol, host, null, port, ips))
                    }
                }
            }
        }
    }
}

/** Numeric IP check without DNS: [InetAddress.getByName] would resolve a name. */
internal object Ip {
    private val V4 = Regex("""^(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}$""")
    fun isLiteral(s: String) = V4.matches(s) || (s.contains(':') && s.all { it.isLetterOrDigit() || it == ':' || it == '.' } && runCatching { InetAddress.getByName(s) }.isSuccess)
}

/** An [Upstream] that holds connections: [reset] drops them after a network change, [close] for good. */
interface EncryptedUpstream : Upstream {
    fun reset()
    fun close()
}

/** What [FallbackUpstream] reports; published only when it changes. */
data class ResolverHealth(val label: String, val ok: Boolean?, val error: String?)

data class ResolverStatus(val primary: ResolverHealth, val fallback: ResolverHealth?, val usingFallback: Boolean)

/**
 * The primary resolver, and an optional encrypted fallback. After a primary failure the query is retried on the
 * fallback, which then takes every query for [COOLDOWN_MS] before the primary is tried again. Both failing fails
 * the lookup: nothing here can send a query unencrypted.
 */
class FallbackUpstream(
    private val primaryLabel: String,
    private val primary: EncryptedUpstream,
    private val fallbackLabel: String?,
    private val fallback: EncryptedUpstream?,
    private val clock: () -> Long,
    private val publish: (ResolverStatus) -> Unit = {},
) : EncryptedUpstream {
    @Volatile private var primaryDownUntil = 0L
    @Volatile private var status = ResolverStatus(ResolverHealth(primaryLabel, null, null), fallbackLabel?.let { ResolverHealth(it, null, null) }, false)

    override suspend fun query(message: ByteArray): ByteArray {
        if (fallback == null || clock() >= primaryDownUntil) {
            try {
                return primary.query(message).also { update(primaryOk = true, using = false) }
            } catch (e: IOException) {
                update(primaryOk = false, primaryError = e.message ?: e.javaClass.simpleName, using = fallback != null)
                if (fallback == null) throw e
                primaryDownUntil = clock() + COOLDOWN_MS
            }
        }
        return try {
            fallback.query(message).also { update(fallbackOk = true, using = true) }
        } catch (e: IOException) {
            update(fallbackOk = false, fallbackError = e.message ?: e.javaClass.simpleName, using = true)
            throw e
        }
    }

    private fun update(
        primaryOk: Boolean? = null,
        primaryError: String? = null,
        fallbackOk: Boolean? = null,
        fallbackError: String? = null,
        using: Boolean,
    ) {
        val old = status
        val p = if (primaryOk == null) old.primary else old.primary.copy(ok = primaryOk, error = primaryError)
        val f = if (fallbackOk == null) old.fallback else old.fallback?.copy(ok = fallbackOk, error = fallbackError)
        val new = ResolverStatus(p, f, using)
        if (new != old) {
            status = new
            publish(new)
        }
    }

    override fun reset() {
        primaryDownUntil = 0 // a new network: the primary may work again
        primary.reset()
        fallback?.reset()
    }

    override fun close() {
        primary.close()
        fallback?.close()
    }

    companion object {
        const val COOLDOWN_MS = 60_000L
    }
}
