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

    /** Listed in an ads or general list, but an active ad allowance lifted the block (M4). */
    ALLOWED_BY_ALLOWANCE,
    BLOCKED_BY_RULE(true),
    BLOCKED_BY_LIST(true),

    /** The name itself is not listed, but it is an alias of one that is. */
    BLOCKED_ALIAS(true),
    FAILED,
}

/** What a blocklist is for. User rules and unlisted names have no category. */
enum class Category { GENERAL, ADS, TRACKERS, MALWARE }

/** The [outcome] for a name and, when a list decided it, that list's [category]. */
data class Verdict(val outcome: Outcome, val category: Category? = null) {
    /**
     * True for the only blocks a per-app ad allowance may lift (M4 decision R3): an ads or general list,
     * directly or through an alias. Rules, tracker lists and malware lists are never lifted.
     */
    val liftable: Boolean
        get() = (outcome == Outcome.BLOCKED_BY_LIST || outcome == Outcome.BLOCKED_ALIAS) &&
            (category == Category.ADS || category == Category.GENERAL)
}

/**
 * @param profileRules the active profile's domain rules: domain to true (allow) or false (block).
 * @param globalRules the user's rules that apply in every profile.
 * @param lists one set per category, from the enabled blocklists.
 */
class Filter(
    private val profileRules: Map<String, Boolean> = emptyMap(),
    private val globalRules: Map<String, Boolean> = emptyMap(),
    lists: Map<Category, DomainSet> = emptyMap(),
) {
    // Most specific label first, so a name in a malware list and a general list is reported as malware.
    private val lists = ORDER.mapNotNull { c -> lists[c]?.takeIf { it.size > 0 }?.let { c to it } }

    /**
     * Profile rules beat global rules, and both beat lists. Within one set of rules the most specific domain
     * wins. A user rule has no category.
     */
    fun decide(domain: String): Verdict {
        rule(profileRules, domain)?.let { return it }
        rule(globalRules, domain)?.let { return it }
        for ((category, set) in lists) if (set.covers(domain)) return Verdict(Outcome.BLOCKED_BY_LIST, category)
        return ALLOWED
    }

    /** M8: the most specific category whose lists cover [domain], ignoring every rule. */
    fun listed(domain: String): Category? = lists.firstOrNull { it.second.covers(domain) }?.first

    private fun rule(rules: Map<String, Boolean>, domain: String): Verdict? {
        if (rules.isEmpty()) return null
        var d = domain
        while (true) {
            rules[d]?.let { return if (it) ALLOWED_BY_RULE else BLOCKED_BY_RULE }
            val dot = d.indexOf('.')
            if (dot < 0) return null
            d = d.substring(dot + 1)
        }
    }

    private companion object {
        val ORDER = listOf(Category.MALWARE, Category.TRACKERS, Category.ADS, Category.GENERAL)
        val ALLOWED = Verdict(Outcome.ALLOWED)
        val ALLOWED_BY_RULE = Verdict(Outcome.ALLOWED_BY_RULE)
        val BLOCKED_BY_RULE = Verdict(Outcome.BLOCKED_BY_RULE)
    }
}

object Domains {
    /**
     * One DNS label: 1 to 63 of a-z, 0-9, '_' and '-', not starting or ending with '-'. A loop, not a regex: a
     * java.util.regex.Matcher per label held native ICU memory that stayed resident (spike S-M, about 22-40 MB on
     * the S20 while compiling lists). DomainsTest checks it against the old regex.
     */
    internal fun isLabel(l: String): Boolean {
        if (l.isEmpty() || l.length > 63 || l[0] == '-' || l[l.length - 1] == '-') return false
        for (c in l) if (!(c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '-')) return false
        return true
    }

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
        val valid = labels.size >= 2 && labels.all(::isLabel) && !labels.last().all(Char::isDigit)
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
     * M8: an adblock basic rule "||a.com^" is read too. Lines with options ("$"), exceptions ("@@") or paths are
     * skipped: a domain set cannot express them (docs/m8/risks.md).
     */
    fun fromHostsLine(line: String): List<String> {
        if (line.startsWith("||")) {
            val end = line.indexOf('^')
            if (end < 0 || line.substring(end + 1).isNotBlank()) return emptyList()
            return listOfNotNull(normalize(line.substring(2, end)))
        }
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
