package app.adzero.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import app.adzero.data.AdActivity
import app.adzero.data.AllowanceRepository
import app.adzero.data.EventLog
import app.adzero.data.FilterRepository
import app.adzero.data.FirewallProfile
import app.adzero.data.FirewallRepository
import app.adzero.data.FlowEvent
import app.adzero.data.FlowLog
import app.adzero.data.InstalledApps
import app.adzero.data.PrivacyStats
import app.adzero.data.RewardAppSettings
import app.adzero.data.SettingsRepository
import app.adzero.engine.DnsEngine
import app.adzero.engine.FallbackUpstream
import app.adzero.engine.Resolver
import app.adzero.engine.ResolverHealth
import app.adzero.engine.ResolverStatus
import app.adzero.engine.DomainHints
import app.adzero.engine.Filter
import app.adzero.engine.FirewallPolicy
import app.adzero.engine.TunnelProcessor
import app.adzero.firewall.FirewallSession
import app.adzero.firewall.FirewallSupport
import app.adzero.vpn.banking.BankingMonitor
import dagger.hilt.android.AndroidEntryPoint
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext

/**
 * Owns the tunnel. With the firewall off (M1), only the two virtual DNS addresses are routed into it and every
 * other packet stays on the normal network. With the firewall on, everything is routed in and [FirewallSession]
 * forwards it per app; DNS still goes to the same M1 filter.
 */
@AndroidEntryPoint
class AdZeroVpnService : VpnService() {
    @Inject lateinit var protection: Protection
    @Inject lateinit var filters: FilterRepository
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var events: EventLog
    @Inject lateinit var stats: PrivacyStats
    @Inject lateinit var firewall: FirewallRepository
    @Inject lateinit var flows: FlowLog
    @Inject lateinit var apps: InstalledApps
    @Inject lateinit var adActivity: AdActivity
    @Inject lateinit var allowances: AllowanceRepository
    @Inject lateinit var rewardApps: RewardAppSettings
    @Inject lateinit var schedule: ScheduleAlarm
    @Inject lateinit var banking: BankingMonitor
    private val notices by lazy { AdNotices(this) }
    private val noticeGate = NoticeGate(SystemClock::elapsedRealtime)

    // Lifecycle calls arrive on the main thread and so does this scope, so its fields need no locking.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: Job? = null
    private var stopping: Job? = null
    private var lastStartId = 0
    /** Lockdown as last read from a running tunnel: Android answers false until one is established. */
    @Volatile private var lockdownSeen = false

    /** The same for Banking Mode, which also needs an answer before the first tunnel. */
    @Volatile private var lockdownKnown = false

