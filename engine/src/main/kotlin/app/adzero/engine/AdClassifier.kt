package app.adzero.engine

/** One recorded lookup, as the classifier reads it. [uid] is -1 when the app was not recorded. */
data class AdLookup(val time: Long, val uid: Int, val domain: String, val outcome: Outcome, val category: Category?)

/** [family] is null for an unlisted ad host: one that only an ads list matched. */
data class DomainKey(val domain: String, val blocked: Boolean, val family: String?)

/**
 * One ad activity: the ad lookups of one app with no gap longer than the classifier's gap.
 * [key] is unique within one classifier. [domains] counts lookups per domain; [blocked] and [allowed] are their totals.
 */
data class AdActivityState(
    val key: Long, val uid: Int, val startedAt: Long, val lastAt: Long,
    val families: Set<String>, val domains: Map<DomainKey, Int>,
    val blocked: Int, val allowed: Int,
    val finding: AdFinding, val confidence: Confidence, val closed: Boolean,
)

/**
 * Groups ad lookups into ad activities and labels each with a finding and a confidence (`docs/m4/architecture.md`).
 * The rules are shown to users, so they stay this simple.
 */
class AdClassifier(private val catalog: AdCatalog = AdNetworks.catalog, private val gapMs: Long = 30_000, private val maxOpen: Int = 256) {
    private class Session(val key: Long, val uid: Int, val startedAt: Long) {
        var lastAt = startedAt
        var closed = false
        val domains = HashMap<DomainKey, Int>()
    }

    // Access order, so the first entry is the session touched longest ago.
    private val open = LinkedHashMap<Int, Session>(16, 0.75f, true)
    private var nextKey = 1L

    /** Adds [lookups] and closes sessions quiet for gapMs at [now]. Returns every session created, changed or closed by this call (absolute counts). Ignores lookups that match neither the catalog nor an ADS list, and FAILED ones. Not thread-safe: one caller. */
    fun offer(lookups: List<AdLookup>, now: Long): List<AdActivityState> {
        val changed = LinkedHashMap<Long, Session>()
        fun close(s: Session) {
            s.closed = true
            open.remove(s.uid)
            changed[s.key] = s
        }
        for (l in lookups) {
            if (l.outcome == Outcome.FAILED) continue
            val family = catalog.match(l.domain)?.first?.id
            if (family == null && l.category != Category.ADS) continue
            var s = open[l.uid]
            if (s == null || l.time - s.lastAt > gapMs) {
                s?.let(::close)
                if (open.size >= maxOpen) close(open.values.first())
                s = Session(nextKey++, l.uid, l.time)
                open[l.uid] = s
            }
            s.lastAt = maxOf(s.lastAt, l.time)
            s.domains.merge(DomainKey(l.domain, l.outcome.blocked, family), 1, Int::plus)
            changed[s.key] = s
        }
        open.values.filter { now - it.lastAt > gapMs }.forEach(::close)
        return changed.values.map { it.state() }
    }

    private fun Session.state(): AdActivityState {
        var blocked = 0
        var allowed = 0
        var requestsBlocked = 0
        var requestsAllowed = 0
        var onlyQuietHostsBlocked = true // every blocked lookup was a catalog CONFIG or TRACKING host
        val familyRequestsBlocked = HashMap<String, Int>()
        val familyBlocked = HashMap<String, Int>()
        val familyAllowed = HashSet<String>()
        for ((d, n) in domains) {
            // An unlisted ad host has no known role, so it counts as an ad request.
            val role = if (d.family == null) AdRole.AD_REQUEST else catalog.match(d.domain)!!.second
            val request = role == AdRole.AD_REQUEST || role == AdRole.MEDIA
            if (d.blocked) {
                blocked += n
                if (request) requestsBlocked += n
                if (d.family == null || request) onlyQuietHostsBlocked = false
                if (d.family != null) {
                    familyBlocked.merge(d.family, n, Int::plus)
                    if (request) familyRequestsBlocked.merge(d.family, n, Int::plus)
                }
            } else {
                allowed += n
                if (request) requestsAllowed += n
                if (d.family != null) familyAllowed += d.family
            }
        }
        val confidence = when {
            uid < 0 -> Confidence.LOW
            // Android caches a block for 10 s, so an SDK's retry of the same name rarely reaches AdZero. Two blocked
            // lookups of the family, at least one of them an ad request or media host, are therefore enough.
            familyRequestsBlocked.keys.any { f -> (familyBlocked[f] ?: 0) >= 2 && f !in familyAllowed } -> Confidence.HIGH
            familyBlocked.keys.any { it in familyAllowed } -> Confidence.MEDIUM
            // A single blocked lookup stays Low, even of a config or tracking host.
            onlyQuietHostsBlocked && blocked >= 2 -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
        val finding = when {
            blocked == 0 -> AdFinding.ALLOWED
            requestsBlocked > 0 && requestsAllowed == 0 -> AdFinding.NOT_LOADED_PROBABLY
            else -> AdFinding.PARTLY_BLOCKED
        }
        return AdActivityState(
            key, uid, startedAt, lastAt, domains.keys.mapNotNullTo(sortedSetOf()) { it.family }, domains.toMap(),
            blocked, allowed, finding, confidence, closed,
        )
    }
}
