package app.adzero.vpn

import app.adzero.firewall.FirewallStatus

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import app.adzero.engine.ResolverStatus
import app.adzero.firewall.LiveConnection
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import app.adzero.data.SettingsRepository
import app.adzero.engine.DnsEngine
import app.adzero.engine.DnsEvent
import app.adzero.engine.Outcome
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

enum class ProtectionState {
    OFF,

    /** Another VPN took over, or the user withdrew permission in Android settings. */
    OFF_REVOKED,
    OFF_FAILED,
    STARTING,
    ON,

    /** The tunnel broke and is being rebuilt. Lookups are not filtered meanwhile, and nothing is blocked. */
    RECOVERING,

    /** Like RECOVERING, but the kill switch keeps every app off the internet until the tunnel is back. */
    BLOCKED,

    /** Banking Mode took the tunnel down for the app in front. Nothing is filtered; the service waits to rebuild it. */
    PAUSED,
    STOPPING,
}

/** Reported by the running service. Counts restart each time protection is turned on. */
data class ProtectionStatus(
    val state: ProtectionState = ProtectionState.OFF,
    val checked: Long = 0,
    val blocked: Long = 0,
    /** Lookups in a row that no upstream resolver answered. */
    val failuresInARow: Int = 0,
    /** Set when Android's Private DNS points at a named host, which makes lookups fail while the tunnel is up. */
    val privateDnsHost: String? = null,
    /** Live firewall numbers while firewall mode runs; null in M1's DNS-only mode. */
    val firewall: FirewallStatus? = null,
    /** Android's "Always-on VPN" and "Block connections without VPN" for AdZero; null while not running. */
    val alwaysOn: Boolean? = null,
    val lockdown: Boolean? = null,
    /** The active profile's name; null for Default or while not running. */
    val activeProfile: String? = null,
    /** The name of the app Banking Mode paused for; null unless PAUSED. */
    val pausedFor: String? = null,
    /** The kill switch's tunnel is up, so no app can connect: always in BLOCKED, and in STARTING with the switch on. */
    val blocking: Boolean = false,
)

