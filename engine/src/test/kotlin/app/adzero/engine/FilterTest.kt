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

    @Test fun onlyAdsAndGeneralListBlocksAreLiftable() {
        val f = Filter(
            globalRules = mapOf("ruled.com" to false),
            lists = Category.entries.associateWith { c -> DomainSet.of(sequenceOf("${c.name.lowercase()}.com", "ruled.com")) },
        )
        assertTrue(f.decide("x.ads.com").liftable)
        assertTrue(f.decide("general.com").liftable)
        assertFalse(f.decide("trackers.com").liftable)
        assertFalse(f.decide("malware.com").liftable)
        assertFalse(f.decide("ruled.com").liftable)
        assertFalse(f.decide("other.com").liftable)
        assertTrue(Verdict(Outcome.BLOCKED_ALIAS, Category.ADS).liftable)
        assertFalse(Verdict(Outcome.BLOCKED_ALIAS, Category.MALWARE).liftable)
    }

    @Test fun userRulesBeatListsAndSpecificBeatsGeneral() {
        val f = Filter(
            globalRules = mapOf("ads.com" to true, "bad.ads.com" to false, "blocked.net" to false),
            lists = mapOf(Category.GENERAL to DomainSet.of(sequenceOf("ads.com", "tracker.io"))),
        )
        assertEquals(Verdict(Outcome.ALLOWED_BY_RULE), f.decide("x.ads.com"))
        assertEquals(Verdict(Outcome.BLOCKED_BY_RULE), f.decide("x.bad.ads.com"))
        assertEquals(Verdict(Outcome.BLOCKED_BY_RULE), f.decide("blocked.net"))
        assertEquals(Verdict(Outcome.BLOCKED_BY_LIST, Category.GENERAL), f.decide("tracker.io"))
        assertEquals(Verdict(Outcome.ALLOWED), f.decide("example.com"))
    }

    @Test fun profileRulesBeatGlobalRulesWhichBeatLists() {
        val f = Filter(
            profileRules = mapOf("social.com" to false, "ok.ads.com" to true),
            globalRules = mapOf("social.com" to true, "m.social.com" to true, "ads.com" to false),
            lists = mapOf(Category.ADS to DomainSet.of(sequenceOf("ads.com"))),
        )
        assertEquals(Outcome.BLOCKED_BY_RULE, f.decide("social.com").outcome)
        // The profile's rule for the parent still beats a more specific global rule.
        assertEquals(Outcome.BLOCKED_BY_RULE, f.decide("m.social.com").outcome)
        assertEquals(Verdict(Outcome.ALLOWED_BY_RULE), f.decide("ok.ads.com"))
        assertEquals(Verdict(Outcome.BLOCKED_BY_RULE), f.decide("x.ads.com"))
    }

    @Test fun mostSpecificCategoryLabelsANameInSeveralLists() {
        val all = DomainSet.of(sequenceOf("evil.com", "track.com", "ads.com"))
        val f = Filter(
            lists = mapOf(
                Category.GENERAL to all,
                Category.ADS to DomainSet.of(sequenceOf("ads.com", "track.com")),
                Category.TRACKERS to DomainSet.of(sequenceOf("track.com")),
                Category.MALWARE to DomainSet.of(sequenceOf("evil.com")),
            ),
        )
        assertEquals(Category.MALWARE, f.decide("a.evil.com").category)
        assertEquals(Category.TRACKERS, f.decide("track.com").category)
        assertEquals(Category.ADS, f.decide("ads.com").category)
        assertEquals(Verdict(Outcome.ALLOWED), f.decide("fine.com"))
        assertEquals(Verdict(Outcome.ALLOWED), Filter().decide("ads.com"))
    }

    /** Budget from docs/m3/architecture.md: 2 µs per name with 300,000 domains in 4 sets. */
    @Test fun decideStaysWithinBudget() {
        val sets = Category.entries.associateWith { c -> DomainSet.of((0 until 75_000).asSequence().map { "d$it.${c.name.lowercase()}.example" }) }
        val f = Filter(globalRules = mapOf("rule.example" to true), lists = sets)
        val names = Array(10_000) { if (it % 2 == 0) "x$it.sub.d$it.ads.example" else "miss$it.cdn.example.net" }
        repeat(200_000) { f.decide(names[it % names.size]) } // warm up
        val samples = LongArray(21) {
            val start = System.nanoTime()
            for (n in names) f.decide(n)
            (System.nanoTime() - start) / names.size
        }
        samples.sort()
        val median = samples[samples.size / 2]
        println("Filter.decide median ${median} ns/name, best ${samples[0]}")
        // The fastest run is asserted, so a busy build machine doesn't fail it; the median is printed.
        assertTrue("best ${samples[0]} ns", samples[0] < 2_000)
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
