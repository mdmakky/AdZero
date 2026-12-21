package app.adzero.engine

import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsTest {
    @Test fun parsesQueryWithEdns() {
        val q = Dns.parseQuery(query("Ads.Example.COM", DnsType.AAAA, edns = 4096))
        assertEquals("ads.example.com", q.name)
        assertEquals(DnsType.AAAA, q.type)
        assertEquals(4096, q.udpSize)
        assertTrue(q.hasEdns)
    }

    @Test fun blockedAnswersAreUnroutable() {
        for ((type, size) in listOf(DnsType.A to 4, DnsType.AAAA to 16)) {
            val raw = query("ads.com", type, edns = 1232)
            val out = Dns.blocked(Dns.parseQuery(raw))
            val r = Dns.parseReply(out)
            assertEquals("ads.com", r.name)
            assertEquals(Dns.BLOCKED_TTL.toLong(), r.ttlSeconds)
            val dataAt = r.ttlOffsets.single() + 6
            assertArrayEquals(ByteArray(size), out.copyOfRange(dataAt, dataAt + size))
            assertArrayEquals(raw.copyOf(2), out.copyOf(2))
        }
        val https = Dns.blocked(Dns.parseQuery(query("ads.com", 65)))
        assertEquals(0, https.answerCount())
        assertEquals(Rcode.NOERROR, https.rcode())
    }

    @Test fun readsCnamesAndLowestTtl() {
        val r = Dns.parseReply(reply(query("a.com"), listOf(cname("a.com", "b.com", 60), a("b.com", 1, 20))))
        assertEquals(listOf("b.com"), r.cnames)
        assertEquals(20, r.ttlSeconds)
    }

    @Test fun negativeTtlFollowsRfc2308() {
        val q = query("nope.com")
        assertEquals(30, Dns.parseReply(reply(q, authority = listOf(soa("com", 900, 30)), rcode = 3)).ttlSeconds)
        assertEquals(0, Dns.parseReply(reply(q, rcode = 3)).ttlSeconds)
        assertEquals(0, Dns.parseReply(reply(q, rcode = 2)).ttlSeconds)
    }

    @Test fun followsCompressionPointers() {
        val msg = message {
            writeShort(1); writeShort(0x8180); writeShort(1); writeShort(1); writeShort(0); writeShort(0)
            name("x.example.com"); writeShort(5); writeShort(1)
            writeShort(0xC00C); writeShort(5); writeShort(1); writeInt(9); writeShort(4); writeByte(1); writeBytes("y"); writeShort(0xC00E)
        }
        assertEquals(listOf("y.example.com"), Dns.parseReply(msg).cnames)
    }

    @Test fun rejectsPointerLoop() {
        val msg = query("a.com").also { it[12] = 0xC0.toByte(); it[13] = 12 }
        assertThrows(MalformedDns::class.java) { Dns.parseQuery(msg) }
    }

    /** Whatever arrives, the parsers either succeed or throw MalformedDns: nothing else may escape. */
    @Test fun survivesTruncationAndCorruption() {
        val valid = listOf(
            query("ads.example.com", edns = 1232),
            reply(query("a.com"), listOf(cname("a.com", "b.com"), a("b.com", 1)), listOf(soa("com", 60, 60))),
        )
        val random = Random(1)
        val inputs = valid.flatMap { m -> m.indices.map { m.copyOf(it) } } + List(20_000) {
            valid.random(random).copyOf().also { m -> repeat(1 + random.nextInt(4)) { m[random.nextInt(m.size)] = random.nextInt().toByte() } }
        }
        for (m in inputs) {
            try { Dns.parseQuery(m) } catch (_: MalformedDns) {}
            try { Dns.parseReply(m) } catch (_: MalformedDns) {}
        }
    }
}
