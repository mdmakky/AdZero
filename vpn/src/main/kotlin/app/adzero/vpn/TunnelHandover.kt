package app.adzero.vpn

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope

/** One tunnel: loaded, then established, then served, then closed. Each step happens at most once, in this order. */
internal interface Tunnel {
    /**
     * Opens the interface. Android deactivates the app's previous one only if this succeeds, and leaves it untouched
     * otherwise. Returns false when Android refuses for lack of consent. Must not suspend: whoever calls this has to
     * learn that the interface exists, or nobody would close it.
     */
    fun establish(): Boolean

    /** Carries traffic until cancelled. Throws if the tunnel breaks. */
    suspend fun serve()

    /** Releases everything, also when it was never established. Safe to call twice. */
    fun close()
}

/**
 * Keeps one tunnel of the [wanted] mode running, and replaces it make-before-break when the mode changes:
 *
 * 1. the replacement is loaded and established while the old tunnel still serves;
 * 2. the old one stops serving, and only then is its descriptor closed;
 * 3. the replacement starts serving. Packets that arrived since step 1 wait in its queue.
 *
 * If the replacement cannot be established, the old tunnel goes on as if nothing had happened. Serving never
 * overlaps, because the native forwarder has one global state. One coroutine owns every descriptor, so requests cannot
 * race: they only change [wanted], and the newest value wins.
 *
 * @param prepare loads what a tunnel of that mode needs. May suspend; must release its own work when cancelled.
 */
internal class TunnelHandover<M : Any>(
    private val wanted: StateFlow<M>,
    private val prepare: suspend (M) -> Tunnel,
) {
    private class Ready<M>(val mode: M, val tunnel: Tunnel)

    /** Runs until cancelled or until the tunnel breaks, which throws. Returns false if Android refuses the first one. */
    suspend fun run(): Boolean {
        var mode = wanted.value
        var current = prepare(mode)
        var next: Ready<M>? = null
        try {
            currentCoroutineContext().ensureActive()
            if (!current.establish()) return false
            while (true) {
                val broken = supervisorScope {
                    val serving = async { current.serve() }
                    val ready = CompletableDeferred<Unit>()
                    val replacing = async {
                        replace(mode) {
                            next = it
                            ready.complete(Unit)
                        }
                    }
                    select {
                        serving.onJoin {}
                        ready.onAwait {}
                        replacing.onJoin {}
                    }
                    // Joined, so after this nothing can establish or read a descriptor, and [next] is final.
                    replacing.cancelAndJoin()
                    serving.cancelAndJoin()
                    serving.getCompletionExceptionOrNull() ?: replacing.getCompletionExceptionOrNull()
                }
                // A tunnel that broke because its replacement had just taken over did not fail.
                val new = next ?: throw broken ?: IllegalStateException("The tunnel stopped by itself")
                try {
                    current.close()
                } finally {
                    current = new.tunnel
                    mode = new.mode
                    next = null
                }
            }
        } finally {
            try {
                current.close()
            } finally {
                next?.tunnel?.close()
            }
        }
    }

    /** Calls [done] once a tunnel of another mode than [now] is established. Until then the old tunnel is untouched. */
    private suspend fun replace(now: M, done: (Ready<M>) -> Unit) {
        var replaced = false
        wanted.collectLatest { mode ->
            if (replaced || mode == now) return@collectLatest
            for (attempt in 1..MAX_TRIES) {
                try {
                    val tunnel = prepare(mode)
                    try {
                        // Outdated by now: collectLatest cancels this, unless the mode is wanted again before it noticed.
                        wanted.first { it == mode }
                        currentCoroutineContext().ensureActive() // stopped, paused or superseded while loading
                        replaced = tunnel.establish()
                        if (replaced) done(Ready(mode, tunnel))
                    } finally {
                        if (!replaced) tunnel.close()
                    }
                    // Refused: consent is gone or another VPN took over. onRevoke() ends the session; asking again won't help.
                    if (!replaced) Log.w(TAG, "Android refused the replacement tunnel; keeping the old one")
                    return@collectLatest
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Replacement tunnel failed; keeping the old one", e)
                }
                delay(500L shl attempt)
            }
        }
    }

    private companion object {
        const val TAG = "AdZeroVpn"

        /** As many as the recovery loop makes; then the old tunnel stays until the mode changes again. */
        const val MAX_TRIES = 5
    }
}
