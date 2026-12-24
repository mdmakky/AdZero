package app.adzero.vpn

import app.adzero.data.Blocklist
import app.adzero.data.FlowEvent
import app.adzero.engine.Category
import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult.CouldNotCheck
import app.adzero.engine.CheckResult.Failed
import app.adzero.engine.CheckResult.NotApplicable
import app.adzero.engine.CheckResult.Passed
import app.adzero.engine.Dns
import app.adzero.engine.FlowVerdict
import app.adzero.engine.NetworkKind
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticChecksTest {
    private val c = DiagnosticChecks

    @Test fun selfTest() {
        assertEquals(CouldNotCheck(CheckId.SELF_TEST, "protection is off"), c.selfTest(false, true, false, null))
        assertTrue(c.selfTest(true, true, false, "dns.google") is Passed)
        val pd = c.selfTest(true, false, false, "dns.google") as Failed
        assertTrue("dns.google" in pd.detail)
        assertEquals(Fix.PRIVATE_DNS_SETTINGS, pd.fix)
        assertEquals(Fix.VPN_SETTINGS, (c.selfTest(true, false, true, null) as Failed).fix)
        // Spike S1: a name that never arrives, with no reason in sight, is not proof of a bypass.
        assertTrue(c.selfTest(true, false, false, null) is CouldNotCheck)
    }

    @Test fun upstream() {
        assertTrue(c.upstream("Quad9", null, null) is CouldNotCheck)
        assertEquals(Passed(CheckId.UPSTREAM, "Quad9 answered in 38 ms"), c.upstream("Quad9", 38, null))
        assertEquals(Fix.DNS_PROVIDER, (c.upstream("Quad9", 4000, "timeout") as Failed).fix)
    }

    @Test fun privateDns() {
        assertTrue(c.privateDns(null) is CouldNotCheck)
        assertTrue(c.privateDns(PrivateDns(null)) is Passed)
        assertEquals(Fix.PRIVATE_DNS_SETTINGS, (c.privateDns(PrivateDns("dns.google")) as Failed).fix)
    }

    @Test fun alwaysOnAndLockdown() {
        assertTrue(c.alwaysOn(null) is CouldNotCheck)
        assertTrue(c.alwaysOn(true) is Passed)
        assertEquals(Fix.VPN_SETTINGS, (c.alwaysOn(false) as Failed).fix)
        assertTrue(c.lockdown(null) is CouldNotCheck)
        assertTrue(c.lockdown(true) is Passed)
        assertEquals(Fix.VPN_SETTINGS, (c.lockdown(false) as Failed).fix)
        // 32-bit-only phone: lockdown cuts apps off, so on is the failure and off is fine.
        assertEquals(Fix.VPN_SETTINGS, (c.lockdown(true, fullTunnel = false) as Failed).fix)
        assertTrue(c.lockdown(false, fullTunnel = false) is NotApplicable)
        assertTrue(c.lockdown(false, banking = true) is NotApplicable)
        assertTrue(c.lockdown(true, banking = true) is Passed)
    }

    @Test fun ipv6() {
        assertTrue(c.ipv6(true, null) is CouldNotCheck)
        assertEquals(NotApplicable(CheckId.IPV6), c.ipv6(false, false))
        assertTrue(c.ipv6(false, true) is CouldNotCheck)
        assertTrue(c.ipv6(true, true) is Passed)
    }

    private val now = TimeUnit.DAYS.toMillis(100)
    private fun list(name: String, url: String? = "https://x", enabled: Boolean = true, ageDays: Long = 1, category: Category = Category.GENERAL) =
        Blocklist(name = name, url = url, enabled = enabled, domains = 1, updatedAt = now - TimeUnit.DAYS.toMillis(ageDays), category = category)

    @Test fun listAge() {
        assertEquals(NotApplicable(CheckId.LIST_AGE), c.listAge(listOf(list("file", url = null, ageDays = 90)), now))
        assertTrue(c.listAge(listOf(list("a", ageDays = 14), list("old off", enabled = false, ageDays = 90)), now) is Passed)
        val stale = c.listAge(listOf(list("a"), list("b", ageDays = 15), list("file", url = null, ageDays = 90)), now) as Failed
        assertEquals("Not updated for 14 days: b", stale.detail)
    }

    @Test fun trackerList() {
        assertEquals(Fix.ADD_TRACKER_LIST, (c.trackerList(listOf(list("t", enabled = false, category = Category.TRACKERS))) as Failed).fix)
        assertTrue(c.trackerList(listOf(list("t", category = Category.TRACKERS))) is Passed)
    }

    private fun flow(address: String, port: Int, pkg: String? = "com.app", verdict: FlowVerdict = FlowVerdict.ALLOWED) = FlowEvent(
        time = 0, uid = 10100, packageName = pkg, protocol = 6, remoteAddress = InetAddress.getByName(address).hostAddress!!,
        remotePort = port, network = NetworkKind.WIFI, verdict = verdict,
    )

    @Test fun ownDnsApps() {
        assertEquals(CouldNotCheck(CheckId.OWN_DNS_APPS, "firewall off"), c.ownDnsApps(false, true, emptyList()))
        assertTrue(c.ownDnsApps(true, false, emptyList()) is CouldNotCheck)
        assertTrue(c.ownDnsApps(true, true, emptyList()) is Passed)
        val flows = listOf(
            flow("1.1.1.1", 443, "org.mozilla.firefox"),
            flow("2606:4700:4700::1111", 443, "org.mozilla.firefox"),
            flow("203.0.113.9", 853, null),
            flow("1.1.1.1", 80, "com.http"), // not DoH
            flow("8.8.8.8", 443, "com.refused", FlowVerdict.BLOCKED_BY_RULE), // never got through
        )
        val failed = c.ownDnsApps(true, true, flows) as Failed
        assertTrue(failed.detail, failed.detail.startsWith("UID 10100, org.mozilla.firefox: "))
    }

    @Test fun probeQueryParses() {
        val q = Dns.parseQuery(Diagnostics.probeQuery("example.com"))
        assertEquals("example.com", q.name)
        assertEquals(1, q.type)
    }
}
