package app.adzero

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.engine.FlowVerdict
import app.adzero.engine.Mask
import app.adzero.vpn.ProtectionState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Firewall mode end to end: the real service, engine and rules, checked from two probe apps with their own UIDs
 * (testing/probe; probe A is blocked, probe B is allowed). Needs `python3 testing/hostservers.py` on the machine
 * running the emulator, and internet access. On a phone: `-e host4 <LAN IP of that machine> -e host6 none`.
 */
@RunWith(AndroidJUnit4::class)
class FirewallTest {
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var app: AppViewModel
    private lateinit var firewall: FirewallViewModel
    private var uidA = 0
    private var uidB = 0
    /** The flow log outlives a test, and a reinstalled probe can get a UID an earlier test used: rows before this are ignored. */
    private var startedAt = 0L

    private val args = InstrumentationRegistry.getArguments()
    private val h4 = args.getString("host4") ?: "10.0.2.2"
    private val h6 = args.getString("host6") ?: "fec0::2"

    @Before fun start() {
        startedAt = System.currentTimeMillis()
        shell("appops set app.adzero ACTIVATE_VPN allow") // the consent dialog belongs to Android
        shell("pm grant app.adzero android.permission.POST_NOTIFICATIONS")
        // Android 15 cuts network for cached apps (the APP_BACKGROUND chain); a broadcast does not lift it.
        for (pkg in listOf(A, B)) shell("cmd deviceidle whitelist +$pkg")
        uidA = uidOf(probe(A, "--es op none"))
        uidB = uidOf(probe(B, "--es op none"))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity {
            app = ViewModelProvider(it)[AppViewModel::class.java]
            firewall = ViewModelProvider(it)[FirewallViewModel::class.java]
        }
        app.completeOnboarding()
        firewall.setRule(uidA, Mask.ALL_NETWORKS) // a no-op until the catalogue has loaded, so retried below
        awaitGroups { groups ->
            groups.first { it.uid == uidA }.mask == Mask.ALL_NETWORKS || false.also { firewall.setRule(uidA, Mask.ALL_NETWORKS) }
        }
        firewall.setFirewallEnabled(true)
        turnOn()
    }

    @After fun stop() {
        shell("svc wifi enable")
        shell("settings put global private_dns_mode opportunistic")
        firewall.clearRule(uidA)
        firewall.clearRule(uidB)
        firewall.setFirewallEnabled(false)
        app.stopProtection()
        eventually { app.protectionStatus.value.state == ProtectionState.OFF }
        scenario.close()
    }

    @Test fun attributesEveryFlowAndEnforcesThePolicy() {
        val cases = listOf(
            "tcp" to "--es host $h4 --ei port 8099 --ez http true",
            "tcp" to "--es host $h6 --ei port 8099 --ez http true",
            "tcp" to "--es host 1.1.1.1 --ei port 443",
            "udp" to "--es host $h4 --ei port 8098 --ei size 1400",
            "udp" to "--es host $h6 --ei port 8098 --ei size 1400",
            "udp" to "--es host 8.8.8.8 --ei port 53",
            // Larger than any link MTU, so it only fits through the 65,535-byte tunnel in one piece.
            // 8000: macOS, where hostservers.py runs, caps UDP datagrams at 9216 bytes.
            "udp" to "--es host $h4 --ei port 8098 --ei size 8000",
            "udp-unconnected" to "--es host $h4 --ei port 8098 --ez connected false",
        )
        for ((kind, args) in cases.filter { "host none" !in it.second }) {
            val op = "--es op ${kind.substringBefore('-')} $args"
            val allowed = probe(B, op)
            assertTrue("B $kind $args: $allowed", " ok" in allowed)
            if ("http" in args) assertTrue(allowed, "status=HTTP/1.0_200_OK" in allowed)

            val blocked = probe(A, op)
            assertTrue("A $kind $args: $blocked", "err=" in blocked)
            // Connected sockets learn of the refusal at once; unconnected UDP never hears ICMP, so it times out.
            if (kind != "udp-unconnected") assertTrue("A refused fast: $blocked", msOf(blocked) < 1_000)
        }
        assertTrue(probe(B, "--es op https --es url https://example.com/").contains("status=200"))
        assertTrue(probe(A, "--es op https --es url https://example.org/").contains("err="))

        // The flow log names the right app and decision. Attribution is per flow, so every row must match.
        eventually { verdicts(uidB).contains(FlowVerdict.ALLOWED) && verdicts(uidA).contains(FlowVerdict.BLOCKED_BY_RULE) }
        val rowsA = runBlocking { firewall.recentFor(uidA).first().filter { it.time >= startedAt } }
        assertTrue(
            "A since ${startedAt}: " + rowsA.joinToString { "${it.time} ${it.protocol} ${it.remoteAddress}:${it.remotePort} ${it.verdict}" },
            rowsA.all { it.verdict == FlowVerdict.BLOCKED_BY_RULE },
        )
        verdicts(uidB).let { assertTrue("B: $it", it.none { v -> v.blocked }) }
    }

