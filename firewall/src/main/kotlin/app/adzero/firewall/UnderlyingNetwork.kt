package app.adzero.firewall

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import app.adzero.engine.NetworkKind
import java.net.Inet6Address
import java.net.InetAddress

/** What the firewall needs to know about the real network under the tunnel. */
data class Upstream(val network: Network?, val ipv6: Boolean, val kind: NetworkKind, val roaming: Boolean) {
    companion object {
        val NONE = Upstream(null, ipv6 = false, kind = NetworkKind.NONE, roaming = false)
    }
}

/**
 * Follows the best non-VPN network. New upstream sockets are bound to it, so after a switch nothing keeps
 * using a network that is going away. [onChange] gets every change; [onLost] fires when the network in use
 * disappears or is replaced by a better one, so open flows can be reset and apps reconnect at once.
 *
 * Called on ConnectivityManager's callback thread.
 */
class UnderlyingNetwork(
    private val connectivity: ConnectivityManager,
    private val onChange: (Upstream) -> Unit,
    private val onLost: () -> Unit,
) : AutoCloseable {
    private var current: Network? = null
    private var caps: NetworkCapabilities? = null
    private var link: LinkProperties? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = update(network, caps = null, link = null)

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
            update(network, capabilities, link)

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
            update(network, caps, linkProperties)

        @Synchronized override fun onLost(network: Network) {
            if (network != current) return // an old network, already handled when the new one arrived
            current = null
            caps = null
            link = null
            onChange(Upstream.NONE)
            onLost()
        }
    }

    init {
        // requestNetwork, not registerNetworkCallback: it tracks the single best network, the one apps use.
        connectivity.requestNetwork(
            NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build(),
            callback,
        )
    }

    @Synchronized private fun update(network: Network, caps: NetworkCapabilities?, link: LinkProperties?) {
        // A new best network: flows bound to the old one cannot move, so they are reset after the change.
        val switched = current != null && network != current
        if (network != current) {
            current = network
            this.caps = caps ?: connectivity.getNetworkCapabilities(network)
            this.link = link ?: connectivity.getLinkProperties(network)
        } else {
            this.caps = caps ?: this.caps
            this.link = link ?: this.link
        }
        val c = this.caps
        val l = this.link
        onChange(
            Upstream(
                network = network,
                ipv6 = l != null && hasIpv6(
                    l.routes.filter { it.isDefaultRoute }.map { it.destination.address },
                    l.linkAddresses.map { it.address },
                ),
                kind = kindOf(
                    wifi = c?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
                    cellular = c?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true,
                ),
                roaming = c != null && !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING),
            ),
        )
        if (switched) onLost()
    }

    override fun close() {
        runCatching { connectivity.unregisterNetworkCallback(callback) }
    }
}

/** IPv6 is usable only with an IPv6 default route and a global (not link-local) IPv6 address. */
internal fun hasIpv6(defaultRoutes: List<InetAddress>, addresses: List<InetAddress>): Boolean =
    defaultRoutes.any { it is Inet6Address } && addresses.any { it is Inet6Address && !it.isLinkLocalAddress }

internal fun kindOf(wifi: Boolean, cellular: Boolean): NetworkKind = when {
    cellular -> NetworkKind.MOBILE
    wifi -> NetworkKind.WIFI
    else -> NetworkKind.OTHER
}
