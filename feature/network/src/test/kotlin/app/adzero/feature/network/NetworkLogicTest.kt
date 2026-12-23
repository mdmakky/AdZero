package app.adzero.feature.network

import app.adzero.data.DayTotal
import app.adzero.engine.Category
import app.adzero.engine.FlowVerdict
import app.adzero.engine.NetworkKind
import app.adzero.firewall.LiveConnection
import app.adzero.vpn.NetCheck
import app.adzero.vpn.NetCheckId
import app.adzero.vpn.NetStatus
import java.net.InetAddress
import java.net.InetSocketAddress
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkLogicTest {
    private fun conn(id: Long, uid: Int, proto: Int, verdict: FlowVerdict, domain: String? = null) = LiveConnection(
        id, uid, proto, InetSocketAddress(InetAddress.getByName("10.0.0.$id"), 443), NetworkKind.WIFI, verdict, domain, 0, 0,
    )

    @Test fun filtersCombine() {
        val all = listOf(
            conn(1, 10_001, 6, FlowVerdict.ALLOWED, "cdn.example.com"),
            conn(2, 10_002, 17, FlowVerdict.BLOCKED_BY_RULE),
            conn(3, 10_001, 17, FlowVerdict.ALLOWED),
        )
        val name = { uid: Int -> if (uid == 10_001) "Browser" else "Game" }
        assertEquals(listOf(2L), filterConnections(all, VerdictFilter.BLOCKED, ProtocolFilter.ALL, "", name).map { it.id })
        assertEquals(listOf(3L), filterConnections(all, VerdictFilter.ALLOWED, ProtocolFilter.UDP, "", name).map { it.id })
        assertEquals(listOf(1L, 3L), filterConnections(all, VerdictFilter.ALL, ProtocolFilter.ALL, "brow", name).map { it.id })
        assertEquals(listOf(1L), filterConnections(all, VerdictFilter.ALL, ProtocolFilter.ALL, "cdn.", name).map { it.id })
        assertEquals(listOf(1L, 2L, 3L), filterConnections(all, VerdictFilter.ALL, ProtocolFilter.ALL, "443", name).map { it.id })
    }

    @Test fun unsupportedNeverLowersTheOverallResult() {
        fun c(s: NetStatus) = NetCheck(NetCheckId.IPV6, s, "", "")
        assertEquals(null, overall(emptyList()))
        assertEquals(NetStatus.PASSED, overall(listOf(c(NetStatus.PASSED), c(NetStatus.UNSUPPORTED))))
        assertEquals(NetStatus.WARNING, overall(listOf(c(NetStatus.PASSED), c(NetStatus.WARNING))))
        assertEquals(NetStatus.FAILED, overall(listOf(c(NetStatus.WARNING), c(NetStatus.FAILED))))
    }

    @Test fun blockedLookupsByCategory() {
        val dns = listOf(
            DayTotal(1, Category.ADS, true, 5), DayTotal(2, Category.ADS, true, 2),
            DayTotal(1, Category.MALWARE, true, 1), DayTotal(1, null, false, 99),
        )
        assertEquals(mapOf(Category.ADS to 7L, Category.MALWARE to 1L), blockedBy(dns))
    }
}
