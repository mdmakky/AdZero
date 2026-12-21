package app.adzero.vpn

import android.net.VpnService
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.SocketFactory

/** Sockets that bypass the tunnel, so upstream DNS traffic never loops back into AdZero. */
internal class ProtectedSocketFactory(private val vpn: VpnService) : SocketFactory() {
    override fun createSocket(): Socket {
        val socket = Socket()
        // Binding creates the file descriptor that protect() needs.
        socket.bind(InetSocketAddress(0))
        if (!vpn.protect(socket)) {
            socket.close()
            throw IOException("VpnService.protect() failed")
        }
        return socket
    }

    override fun createSocket(host: String, port: Int) =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: InetAddress, port: Int) =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int) = createSocket(host, port)

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int) =
        createSocket(address, port)
}
