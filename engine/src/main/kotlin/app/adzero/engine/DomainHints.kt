package app.adzero.engine

import java.net.InetAddress

/**
 * M6: which name an app looked an address up as, so a connection can show a domain. Only the same app's own
 * lookup counts: AdZero never borrows another app's answer. Still a hint, because one address can serve many
 * names (CDNs). Bounded to [max] entries and [maxAgeMs]; in memory only.
 */
class DomainHints(private val clock: () -> Long, private val max: Int = 4_096, private val maxAgeMs: Long = 15 * 60_000L) {
    private data class Key(val uid: Int, val address: InetAddress)
    private class Hint(val domain: String, val at: Long)

    private val map = object : LinkedHashMap<Key, Hint>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Hint>) = size > max
    }

    /** From the DNS event callback; cheap, and a no-op for blocked lookups or an unknown asker. */
    fun record(event: DnsEvent) {
        val uid = event.uid ?: return
        if (event.addresses.isEmpty() || event.outcome.blocked) return
        val now = clock()
        synchronized(map) {
            for (a in event.addresses) map[Key(uid, InetAddress.getByAddress(a))] = Hint(event.domain, now)
        }
    }

    fun domainOf(uid: Int, address: InetAddress): String? = synchronized(map) {
        map[Key(uid, address)]?.takeIf { clock() - it.at <= maxAgeMs }?.domain
    }
}
