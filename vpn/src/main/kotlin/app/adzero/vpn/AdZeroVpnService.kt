package app.adzero.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import app.adzero.data.EventLog
import app.adzero.data.FilterRepository
import app.adzero.data.SettingsRepository
import app.adzero.engine.DnsEngine
import app.adzero.engine.DohUpstream
import app.adzero.engine.TunnelProcessor
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the tunnel. Only the two virtual DNS addresses are routed into it; every other packet stays on
 * the normal network and never reaches this process.
 */
@AndroidEntryPoint
class AdZeroVpnService : VpnService() {
    @Inject lateinit var protection: Protection
    @Inject lateinit var filters: FilterRepository
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var events: EventLog

    // Lifecycle calls arrive on the main thread and so does this scope, so its fields need no locking.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: Job? = null
    private var stopping: Job? = null
    private var lastStartId = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_STOP) {
            stop(ProtectionState.OFF)
            return START_NOT_STICKY
        }
        // Also reached with a null intent (restart after the process was killed) and from always-on VPN.
        try {
            enterForeground()
        } catch (e: RuntimeException) {
            // Consent is gone, so Android no longer treats this as a VPN app.
            Log.w(TAG, "Not allowed to run in the foreground", e)
            stop(ProtectionState.OFF_REVOKED)
            return START_NOT_STICKY
        }
        start()
        return START_STICKY
    }

    /** Another VPN was started or consent was withdrawn. The descriptor is already dead. */
    override fun onRevoke() = stop(ProtectionState.OFF_REVOKED)

    override fun onDestroy() {
        scope.cancel()
        if (protection.status.value.state !in OFF_STATES) protection.set(ProtectionState.OFF)
        super.onDestroy()
    }

    private fun start() {
        val shutdown = stopping
        if (session?.isActive == true && shutdown == null) return
        stopping = null
        session = scope.launch {
            shutdown?.join()
            protection.set(ProtectionState.STARTING)
            settings.setProtectionWanted(true)
            WatchdogJob.schedule(this@AdZeroVpnService)
            // Off the main thread: closing TLS connections does network I/O.
            stop(withContext(Dispatchers.Default) { runWithRecovery() })
        }
    }

    private fun stop(finalState: ProtectionState) {
        if (stopping?.isActive == true) return
        val startId = lastStartId
        val running = session
        protection.set(ProtectionState.STOPPING)
        stopping = scope.launch {
            running?.cancelAndJoin()
            settings.setProtectionWanted(false)
            WatchdogJob.cancel(this@AdZeroVpnService)
            protection.set(finalState)
            // A start that arrived meanwhile has a newer ID and keeps the service alive.
            if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    /** Keeps the tunnel up. Returns only when it cannot continue, with the state to end in. */
    private suspend fun runWithRecovery(): ProtectionState {
        var failures = 0
        while (true) {
            val startedAt = SystemClock.elapsedRealtime()
            try {
                if (!runTunnel()) return ProtectionState.OFF_REVOKED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Tunnel failed", e)
            }
            if (SystemClock.elapsedRealtime() - startedAt > STABLE_MS) failures = 0
            if (++failures > MAX_FAILURES) return ProtectionState.OFF_FAILED
            protection.set(ProtectionState.RECOVERING)
            delay(500L shl failures)
        }
    }

    /** Runs until cancelled or broken. Returns false if Android refuses the tunnel for lack of consent. */
    private suspend fun runTunnel(): Boolean {
        val provider = settings.settings.map { it.dnsProvider }.distinctUntilChanged()
        val sockets = ProtectedSocketFactory(this)
        // Everything is loaded before the tunnel opens, so no lookup slips through unfiltered.
        val upstream = AtomicReference(DohUpstream(provider.first(), sockets))
        val engine = DnsEngine(upstream.get(), filters.filter.first(), SystemClock::elapsedRealtime) {
            protection.count(it)
            events.record(it)
        }
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = upstream.get().reset()
            override fun onLost(network: Network) = upstream.get().reset()
            override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) =
                protection.setPrivateDns(link.privateDnsServerName)
        }
        val tun = establish() ?: return false
        try {
            tun.use {
                coroutineScope {
                    launch { filters.filter.collect { engine.filter = it } }
                    launch { events.writeQueued() }
                    launch {
                        var current = provider.first()
                        provider.collect {
                            if (it == current) return@collect
                            current = it
                            val new = DohUpstream(it, sockets)
                            engine.upstream = new
                            engine.clearCache()
                            upstream.getAndSet(new).close()
                        }
                    }
                    connectivity.registerNetworkCallback(UNDERLYING, callback)
                    // Queries are children of this scope, so all of them finish before the descriptor closes.
                    val processor = TunnelProcessor(this, engine, SystemClock::elapsedRealtime) { packet ->
                        try {
                            Os.write(tun.fileDescriptor, packet, 0, packet.size)
                        } catch (e: ErrnoException) {
                            Log.w(TAG, "Reply dropped", e) // the client retries
                        }
                    }
                    protection.set(ProtectionState.ON)
                    pumpPackets(tun, processor)
                }
            }
        } finally {
            runCatching { connectivity.unregisterNetworkCallback(callback) }
            upstream.get().close()
        }
        return true
    }

    private fun establish(): ParcelFileDescriptor? = Builder()
        .setSession(getString(R.string.vpn_session))
        .setMtu(MTU)
        .setBlocking(true)
        .setMetered(false)
        .addAddress(CLIENT_V4, 32)
        .addAddress(CLIENT_V6, 128)
        .addRoute(DNS_V4, 32)
        .addRoute(DNS_V6, 128)
        .addDnsServer(DNS_V4)
        .addDnsServer(DNS_V6)
        .also { builder -> openApp()?.let(builder::setConfigureIntent) }
        .establish()

    private fun openApp(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)
        ?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }

    private fun enterForeground() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.vpn_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val stop = PendingIntent.getService(this, 1, stopIntent(this), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_protection)
            .setContentTitle(getString(R.string.vpn_notification_title))
            .setContentText(getString(R.string.vpn_notification_text))
            .setContentIntent(openApp())
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, getString(R.string.vpn_notification_stop), stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    internal companion object {
        private const val TAG = "AdZeroVpn"
        private const val ACTION_STOP = "app.adzero.vpn.STOP"
        private const val CHANNEL = "protection"
        private const val NOTIFICATION_ID = 1
        private const val MAX_FAILURES = 5
        private const val STABLE_MS = 60_000L

        private const val CLIENT_V4 = "10.215.173.1"
        private const val DNS_V4 = "10.215.173.2"
        private const val CLIENT_V6 = "fd4a:6f3c:91d2::1"
        private const val DNS_V6 = "fd4a:6f3c:91d2::2"

        private val OFF_STATES = setOf(ProtectionState.OFF, ProtectionState.OFF_REVOKED, ProtectionState.OFF_FAILED)

        // Defaults to NOT_VPN, so these are the real networks underneath the tunnel.
        private val UNDERLYING: NetworkRequest =
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()

        fun stopIntent(context: Context): Intent =
            Intent(context, AdZeroVpnService::class.java).setAction(ACTION_STOP)
    }
}
