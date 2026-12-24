package app.adzero.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import app.adzero.data.Blocklist
import app.adzero.firewall.FirewallSupport
import app.adzero.data.FilterRepository
import app.adzero.data.FlowEvent
import app.adzero.data.FlowLog
import app.adzero.data.SettingsRepository
import app.adzero.engine.Category
import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult
import app.adzero.engine.CheckResult.CouldNotCheck
import app.adzero.engine.CheckResult.Failed
import app.adzero.engine.CheckResult.NotApplicable
import app.adzero.engine.CheckResult.Passed
import app.adzero.engine.Dns
import app.adzero.engine.DnsEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The fix texts a failed check can carry. They are plain text; the UI maps each one to its deep link. */
object Fix {
    const val VPN_SETTINGS = "Open Android VPN settings"
    const val PRIVATE_DNS_SETTINGS = "Open Private DNS settings"
    const val DNS_PROVIDER = "Choose another DNS provider"
    const val UPDATE_LISTS = "Update lists"
    const val ADD_TRACKER_LIST = "Add a tracker list"
    const val APP_SECURE_DNS = "See the apps"
}

/** Runs the privacy checklist (architecture.md, DiagnosticsRunner). */
@Singleton
class Diagnostics @Inject constructor(
    @ApplicationContext private val context: Context,
    private val protection: Protection,
    private val filters: FilterRepository,
    private val settings: SettingsRepository,
    private val flows: FlowLog,
) {
    private fun label(pkg: String): String = runCatching {
        context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() }
    }.getOrDefault(pkg)

    /** One result per [CheckId], in [CheckId] order. Never throws; a check that errs or hangs could not be checked. */
    suspend fun run(): List<CheckResult> = coroutineScope {
        CheckId.entries.map { id -> async { guarded(id) } }.awaitAll()
    }

    /** One check on its own, with the same timeout and error handling as [run]. */
    suspend fun guarded(id: CheckId): CheckResult = try {
        withTimeoutOrNull(TIMEOUT_MS) { check(id) } ?: CouldNotCheck(id, "timed out")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CouldNotCheck(id, e.message ?: e.javaClass.simpleName)
    }

    private suspend fun check(id: CheckId): CheckResult {
        val status = protection.status.value
        val on = status.state == ProtectionState.ON
        return when (id) {
            CheckId.SELF_TEST -> if (on) selfTest() else DiagnosticChecks.selfTest(false, false, false, null)
            CheckId.UPSTREAM -> upstream()
            CheckId.PRIVATE_DNS -> DiagnosticChecks.privateDns(underlying()?.let { PrivateDns(it.privateDnsServerName) })
            CheckId.ALWAYS_ON -> DiagnosticChecks.alwaysOn(status.alwaysOn)
            CheckId.LOCKDOWN -> DiagnosticChecks.lockdown(status.lockdown, FirewallSupport.available, settings.settings.first().bankingEnabled)
            CheckId.IPV6 -> DiagnosticChecks.ipv6(on, underlying()?.let(::hasIpv6))
            CheckId.LIST_AGE -> DiagnosticChecks.listAge(filters.blocklists.first(), System.currentTimeMillis())
            CheckId.TRACKER_LIST -> DiagnosticChecks.trackerList(filters.blocklists.first())
            CheckId.OWN_DNS_APPS -> {
                val s = settings.settings.first()
                val since = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24)
                val rows = if (s.firewallEnabled && s.logActivity) flows.toResolvers(since, KNOWN_RESOLVERS.toList()) else emptyList()
                // Named as the launcher names them: a package name means little to most people.
                DiagnosticChecks.ownDnsApps(s.firewallEnabled, s.logActivity, rows.map { it.copy(packageName = it.packageName?.let(::label)) })
            }
        }
    }

    private suspend fun selfTest(): CheckResult = coroutineScope {
        val name = "${UUID.randomUUID().toString().replace("-", "")}.${DnsEngine.SELF_TEST_ZONE}"
        val seen = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(SELF_TEST_MS) { protection.selfTests.first { it.equals(name, ignoreCase = true) } } != null
        }
        // ponytail: getAllByName cannot be cancelled, so it runs detached and may outlive the check by the resolver's timeout.
        @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
        val lookup = GlobalScope.async(Dispatchers.IO) {
            try {
                InetAddress.getAllByName(name).isNotEmpty()
            } catch (_: UnknownHostException) {
                false
            }
        }
        val wasSeen = seen.await()
        val answered = withTimeoutOrNull(500) { runCatching { lookup.await() }.getOrNull() } == true
        DiagnosticChecks.selfTest(true, wasSeen, answered, underlying()?.privateDnsServerName)
    }

    private suspend fun upstream(): CheckResult {
        val provider = settings.settings.first().primary.label
        val engine = protection.engine ?: return DiagnosticChecks.upstream(provider, null, null)
        val started = System.nanoTime()
        val error = try {
            Dns.parseReply(engine.upstream.query(probeQuery(PROBE_NAME)))
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }
        return DiagnosticChecks.upstream(provider, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), error)
    }

    /** The real network under the tunnel. ponytail: the first validated one; pick by default route if several matter. */
    @Suppress("DEPRECATION") // allNetworks: a one-off check
    private fun underlying(): LinkProperties? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val real = cm.allNetworks.filter {
            val caps = cm.getNetworkCapabilities(it)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
        val best = real.firstOrNull { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true }
            ?: real.firstOrNull()
        return best?.let(cm::getLinkProperties)
    }

    internal companion object {
        const val TIMEOUT_MS = 10_000L
        const val SELF_TEST_MS = 3_000L
        const val PROBE_NAME = "example.com"

        /**
         * Well-known public DoH resolver addresses, in this platform's [InetAddress.getHostAddress] form, the form
         * flow_event stores. Labelled "known resolver addresses" in the UI: it is not every resolver.
         */
        val KNOWN_RESOLVERS: Set<String> = listOf(
            "8.8.8.8", "8.8.4.4", "2001:4860:4860::8888", "2001:4860:4860::8844", // Google
            "1.1.1.1", "1.0.0.1", "2606:4700:4700::1111", "2606:4700:4700::1001", // Cloudflare
            "9.9.9.9", "149.112.112.112", "2620:fe::fe", "2620:fe::9", // Quad9
            "94.140.14.14", "94.140.15.15", "2a10:50c0::ad1:ff", "2a10:50c0::ad2:ff", // AdGuard
        ).map { InetAddress.getByName(it).hostAddress!! }.toSet()

        /** A recursive A query for [name], ID 0 (RFC 8484). */
        fun probeQuery(name: String): ByteArray {
            val labels = name.split('.').flatMap { listOf(it.length.toByte()) + it.toByteArray().toList() }
            return byteArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) + labels.toByteArray() + byteArrayOf(0, 0, 1, 0, 1)
        }

        // Same rule as :firewall's UnderlyingNetwork, which keeps it internal.
        fun hasIpv6(link: LinkProperties): Boolean =
            link.routes.any { it.isDefaultRoute && it.destination.address is Inet6Address } &&
                link.linkAddresses.any { it.address is Inet6Address && !it.address.isLinkLocalAddress }
    }
}

