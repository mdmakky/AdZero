package app.adzero.engine

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/** Builds DNS messages independently of the production encoder. */
fun query(name: String, type: Int = DnsType.A, id: Int = 0x1234, edns: Int? = null): ByteArray = message {
    writeShort(id); writeShort(0x0100); writeShort(1); writeShort(0); writeShort(0); writeShort(if (edns != null) 1 else 0)
    name(name); writeShort(type); writeShort(1)
    if (edns != null) { writeByte(0); writeShort(41); writeShort(edns); writeInt(0); writeShort(0) }
}

class Rec(val name: String, val type: Int, val ttl: Int, val data: ByteArray)

fun a(name: String, ip: Int, ttl: Int = 300) = Rec(name, DnsType.A, ttl, message { writeInt(ip) })
fun cname(name: String, target: String, ttl: Int = 300) = Rec(name, DnsType.CNAME, ttl, message { name(target) })
fun soa(zone: String, ttl: Int, minimum: Int) =
    Rec(zone, DnsType.SOA, ttl, message { name("ns.$zone"); name("admin.$zone"); repeat(4) { writeInt(1) }; writeInt(minimum) })

fun reply(query: ByteArray, answers: List<Rec> = emptyList(), authority: List<Rec> = emptyList(), rcode: Int = 0): ByteArray {
    val q = Dns.parseQuery(query)
    return message {
        write(query, 0, 2); writeShort(0x8180 or rcode); writeShort(1); writeShort(answers.size); writeShort(authority.size); writeShort(0)
        write(query, 12, q.questionEnd - 12)
        (answers + authority).forEach {
            name(it.name); writeShort(it.type); writeShort(1); writeInt(it.ttl); writeShort(it.data.size); write(it.data)
        }
    }
}

fun DataOutputStream.name(n: String) {
    n.split('.').filter(String::isNotEmpty).forEach { writeByte(it.length); writeBytes(it) }
    writeByte(0)
}

fun message(block: DataOutputStream.() -> Unit): ByteArray =
    ByteArrayOutputStream().also { DataOutputStream(it).block() }.toByteArray()

fun ByteArray.rcode() = this[3].toInt() and 0xF
fun ByteArray.answerCount() = u16(this, 6)
