package app.adzero.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import app.adzero.data.SettingsRepository
import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The network checks, in screen order. */
enum class NetCheckId { INTERNET, DNS_RESOLUTION, ENCRYPTED_DNS, UPSTREAM, VPN_STATE, VPN_CONFLICT, IPV4, IPV6, NETWORK_CHANGE, PROTECTION }

/** Unsupported is never a failure: the check cannot run on this phone, network or mode. */
enum class NetStatus { PASSED, WARNING, FAILED, UNSUPPORTED }

/** What the user can open to act on a result. Diagnostics only opens screens; it never changes a setting. */
enum class NetAction { TURN_ON, VPN_SETTINGS, PRIVATE_DNS_SETTINGS, NETWORK_SETTINGS, DNS_PROVIDER }

/** [summary] is the one-line explanation, [detail] the technical facts measured. */
data class NetCheck(val id: NetCheckId, val status: NetStatus, val summary: String, val detail: String, val action: NetAction? = null)

/** Runs the network checks. Read-only: no setting, rule or DNS choice is changed by any check. */
@Singleton
class NetworkDiagnostics @Inject constructor(
    @ApplicationContext private val context: Context,
    private val protection: Protection,
    private val diagnostics: Diagnostics,
    private val settings: SettingsRepository,
) {
    /** The last results, kept for the process so every Network screen shows the same run. */
    val last = MutableStateFlow<List<NetCheck>>(emptyList())
    val running = MutableStateFlow(false)

    /** Runs [ids] and merges them into [last]; a second call while one runs does nothing. */
    suspend fun run(ids: Collection<NetCheckId> = NetCheckId.entries) {
        if (!running.compareAndSet(false, true)) return
        try {
            val fresh = coroutineScope { ids.map { async { guarded(it) } }.awaitAll() }
            last.value = if (ids.size == NetCheckId.entries.size) fresh else last.value.map { o -> fresh.find { it.id == o.id } ?: o }
        } finally {
            running.value = false
        }
    }

    private suspend fun guarded(id: NetCheckId): NetCheck = try {
        withTimeoutOrNull(TIMEOUT_MS) { check(id) } ?: NetCheck(id, NetStatus.WARNING, "The check did not finish in time", "timed out after ${TIMEOUT_MS / 1000} s")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        NetCheck(id, NetStatus.WARNING, "The check could not run", e.message ?: e.javaClass.simpleName)
    }

    private suspend fun check(id: NetCheckId): NetCheck {
        val status = protection.status.value
        val on = status.state == ProtectionState.ON
        val net = underlying()
        return when (id) {
            NetCheckId.INTERNET -> NetChecks.internet(net?.let { cm.getNetworkCapabilities(it.network) }?.let(::Caps))
            NetCheckId.DNS_RESOLUTION -> NetChecks.resolution(on, resolve(PROBE))
            NetCheckId.ENCRYPTED_DNS -> NetChecks.encrypted(on, settings.settings.first().primary.let { "${it.protocol.label} to ${it.label}" }, net?.let { cm.getLinkProperties(it.network)?.isPrivateDnsActive })
            NetCheckId.UPSTREAM -> NetChecks.fromChecklist(id, diagnostics.guarded(CheckId.UPSTREAM), on)
            NetCheckId.VPN_STATE -> NetChecks.vpnState(status.state)
            NetCheckId.VPN_CONFLICT -> NetChecks.conflict(status.state, !on && protection.anotherVpnIsActive())
            NetCheckId.IPV4 -> reach(net, Inet4Address::class.java, IPV4_PROBE, id)
            NetCheckId.IPV6 -> reach(net, Inet6Address::class.java, IPV6_PROBE, id)
            NetCheckId.NETWORK_CHANGE -> NetChecks.networkChange(on, protection.networkChanges, protection.lastNetworkChange)
            NetCheckId.PROTECTION -> NetChecks.protection(diagnostics.guarded(CheckId.SELF_TEST), on, status.failuresInARow)
        }
    }

    private val cm get() = context.getSystemService(ConnectivityManager::class.java)

    private class Underlying(val network: Network)

    /** The best non-VPN network with internet, as in [Diagnostics]. */
    @Suppress("DEPRECATION") // allNetworks: a one-off check
    private fun underlying(): Underlying? {
        val real = cm.allNetworks.filter {
            val caps = cm.getNetworkCapabilities(it)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
        val best = real.firstOrNull { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true }
            ?: real.firstOrNull()
        return best?.let(::Underlying)
    }

    /** Through the phone's normal resolver, so with protection on it goes through AdZero like any app's lookup. */
    private suspend fun resolve(name: String): Result<Pair<List<InetAddress>, Long>> = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        try {
            Result.success(InetAddress.getAllByName(name).toList() to (System.nanoTime() - started) / 1_000_000)
        } catch (e: UnknownHostException) {
            Result.failure(e)
        }
    }

    /** A TCP handshake to a well-known address on the real network, so the tunnel does not hide the result. */
    private suspend fun reach(net: Underlying?, family: Class<out InetAddress>, target: String, id: NetCheckId): NetCheck {
        val link = net?.let { cm.getLinkProperties(it.network) }
        val has = link != null && link.linkAddresses.any { family.isInstance(it.address) && !it.address.isLinkLocalAddress } &&
            link.routes.any { it.isDefaultRoute && family.isInstance(it.destination.address) }
        if (!has) return NetChecks.reach(id, hasAddress = false, null)
        val ms = withContext(Dispatchers.IO) {
            try {
                net!!.network.socketFactory.createSocket().use { s ->
                    val started = System.nanoTime()
                    s.connect(InetSocketAddress(InetAddress.getByName(target), 443), CONNECT_MS)
                    Result.success((System.nanoTime() - started) / 1_000_000)
                }
            } catch (e: java.io.IOException) {
                Result.failure(e)
            }
        }
        return NetChecks.reach(id, hasAddress = true, ms)
    }

    internal companion object {
        const val TIMEOUT_MS = 10_000L
        const val CONNECT_MS = 4_000
        const val PROBE = "example.com"
        const val IPV4_PROBE = "1.1.1.1"
        const val IPV6_PROBE = "2606:4700:4700::1111"
    }
}