    /** M6: which name each app looked an address up as; in memory, bounded, outlives tunnel rebuilds. */
    private val hints = DomainHints(System::currentTimeMillis)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_STOP) {
            stop(ProtectionState.OFF)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RESUME) {
            // Only from the paused notification. Without a session there is nothing to resume, and it must not start one.
            if (session?.isActive == true) {
                banking.resumeNow()
                return START_STICKY
            }
            stopSelfResult(startId)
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
            stop(withContext(Dispatchers.Default) { runSession() })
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

    /**
     * Runs the tunnel, and takes it down while a banking app the user picked is in front. The service stays in the
     * foreground meanwhile, or nothing would notice the app leaving. Ends as [runWithRecovery] does.
     */
    private suspend fun runSession(): ProtectionState = coroutineScope {
        lockdownKnown = settings.settings.first().lockdownSeen
        // Suspends for the first decision, so no tunnel is built when a banking app is already open.
        val paused = banking.pausedFor(::lockdownNow, ::showCapped).stateIn(this)
        try {
            while (true) {
                if (paused.value == null) {
                    val tunnel = async { runWithRecovery() }
                    val pause = async { paused.first { it != null } }
                    val ended = select {
                        tunnel.onAwait { it }
                        pause.onAwait { null }
                    }
                    pause.cancel()
                    if (ended != null) return@coroutineScope ended
                    tunnel.cancelAndJoin() // the descriptor is closed when this returns, so Android has no VPN
                    // Resumed again meanwhile: the old tunnel is gone, so it must not still read as on.
                    if (paused.value == null) protection.set(ProtectionState.STARTING)
                } else {
                    paused.takeWhile { it != null }.collect { pkg ->
                        protection.setPaused(label(pkg!!))
                        showNotification(null)
                    }
                    protection.set(ProtectionState.STARTING)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        } finally {
            coroutineContext.cancelChildren()
        }
    }

    /** Only a running tunnel can tell; otherwise the last answer, which is kept across restarts. */
    private fun lockdownNow(): Boolean {
        if (protection.status.value.state != ProtectionState.ON) return lockdownKnown
        val now = isLockdownEnabled
        if (now != lockdownKnown) rememberLockdown(now)
        return now
    }

    private fun rememberLockdown(on: Boolean) {
        lockdownKnown = on
        protection.setAlwaysOn(isAlwaysOn, on)
        scope.launch { settings.setLockdownSeen(on) }
    }

    private fun label(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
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
            } catch (_: ModeChanged) {
                failures = 0
                // Not ON until the new tunnel is up: between the two, traffic briefly goes around AdZero.
                protection.set(ProtectionState.STARTING)
                continue // rebuild the tunnel with the other routes at once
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
    private suspend fun runTunnel(): Boolean = coroutineScope {
        // One collection of the filter per tunnel: its first value builds the engine, later ones replace it.
        // Before M5 the engine took `first()` and a second collector compiled every list again (spike S-F).
        val filterUpdates = filters.filter.conflate().produceIn(this)
        try {
            runTunnel(filterUpdates)
        } finally {
            filterUpdates.cancel()
        }
    }

    private suspend fun runTunnel(filterUpdates: ReceiveChannel<Filter>): Boolean {
        // A 32-bit-only phone has no native forwarder: DNS-only whatever the setting (a restore can turn it on).
        val firewallOn = FirewallSupport.available && settings.settings.first().firewallEnabled
        // Lockdown blocks whatever the tunnel does not carry, so M1's DNS-only routes would cut every app
        // off. Under lockdown the full tunnel runs, and with the firewall off it allows every app.
        // The first tunnel after lockdown is turned on is DNS-only and gets rebuilt within moments.
        // ponytail: on a 32-bit-only phone lockdown gets the DNS-only tunnel, which cuts other traffic off; the
        // privacy check tells the user to turn lockdown off. A Kotlin forwarder would be the fix if such phones matter.
        val lockdown = FirewallSupport.available && lockdownSeen
        // The firewall's rules are loaded before the tunnel opens, so no flow is decided without them.
        val firstPolicy = when {
            firewallOn -> firewall.policy.first()
            lockdown -> FirewallPolicy.OPEN
            else -> null
        }
        val provider = settings.settings.map { it.primary to it.fallback }.distinctUntilChanged()
        val sockets = ProtectedSocketFactory(this)
        // Primary, then an encrypted fallback; never plaintext (M7).
        fun build(r: Pair<Resolver, Resolver?>): FallbackUpstream {
            val (p, f) = r
            protection.resolvers.value = ResolverStatus(ResolverHealth(p.label, null, null), f?.let { ResolverHealth(it.label, null, null) }, false)
            return FallbackUpstream(p.label, p.upstream(sockets), f?.label, f?.upstream(sockets), SystemClock::elapsedRealtime) {
                protection.resolvers.value = it
            }
        }
        // Everything is loaded before the tunnel opens, so no lookup slips through unfiltered.
        val upstream = AtomicReference(build(provider.first()))
        val engine = DnsEngine(upstream.get(), filterUpdates.receive(), SystemClock::elapsedRealtime) {
            protection.count(it)
            hints.record(it)
            events.record(it)
            stats.record(it)
            adActivity.record(it)
        }
        engine.onSelfTest = { protection.selfTests.tryEmit(it) }
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val askers = Askers(connectivity)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = changed()
            override fun onLost(network: Network) = changed()
            private fun changed() {
                upstream.get().reset()
                protection.networkChanges++
                protection.lastNetworkChange = System.currentTimeMillis()
            }
            override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) =
                protection.setPrivateDns(link.privateDnsServerName)
        }
        val tun = establish(full = firstPolicy != null) ?: return false
        protection.engine = engine
        try {
            tun.use {
                coroutineScope {
                    // After each compile, once the tunnel is up: off the lookup path and out of tunnel start (C-3).
                    launch {
                        FirewallSupport.purgeNativeHeap()
                        for (f in filterUpdates) {
                            engine.filter = f
                            FirewallSupport.purgeNativeHeap()
                        }
                    }
                    launch { events.writeQueued() }
                    launch { stats.writeQueued() }
                    launch { adActivity.writeQueued() }
                    launch {
                        allowances.active.collect {
                            engine.allowances = engineAllowances(
                                it, perApp = firstPolicy != null, System.currentTimeMillis(), SystemClock.elapsedRealtime(),
                            )
                        }
                    }
                    launch {
                        adActivity.writes.collect { s ->
                            val pkg = s.packageName ?: return@collect
                            val notify = rewardApps.apps.first()[pkg]?.notify == true
                            if (noticeGate.wanted(s, notify, AdNotices.appOnScreen(this@AdZeroVpnService))) {
                                notices.show(s, apps.packages.value.firstOrNull { it.packageName == pkg }?.label ?: pkg)
                            }
                        }
                    }
                    // M5 schedules: recompute at tunnel start and at every screen-on (spike S-A conditions 2 and 3).
                    launch { schedule.follow() }
                    launch {
                        firewall.activeProfile.collect { p ->
                            val name = p.name.takeIf { p.id != FirewallProfile.DEFAULT_ID }
                            protection.setProfile(name)
                            showNotification(name)
                        }
                    }
                    launch {
                        var current = provider.first()
                        provider.collect {
                            if (it == current) return@collect
                            current = it
                            val new = build(it)
                            engine.upstream = new
                            engine.clearCache()
                            upstream.getAndSet(new).close()
                        }
                    }
                    connectivity.registerNetworkCallback(UNDERLYING, callback)
                    // Routes are fixed at establish(), so switching mode means a new tunnel. Compared with the
                    // value this tunnel was built for, so a switch made while it was starting is not missed.
                    launch {
                        settings.settings.first { (FirewallSupport.available && it.firewallEnabled) != firewallOn }
                        throw ModeChanged()
                    }
                    // ponytail: polled, as Android gives no callback or start command when lockdown changes
                    // (seen on Android 15). Use a VPN-network callback if the 5 s delay ever matters.
                    if (!firewallOn && FirewallSupport.available) launch {
                        while (isLockdownEnabled == lockdown) delay(5_000)
                        lockdownSeen = !lockdown
                        throw ModeChanged()
                    }
                    val write: (ByteArray) -> Unit = { packet ->
                        try {
                            Os.write(tun.fileDescriptor, packet, 0, packet.size)
                        } catch (e: ErrnoException) {
                            Log.w(TAG, "Reply dropped", e) // the client retries
                        }
                    }
                    // Queries are children of this scope, so all of them finish before the descriptor closes.
                    val processor = TunnelProcessor(this, engine, SystemClock::elapsedRealtime, askers::find, write)
                    protection.set(ProtectionState.ON)
                    lockdownSeen = isLockdownEnabled
                    protection.setAlwaysOn(isAlwaysOn, lockdownSeen)
                    if (lockdownSeen != lockdownKnown) rememberLockdown(lockdownSeen)
                    when {
                        firewallOn -> runFirewall(tun, processor, write, firewall.policy, firstPolicy!!)
                        lockdown -> runFirewall(tun, processor, write, emptyFlow(), firstPolicy!!)
                        else -> pumpPackets(tun, processor)
                    }
                }
            }
        } finally {
            protection.engine = null
            protection.resolvers.value = null
            runCatching { connectivity.unregisterNetworkCallback(callback) }
            upstream.get().close()
        }
        return true
    }

    /** Runs firewall mode until cancelled. Throws if the engine's tunnel breaks, which the recovery loop handles. */
    private suspend fun CoroutineScope.runFirewall(
        tun: ParcelFileDescriptor,
        processor: TunnelProcessor,
        write: (ByteArray) -> Unit,
        rules: Flow<FirewallPolicy>,
        firstPolicy: FirewallPolicy,
    ) {
        val policy = rules.stateIn(this, SharingStarted.Eagerly, firstPolicy)
        val interactive = screenOn(this@AdZeroVpnService)
            .stateIn(this, SharingStarted.Eagerly, getSystemService(PowerManager::class.java).isInteractive)
        launch { packageChanges(this@AdZeroVpnService).collect { apps.refresh() } }
        launch { flows.writeQueued() }
        val session = FirewallSession(
            tun = tun,
            processor = processor,
            write = write,
            vpn = this@AdZeroVpnService,
            connectivity = getSystemService(ConnectivityManager::class.java),
            policy = policy,
            interactive = interactive,
            dns4 = InetAddress.getByName(DNS_V4),
            dns6 = InetAddress.getByName(DNS_V6),
            live = protection.connections,
            domainOf = hints::domainOf,
        ) { r ->
            val name = apps.packages.value.firstOrNull { it.uid == r.uid }?.packageName
            flows.record(
                FlowEvent(
                    time = r.time, uid = r.uid, packageName = name, protocol = r.protocol,
                    remoteAddress = r.remote.address.hostAddress.orEmpty(), remotePort = r.remote.port,
                    network = r.network, verdict = r.verdict, domain = r.domain,
                ),
            )
        }
        launch { session.status.collect(protection::setFirewall) }
        try {
            session.run()
        } finally {
            protection.setFirewall(null)
        }
    }

    private fun establish(full: Boolean): ParcelFileDescriptor? = Builder()
        .setSession(getString(R.string.vpn_session))
        .setBlocking(true)
        .addAddress(CLIENT_V4, 32)
        .addAddress(CLIENT_V6, 128)
        .apply {
            if (full) {
                // Everything comes in, IPv6 included even on IPv4-only networks, so nothing goes around the firewall.
                // Metered is left to follow the network underneath (setUnderlyingNetworks), so apps still see mobile data as metered.
                setMtu(FirewallSession.MTU)
                addRoute("0.0.0.0", 0)
                addRoute("::", 0)
            } else {
                setMtu(MTU)
                setMetered(false)
                addRoute(DNS_V4, 32)
                addRoute(DNS_V6, 128)
            }
        }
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
        // Until a tunnel is up nothing is protected, so this does not claim it is; the tunnel posts the "on" text.
        val notification = notification(protection.status.value.activeProfile, on = protection.status.value.state == ProtectionState.ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /** Re-posts the ongoing notification, with " · <profile>" when a profile other than Default is active. */
    private fun showNotification(profile: String?) =
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(profile))

    private fun notification(profile: String?, on: Boolean = true): Notification {
        protection.status.value.pausedFor?.let { return pausedNotification(it) }
        val stop = PendingIntent.getService(this, 1, stopIntent(this), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_protection)
            .setContentTitle(if (on) getString(R.string.vpn_notification_title) + (profile?.let { " · $it" } ?: "") else getString(R.string.vpn_starting_title))
            .setContentText(getString(if (on) R.string.vpn_notification_text else R.string.vpn_starting_text))
            .setContentIntent(openApp())
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, getString(R.string.vpn_notification_stop), stop).build())
            .build()
    }

    private fun pausedNotification(app: String): Notification {
        val resume = PendingIntent.getService(this, 2, Intent(this, AdZeroVpnService::class.java).setAction(ACTION_RESUME), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, stopIntent(this), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_protection)
            .setContentTitle(getString(R.string.vpn_paused_title))
            .setContentText(getString(R.string.vpn_paused_text, app))
            .setContentIntent(openApp())
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, getString(R.string.vpn_paused_resume), resume).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.vpn_notification_stop), stop).build())
            .build()
    }

    /** The longest pause was reached with the banking app still in front. */
    private fun showCapped(pkg: String) = getSystemService(NotificationManager::class.java).notify(
        CAPPED_ID,
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_protection)
            .setContentTitle(getString(R.string.vpn_capped_title))
            .setContentText(getString(R.string.vpn_capped_text, label(pkg)))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build(),
    )

    /** Firewall mode was switched while the tunnel ran. */
    private class ModeChanged : Exception()

    internal companion object {
        private const val TAG = "AdZeroVpn"
        private const val ACTION_STOP = "app.adzero.vpn.STOP"
        private const val ACTION_RESUME = "app.adzero.vpn.RESUME"
        private const val CHANNEL = "protection"
        private const val NOTIFICATION_ID = 1
        private const val CAPPED_ID = 3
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