/** The Private DNS hostname of the network under the tunnel; null in Automatic or Off. */
internal data class PrivateDns(val host: String?)

/** Each check's decision, over what was measured. Pure, so the JVM tests pin them. */
internal object DiagnosticChecks {
    private const val OFF = "protection is off"
    private val MAX_LIST_AGE_MS = TimeUnit.DAYS.toMillis(14)

    /**
     * [seen]: the engine saw the test name. [answered]: something gave it an address (AdZero only answers NXDOMAIN).
     * Spike S1: if Android ever answers the zone itself the name never arrives, so an unexplained miss is not a failure.
     */
    fun selfTest(on: Boolean, seen: Boolean, answered: Boolean, privateDnsHost: String?): CheckResult = when {
        !on -> CouldNotCheck(CheckId.SELF_TEST, OFF)
        seen -> Passed(CheckId.SELF_TEST, "A test lookup reached AdZero")
        privateDnsHost != null -> Failed(
            CheckId.SELF_TEST,
            "Lookups are not passing through AdZero: Private DNS is set to $privateDnsHost",
            Fix.PRIVATE_DNS_SETTINGS,
        )
        answered -> Failed(CheckId.SELF_TEST, "Lookups are not passing through AdZero: another resolver answered", Fix.VPN_SETTINGS)
        else -> CouldNotCheck(CheckId.SELF_TEST, "the test lookup did not arrive; Android may have answered it itself")
    }

    /** [ms] null: not running. [error] non-null: the query failed. */
    fun upstream(provider: String, ms: Long?, error: String?): CheckResult = when {
        ms == null -> CouldNotCheck(CheckId.UPSTREAM, OFF)
        error != null -> Failed(CheckId.UPSTREAM, "$provider did not answer: $error", Fix.DNS_PROVIDER)
        else -> Passed(CheckId.UPSTREAM, "$provider answered in $ms ms")
    }

