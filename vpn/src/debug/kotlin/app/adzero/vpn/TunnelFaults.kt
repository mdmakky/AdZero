package app.adzero.vpn

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** Breaks tunnels on request, for the device tests. The release build has an empty version of this. */
object TunnelFaults {
    /** While true, the running tunnel breaks and no new one can be loaded. */
    val broken = MutableStateFlow(false)

    /** How many tunnels could not be loaded since the test reset it. */
    val failedTries = AtomicInteger()

    /** While true, the blocking tunnel cannot be opened either. */
    @Volatile var blockingBroken = false

    internal fun check() {
        if (broken.value) {
            failedTries.incrementAndGet()
            error("Fault injected by a test")
        }
    }

    internal fun checkBlocking() = check(!blockingBroken) { "Fault injected by a test" }

    internal suspend fun watch() {
        broken.first { it }
        error("Fault injected by a test")
    }
}
