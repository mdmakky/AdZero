package app.adzero

import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.Device.A
import app.adzero.Device.B
import app.adzero.Device.eventually
import app.adzero.Device.probe
import app.adzero.Device.query
import app.adzero.Device.uidOf
import app.adzero.engine.Category
import app.adzero.vpn.ProtectionState
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * M4 end to end with the simulated ad SDK (`adsdk` op in testing/probe, `docs/m4/test-plan.md` §3): a test ads list
 * blocks `adzero-lab.test`, AdZero explains the blocked load, and an allowance lets the probe's test creative load.
 * Needs `testing/hostservers.py` on the host (10.0.2.2 on the emulator; `-e host4 <LAN IP>` on a phone).
 * No real ad network is contacted and no reward exists anywhere in the test.
 */
@RunWith(AndroidJUnit4::class)
class RewardTest {
    private val host = InstrumentationRegistry.getArguments().getString("host4") ?: "10.0.2.2"
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var app: AppViewModel
    private lateinit var filters: FiltersViewModel
    private lateinit var reward: RewardViewModel
    private lateinit var firewall: FirewallViewModel
    private var uidA = 0

    @Before fun start() {
        Device.grant()
        uidA = uidOf(probe(A, "--es op none"))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity {
            val vm = ViewModelProvider(it)
            app = vm[AppViewModel::class.java]
            filters = vm[FiltersViewModel::class.java]
            reward = vm[RewardViewModel::class.java]
            firewall = vm[FirewallViewModel::class.java]
        }
        app.completeOnboarding()
        app.setLogActivity(true)
        // Each test starts from empty ad tables and no open session (Clear also resets the classifier).
        filters.clearLog()
        eventually { count("ad_session") == 0 }
        val list = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, LIST).apply { writeText("adzero-lab.test\n") }
        filters.addFile(Uri.fromFile(list), Category.ADS)
        eventually { lists().isNotEmpty() }
    }

    @After fun stop() {
        reward.revoke(A)
        reward.revoke(B)
        filters.deleteRule(REQ)
        lists().forEach { filters.removeList(it) }
        eventually { lists().isEmpty() }
        firewall.setFirewallEnabled(false)
        app.stopProtection()
        eventually { app.protectionStatus.value.state == ProtectionState.OFF }
        scenario.close()
    }

    @Test fun firewallOffBlockedLoadIsExplainedAndAnAllowanceLiftsItForEveryApp() {
        turnOn(firewall = false)
        explainsABlockedLoad()

        reward.allow(A, 5)
        // Android may still hold the 10 s block answered just before (spike S2).
        eventually(30_000) { loaded(A) }
        assertTrue("with the firewall off an allowance applies to every app (R2(b))", loaded(B))

        reward.revoke(A)
        eventually(30_000) { !loaded(A) }
    }

    @Test fun firewallOnAnAllowanceLiftsItForThatAppOnly() {
        turnOn(firewall = true)
        explainsABlockedLoad()

        reward.allow(A, 5)
        eventually(30_000) { loaded(A) }
        assertFalse("probe B has no allowance", loaded(B))

        reward.revoke(A)
        eventually(30_000) { !loaded(A) }
    }

    @Test fun aUserBlockRuleBeatsTheAllowance() {
        turnOn(firewall = true)
        reward.allow(A, 5)
        filters.setRule(REQ, allow = false)
        eventually { count("ad_allowance") == 1 }
        // The rule covers subdomains: once the new filter is in, a fresh one is blocked despite the allowance.
        var k = 0
        eventually { probe(A, "--es op resolve --es host r${k++}.$REQ").contains("addrs=0.0.0.0") }
        // Two runs, past the 10 s cache of any earlier answer.
        assertFalse(loaded(A))
        assertFalse(loaded(A))
    }

    @Test fun nothingIsStoredWithLoggingOffAndClearEmptiesTheAdTables() {
        turnOn(firewall = true)
        explainsABlockedLoad()
        reward.allow(B, 5)
        eventually { count("ad_allowance") == 1 }

        filters.clearLog()
        eventually { count("ad_session") == 0 && count("ad_session_domain") == 0 }
        assertEquals("allowances are settings, not logs", 1, count("ad_allowance"))

        app.setLogActivity(false)
        eventually { app.settings.value?.logActivity == false }
        assertFalse(loaded(A))
        Thread.sleep(3_000) // longer than the 2 s batch
        assertEquals(0, count("ad_session"))
    }

    // ---- helpers ----

    /** A blocked load of the lab SDK becomes a high-confidence "probably did not load" for probe A. */
    private fun explainsABlockedLoad() {
        // Two tries: in DNS-only mode Android sometimes does not name the app (spike S1).
        for (attempt in 1..2) {
            assertFalse("the test list blocks the lab SDK", loaded(A))
            val found = runCatching {
                eventually(10_000) {
                    query(
                        "SELECT COUNT(*) FROM ad_session WHERE uid = ? AND families LIKE '%adzero-lab%' AND finding = 'NOT_LOADED_PROBABLY' AND confidence = 'HIGH'",
                        "$uidA",
                    ) { it.getInt(0) }.single() > 0
                }
            }.isSuccess
            if (found) return
        }
        error("no high-confidence session for probe A: ${query("SELECT uid, families, blocked, allowed, finding, confidence FROM ad_session") { c -> (0..5).map(c::getString) }}")
    }

    private fun loaded(pkg: String) = probe(pkg, "--es op adsdk --es host $host").contains("loaded=true")

    private fun count(table: String) = query("SELECT COUNT(*) FROM $table") { it.getInt(0) }.single()

    private fun lists() = query("SELECT id FROM blocklist WHERE name = ?", LIST) { it.getLong(0) }

    private fun turnOn(firewall: Boolean) {
        this.firewall.setFirewallEnabled(firewall)
        assertTrue("VPN consent", android.net.VpnService.prepare(InstrumentationRegistry.getInstrumentation().targetContext) == null)
        app.startProtection()
        eventually(describe = { "${app.protectionStatus.value}" }) {
            app.protectionStatus.value.let { it.state == ProtectionState.ON && (it.firewall != null) == firewall }
        }
        eventually { probe(B, "--es op resolve --es host www.wikipedia.org").contains(" ok") }
    }

    private companion object {
        const val LIST = "adzero-lab-test.txt"
        const val REQ = "req.sdk-a.adzero-lab.test"
    }
}
