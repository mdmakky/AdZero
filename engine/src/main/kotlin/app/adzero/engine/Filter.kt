package app.adzero.engine

import java.net.IDN

/**
 * A set of domains, each covering its subdomains.
 *
 * Holds sorted 64-bit hashes instead of strings: 100k domains take 0.8 MB rather than about 10 MB.
 * The chance of any false match is around one in 10^14 per lookup.
 */
class DomainSet private constructor(private val hashes: LongArray) {
    val size get() = hashes.size

    /** True if [domain] or any parent domain is in the set. */
    fun covers(domain: String): Boolean {
        // Hashing runs right to left, so each dot reached completes the hash of one parent domain.
        var h = SEED
        for (i in domain.indices.reversed()) {
            val c = domain[i]
            if (c == '.' && hashes.binarySearch(h) >= 0) return true
            h = step(h, c)
        }
        return hashes.binarySearch(h) >= 0
    }

    companion object {
        private const val SEED = -0x340d631b7bdddcdbL // FNV-1a offset basis
        private const val PRIME = 0x100000001b3L

        val EMPTY = DomainSet(LongArray(0))

        private fun step(h: Long, c: Char) = (h xor c.code.toLong()) * PRIME

        fun of(domains: Sequence<String>): DomainSet {
            var buf = LongArray(1024)
            var n = 0
            for (d in domains) {
                if (n == buf.size) buf = buf.copyOf(n * 2)
                buf[n++] = d.foldRight(SEED) { c, h -> step(h, c) }
            }
            buf.sort(0, n)
            var unique = 0
            for (i in 0 until n) if (i == 0 || buf[i] != buf[i - 1]) buf[unique++] = buf[i]
            return DomainSet(buf.copyOf(unique))
        }
    }
}

enum class Outcome(val blocked: Boolean = false) {
    ALLOWED,
    ALLOWED_BY_RULE,
    BLOCKED_BY_RULE(true),
    BLOCKED_BY_LIST(true),

    /** The name itself is not listed, but it is an alias of one that is. */
    BLOCKED_ALIAS(true),
    FAILED,
}

/** What a blocklist is for. User rules and unlisted names have no category. */
enum class Category { GENERAL, ADS, TRACKERS, MALWARE }

/** The [outcome] for a name and, when a list decided it, that list's [category]. */
data class Verdict(val outcome: Outcome, val category: Category? = null)

/** @param rules user rules: domain to true (allow) or false (block). */
class Filter(private val rules: Map<String, Boolean> = emptyMap(), private val lists: DomainSet = DomainSet.EMPTY) {

    /** User rules beat lists. Between user rules, the most specific domain wins. */
    fun decide(domain: String): Outcome {
        if (rules.isNotEmpty()) {
            var d = domain
            while (true) {
                rules[d]?.let { return if (it) Outcome.ALLOWED_BY_RULE else Outcome.BLOCKED_BY_RULE }
                val dot = d.indexOf('.')
                if (dot < 0) break
                d = d.substring(dot + 1)
            }
        }
        return if (lists.covers(domain)) Outcome.BLOCKED_BY_LIST else Outcome.ALLOWED
    }
}

object Domains {
    private val LABEL = Regex("[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?")

    /** Canonical form of a domain, or null if [text] is not one. Single labels and IP addresses are rejected. */
    fun normalize(text: String): String? {
        val trimmed = text.trim().trimEnd('.')
        val ascii = if (trimmed.all { it.code < 128 }) {
            trimmed.lowercase()
        } else {
            runCatching { IDN.toASCII(trimmed).lowercase() }.getOrNull() ?: return null
        }
        if (ascii.length > 253) return null
        val labels = ascii.split('.')
        val valid = labels.size >= 2 && labels.all(LABEL::matches) && !labels.last().all(Char::isDigit)
        return ascii.takeIf { valid }
    }

    /** Like [normalize], but also accepts what people paste: URLs and "*." wildcards. */
    fun fromUserInput(text: String): String? = normalize(
        text.trim().substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':')
            .removePrefix("*."),
    )

    /**
     * Domains in one line of a hosts file ("0.0.0.0 a.com b.com # note"). Plain one-domain-per-line
     * lists also work. Entries pointing at a real address are redirects, not blocks, and are ignored.
     */
    fun fromHostsLine(line: String): List<String> {
        val fields = line.substringBefore('#').split(' ', '\t').filter(String::isNotEmpty)
        return when {
            fields.isEmpty() -> emptyList()
            fields[0] in SINKS -> fields.drop(1).mapNotNull(::normalize).filter { it != "localhost.localdomain" }
            fields.size == 1 -> listOfNotNull(normalize(fields[0]))
            else -> emptyList()
        }
    }

    private val SINKS = setOf("0.0.0.0", "127.0.0.1", "::", "::1")
}
