package app.adzero.probe

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Makes one kind of connection on request and reports what happened, as this app's UID.
 *
 * `am broadcast -f 32 -n app.adzero.probe.a/app.adzero.probe.Probe --es op tcp --es host 1.1.1.1 --ei port 443`
 * prints `data="uid=10234 port=41532 ok ms=12"` or `data="uid=... err=ConnectException:..."`.
 * `--es op adsdk --es host 192.168.0.144 [--es zone sdk-a.adzero-lab.test]` prints `data="uid=... loaded=true lookups=5 ok ms=..."`.
 */
class Probe : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread {
            val out = StringBuilder("uid=${Process.myUid()}")
            val started = SystemClock.elapsedRealtime()
            try {
                run(intent, out)
                out.append(" ok")
            } catch (e: Exception) {
                out.append(" err=${e.javaClass.simpleName}:${e.message}")
            }
            pending.resultData = "$out ms=${SystemClock.elapsedRealtime() - started}"
            pending.finish()
        }
    }

    private fun run(i: Intent, out: StringBuilder) {
        val host = i.getStringExtra("host").orEmpty()
        val port = i.getIntExtra("port", 0)
        when (val op = i.getStringExtra("op")) {
            "tcp" -> Socket().use { s ->
                s.bind(InetSocketAddress(0)) // the local port is known even if connecting fails
                out.append(" port=${s.localPort}")
                s.connect(InetSocketAddress(host, port), 5_000)
                if (i.getBooleanExtra("http", false)) {
                    s.soTimeout = 5_000
                    s.getOutputStream().write("GET / HTTP/1.0\r\nHost: probe\r\n\r\n".toByteArray())
                    out.append(" status=" + s.getInputStream().bufferedReader().readLine()?.replace(' ', '_'))
                }
            }
            "udp" -> DatagramSocket(0).use { s ->
                out.append(" port=${s.localPort}")
                s.soTimeout = 3_000
                val target = InetSocketAddress(host, port)
                val payload = if (port == 53) dnsQuery("example.com") else Random.nextBytes(i.getIntExtra("size", 200))
                val connected = i.getBooleanExtra("connected", true)
                if (connected) s.connect(target)
                s.send(DatagramPacket(payload, payload.size, target))
                val reply = DatagramPacket(ByteArray(65_535), 65_535)
                s.receive(reply)
                check(port == 53 || reply.data.copyOf(reply.length).contentEquals(payload)) { "echo differs" }
                out.append(" bytes=${reply.length}")
            }
            "https" -> {
                val c = URL(i.getStringExtra("url")).openConnection() as HttpURLConnection
                c.connectTimeout = 5_000
                c.readTimeout = 5_000
                out.append(" status=${c.responseCode} bytes=${c.inputStream.use { it.readBytes().size }}")
            }
            "resolve" -> out.append(" addrs=" + InetAddress.getAllByName(host).joinToString(",") { it.hostAddress!! })
            "download" -> {
                val n = i.getIntExtra("count", 1)
                val limit = i.getIntExtra("limit", Int.MAX_VALUE)
                val totals = LongArray(n)
                val errors = arrayOfNulls<Exception>(n)
                (0 until n).map { k ->
                    thread {
                        try { totals[k] = download(i.getStringExtra("url")!!, limit) } catch (e: Exception) { errors[k] = e }
                    }
                }.forEach { it.join() }
                out.append(" bytes=${totals.sum()}")
                errors.filterNotNull().firstOrNull()?.let { throw it }
            }
            // One connection that keeps sending a byte, for up to 8 s: it notices at once when it is reset.
            "chat" -> Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 5_000)
                repeat(80) {
                    s.getOutputStream().write('x'.code)
                    Thread.sleep(100)
                }
            }
            // One UDP flow to an echo server for 8 s, ten datagrams a second: how many came back, and the last one that did.
            "flow" -> DatagramSocket().use { s ->
                s.connect(InetSocketAddress(host, port))
                s.soTimeout = 100
                var echoes = 0
                var last = -1
                val until = SystemClock.elapsedRealtime() + 8_000
                var sent = 0
                while (SystemClock.elapsedRealtime() < until) {
                    runCatching { s.send(DatagramPacket(byteArrayOf(sent.toByte()), 1)) } // refused sends are what is measured
                    sent++
                    val reply = DatagramPacket(ByteArray(1), 1)
                    val began = SystemClock.elapsedRealtime()
                    if (runCatching { s.receive(reply) }.isSuccess) {
                        echoes++
                        last = reply.data[0].toInt()
                    }
                    Thread.sleep((began + 100 - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                }
                out.append(" sent=$sent echoes=$echoes last=$last")
            }
            "connects" -> {
                val n = i.getIntExtra("count", 50)
                val times = (1..n).map {
                    val t = System.nanoTime()
                    Socket().use { it.connect(InetSocketAddress(host, port), 5_000) }
                    (System.nanoTime() - t) / 1_000
                }.sorted()
                out.append(" median_us=${times[n / 2]} p90_us=${times[n * 9 / 10]}")
            }
            "adsdk" -> adsdk(host, i.getStringExtra("zone") ?: "sdk-a.adzero-lab.test", out)
            else -> error("unknown op $op")
        }
    }

    /** The network shape of an ad SDK: ad request, creative, tracking. No reward logic, never a real ad network. */
    private fun adsdk(host: String, zone: String, out: StringBuilder) {
        var lookups = 0
        fun lookup(name: String): List<InetAddress>? {
            lookups++
            return try { InetAddress.getAllByName(name).toList() } catch (e: java.net.UnknownHostException) { null }
        }
        // Only AdZero's blocked answer means blocked; NXDOMAIN got past AdZero, as .test names do not exist upstream.
        val blocked = lookup("req.$zone")?.all { it.isAnyLocalAddress } == true
        val loaded = !blocked && runCatching { download("http://$host:8099/creative.bin", Int.MAX_VALUE) }.getOrNull() == 1L shl 20
        repeat(3) {
            if (it > 0) Thread.sleep(5_000)
            lookup("trk.$zone")
        }
        if (loaded) lookup("cdn.$zone")
        out.append(" loaded=$loaded lookups=$lookups")
    }

    private fun download(url: String, limit: Int): Long {
        val c = URL(url).openConnection() as HttpURLConnection
        c.readTimeout = 10_000
        var total = 0L
        c.inputStream.use { input ->
            val buffer = ByteArray(65_536)
            while (total < limit) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
            }
        }
        return total
    }

    private fun dnsQuery(name: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeShort(Random.nextInt(65_536)); writeShort(0x0100); writeShort(1); writeShort(0); writeInt(0)
            name.split('.').forEach { writeByte(it.length); writeBytes(it) }
            writeByte(0); writeShort(1); writeShort(1)
        }
        return bytes.toByteArray()
    }
}