    @Test fun keepsDnsFilteringAndRefusesDnsToBlockedApps() {
        val refused = probe(A, "--es op resolve --es host www.wikipedia.org")
        assertTrue(refused, "err=UnknownHostException" in refused)
        // REFUSED is not cached, so the same name still resolves for B, and M1's filter still answers ads.
        assertFalse(probe(B, "--es op resolve --es host www.wikipedia.org").contains("addrs=0.0.0.0"))
        assertTrue(probe(B, "--es op resolve --es host ad.doubleclick.net").contains("addrs=0.0.0.0"))
    }

    @Test fun offersOnlyAddressFamiliesTheNetworkCanReach() {
        val addrs = probe(B, "--es op resolve --es host www.google.com")
        assertTrue(addrs, " ok" in addrs)
        Log.i(TAG, "google=$addrs")
        // With IPv6 underneath (the emulator), AAAA answers pass; without it, only IPv4 addresses reach the app.
        if (h6 == "none") assertFalse(addrs, ':' in addrs.substringAfter("addrs=").substringBefore(' '))
    }

    @Test fun answersTrafficItCannotCarry() {
        val ping = shell("ping -c 1 -W 2 1.1.1.1")
        assertTrue(ping, "filtered" in ping.lowercase() || "unreachable" in ping.lowercase())
    }

    @Test fun privateDnsHostnameNeverBypassesTheFilter() {
        shell("settings put global private_dns_mode hostname")
        shell("settings put global private_dns_specifier dns.google")
        try {
            SystemClock.sleep(3_000)
            // The resolver may only talk to AdZero's DNS, so DoT/DoH to dns.google is refused and lookups fail.
            // What must never happen is a real address for a filtered name.
            val ad = probe(B, "--es op resolve --es host ad.doubleclick.net")
            assertTrue(ad, "err=" in ad || "addrs=0.0.0.0" in ad)
        } finally {
            shell("settings put global private_dns_mode opportunistic")
        }
        eventually { probe(B, "--es op resolve --es host www.debian.org").contains(" ok") }
    }

