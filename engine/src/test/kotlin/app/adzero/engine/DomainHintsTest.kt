package app.adzero.engine

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DomainHintsTest {
    private var now = 0L
    private val hints = DomainHints({ now }, max = 3, maxAgeMs = 1_000)
    private fun ip(s: String) = InetAddress.getByName(s)

    @Test fun replyAddressesFeedHintsForTheSameAppOnly() {
        val r = Dns.parseReply(reply(query("cdn.example"), listOf(cname("cdn.example", "edge.example"), a("edge.example", 0x0A000001))))
        assertEquals(listOf("10.0.0.1"), r.addresses.map { InetAddress.getByAddress(it).hostAddress })
        hints.record(DnsEvent("cdn.example", DnsType.A, Outcome.ALLOWED, asker = Asker(10_100), addresses = r.addresses))
        assertEquals("cdn.example", hints.domainOf(10_100, ip("10.0.0.1")))
        assertNull(hints.domainOf(10_200, ip("10.0.0.1"))) // another app's lookup is never borrowed
        now = 1_001
        assertNull(hints.domainOf(10_100, ip("10.0.0.1"))) // too old
    }

    @Test fun blockedOrUnattributedLookupsAddNothingAndSizeIsBounded() {
        val addr = listOf(byteArrayOf(10, 0, 0, 9))
        hints.record(DnsEvent("ads.example", DnsType.A, Outcome.BLOCKED_BY_LIST, asker = Asker(10_100), addresses = addr))
        hints.record(DnsEvent("x.example", DnsType.A, Outcome.ALLOWED, asker = Asker(null), addresses = addr))
        assertNull(hints.domainOf(10_100, ip("10.0.0.9")))
        for (i in 1..4) {
            hints.record(DnsEvent("n$i.example", DnsType.A, Outcome.ALLOWED, asker = Asker(1), addresses = listOf(byteArrayOf(10, 0, 1, i.toByte()))))
        }
        assertNull(hints.domainOf(1, ip("10.0.1.1"))) // evicted: max 3
        assertEquals("n4.example", hints.domainOf(1, ip("10.0.1.4")))
    }
}
