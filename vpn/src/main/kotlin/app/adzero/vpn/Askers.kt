package app.adzero.vpn

import android.net.ConnectivityManager
import android.system.OsConstants
import app.adzero.engine.Asker
import app.adzero.engine.IpPacket
import app.adzero.engine.u16
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Finds the app behind each DNS query in DNS-only mode, beside the answer and never before it (decision D7).
 * Spike S1: the lookup is one Binder call of about 1 ms, and it misses when the resolver closed its socket
 * first, mostly for answers AdZero gives at once. A miss or a full queue leaves the app "not recorded".
 */
internal class Askers(private val connectivity: ConnectivityManager) {
    private val pool = ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, ArrayBlockingQueue(64)) { r ->
        Thread(r, "dns-asker").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    fun find(ip: IpPacket, asker: Asker) {
        try {
            pool.execute {
                asker.uid = try {
                    connectivity.getConnectionOwnerUid(
                        OsConstants.IPPROTO_UDP,
                        InetSocketAddress(InetAddress.getByAddress(ip.src), u16(ip.payload, 0)),
                        InetSocketAddress(InetAddress.getByAddress(ip.dst), u16(ip.payload, 2)),
                    )
                } catch (_: RuntimeException) {
                    -1
                }
            }
        } catch (_: RejectedExecutionException) {
            // Full: this lookup stays "app not recorded".
        }
    }
}
