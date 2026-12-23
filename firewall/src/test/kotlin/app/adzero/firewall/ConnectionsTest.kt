package app.adzero.firewall

import app.adzero.engine.FlowVerdict
import app.adzero.engine.NetworkKind
import java.net.InetSocketAddress
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionsTest {
    private var now = 1_000L
    private val c = Connections { now }

    private fun conn(id: Long, verdict: FlowVerdict = FlowVerdict.ALLOWED) = LiveConnection(
        id, 10_100, 6, InetSocketAddress.createUnresolved("192.0.2.$id", 443), NetworkKind.WIFI, verdict, null, now, now,
    )

    @Test fun bytesUpdateOpenFlowsAndCloseMovesThemToHistory() {
        c.decided(conn(1))
        c.decided(conn(2, FlowVerdict.BLOCKED_BY_RULE))
        now = 2_000
        c.bytes(longArrayOf(1, 500, 40, 99, 1, 1)) // 99 is unknown: ignored
        assertEquals(listOf(1L to true, 2L to false), c.list().map { it.id to it.open })
        assertEquals(500L to 40L, c.list().first().let { it.bytesIn to it.bytesOut })
        assertEquals(2_000L, c.list().first().lastSeen)
        now = 3_000
        c.bytes(longArrayOf(1, 500, 40)) // unchanged: lastSeen stays
        assertEquals(2_000L, c.list().first().lastSeen)
        c.closed(1, 900, 60)
        val closed = c.list().single { it.id == 1L }
        assertEquals(listOf(false, 900L, 60L, 3_000L), listOf(closed.open, closed.bytesIn, closed.bytesOut, closed.lastSeen))
    }

    @Test fun historyIsBounded() {
        repeat(Connections.KEEP_CLOSED + 50) { c.decided(conn(it.toLong(), FlowVerdict.BLOCKED_BY_DEFAULT)) }
        assertEquals(Connections.KEEP_CLOSED, c.list().size)
    }
}
