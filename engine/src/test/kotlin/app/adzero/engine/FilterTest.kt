package app.adzero.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterTest {
    @Test fun setCoversSubdomainsOnly() {
        val set = DomainSet.of(sequenceOf("ads.com", "t.example.org", "ads.com"))
        assertEquals(2, set.size)
        assertTrue(set.covers("ads.com"))
        assertTrue(set.covers("a.b.ads.com"))
        assertTrue(set.covers("t.example.org"))
        assertFalse(set.covers("example.org"))
        assertFalse(set.covers("badads.com"))
        assertFalse(set.covers("com"))
        assertFalse(set.covers(""))
        assertFalse(DomainSet.EMPTY.covers("ads.com"))
    }

    @Test fun userRulesBeatListsAndSpecificBeatsGeneral() {
        val f = Filter(
            mapOf("ads.com" to true, "bad.ads.com" to false, "blocked.net" to false),
            DomainSet.of(sequenceOf("ads.com", "tracker.io")),
        )
        assertEquals(Outcome.ALLOWED_BY_RULE, f.decide("x.ads.com"))
        assertEquals(Outcome.BLOCKED_BY_RULE, f.decide("x.bad.ads.com"))
        assertEquals(Outcome.BLOCKED_BY_RULE, f.decide("blocked.net"))
        assertEquals(Outcome.BLOCKED_BY_LIST, f.decide("tracker.io"))
        assertEquals(Outcome.ALLOWED, f.decide("example.com"))
    }

    @Test fun parsesHostsLines() {
        assertEquals(listOf("a.com", "b.com"), Domains.fromHostsLine("0.0.0.0\tA.com  b.com # note"))
        assertEquals(listOf("a.com"), Domains.fromHostsLine("127.0.0.1 a.com\r".trimEnd()))
        assertEquals(listOf("plain.net"), Domains.fromHostsLine("plain.net"))
        for (none in listOf("", "# x", "127.0.0.1 localhost", "127.0.0.1 localhost.localdomain", "0.0.0.0 0.0.0.0", "::1 ip6-loopback", "10.0.0.5 printer.lan", "<html> <body>")) {
            assertEquals(none, emptyList<String>(), Domains.fromHostsLine(none))
        }
    }

    @Test fun normalizesUserInput() {
        assertEquals("ads.example.com", Domains.fromUserInput(" https://Ads.Example.com:443/x?y "))
        assertEquals("example.com", Domains.fromUserInput("*.example.com"))
        assertEquals("xn--bcher-kva.de", Domains.fromUserInput("bücher.de"))
        for (bad in listOf("", "localhost", "1.2.3.4", "a b.com", "-x.com", "a..com")) assertNull(bad, Domains.fromUserInput(bad))
    }
}
