package app.adzero.firewall

import app.adzero.engine.FlowVerdict
import app.adzero.engine.NetworkKind
import java.net.InetSocketAddress

/**
 * One connection as the forwarder sees it (M6). Bytes are live counts from the native engine: they exist while
 * the tunnel runs and are never written to the database. [domain] is a name the same app looked this address
 * up as, or null; a shared address can serve other names too.
 */
data class LiveConnection(
    val id: Long,
    val uid: Int,
    val protocol: Int,
    val remote: InetSocketAddress,
    val network: NetworkKind,
    val verdict: FlowVerdict,
    val domain: String?,
    val firstSeen: Long,
    val lastSeen: Long,
    val bytesIn: Long = 0,
    val bytesOut: Long = 0,
    val open: Boolean = true,
)

/**
 * Open allowed flows plus the last [KEEP_CLOSED] closed or refused ones. Called from the decision thread and the
 * engine thread, so every method locks. Memory is bounded by the engine's flow caps plus [KEEP_CLOSED].
 */
class Connections(private val clock: () -> Long = System::currentTimeMillis) {
    private val open = HashMap<Long, LiveConnection>()
    private val closed = ArrayDeque<LiveConnection>()

    @Synchronized fun decided(c: LiveConnection) {
        if (c.verdict.blocked) keepClosed(c.copy(open = false)) else open[c.id] = c
    }

    /** Triples of (id, bytes in, bytes out) from [NativeEngine.Listener.onFlowBytes]. */
    @Synchronized fun bytes(triples: LongArray) {
        val now = clock()
        for (i in 0 until triples.size / 3) {
            val c = open[triples[i * 3]] ?: continue
            val inBytes = triples[i * 3 + 1]
            val outBytes = triples[i * 3 + 2]
            if (inBytes != c.bytesIn || outBytes != c.bytesOut) {
                open[c.id] = c.copy(bytesIn = inBytes, bytesOut = outBytes, lastSeen = now)
            }
        }
    }

    @Synchronized fun closed(id: Long, bytesIn: Long, bytesOut: Long) {
        val c = open.remove(id) ?: return // refused flows were kept when decided
        keepClosed(c.copy(bytesIn = bytesIn, bytesOut = bytesOut, lastSeen = clock(), open = false))
    }

    /** Open first, then the most recently seen. */
    @Synchronized fun list(): List<LiveConnection> =
        open.values.sortedByDescending { it.lastSeen } + closed.sortedByDescending { it.lastSeen }

    private fun keepClosed(c: LiveConnection) {
        closed.addLast(c)
        while (closed.size > KEEP_CLOSED) closed.removeFirst()
    }

    companion object {
        const val KEEP_CLOSED = 200
    }
}
