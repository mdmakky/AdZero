package app.adzero.firewall

import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * The native forwarding engine (libadzfwd, docs/m2/forwarding-engine.md). Only this class knows about JNI.
 * lwIP is one global stack, so only one engine may exist at a time.
 *
 * Lifecycle: construct, call [run] on a dedicated thread, then [close] from any thread; close stops the engine,
 * waits for [run] to return and frees it.
 */
class NativeEngine(tunFd: Int, mtu: Int, dns4: InetAddress, dns6: InetAddress, listener: Listener) : AutoCloseable {
    /** Called on the engine thread. Implementations must not block. */
    interface Listener {
        /** Answer with [verdict]. [fd] is the upstream socket: protect it before allowing, never close it. */
        fun onNewFlow(id: Long, protocol: Int, src: InetSocketAddress, dst: InetSocketAddress, fd: Int)
        fun onDns(packet: ByteArray)

        /** [bytesIn] is remote to app. Also called for refused flows, with zero bytes. */
        fun onFlowClosed(id: Long, bytesIn: Long, bytesOut: Long)
    }

    private val handle: Long = nativeCreate(tunFd, mtu, dns4.address, dns6.address, Bridge(listener))
    private val done = Object()
    private var running = false
    private var closed = false

    init {
        check(handle != 0L) { "Native engine not created: another one is running, or the arguments are wrong" }
    }

    /** Blocks until [close]. Returns 0, or -errno when the tun failed. */
    fun run(): Int {
        synchronized(done) {
            check(!running && !closed)
            running = true
        }
        try {
            return nativeRun(handle)
        } finally {
            synchronized(done) {
                running = false
                done.notifyAll()
            }
        }
    }

    fun verdict(id: Long, allow: Boolean, uid: Int) = nativeVerdict(handle, id, allow, uid)

    /** [Network.getNetworkHandle] for new upstream sockets; 0 for none. */
    fun setNetwork(networkHandle: Long) = nativeSetNetwork(handle, networkHandle)

    /** Aborts every flow; apps get a TCP RST and reconnect. */
    fun resetUpstream() = nativeResetUpstream(handle)

    fun abortUids(uids: IntArray) = nativeAbortUids(handle, uids)

    /** Indexed by [Counter]. */
    fun counters(): LongArray = nativeCounters(handle)

    override fun close() {
        synchronized(done) {
            if (closed) return
            closed = true
            nativeStop(handle)
            while (running) done.wait()
        }
        nativeDestroy(handle)
    }

    /** Order matches enum adz_counter in adz.h. */
    enum class Counter {
        TUN_READS, TUN_WRITES, SOCK_READS, SOCK_READ_BYTES,
        TCP_OPENED, UDP_OPENED, REFUSED_TCP, REFUSED_UDP, REFUSED_OTHER,
        IGNORED_MULTICAST, MALFORMED, REASS_OK, REASS_FAILED,
        CAP_TCP, CAP_UDP, PENDING_DROPPED, UPSTREAM_RESET,
    }

    /** Turns the raw JNI arguments into Kotlin types. */
    private class Bridge(private val listener: Listener) {
        @Suppress("unused") // called from jni.c
        fun onNewFlow(id: Long, protocol: Int, src: ByteArray, srcPort: Int, dst: ByteArray, dstPort: Int, fd: Int) =
            listener.onNewFlow(
                id,
                protocol,
                InetSocketAddress(InetAddress.getByAddress(src), srcPort),
                InetSocketAddress(InetAddress.getByAddress(dst), dstPort),
                fd,
            )

        @Suppress("unused")
        fun onDns(packet: ByteArray) = listener.onDns(packet)

        @Suppress("unused")
        fun onFlowClosed(id: Long, bytesIn: Long, bytesOut: Long) = listener.onFlowClosed(id, bytesIn, bytesOut)
    }

    private companion object {
        init {
            System.loadLibrary("adzfwd")
        }

        @JvmStatic external fun nativeCreate(tun: Int, mtu: Int, dns4: ByteArray, dns6: ByteArray, listener: Any): Long
        @JvmStatic external fun nativeRun(handle: Long): Int
        @JvmStatic external fun nativeStop(handle: Long)
        @JvmStatic external fun nativeDestroy(handle: Long)
        @JvmStatic external fun nativeVerdict(handle: Long, id: Long, allow: Boolean, uid: Int)
        @JvmStatic external fun nativeSetNetwork(handle: Long, network: Long)
        @JvmStatic external fun nativeResetUpstream(handle: Long)
        @JvmStatic external fun nativeAbortUids(handle: Long, uids: IntArray)
        @JvmStatic external fun nativeCounters(handle: Long): LongArray
    }
}
