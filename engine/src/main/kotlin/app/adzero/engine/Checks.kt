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
 * [points] out of [outOf] for the checks that apply, or null when any check could not run (decision D5).
 * The checklist itself is always shown.
 */
data class ScoreResult(val points: Int?, val outOf: Int, val checks: List<CheckResult>)
