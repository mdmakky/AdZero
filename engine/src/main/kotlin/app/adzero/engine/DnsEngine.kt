package app.adzero.engine

import java.io.IOException
import kotlinx.coroutines.sync.Semaphore

/** Sends one DNS message and returns the reply. Throws [IOException] on failure. */
fun interface Upstream {
    suspend fun query(message: ByteArray): ByteArray
}

/**
 * The app behind one query. In DNS-only mode the owner lookup often ends after the answer has gone out
 * (spike S1), so it is filled in later and read only when the event is stored.
 */
class Asker(@Volatile var uid: Int? = null)

/** One answered query. [category] is the matching list's category, when a list decided it. */
class DnsEvent(
    val domain: String,
    val type: Int,
    val outcome: Outcome,
    val category: Category? = null,
    private val asker: Asker? = null,
    /** M6: addresses in the answer the app got; empty for blocked or failed lookups. */
    val addresses: List<ByteArray> = emptyList(),
) {
    /** The asking app, or null when Android could not say or has not said yet. 1051 is Android's resolver (Private DNS). */
    val uid: Int? get() = asker?.uid?.takeIf { it > 0 }
}

/**
 * Decides and answers DNS queries. Safe to call concurrently.
 *
 * @param clock milliseconds; must keep counting while the device sleeps, or cached entries outlive their TTL.
 */
class DnsEngine(
    @Volatile var upstream: Upstream,
    @Volatile var filter: Filter,
    private val clock: () -> Long,
    private val onEvent: (DnsEvent) -> Unit = {},
) {
    /** Called with each name under [SELF_TEST_ZONE] that reached AdZero; the diagnostics' self-test listens. */
    @Volatile var onSelfTest: (String) -> Unit = {}

    /**
     * Ad allowances: UID, or [ALL_APPS], to the end time in [clock] milliseconds. Set by the service.
     * While an entry is active, ads and general list blocks are lifted for that app (decisions R2(b), R3).
     */
    @Volatile var allowances: Map<Int, Long> = emptyMap()

    private val cache = DnsCache(clock)
    private val inFlight = Semaphore(MAX_IN_FLIGHT)

    fun clearCache() = cache.clear()

    /**
     * Null when [message] is not a query and must be ignored.
     * @param asker the asking app, passed through to the event untouched; null when unknown.
     */
    suspend fun resolve(message: ByteArray, asker: Asker? = null): ByteArray? {
        if (message.size < Dns.HEADER || message[2].toInt() and 0x80 != 0) return null
        if (message[2].toInt() and 0x78 != 0) return Dns.headerError(message, Rcode.NOTIMP)
        val query = try {
            Dns.parseQuery(message)
        } catch (_: MalformedDns) {
            return Dns.headerError(message, Rcode.FORMERR)
        }

        // Firefox turns off its own DNS-over-HTTPS when this name does not exist, which keeps it filtered.
        if (query.name == FIREFOX_CANARY) return Dns.answer(query, Rcode.NXDOMAIN)
        // Answered here and never sent upstream or logged: it only proves lookups pass through AdZero.
        if (query.name.endsWith(".$SELF_TEST_ZONE")) {
            onSelfTest(query.name)
            return Dns.answer(query, Rcode.NXDOMAIN)
        }

        val verdict = filter.decide(query.name)
        val allowances = allowances
        // The asker is never awaited: spike S2 rejected waiting (R2(a)). Firewall mode fills it before resolve.
        fun lifted(v: Verdict) = v.liftable && allowances.isNotEmpty() && clock().let { now ->
            (allowances[ALL_APPS] ?: 0) > now || asker?.uid?.let { (allowances[it] ?: 0) > now } == true
        }
        // Liftable blocks get TTL 0 while any allowance exists, so Android does not keep one app's block for another.
        fun blockTtl(v: Verdict) = if (v.liftable && allowances.isNotEmpty()) 0 else Dns.BLOCKED_TTL

        var lift: Verdict? = null
        if (verdict.outcome.blocked) {
            if (!lifted(verdict)) {
                report(query, verdict.outcome, verdict.category, asker)
                return Dns.blocked(query, blockTtl(verdict))
            }
            lift = verdict
        }

        val entry = cache.get(query) ?: try {
            fetch(query)
        } catch (_: IOException) {
            null
        }
        if (entry == null) {
            report(query, Outcome.FAILED, null, asker)
            return Dns.answer(query, Rcode.SERVFAIL)
        }
        if (verdict.outcome != Outcome.ALLOWED_BY_RULE) {
            // An alias is labelled with the category of the list that blocks its target.
            for (name in entry.reply.cnames) {
                val alias = filter.decide(name)
                if (!alias.outcome.blocked) continue
                if (!lifted(alias)) {
                    report(query, Outcome.BLOCKED_ALIAS, alias.category, asker)
                    return Dns.blocked(query, blockTtl(alias))
                }
                if (lift == null) lift = alias
            }
        }
        if (lift != null) {
            // TTL 0, so Android's shared cache never hands the lifted answer to another app (R9).
            report(query, Outcome.ALLOWED_BY_ALLOWANCE, lift.category, asker, entry.reply.addresses)
            return entry.replyTo(query, clock(), maxTtl = 0)
        }
        report(query, verdict.outcome, verdict.category, asker, entry.reply.addresses)
        return entry.replyTo(query, clock())
    }

    private suspend fun fetch(query: DnsQuery): CachedReply {
        if (!inFlight.tryAcquire()) throw IOException("too many queries in flight")
        try {
            // ID 0 on the wire, as RFC 8484 advises; the client's ID is restored in replyTo().
            val sent = query.raw.copyOf()
            sent[0] = 0
            sent[1] = 0
            val bytes = upstream.query(sent)
            val reply = try {
                Dns.parseReply(bytes)
            } catch (e: MalformedDns) {
                throw IOException("bad upstream reply", e)
            }
            if (reply.name != query.name || reply.type != query.type) throw IOException("reply does not match query")
            return CachedReply(bytes, reply, clock()).also { cache.put(query, it) }
        } finally {
            inFlight.release()
        }
    }

    private fun report(q: DnsQuery, outcome: Outcome, category: Category?, asker: Asker?, addresses: List<ByteArray> = emptyList()) =
        onEvent(DnsEvent(q.name, q.type, outcome, category, asker, addresses))

    companion object {
        /** Spike S1: Android's resolver forwards special-use names like this one to the tunnel. */
        const val SELF_TEST_ZONE = "adzero-selftest.invalid"

        /** [allowances] key meaning every app: used while the firewall is off and the asker is not known yet (R2(b)). */
        const val ALL_APPS = -2
        private const val MAX_IN_FLIGHT = 256
        private const val FIREFOX_CANARY = "use-application-dns.net"
    }
}

