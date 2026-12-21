package app.adzero.vpn

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import app.adzero.engine.TunnelProcessor
import java.io.FileDescriptor
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val MTU = 1500

/**
 * Feeds packets from [tun] to [processor] until cancelled. Throws [IOException] if the tunnel breaks.
 *
 * Closing a TUN descriptor does not wake a blocked read, so the loop polls it together with a pipe
 * that cancellation writes to.
 */
internal suspend fun pumpPackets(tun: ParcelFileDescriptor, processor: TunnelProcessor) {
    val (wakeRead, wakeWrite) = Os.pipe()
    try {
        coroutineScope {
            val waker = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    Os.write(wakeWrite, byteArrayOf(0), 0, 1)
                }
            }
            withContext(Dispatchers.IO) { poll(tun.fileDescriptor, wakeRead, processor) }
            waker.cancel()
        }
    } finally {
        // coroutineScope has joined the waker, so nothing can write to a closed descriptor.
        Os.close(wakeRead)
        Os.close(wakeWrite)
    }
}

private fun poll(tun: FileDescriptor, wake: FileDescriptor, processor: TunnelProcessor) {
    val buffer = ByteArray(MTU)
    val tunPoll = StructPollfd().apply { fd = tun; events = OsConstants.POLLIN.toShort() }
    val wakePoll = StructPollfd().apply { fd = wake; events = OsConstants.POLLIN.toShort() }
    val polls = arrayOf(tunPoll, wakePoll)
    while (true) {
        try {
            // Sleeps indefinitely when no TCP client is connected, to save battery.
            Os.poll(polls, if (processor.needsTicks) TICK_MS else -1)
            if (wakePoll.revents.toInt() != 0) return
            if (processor.needsTicks) processor.tick()
            val ready = tunPoll.revents.toInt()
            if (ready and OsConstants.POLLIN != 0) {
                val n = Os.read(tun, buffer, 0, buffer.size)
                if (n <= 0) throw IOException("tunnel closed")
                processor.onPacket(buffer, n)
            } else if (ready != 0) {
                throw IOException("tunnel error, poll returned $ready")
            }
        } catch (e: ErrnoException) {
            if (e.errno != OsConstants.EINTR) throw IOException(e)
        }
    }
}

private const val TICK_MS = 500
