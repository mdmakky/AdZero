package app.adzero.vpn.banking

/** What the phone looks like at one moment. [now] is a monotonic clock in ms. */
internal data class BankingInput(
    val enabled: Boolean,
    val packages: Set<String>,
    val usageAccess: Boolean,
    /** "Block connections without VPN": pausing under it would cut the banking app off, so it never pauses. */
    val lockdown: Boolean,
    /** The app in front, or null when none is known or the screen is off. */
    val foreground: String?,
    val graceMs: Long,
    val now: Long,
)

/**
 * Decides whether the tunnel is down for a banking app. Pure, so the JVM tests pin it; not thread-safe, the monitor
 * calls it from one coroutine. It only ever pauses a session the user wanted, and can never start one.
 */
internal class BankingPolicy {
    /** The app the tunnel is down for, also during the grace period after it left; null while the tunnel runs. */
    var paused: String? = null
        private set

    /** Set when the last pause ended because of [MAX_PAUSE_MS]; read once by [takeCapped]. */
    private var capped: String? = null
    private var pausedSince = 0L
    private var leftAt: Long? = null

    /** Not paused for again until another app has been in front ("Resume now", or the longest pause was reached). */
    private var ignored: String? = null
    private var seen: String? = null
    private var seenSince = 0L
    private val switches = ArrayDeque<Long>()

    /** Returns [paused] after taking [i] into account. */
    fun decide(i: BankingInput): String? {
        if (i.foreground != seen) {
            seen = i.foreground
            seenSince = i.now
        }
        // A null foreground does not count as leaving: it also appears between two screens of the same app.
        if (i.foreground != null && i.foreground != ignored) ignored = null

        val current = paused
        if (!i.enabled || !i.usageAccess || i.lockdown) {
            if (current != null) resume(i.now)
            return paused
        }
        val wanted = i.foreground?.takeIf { it in i.packages && it != ignored }
        when {
            current == null -> if (wanted != null && !flapping(i.now)) {
                paused = wanted
                pausedSince = i.now
                leftAt = null
                switched(i.now)
            }
            i.now - pausedSince >= MAX_PAUSE_MS -> {
                capped = wanted ?: current
                ignored = capped
                resume(i.now)
            }
            wanted != null -> {
                paused = wanted
                leftAt = null
            }
            current !in i.packages -> resume(i.now)
            else -> {
                val left = leftAt ?: i.now.also { leftAt = it }
                if (i.now - left >= i.graceMs && !flapping(i.now)) resume(i.now)
            }
        }
        return paused
    }

    /** The user asked for protection back although the banking app is still open. */
    fun resumeNow(now: Long) {
        val current = paused ?: return
        ignored = current
        resume(now)
    }

    /** The app whose pause just hit the limit, once. */
    fun takeCapped(): String? = capped.also { capped = null }

    private fun resume(now: Long) {
        paused = null
        leftAt = null
        switched(now)
    }

    private fun switched(now: Long) {
        switches.addLast(now)
        if (switches.size > MAX_SWITCHES) switches.removeFirst()
    }

    /** Too many tunnel changes lately: wait until the same app has been in front for a while. */
    private fun flapping(now: Long) =
        switches.size == MAX_SWITCHES && now - switches.first() < FLAP_WINDOW_MS && now - seenSince < SETTLE_MS

    companion object {
        /** A missed event must not leave the phone unprotected for hours. */
        const val MAX_PAUSE_MS = 30 * 60_000L
        const val MAX_SWITCHES = 6
        const val FLAP_WINDOW_MS = 60_000L
        const val SETTLE_MS = 5_000L
    }
}
