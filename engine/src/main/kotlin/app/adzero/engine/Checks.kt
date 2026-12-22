package app.adzero.engine

/** The checks behind the privacy checklist. The order is the order on screen. */
enum class CheckId { SELF_TEST, UPSTREAM, PRIVATE_DNS, ALWAYS_ON, LOCKDOWN, IPV6, LIST_AGE, TRACKER_LIST, OWN_DNS_APPS }

/** The outcome of one check. Every check ends in exactly one of these; none is ever guessed. */
sealed interface CheckResult {
    val id: CheckId

    data class Passed(override val id: CheckId, val detail: String) : CheckResult

    /** [fix] says what the user can do; null when nothing can be done from the phone. */
    data class Failed(override val id: CheckId, val detail: String, val fix: String?) : CheckResult

    data class CouldNotCheck(override val id: CheckId, val reason: String) : CheckResult

    data class NotApplicable(override val id: CheckId) : CheckResult
}

/**
 * [points] out of [outOf] (always 100) for the checks that apply, or null when any check could not run
 * (decision D5). The checklist itself is always shown.
 */
data class ScoreResult(val points: Int?, val outOf: Int, val checks: List<CheckResult>)

/** How the checklist is scored. The weights are shown in the app under "How the checklist is scored". */
object PrivacyScore {
    /** Points per check out of 100. Changing one is a product decision: [PrivacyScoreTest] pins the table. */
    val WEIGHTS: Map<CheckId, Int> = mapOf(
        CheckId.SELF_TEST to 25,
        CheckId.PRIVATE_DNS to 15,
        CheckId.UPSTREAM to 10,
        CheckId.ALWAYS_ON to 10,
        CheckId.LOCKDOWN to 10,
        CheckId.LIST_AGE to 10,
        CheckId.TRACKER_LIST to 10,
        CheckId.IPV6 to 5,
        CheckId.OWN_DNS_APPS to 5,
    )

    /**
     * Passed checks earn their weight and failed ones earn nothing. Checks that don't apply leave the total,
     * and the result is scaled to 100. No number when any check could not run, or none applies.
     */
    fun score(checks: List<CheckResult>): ScoreResult {
        val applicable = checks.filter { it !is CheckResult.NotApplicable }
        val outOf = applicable.sumOf { WEIGHTS.getValue(it.id) }
        val couldNotRun = checks.any { it is CheckResult.CouldNotCheck }
        val earned = applicable.filterIsInstance<CheckResult.Passed>().sumOf { WEIGHTS.getValue(it.id) }
        val points = if (couldNotRun || outOf == 0) null else (earned * 100 + outOf / 2) / outOf
        return ScoreResult(points, 100, checks)
    }
}
