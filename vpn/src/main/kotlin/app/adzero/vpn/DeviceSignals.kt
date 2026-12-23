package app.adzero.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import app.adzero.engine.NetworkKind
import app.adzero.engine.Signals
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** True while the screen is on. Starts with the current state. */
internal fun screenOn(context: Context): Flow<Boolean> = broadcasts(
    context,
    IntentFilter().apply {
        addAction(Intent.ACTION_SCREEN_ON)
        addAction(Intent.ACTION_SCREEN_OFF)
    },
    initial = context.getSystemService(PowerManager::class.java).isInteractive,
) { it.action == Intent.ACTION_SCREEN_ON }

/** M7: the best non-VPN network's kind and metered flag; NONE while there is none. */
internal fun networkSignals(context: Context): Flow<Pair<NetworkKind, Boolean>> = callbackFlow {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
            val kind = when {
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkKind.MOBILE
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkKind.WIFI
                else -> NetworkKind.OTHER
            }
            trySend(kind to !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
        }

        override fun onLost(network: Network) {
            trySend(NetworkKind.NONE to false)
        }
    }
    // requestNetwork tracks the single best network, the one apps use (as in :firewall's UnderlyingNetwork).
    cm.requestNetwork(
        NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build(),
        callback,
    )
    awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
}

/** M7: screen and network, for automation rules. Settles for a second so a brief switch does not flap profiles. */
@OptIn(kotlinx.coroutines.FlowPreview::class)
internal fun automationSignals(context: Context): Flow<Signals> =
    combine(screenOn(context), networkSignals(context)) { on, (kind, metered) -> Signals(on, kind, metered) }
        .debounce(1_000)
        .distinctUntilChanged()

/** Emits on every app install, removal or update, so the firewall's UID map is rebuilt. */
internal fun packageChanges(context: Context): Flow<Unit> = broadcasts(
    context,
    IntentFilter().apply {
        addAction(Intent.ACTION_PACKAGE_ADDED)
        addAction(Intent.ACTION_PACKAGE_REMOVED)
        addAction(Intent.ACTION_PACKAGE_REPLACED)
        addDataScheme("package")
    },
    initial = null,
) { }

/** Registered at runtime while collected; these are system broadcasts, so a non-exported receiver gets them. */
private fun <T> broadcasts(context: Context, filter: IntentFilter, initial: T?, map: (Intent) -> T): Flow<T> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            trySend(map(intent))
        }
    }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    if (initial != null) trySend(initial)
    awaitClose { context.unregisterReceiver(receiver) }
}