    @Suppress("DEPRECATION") // allNetworks: a one-off check
    @Test fun keepsThePolicyAcrossNetworkSwitches() {
        // Turning Wi-Fi off only switches networks when there is mobile data to fall back on.
        val cm = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(ConnectivityManager::class.java)
        assumeTrue(
            "no mobile data to switch to",
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true },
        )
        for (command in listOf("disable", "enable")) {
            shell("svc wifi $command")
            SystemClock.sleep(3_000)
            eventually { probe(B, "--es op tcp --es host 1.1.1.1 --ei port 443").contains(" ok") }
            assertTrue(probe(B, "--es op https --es url https://example.com/").contains("status=200"))
            assertTrue(probe(A, "--es op tcp --es host 1.1.1.1 --ei port 443").contains("err="))
            Log.i(TAG, "after wifi $command: ${app.protectionStatus.value.firewall}")
        }
    }

    @Test fun blocksOpenConnectionsWhenTheScreenTurnsOff() {
        firewall.setRule(uidB, Mask.SCREEN_OFF)
        awaitGroups { groups -> groups.first { it.uid == uidB }.mask == Mask.SCREEN_OFF }
        val result = arrayOfNulls<String>(1)
        // A slow download keeps one connection open across the screen change.
        val download = Thread { result[0] = probe(B, "--es op download --ei limit 2000000000 --es url http://$h4:8099/64m.bin") }
        download.start()
        eventually { (app.protectionStatus.value.firewall?.openFlows ?: 0) > 0 }
        shell("input keyevent KEYCODE_SLEEP")
        try {
            download.join(15_000)
            assertFalse("the open connection was cut", download.isAlive)
            assertTrue("${result[0]}", "err=" in result[0].orEmpty() || "bytes=67108864" !in result[0].orEmpty())
            assertTrue(probe(B, "--es op tcp --es host 1.1.1.1 --ei port 443").contains("err="))
        } finally {
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
        }
        eventually { probe(B, "--es op tcp --es host 1.1.1.1 --ei port 443").contains(" ok") }
    }

    @Test fun keepsTheRuleWhenTheAppIsReinstalled() {
        val apk = "/data/local/tmp/adzero-probe-a.apk"
        shell("cp ${shell("pm path $A").trim().removePrefix("package:")} $apk")
        assertTrue(shell("pm uninstall $A").contains("Success"))
        assertTrue(shell("pm install $apk").contains("Success"))
        shell("cmd deviceidle whitelist +$A")
        uidA = uidOf(probe(A, "--es op none"))
        // Rules follow the package name, so the new UID is blocked as soon as the catalogue reloads.
        eventually { probe(A, "--es op tcp --es host 1.1.1.1 --ei port 443").contains("err=") }
        assertTrue(probe(B, "--es op tcp --es host 1.1.1.1 --ei port 443").contains(" ok"))
    }

    @Test fun turningTheFirewallOffBringsBackM1() {
        firewall.setFirewallEnabled(false)
        // Waits for the new DNS-only tunnel (MTU 1500) as Android sees it, not only for AdZero's status, which is ON
        // as soon as establish() returns. Polling for STARTING missed it once restarts got fast: with the compiled
        // sets reused, STARTING lasts about 20 ms (spike S-F; the M3 "hang" was this race).
        eventually {
            app.protectionStatus.value.state == ProtectionState.ON && app.protectionStatus.value.firewall == null &&
                shell("dumpsys connectivity").lines().any { "InterfaceName: tun0" in it && "MTU: 1500" in it }
        }
        // Only DNS goes through the tunnel now: A is online, and ads are still filtered for everyone.
        eventually { probe(A, "--es op tcp --es host 1.1.1.1 --ei port 443").contains(" ok") }
        val ad = probe(A, "--es op resolve --es host ad.doubleclick.net")
        assertTrue(ad, ad.contains("addrs=0.0.0.0"))
        firewall.setFirewallEnabled(true)
        eventually { app.protectionStatus.value.firewall != null }
        eventually { probe(A, "--es op tcp --es host 1.1.1.1 --ei port 443").contains("err=") }
    }

    @Test fun stopsCleanlyWhenRevoked() {
        shell("appops set app.adzero.test ACTIVATE_VPN allow")
        assertTrue(shell("am broadcast -n app.adzero.test/app.adzero.rival.TakeOverReceiver").contains("result=1"))
        eventually { app.protectionStatus.value.state == ProtectionState.OFF_REVOKED }
        // With the tunnel gone the firewall is gone too: A is back online. Only lockdown mode could prevent that.
        eventually { probe(A, "--es op tcp --es host 1.1.1.1 --ei port 443").contains(" ok") }
        shell("appops set app.adzero ACTIVATE_VPN allow")
        turnOn()
        assertTrue(probe(A, "--es op tcp --es host 1.1.1.1 --ei port 443").contains("err="))
    }

    // ---- helpers ----

    private fun turnOn() {
        // As the UI does: prepare() makes AdZero the VPN app again (consent is granted by appops above),
        // which matters after another VPN has taken over.
        assertTrue("VPN consent", android.net.VpnService.prepare(InstrumentationRegistry.getInstrumentation().targetContext) == null)
        app.startProtection()
        eventually { app.protectionStatus.value.state == ProtectionState.ON && app.protectionStatus.value.firewall != null }
        // No grace period: the rules hold from the tunnel's first moment, before the network type is known.
        val blocked = probe(A, "--es op tcp --es host 1.1.1.1 --ei port 443")
        assertTrue(blocked, "err=" in blocked)
        eventually { probe(B, "--es op tcp --es host 1.1.1.1 --ei port 443").contains(" ok") }
    }

    /** groups only updates while collected, so wait on the flow itself. */
    private fun awaitGroups(done: (List<app.adzero.data.AppGroup>) -> Boolean) = runBlocking {
        withTimeout(20_000) { firewall.groups.first { it != null && runCatching { done(it) }.getOrDefault(false) } }
    }

    private fun verdicts(uid: Int): List<FlowVerdict> = runBlocking {
        withTimeout(5_000) { firewall.recentFor(uid).first().filter { it.time >= startedAt }.map { it.verdict } }
    }

    private fun probe(pkg: String, args: String): String {
        val out = shell("am broadcast -f 32 -n $pkg/app.adzero.probe.Probe $args")
        return Regex("data=\"(.*)\"").find(out)?.groupValues?.get(1) ?: error("no probe result: $out")
    }

    private fun uidOf(result: String) = Regex("uid=(\\d+)").find(result)!!.groupValues[1].toInt()

    private fun msOf(result: String) = Regex(" ms=(\\d+)").find(result)!!.groupValues[1].toLong()

    private fun eventually(check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (!runCatching(check).getOrDefault(false)) {
            assertTrue("condition not met within 20 s; ${app.protectionStatus.value}", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(300)
        }
    }

    private fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }

    private companion object {
        const val TAG = "FirewallTest"
        const val A = "app.adzero.probe.a"
        const val B = "app.adzero.probe.b"
    }
}
