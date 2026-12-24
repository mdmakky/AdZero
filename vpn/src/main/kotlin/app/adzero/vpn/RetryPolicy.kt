package app.adzero.vpn

/** When to try a broken tunnel again, and when to stop trying. Not thread-safe: the session owns it. */
internal class RetryPolicy(private val now: () -> Long) {
    private var failures = 0
    private var triedAt = 0L

    fun trying() {
        triedAt = now()
    }

    /** Counts a failure of the last try and returns how long to wait before the next one. */
    fun failed(): Long {
        if (now() - triedAt > STABLE_MS) failures = 0
        failures++
        return WAITS_MS[(failures - 1).coerceAtMost(WAITS_MS.lastIndex)]
    }

    /** While the internet is blocked there is no limit: giving up would let everything out. */
    fun giveUp(blocked: Boolean) = !blocked && failures > MAX_FAILURES

    fun reset() {
        failures = 0
    }

    /** How long a wake-up (a new network, the screen) still has to wait before it may cut the wait short. */
    fun untilEarlyTry(): Long = (triedAt + EARLY_GAP_MS - now()).coerceAtLeast(0)

    private companion object {
        val WAITS_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 16_000, 30_000, 60_000)
        const val MAX_FAILURES = 5
        const val STABLE_MS = 60_000L
        const val EARLY_GAP_MS = 5_000L
    }
}
