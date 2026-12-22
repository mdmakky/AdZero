// Temporary copy of E4's types; deleted at integration
package app.adzero.engine

data class AdLookup(val time: Long, val uid: Int, val domain: String, val outcome: Outcome, val category: Category?) // uid -1 = not recorded

data class DomainKey(val domain: String, val blocked: Boolean, val family: String?)

data class AdActivityState(
    val key: Long,
    val uid: Int,
    val startedAt: Long,
    val lastAt: Long,
    val families: Set<String>,
    val domains: Map<DomainKey, Int>,
    val blocked: Int,
    val allowed: Int,
    val finding: AdFinding,
    val confidence: Confidence,
    val closed: Boolean,
)