/** The capabilities [NetChecks.internet] reads; a plain class so the JVM tests can build one. */
internal data class Caps(val validated: Boolean, val portal: Boolean, val transport: String) {
    constructor(c: NetworkCapabilities) : this(
        c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        c.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
        when {
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "another network"
        },
    )
}

/** Each check's decision over what was measured. Pure, so the JVM tests pin them. */
internal object NetChecks {
    private const val NEEDS_ON = "Needs protection on"

    fun internet(caps: Caps?): NetCheck = when {
        caps == null -> NetCheck(NetCheckId.INTERNET, NetStatus.FAILED, "No network with internet", "Android reports no Wi-Fi or mobile network that offers internet", NetAction.NETWORK_SETTINGS)
        caps.portal -> NetCheck(NetCheckId.INTERNET, NetStatus.WARNING, "This network wants you to sign in", "${caps.transport}: captive portal", NetAction.NETWORK_SETTINGS)
        !caps.validated -> NetCheck(NetCheckId.INTERNET, NetStatus.WARNING, "Android could not confirm internet access", "${caps.transport}: connected, not validated", NetAction.NETWORK_SETTINGS)
        else -> NetCheck(NetCheckId.INTERNET, NetStatus.PASSED, "Connected to the internet", "${caps.transport}: validated by Android")
    }

    fun resolution(on: Boolean, r: Result<Pair<List<InetAddress>, Long>>): NetCheck = r.fold(
        { (addresses, ms) ->
            NetCheck(NetCheckId.DNS_RESOLUTION, NetStatus.PASSED, "Names resolve", "${NetworkDiagnostics.PROBE} → ${addresses.first().hostAddress} in $ms ms${if (on) ", through AdZero" else ""}")
        },
        { e ->
            NetCheck(NetCheckId.DNS_RESOLUTION, NetStatus.FAILED, "Names do not resolve", "${NetworkDiagnostics.PROBE}: ${e.message ?: "no answer"}", if (on) NetAction.DNS_PROVIDER else NetAction.NETWORK_SETTINGS)
        },
    )

    fun encrypted(on: Boolean, provider: String, privateDns: Boolean?): NetCheck = when {
        on -> NetCheck(NetCheckId.ENCRYPTED_DNS, NetStatus.PASSED, "Lookups leave this phone encrypted", provider)
        privateDns == true -> NetCheck(NetCheckId.ENCRYPTED_DNS, NetStatus.PASSED, "Android's Private DNS encrypts lookups", "Private DNS active; AdZero is off, so nothing is blocked")
        privateDns == null -> NetCheck(NetCheckId.ENCRYPTED_DNS, NetStatus.UNSUPPORTED, "No network to check", "no network")
        else -> NetCheck(NetCheckId.ENCRYPTED_DNS, NetStatus.WARNING, "Lookups are not encrypted", "AdZero is off and Private DNS is not active", NetAction.TURN_ON)
    }

    /** Maps a checklist result. "Could not check" while off is unsupported, not failed. */
    fun fromChecklist(id: NetCheckId, r: CheckResult, on: Boolean): NetCheck = when (r) {
        is CheckResult.Passed -> NetCheck(id, NetStatus.PASSED, if (id == NetCheckId.UPSTREAM) "The DNS provider answers" else "Working", r.detail)
        is CheckResult.Failed -> NetCheck(id, NetStatus.FAILED, if (id == NetCheckId.UPSTREAM) "The DNS provider does not answer" else "Not working", r.detail, NetAction.DNS_PROVIDER)
        is CheckResult.CouldNotCheck -> if (on) NetCheck(id, NetStatus.WARNING, "Could not be confirmed", r.reason) else NetCheck(id, NetStatus.UNSUPPORTED, NEEDS_ON, r.reason, NetAction.TURN_ON)
        is CheckResult.NotApplicable -> NetCheck(id, NetStatus.UNSUPPORTED, "Does not apply", "not applicable")
    }

