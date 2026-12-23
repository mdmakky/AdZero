package app.adzero.engine

import java.nio.ByteBuffer

object DnsType {
    const val A = 1
    const val CNAME = 5
    const val SOA = 6
    const val AAAA = 28
    const val OPT = 41
}

object Rcode {
    const val NOERROR = 0
    const val FORMERR = 1
    const val SERVFAIL = 2
    const val NXDOMAIN = 3
    const val NOTIMP = 4
}

class MalformedDns(message: String) : Exception(message)

/** A single-question query. [raw] is the message exactly as the client sent it. */
class DnsQuery(
    val raw: ByteArray,
    val name: String,
    val type: Int,
    val klass: Int,
    /** Offset of the first byte after the question. */
    val questionEnd: Int,
    /** Largest UDP reply the client accepts: 512 unless it sent EDNS. */
    val udpSize: Int,
    val hasEdns: Boolean,
    val dnssecOk: Boolean,
) {
    /** Checking Disabled. Together with [dnssecOk] it changes the upstream answer, so both are part of the cache key. */
    val checkingDisabled get() = raw[3].toInt() and 0x10 != 0
}

/** What the engine needs to know about an upstream reply. */
class DnsReply(
    val rcode: Int,
    val name: String,
    val type: Int,
    /** CNAME targets in the answer, used to detect cloaked trackers. */
    val cnames: List<String>,
    val ttlOffsets: IntArray,
    /** Seconds this reply may be cached; 0 means do not cache. */
    val ttlSeconds: Long,
    /** M6: A and AAAA addresses in the answer, 4 or 16 bytes each, for connection domain hints. */
    val addresses: List<ByteArray> = emptyList(),
)

object Dns {
    const val HEADER = 12
    const val MAX_MESSAGE = 65535
    private const val MIN_UDP = 512
    private const val MAX_TTL = 86_400L

    /**
     * Replies above this are truncated so the client retries over TCP. It keeps packets inside the
     * IPv6 minimum MTU, which is also the size recommended by DNS Flag Day 2020.
     */
    const val MAX_UDP = 1232

    /**
     * Android keeps its own DNS cache, which AdZero cannot clear. Short TTLs bound how long an answer
     * given before a rule change stays in use. AdZero's cache keeps the original TTL.
     */
    const val BLOCKED_TTL = 10
    const val MAX_CLIENT_TTL = 60L

    fun parseQuery(msg: ByteArray): DnsQuery {
        val r = Reader(msg, 4)
        if (r.u16() != 1) throw MalformedDns("expected one question")
        val answers = r.u16() + r.u16()
        val additional = r.u16()
        val name = r.name()
        val type = r.u16()
        val klass = r.u16()
        val end = r.pos

        var udp = MIN_UDP
        var edns = false
        var dnssecOk = false
        repeat(answers + additional) {
            r.name()
            val t = r.u16()
            val c = r.u16()
            val ttl = r.u32()
            r.skip(r.u16())
            if (t == DnsType.OPT) {
                edns = true
                udp = c.coerceAtLeast(MIN_UDP)
                dnssecOk = ttl and 0x8000 != 0L
            }
        }
        return DnsQuery(msg, name, type, klass, end, udp, edns, dnssecOk)
    }

    fun parseReply(msg: ByteArray): DnsReply {
        val r = Reader(msg, 2)
        val flags = r.u16()
        if (flags and 0x8000 == 0) throw MalformedDns("not a reply")
        if (r.u16() != 1) throw MalformedDns("expected one question")
        val answers = r.u16()
        val authority = r.u16()
        val additional = r.u16()
        val name = r.name()
        val type = r.u16()
        r.u16()

        val cnames = mutableListOf<String>()
        val addresses = mutableListOf<ByteArray>()
        val ttlOffsets = mutableListOf<Int>()
        var minTtl = Long.MAX_VALUE
        var negativeTtl = 0L
        repeat(answers + authority + additional) { i ->
            r.name()
            val t = r.u16()
            r.u16()
            val ttlAt = r.pos
            // RFC 2181: a TTL with the top bit set counts as zero.
            val ttl = r.u32().let { if (it > Int.MAX_VALUE) 0 else it }
            val length = r.u16()
            val dataEnd = r.pos + length
            if (t != DnsType.OPT) ttlOffsets += ttlAt
            if (i < answers) {
                minTtl = minOf(minTtl, ttl)
                if (t == DnsType.CNAME) cnames += Reader(msg, r.pos).name()
                if (t == DnsType.A && length == 4 || t == DnsType.AAAA && length == 16) {
                    if (dataEnd > msg.size) throw MalformedDns("truncated address")
                    addresses += msg.copyOfRange(r.pos, dataEnd)
                }
            } else if (i < answers + authority && t == DnsType.SOA) {
                // RFC 2308: negative answers live for min(SOA TTL, SOA MINIMUM).
                val soa = Reader(msg, r.pos)
                soa.name()
                soa.name()
                soa.skip(16)
                negativeTtl = minOf(ttl, soa.u32())
            }
            r.skip(dataEnd - r.pos)
        }
        val rcode = flags and 0xF
        val truncated = flags and 0x0200 != 0
        val ttl = when {
            truncated -> 0
            rcode == Rcode.NOERROR && cnames.size < answers -> minTtl
            // A lone CNAME chain ending in nothing is a negative answer too.
            rcode == Rcode.NOERROR || rcode == Rcode.NXDOMAIN -> minOf(minTtl, negativeTtl)
            else -> 0
        }
        return DnsReply(rcode, name, type, cnames, ttlOffsets.toIntArray(), ttl.coerceIn(0, MAX_TTL), addresses)
    }