    /**
     * PD1 (docs/m2/forwarding-engine.md): with a hostname, Android's resolver may only reach AdZero's DNS, so lookups
     * fail; nothing bypasses the filter. Automatic and Off are filtered. [pd] null: no network to read it from.
     */
    fun privateDns(pd: PrivateDns?): CheckResult = when {
        pd == null -> CouldNotCheck(CheckId.PRIVATE_DNS, "no network")
        pd.host != null -> Failed(
            CheckId.PRIVATE_DNS,
            "Private DNS is set to ${pd.host}, so lookups fail while AdZero is on",
            Fix.PRIVATE_DNS_SETTINGS,
        )
        else -> Passed(CheckId.PRIVATE_DNS, "Private DNS is Automatic or Off, so AdZero can filter lookups")
    }

    fun alwaysOn(value: Boolean?): CheckResult = when (value) {
        null -> CouldNotCheck(CheckId.ALWAYS_ON, OFF)
        true -> Passed(CheckId.ALWAYS_ON, "Always-on VPN is on for AdZero")
        false -> Failed(CheckId.ALWAYS_ON, "Always-on VPN is off, so AdZero does not start by itself", Fix.VPN_SETTINGS)
    }

    /** [fullTunnel] false: a 32-bit-only phone, where lockdown gets the DNS-only tunnel and cuts other traffic off. */
    fun lockdown(value: Boolean?, fullTunnel: Boolean = true, banking: Boolean = false): CheckResult = when (value) {
        null -> CouldNotCheck(CheckId.LOCKDOWN, OFF)
        true if !fullTunnel ->
            Failed(CheckId.LOCKDOWN, "Block connections without VPN cuts apps off on this phone: AdZero only filters lookups here", Fix.VPN_SETTINGS)
        false if !fullTunnel -> NotApplicable(CheckId.LOCKDOWN)
        // Turning it on would stop Banking mode, so it is not asked for.
        false if banking -> NotApplicable(CheckId.LOCKDOWN)
        true -> Passed(CheckId.LOCKDOWN, "Block connections without VPN is on")
        false -> Failed(CheckId.LOCKDOWN, "Block connections without VPN is off, so apps go online while AdZero is down", Fix.VPN_SETTINGS)
    }

    /** [networkHasIpv6] null: no network. The tunnel always routes AdZero's IPv6 DNS address, in both modes. */
    fun ipv6(on: Boolean, networkHasIpv6: Boolean?): CheckResult = when {
        networkHasIpv6 == null -> CouldNotCheck(CheckId.IPV6, "no network")
        !networkHasIpv6 -> NotApplicable(CheckId.IPV6)
        !on -> CouldNotCheck(CheckId.IPV6, OFF)
        else -> Passed(CheckId.IPV6, "IPv6 lookups go through AdZero too")
    }

    /** Enabled downloaded lists only: an imported file cannot be updated. */
    fun listAge(lists: List<Blocklist>, now: Long): CheckResult {
        val urlLists = lists.filter { it.enabled && it.url != null }
        if (urlLists.isEmpty()) return NotApplicable(CheckId.LIST_AGE)
        val stale = urlLists.filter { now - it.updatedAt > MAX_LIST_AGE_MS }
        return if (stale.isEmpty()) {
            Passed(CheckId.LIST_AGE, "All ${urlLists.size} downloaded lists updated in the last 14 days")
        } else {
            Failed(CheckId.LIST_AGE, "Not updated for 14 days: ${stale.joinToString { it.name }}", Fix.UPDATE_LISTS)
        }
    }

    fun trackerList(lists: List<Blocklist>): CheckResult {
        val trackers = lists.filter { it.enabled && it.category == Category.TRACKERS }
        return if (trackers.isEmpty()) {
            Failed(CheckId.TRACKER_LIST, "No tracker list is on", Fix.ADD_TRACKER_LIST)
        } else {
            Passed(CheckId.TRACKER_LIST, "Tracker lists on: ${trackers.joinToString { it.name }}")
        }
    }

    /** [flows]: the last 24 h of flows to port 853 or to [Diagnostics.KNOWN_RESOLVERS]. Refused flows did not get through. */
    fun ownDnsApps(firewallOn: Boolean, logging: Boolean, flows: List<FlowEvent>): CheckResult {
        if (!firewallOn) return CouldNotCheck(CheckId.OWN_DNS_APPS, "firewall off")
        if (!logging) return CouldNotCheck(CheckId.OWN_DNS_APPS, "activity log is off")
        val apps = flows
            .filter { !it.verdict.blocked && (it.remotePort == 853 || it.remotePort == 443 && it.remoteAddress in Diagnostics.KNOWN_RESOLVERS) }
            .map { it.packageName ?: "UID ${it.uid}" }
            .distinct()
            .sorted()
        return if (apps.isEmpty()) {
            Passed(CheckId.OWN_DNS_APPS, "No app reached known resolver addresses in the last 24 hours")
        } else {
            Failed(CheckId.OWN_DNS_APPS, "${apps.joinToString()}: AdZero can’t filter all of their traffic", Fix.APP_SECURE_DNS)
        }
    }
}
