package app.adzero

import android.net.ConnectivityManager
import android.system.Os
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.Device.A
import app.adzero.Device.B
import app.adzero.Device.eventually
import app.adzero.Device.probe
import app.adzero.Device.shell
import app.adzero.Device.uidOf
import app.adzero.Device.vpnNetwork
import app.adzero.engine.Mask
import app.adzero.vpn.ProtectionState
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Switching the firewall replaces the tunnel without a gap, on the real VpnService. Needs
 * `python3 testing/hostservers.py` on the machine running the emulator. The firewall setting is put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class HandoverTest {
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var app: AppViewModel
    private lateinit var firewall: FirewallViewModel
    private var firewallBefore = false
    private val host = InstrumentationRegistry.getArguments().getString("host4") ?: "10.0.2.2"

    @Before fun start() {
        Device.grant()
        shell("input keyevent KEYCODE_WAKEUP")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity {
            app = ViewModelProvider(it)[AppViewModel::class.java]
            firewall = ViewModelProvider(it)[FirewallViewModel::class.java]
        }
        eventually { app.settings.value != null }
        firewallBefore = app.settings.value!!.firewallEnabled
        firewall.setFirewallEnabled(false)
        app.startProtection()
        awaitOn(firewallOn = false)
    }

    @After fun stop() {
        firewall.setFirewallEnabled(firewallBefore)
        app.stopProtection()
        eventually { state() == ProtectionState.OFF && app.settings.value!!.firewallEnabled == firewallBefore }
        scenario.close()
    }

    @Test fun switchingTheFirewallNeverLeavesThePhoneWithoutTheVpn() {
        switch(true) // whatever is created once is created now
        switch(false)
        assertOneTunnel()

        val states = CopyOnWriteArrayList<ProtectionState>()
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { app.protectionStatus.map { it.state }.distinctUntilChanged().collect(states::add) }
        var polls = 0
        var gaps = 0
        var watching = true
        val watcher = thread { while (watching) { polls++; if (vpnNetwork() == null) gaps++ } }
        repeat(5) {
            switch(true)
            assertOneTunnel()
            switch(false)
            assertOneTunnel()
        }
        watching = false
        watcher.join()
        scope.cancel()
        assertTrue("only $polls looks", polls > 200)
        assertEquals("looks without a VPN, of $polls", 0, gaps)
        assertEquals(listOf(ProtectionState.ON), states.toList())
        assertEquals(1, shell("ip -o link").lines().count { Regex("^\\d+: tun\\d+").containsMatchIn(it) })
        assertFilters()
    }

    @Test fun rapidRequestsEndInTheNewestMode() {
        repeat(15) { firewall.setFirewallEnabled(it % 2 == 0) } // ends on
        awaitOn(firewallOn = true)
        eventually { openTunnels() == 1 }
        assertFilters()
        repeat(15) { firewall.setFirewallEnabled(it % 2 == 1) } // ends off
        awaitOn(firewallOn = false)
        eventually { openTunnels() == 1 }
        assertFilters()
    }

    @Test fun turningOffDuringAHandoverStaysOff() {
        repeat(5) { round ->
            firewall.setFirewallEnabled(round % 2 == 0)
            Thread.sleep(round * 15L)
            app.stopProtection()
            eventually { state() == ProtectionState.OFF && app.settings.value!!.protectionWanted == false }
            Thread.sleep(1_000)
            assertEquals(ProtectionState.OFF, state())
            assertNull(vpnNetwork())
            assertEquals(0, openTunnels())
            app.startProtection()
            awaitOn(firewallOn = round % 2 == 0)
        }
    }

    /**
     * A connection that was open before the firewall came on must not carry on past it. It is reset when the app next
     * sends something; one that only receives, as here, gets no more data and ends with the app's own timeout.
     */
    @Test fun aBlockedAppsOpenConnectionDoesNotCarryOnWhenTheFirewallComesOn() {
        val uid = uidOf(probe(A, "--es op none"))
        runBlocking {
            withTimeout(20_000) {
                firewall.groups.first { groups ->
                    groups?.firstOrNull { it.uid == uid }?.mask == Mask.ALL_NETWORKS || false.also { firewall.setRule(uid, Mask.ALL_NETWORKS) }
                }
            }
        }
        try {
            val result = drip { switch(true) }
            assertTrue(result, " err=" in result)
        } finally {
            firewall.clearRule(uid)
        }
    }

    @Test fun anOpenConnectionIsResetAtItsNextSendWhenTheFirewallComesOn() {
        val result = during("--es op chat --es host $host --ei port 8099") { switch(true) }
        assertCut(result)
    }

    /** ... and one that went through the firewall must fail fast when it goes off, not hang. */
    @Test fun anOpenConnectionEndsPromptlyWhenTheFirewallGoesOff() {
        switch(true)
        val result = drip { switch(false) }
        assertCut(result)
    }

    /** Neither finished nor left hanging: the server trickles for 10 s, and a stalled read gives up after 10 more. */
    private fun assertCut(result: String) {
        assertTrue(result, " err=" in result)
        assertTrue(result, Regex(" ms=(\\d+)").find(result)!!.groupValues[1].toInt() < 8_000)
    }

    /** Runs [change] two seconds into a connection that would only receive, for ten seconds. */
    private fun drip(change: () -> Unit): String {
        // Exactly the trickle server's size and pace; anything else on that port would make the test meaningless.
        val alone = probe(B, "--es op download --ei limit 3000 --es url http://$host:8096/")
        assertTrue("no trickle server: $alone", Regex(" bytes=[34567]000 ok").containsMatchIn(alone))
        return during("--es op download --es url http://$host:8096/", change)
    }

    private fun during(op: String, change: () -> Unit): String {
        var result = ""
        val connection = thread { result = probe(A, op) }
        Thread.sleep(2_000)
        change()
        connection.join(30_000)
        android.util.Log.i("AdZeroHandoverTest", result)
        return result
    }

    @Test fun aHandoverKeepsFollowingWhetherTheNetworkIsMetered() {
        val cm = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(ConnectivityManager::class.java)
        app.stopProtection()
        eventually { state() == ProtectionState.OFF && vpnNetwork() == null }
        Thread.sleep(2_000) // Android says metered while it has no active network, as right after a VPN
        val without = cm.isActiveNetworkMetered
        firewall.setFirewallEnabled(true)
        app.startProtection()
        awaitOn(firewallOn = true)
        Thread.sleep(2_000)
        assertEquals(without, cm.isActiveNetworkMetered)
        switch(false)
        Thread.sleep(1_000)
        assertEquals(without, cm.isActiveNetworkMetered)
    }

    private fun state() = app.protectionStatus.value.state

    private fun switch(on: Boolean) {
        firewall.setFirewallEnabled(on)
        awaitOn(on)
    }

    private fun awaitOn(firewallOn: Boolean) = eventually(describe = { app.protectionStatus.value.toString() }) {
        app.settings.value!!.firewallEnabled == firewallOn &&
            app.protectionStatus.value.let { it.state == ProtectionState.ON && (it.firewall != null) == firewallOn }
    }

    private fun assertFilters() = eventually { InetAddress.getAllByName("ad.doubleclick.net").all(InetAddress::isAnyLocalAddress) }

    /** The status changes a moment before the old descriptor is closed. */
    private fun assertOneTunnel() = eventually(describe = { "${openTunnels()} tunnels" }) { openTunnels() == 1 }

    /** Tunnel descriptors open in this process, which is also the service's. */
    private fun openTunnels(): Int = File("/proc/self/fd").listFiles().orEmpty().count {
        runCatching { Os.readlink(it.path) }.getOrNull() in setOf("/dev/tun", "/dev/net/tun")
    }
}