internal class CachedReply(private val bytes: ByteArray, val reply: DnsReply, private val storedAt: Long) {
    fun expired(now: Long) = now - storedAt >= reply.ttlSeconds * 1000

    /** The reply with this client's ID, and TTLs reduced by the time spent in the cache, then capped at [maxTtl]. */
    fun replyTo(q: DnsQuery, now: Long, maxTtl: Long = Dns.MAX_CLIENT_TTL): ByteArray {
        val out = bytes.copyOf()
        out[0] = q.raw[0]
        out[1] = q.raw[1]
        // Clients that randomise letter case in the name check that it is echoed.
        if (out[Dns.HEADER].toInt() and 0xC0 == 0) q.raw.copyInto(out, Dns.HEADER, Dns.HEADER, q.questionEnd)
        val age = (now - storedAt) / 1000
        for (at in reply.ttlOffsets) {
            var ttl = 0L
            for (i in 0..3) ttl = ttl shl 8 or (out[at + i].toLong() and 0xFF)
            ttl = (ttl - age).coerceIn(0, maxTtl)
            for (i in 0..3) out[at + i] = (ttl shr (24 - 8 * i)).toByte()
        }
        return out
    }
}

internal class DnsCache(private val clock: () -> Long, private val maxEntries: Int = 2048) {
    private data class Key(val name: String, val type: Int, val klass: Int, val dnssecOk: Boolean, val cd: Boolean, val edns: Boolean)

    private val map = object : LinkedHashMap<Key, CachedReply>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Key, CachedReply>) = size > maxEntries
    }

    private fun key(q: DnsQuery) = Key(q.name, q.type, q.klass, q.dnssecOk, q.checkingDisabled, q.hasEdns)

    @Synchronized fun get(q: DnsQuery): CachedReply? {
        val hit = map[key(q)] ?: return null
        if (!hit.expired(clock())) return hit
        map.remove(key(q))
        return null
    }

    @Synchronized fun put(q: DnsQuery, entry: CachedReply) {
        if (entry.reply.ttlSeconds > 0) map[key(q)] = entry
    }

    @Synchronized fun clear() = map.clear()
}