    /**
     * The answer for a blocked name: an unroutable address, or "no such record" for other types.
     * [ttl] is 0 for blocks an active ad allowance could lift, so Android does not keep them (M4, R9).
     */
    fun blocked(q: DnsQuery, ttl: Int = BLOCKED_TTL): ByteArray = answer(
        q,
        Rcode.NOERROR,
        when (q.type) {
            DnsType.A -> ByteArray(4)
            DnsType.AAAA -> ByteArray(16)
            else -> null
        },
        ttl,
    )

    fun answer(q: DnsQuery, rcode: Int, address: ByteArray? = null, ttl: Int = BLOCKED_TTL): ByteArray {
        val size = q.questionEnd + (if (address != null) 12 + address.size else 0) + (if (q.hasEdns) 11 else 0)
        val out = ByteBuffer.allocate(size)
        out.put(q.raw, 0, 2)
        out.putShort(replyFlags(q.raw, rcode).toShort())
        out.putShort(1)
        out.putShort(if (address != null) 1 else 0)
        out.putShort(0)
        out.putShort(if (q.hasEdns) 1 else 0)
        out.put(q.raw, HEADER, q.questionEnd - HEADER)
        if (address != null) {
            out.putShort(0xC00C.toShort()) // pointer to the question name
            out.putShort(q.type.toShort())
            out.putShort(q.klass.toShort())
            out.putInt(ttl)
            out.putShort(address.size.toShort())
            out.put(address)
        }
        if (q.hasEdns) {
            out.put(0)
            out.putShort(DnsType.OPT.toShort())
            out.putShort(MAX_UDP.toShort())
            out.putInt(0)
            out.putShort(0)
        }
        return out.array()
    }

    /** Header-only reply for a message whose question could not be read. */
    fun headerError(msg: ByteArray, rcode: Int): ByteArray {
        val out = ByteBuffer.allocate(HEADER)
        out.put(msg, 0, 2)
        out.putShort(replyFlags(msg, rcode).toShort())
        return out.array()
    }

    /** Drops every record and sets TC, telling the client to retry over TCP. */
    fun truncated(q: DnsQuery, reply: ByteArray): ByteArray {
        val out = answer(q, reply[3].toInt() and 0xF)
        out[2] = (out[2].toInt() or 0x02).toByte()
        return out
    }

    // QR and RA set; opcode, RD and CD echoed.
    private fun replyFlags(query: ByteArray, rcode: Int): Int {
        val flags = (query[2].toInt() and 0xFF shl 8) or (query[3].toInt() and 0xFF)
        return 0x8080 or (flags and 0x7910) or rcode
    }

    /** Bounds-checked: every read past the end throws [MalformedDns]. */
    private class Reader(private val b: ByteArray, var pos: Int) {
        private fun at(i: Int): Int {
            if (i !in b.indices) throw MalformedDns("read past end")
            return b[i].toInt() and 0xFF
        }

        fun u16(): Int = (at(pos) shl 8 or at(pos + 1)).also { pos += 2 }

        fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()

        fun skip(n: Int) {
            if (n < 0 || pos + n > b.size) throw MalformedDns("bad length")
            pos += n
        }

        /** Lower-cased dotted name without the trailing dot; the root is "". */
        fun name(): String {
            val out = StringBuilder()
            var p = pos
            var after = -1
            var jumps = 0
            while (true) {
                val len = at(p)
                when {
                    len == 0 -> {
                        pos = if (after >= 0) after else p + 1
                        return out.toString()
                    }
                    len and 0xC0 == 0xC0 -> {
                        if (after < 0) after = p + 2
                        if (++jumps > 32) throw MalformedDns("pointer loop")
                        p = (len and 0x3F shl 8) or at(p + 1)
                    }
                    len and 0xC0 != 0 -> throw MalformedDns("bad label")
                    else -> {
                        if (out.isNotEmpty()) out.append('.')
                        for (i in p + 1..p + len) {
                            val c = at(i).toChar()
                            when {
                                c in 'A'..'Z' -> out.append(c + 32)
                                c in '!'..'~' && c != '.' && c != '\\' -> out.append(c)
                                // Escaped so odd labels cannot impersonate a different name.
                                else -> out.append('\\').append(c.code.toString().padStart(3, '0'))
                            }
                        }
                        if (out.length > 1024) throw MalformedDns("name too long")
                        p += len + 1
                    }
                }
            }
        }
    }
}
