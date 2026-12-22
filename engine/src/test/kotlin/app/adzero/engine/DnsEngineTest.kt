package app.adzero.engine

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DnsEngineTest {
    private var now = 0L
    private var calls = 0
    private val events = mutableListOf<DnsEvent>()
    private var answer: (ByteArray) -> ByteArray = { reply(it, listOf(a(Dns.parseQuery(it).name, 0x01020304, 100))) }

    private var clockCalls = 0

    private fun engine(filter: Filter = Filter()) =
        DnsEngine({ calls++; answer(it) }, filter, { clockCalls++; now }, { events += it })

    private fun ttl(reply: ByteArray) = Dns.parseReply(reply).ttlSeconds

    @Test fun allowedQueryIsForwardedWithClientId() = runTest {
        val out = engine().resolve(query("Example.com", id = 0xBEEF))!!
        assertEquals(0xBEEF, u16(out, 0))
        assertEquals(1, out.answerCount())
        assertArrayEquals(query("Example.com").copyOfRange(12, 25), out.copyOfRange(12, 25))
        assertEquals(Outcome.ALLOWED, events.single().outcome)
    }

    @Test fun blockedQueryNeverReachesUpstream() = runTest {
        engine(Filter(lists = mapOf(Category.GENERAL to DomainSet.of(sequenceOf("ads.com"))))).resolve(query("x.ads.com"))
        assertEquals(0, calls)
        assertEquals(Outcome.BLOCKED_BY_LIST, events.single().outcome)
    }

    @Test fun cacheAgesTtlThenExpires() = runTest {
        val e = engine()
        assertEquals("capped for the client", 60, ttl(e.resolve(query("a.com", id = 1))!!))
        now = 70_000
        val hit = e.resolve(query("a.com", id = 2))!!
        assertEquals(1, calls)
        assertEquals(2, u16(hit, 0))
        assertEquals(30, ttl(hit))
        now = 100_000
        assertEquals(60, ttl(e.resolve(query("a.com"))!!))
        assertEquals(2, calls)
        e.resolve(query("a.com", DnsType.AAAA))
        assertEquals(3, calls)
    }

    @Test fun newBlockRuleAppliesToCachedNames() = runTest {
        val e = engine()
        e.resolve(query("a.com"))
        e.filter = Filter(mapOf("a.com" to false))
        e.resolve(query("a.com"))
        assertEquals(Outcome.BLOCKED_BY_RULE, events.last().outcome)
    }

    @Test fun cloakedTrackerIsBlockedUnlessUserAllowsTheName() = runTest {
        answer = { reply(it, listOf(cname("m.shop.com", "tracker.io"), a("tracker.io", 1))) }
        val lists = DomainSet.of(sequenceOf("tracker.io"))
        val e = engine(Filter(lists = mapOf(Category.GENERAL to lists)))
        repeat(2) { // second pass is served from the cache
            e.resolve(query("m.shop.com"))
            assertEquals(Outcome.BLOCKED_ALIAS, events.last().outcome)
        }
        e.filter = Filter(globalRules = mapOf("shop.com" to true), lists = mapOf(Category.GENERAL to lists))
        e.resolve(query("m.shop.com"))
        assertEquals(Outcome.ALLOWED_BY_RULE, events.last().outcome)
    }

    @Test fun eventsCarryCategoryAndUid() = runTest {
        val e = engine(
            Filter(lists = mapOf(Category.TRACKERS to DomainSet.of(sequenceOf("tracker.io")), Category.ADS to DomainSet.of(sequenceOf("ads.com")))),
        )
        e.resolve(query("x.ads.com"), Asker(10_100))
        assertEquals(listOf(Outcome.BLOCKED_BY_LIST, Category.ADS, 10_100), events.last().let { listOf(it.outcome, it.category, it.uid) })
        e.resolve(query("ok.com"))
        assertEquals(listOf(Outcome.ALLOWED, null, null), events.last().let { listOf(it.outcome, it.category, it.uid) })

        // A cloaked tracker is labelled with its target's category, also when served from the cache.
        answer = { reply(it, listOf(cname("m.shop.com", "tracker.io"), a("tracker.io", 1))) }
        repeat(2) {
            e.resolve(query("m.shop.com"), Asker(10_200))
            assertEquals(listOf(Outcome.BLOCKED_ALIAS, Category.TRACKERS, 10_200), events.last().let { listOf(it.outcome, it.category, it.uid) })
        }

        // An app found after the answer still lands on the event, and UID 0 or -1 means "not recorded".
        val late = Asker()
        e.resolve(query("ok.com"), late)
        val event = events.last()
        assertEquals(null, event.uid)
        late.uid = 10_250
        assertEquals(10_250, event.uid)
        late.uid = 0
        assertEquals(null, event.uid)
        late.uid = -1
        assertEquals(null, event.uid)

        answer = { throw IOException("down") }
        e.resolve(query("down.com"), Asker(10_300))
        assertEquals(listOf(Outcome.FAILED, null, 10_300), events.last().let { listOf(it.outcome, it.category, it.uid) })
    }

    @Test fun selfTestNamesAreAnsweredLocallyAndNeverSentUpstream() = runTest {
        var upstreamCalls = 0
        val e = DnsEngine({ upstreamCalls++; answer(it) }, Filter(), { now }) { events += it }
        val seen = mutableListOf<String>()
        e.onSelfTest = { seen += it }
        assertEquals(Rcode.NXDOMAIN, e.resolve(query("r4nd0m.adzero-selftest.invalid"))!!.rcode())
        assertEquals(listOf("r4nd0m.adzero-selftest.invalid"), seen)
        assertEquals(0, upstreamCalls)
        assertTrue(events.isEmpty())
    }

        @Test fun failureIsServfailAndNotCached() = runTest {
        val good = answer
        answer = { throw IOException("down") }
        val e = engine()
        assertEquals(Rcode.SERVFAIL, e.resolve(query("a.com"))!!.rcode())
        answer = { reply(query("other.com")) }
        assertEquals("mismatched reply", Rcode.SERVFAIL, e.resolve(query("a.com"))!!.rcode())
        answer = { byteArrayOf(1, 2, 3) }
        assertEquals("garbage reply", Rcode.SERVFAIL, e.resolve(query("a.com"))!!.rcode())
        answer = good
        assertEquals(Rcode.NOERROR, e.resolve(query("a.com"))!!.rcode())
    }

    @Test fun oddMessages() = runTest {
        val e = engine()
        assertNull(e.resolve(ByteArray(5)))
        assertNull("a reply must not be answered", e.resolve(reply(query("a.com"))))
        assertEquals(Rcode.FORMERR, e.resolve(query("a.com").copyOf(14))!!.rcode())
        assertEquals(Rcode.NOTIMP, e.resolve(query("a.com").also { it[2] = 0x28 })!!.rcode())
        assertEquals(Rcode.NXDOMAIN, e.resolve(query("use-application-dns.net"))!!.rcode())
    }

    @Test fun inFlightQueriesAreCapped() = runTest {
        val gate = CompletableDeferred<Unit>()
        val e = DnsEngine({ gate.await(); answer(it) }, Filter(), { now })
        repeat(256) { launch { e.resolve(query("h$it.com")) } }
        runCurrent()
        assertEquals(Rcode.SERVFAIL, e.resolve(query("extra.com"))!!.rcode())
        gate.complete(Unit)
    }

    private val lists = Category.entries.associateWith { c -> DomainSet.of(sequenceOf("${c.name.lowercase()}.com")) }

    private fun outcome() = events.last().let { it.outcome to it.category }

    @Test fun allowanceLiftsOnlyAdsAndGeneralListBlocks() = runTest {
        val e = engine(Filter(profileRules = mapOf("p.ads.com" to false), globalRules = mapOf("g.ads.com" to false), lists = lists))
        e.allowances = mapOf(DnsEngine.ALL_APPS to 1_000)
        for (name in listOf("x.ads.com", "general.com")) {
            assertEquals("lifted answers have TTL 0", 0, ttl(e.resolve(query(name))!!))
            assertEquals(Outcome.ALLOWED_BY_ALLOWANCE, outcome().first)
        }
        assertEquals(Category.GENERAL, outcome().second)
        for (name in listOf("p.ads.com", "g.ads.com", "trackers.com", "malware.com")) {
            assertEquals(name, Dns.BLOCKED_TTL.toLong(), ttl(e.resolve(query(name))!!))
            assertTrue(name, events.last().outcome.blocked)
        }
        assertEquals(2, calls)
    }

    @Test fun allowanceNeverLiftsAnAliasOfATrackerOrMalware() = runTest {
        val e = engine(Filter(lists = lists))
        e.allowances = mapOf(DnsEngine.ALL_APPS to 1_000)
        answer = { reply(it, listOf(cname("m.shop.com", "x.ads.com"), cname("x.ads.com", "malware.com"), a("malware.com", 1))) }
        assertEquals(Dns.BLOCKED_TTL.toLong(), ttl(e.resolve(query("m.shop.com"))!!))
        assertEquals(Outcome.BLOCKED_ALIAS to Category.MALWARE, outcome())

        answer = { reply(it, listOf(cname("m.news.com", "x.ads.com"), a("x.ads.com", 1))) }
        assertEquals(0, ttl(e.resolve(query("m.news.com"))!!))
        assertEquals(Outcome.ALLOWED_BY_ALLOWANCE to Category.ADS, outcome())
        e.allowances = mapOf(DnsEngine.ALL_APPS to 0)
        assertEquals("cached, still blocked, TTL 0", 0, ttl(e.resolve(query("m.news.com"))!!))
        assertEquals(Outcome.BLOCKED_ALIAS to Category.ADS, outcome())
    }

    @Test fun allAppsLiftsForAnyAsker() = runTest {
        val e = engine(Filter(lists = lists))
        e.allowances = mapOf(DnsEngine.ALL_APPS to 1_000)
        for (asker in listOf(null, Asker(), Asker(-1), Asker(10_100))) {
            e.resolve(query("x.ads.com"), asker)
            assertEquals(Outcome.ALLOWED_BY_ALLOWANCE, outcome().first)
        }
    }

    @Test fun perUidAllowanceLiftsOnlyThatUid() = runTest {
        val e = engine(Filter(lists = lists))
        e.allowances = mapOf(10_100 to 1_000)
        assertEquals(0, ttl(e.resolve(query("x.ads.com"), Asker(10_100))!!))
        assertEquals(Outcome.ALLOWED_BY_ALLOWANCE, outcome().first)
        for (asker in listOf(Asker(10_200), Asker(), null)) {
            assertEquals("blocked, TTL 0", 0, ttl(e.resolve(query("x.ads.com"), asker)!!))
            assertEquals(Outcome.BLOCKED_BY_LIST, outcome().first)
        }
    }

    @Test fun allowanceEndsByTheClock() = runTest {
        val e = engine(Filter(lists = lists))
        e.allowances = mapOf(10_100 to 1_000, DnsEngine.ALL_APPS to 500)
        now = 999
        e.resolve(query("x.ads.com"), Asker(10_100))
        assertEquals(Outcome.ALLOWED_BY_ALLOWANCE, outcome().first)
        e.resolve(query("x.ads.com"), Asker(10_200))
        assertEquals("ALL_APPS ended at 500", Outcome.BLOCKED_BY_LIST, outcome().first)
        now = 1_000
        assertEquals(0, ttl(e.resolve(query("x.ads.com"), Asker(10_100))!!))
        assertEquals(Outcome.BLOCKED_BY_LIST, outcome().first)
        e.allowances = emptyMap()
        assertEquals(Dns.BLOCKED_TTL.toLong(), ttl(e.resolve(query("x.ads.com", DnsType.AAAA), Asker(10_100))!!))
    }

    @Test fun emptyAllowancesTakeTheOldPath() = runTest {
        val e = engine(Filter(lists = lists))
        e.resolve(query("x.ads.com"), Asker(10_100))
        assertEquals(0, clockCalls)
        e.allowances = mapOf(10_200 to 1_000)
        e.resolve(query("x.ads.com"), Asker(10_100))
        assertEquals(1, clockCalls)
        assertEquals(0, calls)
    }
}