@Singleton
class Protection @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    private val mutable = MutableStateFlow(ProtectionStatus())
    val status: StateFlow<ProtectionStatus> = mutable.asStateFlow()

    /** The running tunnel's engine, for [Diagnostics]; null while no tunnel runs. */
    @Volatile internal var engine: DnsEngine? = null

    /** Names under [DnsEngine.SELF_TEST_ZONE] that reached the running engine; [Diagnostics] listens. */
    /**
     * M6 live connections while firewall mode runs; empty otherwise. The firewall takes byte snapshots only
     * while this has subscribers, so collect it only while a screen shows it.
     */
    val connections = MutableStateFlow<List<LiveConnection>>(emptyList())

    /** M7: the running tunnel's resolvers and their health; null while no tunnel runs. Changes only on a transition. */
    val resolvers = MutableStateFlow<ResolverStatus?>(null)

    internal val mutableSpeed = MutableStateFlow<Speed?>(null)

    /** The current speed; null unless it is turned on, a tunnel runs and the screen is on. */
    val speed: StateFlow<Speed?> = mutableSpeed.asStateFlow()

    /** Network switches the running tunnel followed, and when the last one was (wall clock); reset on start. */
    @Volatile internal var networkChanges = 0
    @Volatile internal var lastNetworkChange = 0L

    internal val settingsChecks = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    internal val selfTests = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Requires VPN consent: `VpnService.prepare()` must already return null. */
    fun start() {
        context.startForegroundService(Intent(context, AdZeroVpnService::class.java))
    }

    fun stop() {
        if (status.value.state in RUNNING) {
            context.startService(AdZeroVpnService.stopIntent(context))
        }
    }

    /** Tries a broken tunnel again at once; does nothing in any other state. */
    fun retry() {
        if (status.value.state == ProtectionState.BLOCKED) context.startService(AdZeroVpnService.retryIntent(context))
    }

    /** Asks the running tunnel to read Android's VPN settings again: there is no callback when they change. */
    fun rereadVpnSettings() {
        settingsChecks.tryEmit(Unit)
    }

    /**
     * Starts protection if the user left it on but it is not running: after a reboot, an app update or
     * the process being killed. Android does not reliably restart a killed VPN service.
     */
    suspend fun restore() {
        if (status.value.state != ProtectionState.OFF || !settings.settings.first().protectionWanted) return
        // prepare() would silently disconnect another VPN that had taken over in the meantime.
        if (anotherVpnIsActive() || VpnService.prepare(context) != null) return
        start()
    }

    @Suppress("DEPRECATION") // allNetworks: the replacement is asynchronous and this is a one-off check
    fun anotherVpnIsActive(): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return connectivity.allNetworks.any {
            connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }
    }

    internal fun setAlwaysOn(alwaysOn: Boolean, lockdown: Boolean) =
        mutable.update { it.copy(alwaysOn = alwaysOn, lockdown = lockdown) }

    internal fun set(state: ProtectionState) {
        mutable.update {
            if (state == ProtectionState.STARTING) {
                networkChanges = 0
                // Coming back from a banking pause is the same session, so its counts go on.
                if (it.state == ProtectionState.PAUSED) ProtectionStatus(state, it.checked, it.blocked) else ProtectionStatus(state)
            } else {
                // Neither is ever shown as blocking: ON has its own tunnel, RECOVERING has none.
                val open = state == ProtectionState.ON || state == ProtectionState.RECOVERING
                val next = it.copy(state = state, pausedFor = null, blocking = it.blocking && !open)
                // Android only answers for a running VPN, so an old answer is not kept past it.
                if (state in RUNNING) next else next.copy(alwaysOn = null, lockdown = null)
            }
        }
        refreshTiles()
    }

    internal fun setPaused(app: String) {
        mutable.update { it.copy(state = ProtectionState.PAUSED, pausedFor = app, alwaysOn = null, lockdown = null) }
        refreshTiles()
    }

    internal fun setFirewall(status: FirewallStatus?) {
        val was = mutable.value.firewall != null
        mutable.update { it.copy(firewall = status) }
        if (was != (status != null)) refreshTiles()
    }

    /** M7: asks Android to redraw the tiles from the real state; they are not listening while the panel is closed. */
    fun refreshTiles() {
        for (name in TILES) runCatching { TileService.requestListeningState(context, ComponentName(context.packageName, name)) }
    }

    /** Moves a broken tunnel's state along in the same update, so nobody sees BLOCKED without a block. */
    internal fun setBlocking(blocking: Boolean) {
        mutable.update {
            val state = when (it.state) {
                ProtectionState.RECOVERING, ProtectionState.BLOCKED -> if (blocking) ProtectionState.BLOCKED else ProtectionState.RECOVERING
                else -> it.state
            }
            it.copy(state = state, blocking = blocking)
        }
        refreshTiles()
    }

    internal fun setProfile(name: String?) = mutable.update { it.copy(activeProfile = name) }

    internal fun setPrivateDns(host: String?) = mutable.update { it.copy(privateDnsHost = host) }

    internal fun count(event: DnsEvent) = mutable.update {
        it.copy(
            checked = it.checked + 1,
            blocked = it.blocked + if (event.outcome.blocked) 1 else 0,
            failuresInARow = when {
                event.outcome == Outcome.FAILED -> it.failuresInARow + 1
                event.outcome.blocked -> it.failuresInARow // says nothing about the upstream
                else -> 0
            },
        )
    }

    private companion object {
        val TILES = listOf("app.adzero.ProtectionTileService", "app.adzero.FirewallTileService")
        val RUNNING = setOf(ProtectionState.STARTING, ProtectionState.ON, ProtectionState.RECOVERING, ProtectionState.BLOCKED, ProtectionState.PAUSED)
    }
}