    fun vpnState(state: ProtectionState): NetCheck = when (state) {
        ProtectionState.ON -> NetCheck(NetCheckId.VPN_STATE, NetStatus.PASSED, "AdZero's VPN is running", "state ON")
        ProtectionState.STARTING, ProtectionState.RECOVERING, ProtectionState.STOPPING ->
            NetCheck(NetCheckId.VPN_STATE, NetStatus.WARNING, "AdZero's VPN is changing state", "state $state; lookups may not be filtered right now")
        ProtectionState.BLOCKED -> NetCheck(NetCheckId.VPN_STATE, NetStatus.FAILED, "Internet blocked by the kill switch", "state BLOCKED; AdZero's tunnel broke and is being rebuilt")
        ProtectionState.PAUSED -> NetCheck(NetCheckId.VPN_STATE, NetStatus.WARNING, "Paused for a banking app", "state PAUSED; Banking Mode took the VPN down until you leave the app")
        ProtectionState.OFF -> NetCheck(NetCheckId.VPN_STATE, NetStatus.WARNING, "Protection is off", "state OFF", NetAction.TURN_ON)
        ProtectionState.OFF_REVOKED -> NetCheck(NetCheckId.VPN_STATE, NetStatus.FAILED, "Android stopped AdZero's VPN", "permission withdrawn or another VPN took over", NetAction.VPN_SETTINGS)
        ProtectionState.OFF_FAILED -> NetCheck(NetCheckId.VPN_STATE, NetStatus.FAILED, "AdZero's VPN failed to start", "state OFF_FAILED", NetAction.TURN_ON)
    }

    /** Android runs one VPN at a time and hides most of them from other apps, so this never claims certainty. */
    fun conflict(state: ProtectionState, otherVisible: Boolean): NetCheck = when {
        state == ProtectionState.ON -> NetCheck(NetCheckId.VPN_CONFLICT, NetStatus.PASSED, "AdZero holds the VPN slot", "Android allows one VPN at a time; AdZero's is active")
        state == ProtectionState.OFF_REVOKED -> NetCheck(NetCheckId.VPN_CONFLICT, NetStatus.WARNING, "Another VPN may have taken over", "Android withdrew AdZero's VPN, which happens when another VPN app starts", NetAction.VPN_SETTINGS)
        otherVisible -> NetCheck(NetCheckId.VPN_CONFLICT, NetStatus.WARNING, "Another VPN appears to be active", "a VPN network is visible; turning AdZero on would replace it", NetAction.VPN_SETTINGS)
        else -> NetCheck(NetCheckId.VPN_CONFLICT, NetStatus.UNSUPPORTED, "Cannot be checked reliably", "no VPN network is visible to AdZero, but Android can hide other VPNs from apps")
    }

    fun reach(id: NetCheckId, hasAddress: Boolean, ms: Result<Long>?): NetCheck {
        val v = if (id == NetCheckId.IPV4) "IPv4" else "IPv6"
        val target = if (id == NetCheckId.IPV4) NetworkDiagnostics.IPV4_PROBE else NetworkDiagnostics.IPV6_PROBE
        return when {
            !hasAddress || ms == null -> NetCheck(id, NetStatus.UNSUPPORTED, "This network has no $v", "no $v address or default route")
            ms.isSuccess -> NetCheck(id, NetStatus.PASSED, "$v works", "TCP to $target:443 in ${ms.getOrThrow()} ms")
            else -> NetCheck(id, NetStatus.FAILED, "$v does not connect", "TCP to $target:443: ${ms.exceptionOrNull()?.message ?: "failed"}", NetAction.NETWORK_SETTINGS)
        }
    }

    fun networkChange(on: Boolean, changes: Int, last: Long): NetCheck = when {
        !on -> NetCheck(NetCheckId.NETWORK_CHANGE, NetStatus.UNSUPPORTED, NEEDS_ON, "AdZero only follows networks while running", NetAction.TURN_ON)
        changes == 0 -> NetCheck(NetCheckId.NETWORK_CHANGE, NetStatus.PASSED, "Watching for network changes", "no change since protection started")
        else -> NetCheck(NetCheckId.NETWORK_CHANGE, NetStatus.PASSED, "Followed $changes network change${if (changes == 1) "" else "s"}", "last at ${java.text.DateFormat.getTimeInstance().format(java.util.Date(last))}; DNS reconnected each time")
    }

    fun protection(selfTest: CheckResult, on: Boolean, failuresInARow: Int): NetCheck {
        val base = fromChecklist(NetCheckId.PROTECTION, selfTest, on)
        return when {
            base.status == NetStatus.PASSED && failuresInARow > 0 ->
                base.copy(status = NetStatus.WARNING, summary = "Blocking works, but lookups are failing", detail = "$failuresInARow lookups in a row got no answer", action = NetAction.DNS_PROVIDER)
            base.status == NetStatus.PASSED -> base.copy(summary = "Blocking is working")
            base.status == NetStatus.FAILED -> base.copy(summary = "Lookups bypass AdZero", action = NetAction.VPN_SETTINGS)
            else -> base
        }
    }
}
