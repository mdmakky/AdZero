package app.adzero.engine

// Public since M2: the firewall's DNS gate (:firewall) builds its replies with these.

import java.nio.ByteBuffer

object Protocol {
    const val ICMP = 1
    const val TCP = 6
    const val UDP = 17
    const val ICMP6 = 58
}

/** An unfragmented IPv4 or IPv6 packet. */
class IpPacket(val src: ByteArray, val dst: ByteArray, val protocol: Int, val payload: ByteArray) {
    val isV6 get() = src.size == 16

    fun encode(): ByteArray {
        val out: ByteBuffer
        if (isV6) {
            out = ByteBuffer.allocate(V6_HEADER + payload.size)
            out.putInt(0x60000000).putShort(payload.size.toShort()).put(protocol.toByte()).put(64)
            out.put(src).put(dst)
        } else {
            out = ByteBuffer.allocate(V4_HEADER + payload.size)
            // DF is set, so the zero identification field is allowed (RFC 6864).
            out.putShort(0x4500).putShort(out.capacity().toShort()).putInt(0x4000).put(64).put(protocol.toByte())
            out.putShort(0).put(src).put(dst)
            out.putShort(10, checksum(out.array(), 0, V4_HEADER).toShort())
        }
        return out.put(payload).array()
    }

    companion object {
        const val V4_HEADER = 20
        const val V6_HEADER = 40

        /** Null for anything malformed, fragmented or not IP. */
        fun parse(b: ByteArray, len: Int): IpPacket? = when {
            len < V4_HEADER -> null
            u8(b, 0) shr 4 == 4 -> parseV4(b, len)
            u8(b, 0) shr 4 == 6 && len >= V6_HEADER -> parseV6(b, len)
            else -> null
        }

        private fun parseV4(b: ByteArray, len: Int): IpPacket? {
            val header = (u8(b, 0) and 0xF) * 4
            val total = u16(b, 2)
            val fragmented = u16(b, 6) and 0x3FFF != 0
            if (header < V4_HEADER || total < header || total > len || fragmented) return null
            return IpPacket(b.copyOfRange(12, 16), b.copyOfRange(16, 20), u8(b, 9), b.copyOfRange(header, total))
        }

        private fun parseV6(b: ByteArray, len: Int): IpPacket? {
            val end = V6_HEADER + u16(b, 4)
            if (end > len) return null
            var next = u8(b, 6)
            var at = V6_HEADER
            // Hop-by-hop, routing and destination options share one layout.
            while (next == 0 || next == 43 || next == 60) {
                if (at + 8 > end) return null
                next = u8(b, at)
                at += (u8(b, at + 1) + 1) * 8
            }
            if (at > end) return null
            return IpPacket(b.copyOfRange(8, 24), b.copyOfRange(24, 40), next, b.copyOfRange(at, end))
        }
    }
}

fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF

fun u16(b: ByteArray, i: Int) = u8(b, i) shl 8 or u8(b, i + 1)

/** Internet checksum (RFC 1071). [initial] carries a pseudo-header sum. */
fun checksum(b: ByteArray, from: Int, to: Int, initial: Long = 0): Int {
    var sum = initial
    var i = from
    while (i + 1 < to) {
        sum += u16(b, i)
        i += 2
    }
    if (i < to) sum += u8(b, i) shl 8
    while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
    return sum.toInt().inv() and 0xFFFF
}

/** Checksum of a TCP, UDP or ICMPv6 segment including the pseudo-header. */
fun transportChecksum(src: ByteArray, dst: ByteArray, protocol: Int, segment: ByteArray): Int {
    var sum = protocol.toLong() + segment.size
    for (addr in arrayOf(src, dst)) for (i in addr.indices step 2) sum += u16(addr, i)
    return checksum(segment, 0, segment.size, sum)
}

/** A UDP packet answering [request], with addresses and ports swapped. */
fun udpReply(request: IpPacket, data: ByteArray): ByteArray {
    val seg = ByteBuffer.allocate(8 + data.size)
    seg.put(request.payload, 2, 2).put(request.payload, 0, 2).putShort(seg.capacity().toShort()).putShort(0).put(data)
    val sum = transportChecksum(request.dst, request.src, Protocol.UDP, seg.array())
    seg.putShort(6, (if (sum == 0) 0xFFFF else sum).toShort()) // zero would mean "no checksum"
    return IpPacket(request.dst, request.src, Protocol.UDP, seg.array()).encode()
}

/** ICMP port unreachable, so the sender fails at once instead of timing out. */
internal fun portUnreachable(request: IpPacket): ByteArray {
    val original = request.encode()
    val quoted = original.copyOf(minOf(original.size, 512))
    val msg = ByteBuffer.allocate(8 + quoted.size)
    msg.put(if (request.isV6) 1 else 3).put(if (request.isV6) 4 else 3).putShort(0).putInt(0).put(quoted)
    val protocol = if (request.isV6) Protocol.ICMP6 else Protocol.ICMP
    val sum = if (request.isV6) {
        transportChecksum(request.dst, request.src, protocol, msg.array())
    } else {
        checksum(msg.array(), 0, msg.capacity())
    }
    msg.putShort(2, sum.toShort())
    return IpPacket(request.dst, request.src, protocol, msg.array()).encode()
}
