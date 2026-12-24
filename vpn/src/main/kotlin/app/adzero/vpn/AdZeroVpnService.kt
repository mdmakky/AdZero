package app.adzero.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import androidx.annotation.StringRes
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
import app.adzero.engine.DomainHints
import app.adzero.engine.FallbackUpstream
import app.adzero.engine.Filter
import app.adzero.engine.FirewallPolicy
import app.adzero.engine.Resolver
import app.adzero.engine.ResolverHealth
import app.adzero.engine.ResolverStatus
import app.adzero.engine.TunnelProcessor
import app.adzero.firewall.FirewallSession
import app.adzero.firewall.FirewallSupport
import app.adzero.vpn.banking.BankingMonitor
import dagger.hilt.android.AndroidEntryPoint
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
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
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    private val lockdownSeen = MutableStateFlow(false)

    /** The kill switch's tunnel while it is up. Touched only by the session's own coroutine. */
    @Volatile private var blocker: ParcelFileDescriptor? = null

    /** "Try now". Heard only while waiting between two tries. */
    private val retries = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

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
        if (intent?.action == ACTION_RETRY) {
            if (session?.isActive == true) {
                retries.tryEmit(Unit)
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

    /**
     * Keeps the tunnel up. Returns only when it cannot continue, with the state to end in. With the kill switch on, a
     * tunnel that forwards nothing stands in whenever the real one is missing, and there is no limit to the tries.
     */
    private suspend fun runWithRecovery(): ProtectionState = coroutineScope {
        val killSwitch = settings.settings.map { it.killSwitchEnabled }.distinctUntilChanged().stateIn(this)
        val retry = RetryPolicy(SystemClock::elapsedRealtime)
        launch { alertWhileBlocked() }
        try {
            while (true) {
                try {
                    if (!killSwitch.value) unblock() else if (!block()) return@coroutineScope ProtectionState.OFF_REVOKED
                } catch (e: Exception) {
                    Log.e(TAG, "Could not block", e) // and so does not claim to
                }
                retry.trying()
                try {
                    if (!runTunnel(killSwitch)) return@coroutineScope ProtectionState.OFF_REVOKED
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Tunnel failed", e)
                }
                val wait = retry.failed()
                if (retry.giveUp(blocked = blocker != null)) return@coroutineScope ProtectionState.OFF_FAILED
                protection.set(if (blocker != null) ProtectionState.BLOCKED else ProtectionState.RECOVERING)
                showNotification(null, on = false)
                waitForRetry(wait, retry, killSwitch)
                if (!killSwitch.value && blocker != null) retry.reset()
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        } finally {
            unblock()
            coroutineContext.cancelChildren()
            getSystemService(NotificationManager::class.java).cancel(BLOCKED_ID)
        }
    }

    /** One alert with sound if the internet stays blocked; a failure that is fixed sooner never makes a sound. */
    private suspend fun alertWhileBlocked() {
        val notifications = getSystemService(NotificationManager::class.java)
        protection.status.map { it.state == ProtectionState.BLOCKED }.distinctUntilChanged().collectLatest { blocked ->
            if (!blocked) {
                notifications.cancel(BLOCKED_ID)
                return@collectLatest
            }
            delay(ALERT_AFTER_MS)
            notifications.createNotificationChannel(
                NotificationChannel(BLOCKED_CHANNEL, getString(R.string.vpn_blocked_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
            notifications.notify(BLOCKED_ID, blockedNotification(BLOCKED_CHANNEL, R.string.vpn_blocked_alert).setOnlyAlertOnce(true).build())
        }
    }

    private fun blockedNotification(channel: String, @StringRes text: Int): Notification.Builder {
        val retry = PendingIntent.getService(this, 4, retryIntent(this), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, stopIntent(this), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_protection)
            .setContentTitle(getString(R.string.vpn_blocked_title))
            .setContentText(getString(text))
            .setContentIntent(openApp())
            .addAction(Notification.Action.Builder(null, getString(R.string.vpn_blocked_retry), retry).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.vpn_notification_stop), stop).build())
    }

    /** Waits [ms], or less when the kill switch is changed or, while blocking, when something suggests a try may work now. */
    private suspend fun waitForRetry(ms: Long, retry: RetryPolicy, killSwitch: StateFlow<Boolean>) {
        val was = killSwitch.value
        val switched = killSwitch.filter { it != was || (!it && blocker != null) }.map {}
        val wakeUps = merge(
            screenOn(this).drop(1).filter { it }.map {},
            networkSignals(this).distinctUntilChanged().drop(1).map {},
        ).map { delay(retry.untilEarlyTry()) }
        withTimeoutOrNull(ms) { (if (blocker != null) merge(switched, retries, wakeUps) else switched).first() }
    }

    /** A real tunnel has just replaced the blocking one. The status follows when it reports ON, a moment later. */
    private fun dropBlocker() {
        blocker?.close()
        blocker = null
    }

    /**
     * Puts up the tunnel that takes every packet and forwards none: nobody reads its descriptor. Replaces the running
     * tunnel's interface without a gap. Returns false if Android refuses for lack of consent.
     */
    private fun block(): Boolean {
        if (blocker != null) return true
        TunnelFaults.checkBlocking()
        blocker = builder(BLOCKING_CLIENT_V4, BLOCKING_CLIENT_V6, full = true).establish() ?: return false
        protection.setBlocking(true)
        return true
    }

    private fun unblock() {
        if (blocker == null && !protection.status.value.blocking) return
        dropBlocker()
        protection.setBlocking(false)
    }

    /**
     * Runs until cancelled or broken. Returns false if Android refuses the tunnel for lack of consent. A mode change
     * replaces the tunnel without a gap ([TunnelHandover]).
     */
    private suspend fun runTunnel(killSwitch: StateFlow<Boolean>): Boolean = coroutineScope {
        // A 32-bit-only phone has no native forwarder: DNS-only whatever the setting (a restore can turn it on).
        // ponytail: there lockdown gets the DNS-only tunnel, which cuts other traffic off; the privacy check tells the
        // user to turn lockdown off. A Kotlin forwarder would be the fix if such phones matter.
        val wanted = combine(settings.settings.map { it.firewallEnabled }.distinctUntilChanged(), lockdownSeen) { firewallOn, lockdown ->
            when {
                !FirewallSupport.available -> TunnelMode.DNS_ONLY
                firewallOn -> TunnelMode.FIREWALL
                lockdown -> TunnelMode.OPEN
                else -> TunnelMode.DNS_ONLY
            }
        }.stateIn(this)
        try {
            // A supervisor: a replacement that cannot load its filter must not take the running tunnel down with it.
            supervisorScope {
                try {
                    TunnelHandover(
                        wanted,
                        onOpen = ::dropBlocker,
                        onBreak = {
                            try {
                                if (killSwitch.value) block()
                            } catch (e: Exception) {
                                Log.e(TAG, "Could not block", e)
                            }
                        },
                    ) { prepare(it, this) }.run()
                } finally {
                    coroutineContext.cancelChildren()
                }
            }
        } finally {
            coroutineContext.cancelChildren()
        }
    }

    /** Loads everything a tunnel needs before it opens, so no lookup slips through unfiltered and no flow undecided. */
    private suspend fun prepare(mode: TunnelMode, scope: CoroutineScope): Tunnel {
        TunnelFaults.check()
        // One collection of the filter per tunnel: its first value builds the engine, later ones replace it.
        // Before M5 the engine took `first()` and a second collector compiled every list again (spike S-F).
        val filterUpdates = filters.filter.conflate().produceIn(scope)
        try {
            val filter = filterUpdates.receive()
            val firstPolicy = when (mode) {
                TunnelMode.FIREWALL -> firewall.policy.first()
                TunnelMode.OPEN -> FirewallPolicy.OPEN
                TunnelMode.DNS_ONLY -> null
            }
            return ServiceTunnel(mode, firstPolicy, filter, filterUpdates, resolvers.first())
        } catch (e: Throwable) {
            filterUpdates.cancel()
            throw e
        }
    }

    private val resolvers get() = settings.settings.map { it.primary to it.fallback }.distinctUntilChanged()

    /**
     * One VPN interface and what serves it. Until [serve] runs it changes nothing outside itself, because the tunnel it
     * replaces is still in use.
     */
    private inner class ServiceTunnel(
        private val mode: TunnelMode,
        private val firstPolicy: FirewallPolicy?,
        filter: Filter,
        private val filterUpdates: ReceiveChannel<Filter>,
        private val firstResolvers: Pair<Resolver, Resolver?>,
    ) : Tunnel {
        private val sockets = ProtectedSocketFactory(this@AdZeroVpnService)
        private val upstream = AtomicReference(build(firstResolvers))
        private val engine = DnsEngine(upstream.get(), filter, SystemClock::elapsedRealtime) {
            protection.count(it)
            hints.record(it)
            events.record(it)
            stats.record(it)
            adActivity.record(it)
        }
        private var tun: ParcelFileDescriptor? = null

        // Primary, then an encrypted fallback; never plaintext (M7).
        private fun build(r: Pair<Resolver, Resolver?>): FallbackUpstream {
            val (p, f) = r
            return FallbackUpstream(p.label, p.upstream(sockets), f?.label, f?.upstream(sockets), SystemClock::elapsedRealtime) {
                protection.resolvers.value = it
            }
        }

        private fun publish(r: Pair<Resolver, Resolver?>) {
            val (p, f) = r
            protection.resolvers.value = ResolverStatus(ResolverHealth(p.label, null, null), f?.let { ResolverHealth(it.label, null, null) }, false)
        }

        override fun establish(): Boolean {
            tun = establish(mode)
            return tun != null
        }

        override fun close() {
            filterUpdates.cancel()
            try {
                upstream.get().close()
            } finally {
                tun?.close()
            }
        }

        override suspend fun serve() {
            val tun = checkNotNull(tun)
            engine.onSelfTest = { protection.selfTests.tryEmit(it) }
            val connectivity = getSystemService(ConnectivityManager::class.java)
            val askers = Askers(connectivity)
            val interfaces = ConcurrentHashMap<Network, String>()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = changed()
                override fun onLost(network: Network) {
                    interfaces.remove(network)
                    changed()
                }
                private fun changed() {
                    upstream.get().reset()
                    protection.networkChanges++
                    protection.lastNetworkChange = System.currentTimeMillis()
                }
                override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
                    link.interfaceName?.let { interfaces[network] = it }
                    protection.setPrivateDns(link.privateDnsServerName)
                }
            }
            publish(firstResolvers)
            protection.engine = engine
            // The firewall tunnel this one replaces may have pinned its network; DNS-only follows Android's default.
            if (mode == TunnelMode.DNS_ONLY) setUnderlyingNetworks(null)
            try {
                coroutineScope {
                    launch { TunnelFaults.watch() }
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
                        var current = firstResolvers
                        resolvers.collect {
                            if (it == current) return@collect
                            current = it
                            publish(it)
                            val new = build(it)
                            engine.upstream = new
                            engine.clearCache()
                            upstream.getAndSet(new).close()
                        }
                    }
                    connectivity.registerNetworkCallback(UNDERLYING, callback)
                    launch {
                        protection.settingsChecks.collect {
                            val now = isLockdownEnabled
                            protection.setAlwaysOn(isAlwaysOn, now)
                            if (now != lockdownKnown) rememberLockdown(now)
                            lockdownSeen.value = now
                        }
                    }
                    // ponytail: polled, as Android gives no callback or start command when lockdown changes
                    // (seen on Android 15). Use a VPN-network callback if the 5 s delay ever matters.
                    if (mode != TunnelMode.FIREWALL && FirewallSupport.available) launch {
                        while (true) {
                            delay(5_000)
                            lockdownSeen.value = isLockdownEnabled
                        }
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
                    ensureActive() // stopped or paused while it was being opened: never report ON
                    protection.set(ProtectionState.ON)
                    launch { showSpeed { byteCounts(interfaces.values.toSet(), mode) } }
                    val lockdown = isLockdownEnabled
                    protection.setAlwaysOn(isAlwaysOn, lockdown)
                    if (lockdown != lockdownKnown) rememberLockdown(lockdown)
                    lockdownSeen.value = lockdown // last: it can ask for another mode
                    when (mode) {
                        TunnelMode.FIREWALL -> runFirewall(tun, processor, write, firewall.policy, firstPolicy!!)
                        TunnelMode.OPEN -> runFirewall(tun, processor, write, emptyFlow(), firstPolicy!!)
                        TunnelMode.DNS_ONLY -> pumpPackets(tun, processor)
                    }
                }
            } finally {
                protection.engine = null
                protection.resolvers.value = null
                protection.mutableSpeed.value = null
                runCatching { connectivity.unregisterNetworkCallback(callback) }
            }
        }
    }

    /** Keeps the speed in the notification while the user wants it. Nothing is counted while the screen is off. */
    private suspend fun showSpeed(counts: () -> Map<String, ByteCounts>) {
        combine(settings.settings.map { it.liveSpeed }.distinctUntilChanged(), screenOn(this)) { wanted, screen -> wanted to screen }
            .distinctUntilChanged()
            .collectLatest { (wanted, screen) ->
                if (wanted && screen) {
                    val meter = SpeedMeter()
                    while (true) {
                        meter.sample(SystemClock.elapsedRealtime(), counts())?.let(::publishSpeed)
                        delay(SPEED_EVERY_MS)
                    }
                } else {
                    publishSpeed(null)
                }
            }
    }

    private fun publishSpeed(speed: Speed?) {
        if (protection.mutableSpeed.value == speed) return
        protection.mutableSpeed.value = speed
        showNotification(protection.status.value.activeProfile)
    }

    /**
     * Only the real networks: with a full tunnel every byte crosses the tunnel's interface as well.
     * ponytail: Android 10 and 11 cannot count one interface, so there it is the total, halved for a full tunnel.
     */
    private fun byteCounts(interfaces: Set<String>, mode: TunnelMode): Map<String, ByteCounts> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            interfaces.associateWith { ByteCounts(TrafficStats.getRxBytes(it), TrafficStats.getTxBytes(it)) }
                .filterValues { it.rx >= 0 && it.tx >= 0 } // UNSUPPORTED is -1
        } else {
            val copies = if (mode == TunnelMode.DNS_ONLY) 1 else 2
            mapOf("all" to ByteCounts(TrafficStats.getTotalRxBytes() / copies, TrafficStats.getTotalTxBytes() / copies))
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

    /**
     * Every tunnel must allow the same apps, the blocking one too: Android then swaps the interface under the same VPN network, without a gap.
     * With another app list it connects a new network, and Android 15 has no VPN for some 30 ms in between (measured).
     */
    private fun builder(clientV4: String, clientV6: String, full: Boolean): Builder = Builder()
        .setSession(getString(R.string.vpn_session))
        .setBlocking(true)
        // Follow the network underneath (setUnderlyingNetworks), so apps still see mobile data as metered and Wi-Fi as
        // not. The same in every mode, because a handover keeps what the first tunnel said.
        .setMetered(false)
        .addAddress(clientV4, 32)
        .addAddress(clientV6, 128)
        .apply {
            if (full) {
                // Everything comes in, IPv6 included even on IPv4-only networks, so nothing goes around the firewall.
                setMtu(FirewallSession.MTU)
                addRoute("0.0.0.0", 0)
                addRoute("::", 0)
            } else {
                setMtu(MTU)
                addRoute(DNS_V4, 32)
                addRoute(DNS_V6, 128)
            }
        }
        .addDnsServer(DNS_V4)
        .addDnsServer(DNS_V6)
        .also { builder -> openApp()?.let(builder::setConfigureIntent) }

    // An app's connection through the firewall's tunnel is lost when another kind replaces it. As the address goes away
    // too, Android resets the connection; with the same address it would hang until the app gives up.
    private fun establish(mode: TunnelMode): ParcelFileDescriptor? = when (mode) {
        TunnelMode.DNS_ONLY -> builder(DNS_ONLY_CLIENT_V4, DNS_ONLY_CLIENT_V6, full = false)
        TunnelMode.OPEN, TunnelMode.FIREWALL -> builder(CLIENT_V4, CLIENT_V6, full = true)
    }.establish()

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
    private fun showNotification(profile: String?, on: Boolean = true) =
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(profile, on))

    private fun notification(profile: String?, on: Boolean = true): Notification {
        protection.status.value.pausedFor?.let { return pausedNotification(it) }
        val stop = PendingIntent.getService(this, 1, stopIntent(this), PendingIntent.FLAG_IMMUTABLE)
        if (!on && protection.status.value.state == ProtectionState.BLOCKED) {
            return blockedNotification(CHANNEL, R.string.vpn_blocked_text).setOngoing(true).setShowWhen(false).build()
        }
        val (title, text) = when {
            on -> getString(R.string.vpn_notification_title) + (profile?.let { " · $it" } ?: "") to R.string.vpn_notification_text
            else -> getString(R.string.vpn_starting_title) to R.string.vpn_starting_text
        }
        val speed = protection.speed.value.takeIf { on }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(speed?.let { speedIcon(this, it) } ?: Icon.createWithResource(this, R.drawable.ic_protection))
            .setContentTitle(title)
            .setContentText(speed?.text(this) ?: getString(text))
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

    /** What the tunnel carries. Routes are fixed at establish(), so another mode means another tunnel. */
    private enum class TunnelMode {
        /** Lookups only; everything else stays on the normal network (M1). */
        DNS_ONLY,

        /**
         * Everything, and every app is allowed. Lockdown blocks whatever the tunnel does not carry, so DNS_ONLY would
         * cut every app off there.
         */
        OPEN,

        /** Everything, forwarded or refused per app. */
        FIREWALL,
    }

    internal companion object {
        private const val TAG = "AdZeroVpn"
        private const val ACTION_STOP = "app.adzero.vpn.STOP"
        private const val ACTION_RESUME = "app.adzero.vpn.RESUME"
        private const val CHANNEL = "protection"
        private const val NOTIFICATION_ID = 1
        private const val CAPPED_ID = 3
        private const val ACTION_RETRY = "app.adzero.vpn.RETRY"
        private const val BLOCKED_CHANNEL = "kill_switch"
        private const val BLOCKED_ID = 4
        private const val ALERT_AFTER_MS = 10_000L
        private const val SPEED_EVERY_MS = 2_000L

        private const val CLIENT_V4 = "10.215.173.1"
        private const val DNS_V4 = "10.215.173.2"
        private const val CLIENT_V6 = "fd4a:6f3c:91d2::1"
        private const val DNS_ONLY_CLIENT_V4 = "10.215.173.3"
        private const val DNS_ONLY_CLIENT_V6 = "fd4a:6f3c:91d2::3"
        private const val BLOCKING_CLIENT_V4 = "10.215.173.4"
        private const val BLOCKING_CLIENT_V6 = "fd4a:6f3c:91d2::4"
        private const val DNS_V6 = "fd4a:6f3c:91d2::2"

        private val OFF_STATES = setOf(ProtectionState.OFF, ProtectionState.OFF_REVOKED, ProtectionState.OFF_FAILED)

        // Defaults to NOT_VPN, so these are the real networks underneath the tunnel.
        private val UNDERLYING: NetworkRequest =
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()

        fun retryIntent(context: Context): Intent =
            Intent(context, AdZeroVpnService::class.java).setAction(ACTION_RETRY)

        fun stopIntent(context: Context): Intent =
            Intent(context, AdZeroVpnService::class.java).setAction(ACTION_STOP)
    }
}
