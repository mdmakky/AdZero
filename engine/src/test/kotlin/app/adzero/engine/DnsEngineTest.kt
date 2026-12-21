package app.adzero.engine

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DnsEngineTest {
    private var now = 0L
    private var calls = 0
    private val events = mutableListOf<DnsEvent>()
    private var answer: (ByteArray) -> ByteArray = { reply(it, listOf(a(Dns.parseQuery(it).name, 0x01020304, 100))) }

    private fun engine(filter: Filter = Filter()) =
        DnsEngine({ calls++; answer(it) }, filter, { now }, { events += it })

    private fun ttl(reply: ByteArray) = Dns.parseReply(reply).ttlSeconds

    @Test fun allowedQueryIsForwardedWithClientId() = runTest {
        val out = engine().resolve(query("Example.com", id = 0xBEEF))!!
        assertEquals(0xBEEF, u16(out, 0))
        assertEquals(1, out.answerCount())
        assertArrayEquals(query("Example.com").copyOfRange(12, 25), out.copyOfRange(12, 25))
        assertEquals(Outcome.ALLOWED, events.single().outcome)
    }

    @Test fun blockedQueryNeverReachesUpstream() = runTest {
        engine(Filter(lists = DomainSet.of(sequenceOf("ads.com")))).resolve(query("x.ads.com"))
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
        val e = engine(Filter(lists = lists))
        repeat(2) { // second pass is served from the cache
            e.resolve(query("m.shop.com"))
            assertEquals(Outcome.BLOCKED_ALIAS, events.last().outcome)
        }
        e.filter = Filter(mapOf("shop.com" to true), lists)
        e.resolve(query("m.shop.com"))
        assertEquals(Outcome.ALLOWED_BY_RULE, events.last().outcome)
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
}
