package app.adzero

import android.app.NotificationManager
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
import app.adzero.Device.vpnNetwork
import app.adzero.data.Settings
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ProtectionStatus
import app.adzero.vpn.TunnelFaults
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The kill switch against tunnels broken on purpose (debug builds only), seen from two other apps. Needs
 * `python3 testing/hostservers.py` on the machine running the emulator. The settings are put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class KillSwitchTest {
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var app: AppViewModel
    private lateinit var firewall: FirewallViewModel
    private lateinit var before: Settings
    private val host = InstrumentationRegistry.getArguments().getString("host4") ?: "10.0.2.2"
    private val host6 = InstrumentationRegistry.getArguments().getString("host6") ?: "fec0::2"

    @Before fun start() {
        Device.grant()
        shell("input keyevent KEYCODE_WAKEUP")
        fix()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity {
            app = ViewModelProvider(it)[AppViewModel::class.java]
            firewall = ViewModelProvider(it)[FirewallViewModel::class.java]
        }
        eventually { app.settings.value != null }
        before = app.settings.value!!
    }

    @After fun stop() {
        fix()
        shell("input keyevent KEYCODE_WAKEUP")
        app.stopProtection()
        eventually { state() == ProtectionState.OFF }
        app.setKillSwitch(before.killSwitchEnabled)
        firewall.setFirewallEnabled(before.firewallEnabled)
        eventually { app.settings.value!!.let { it.killSwitchEnabled == before.killSwitchEnabled && it.firewallEnabled == before.firewallEnabled } }
        scenario.close()
    }

    @Test fun aBrokenDnsOnlyTunnelBlocksEverythingUntilItIsBack() = blocksUntilBack(firewallOn = false)

    @Test fun aBrokenFirewallTunnelBlocksEverythingUntilItIsBack() = blocksUntilBack(firewallOn = true)

    private fun blocksUntilBack(firewallOn: Boolean) {
        turnOn(killSwitch = true, firewallOn)
        assertOnline()
        var watching = true
        var polls = 0
        var gaps = 0
        val watcher = thread { while (watching) { polls++; if (vpnNetwork() == null) gaps++ } }
        val seen = states {
            breakTunnels()
            awaitState(ProtectionState.BLOCKED)
            assertTrue(status().blocking)
            assertNull("the firewall is not running", status().firewall)
            assertOffline()
            fix()
            awaitWake()
            assertOnline()
        }
        watching = false
        watcher.join()
        assertEquals("looks without a VPN, of $polls", 0, gaps)
        assertTrue("$seen", seen.none { it.state == ProtectionState.RECOVERING })
        assertTrue("$seen", !status().blocking)
        assertTrue(probe(A, "--es op resolve --es host ad.doubleclick.net").contains("addrs=0.0.0.0"))
        assertEquals(1, openTunnels())
    }

    /** What an app had open before must stop as well, not only what it opens later. */
    @Test fun connectionsFromBeforeTheFailureStop() {
        turnOn(killSwitch = true, firewallOn = false)
        var udp = ""
        var tcp = ""
        val flows = listOf(
            thread { udp = probe(A, "--es op flow --es host $host --ei port 8098") },
            thread { tcp = probe(B, "--es op download --es url http://$host:8096/") },
        )
        Thread.sleep(3_000)
        breakTunnels()
        awaitState(ProtectionState.BLOCKED)
        flows.forEach { it.join(40_000) }
        android.util.Log.i("AdZeroKillSwitchTest", "$udp | $tcp")
        val number = { name: String -> Regex(" $name=(-?\\d+)").find(udp)!!.groupValues[1].toInt() }
        assertTrue(udp, number("sent") > 60 && number("echoes") in 5..45 && number("last") < 50)
        assertTrue(tcp, " err=" in tcp)
    }

    /** Also shows that turning the screen on cuts a long wait short: by the clock alone this takes over a minute. */
    @Test fun neverGivesUpWhileBlocking() {
        turnOn(killSwitch = true, firewallOn = false)
        breakTunnels()
        awaitState(ProtectionState.BLOCKED)
        eventually(50_000, { "tries: ${TunnelFaults.failedTries}" }) {
            blink()
            TunnelFaults.failedTries.get() >= 8
        }
        assertEquals(ProtectionState.BLOCKED, state())
        assertTrue(app.settings.value!!.protectionWanted)
        fix()
        awaitWake()
    }

    /** Quiet at first; one alert after ten seconds, gone when protection is back. "Try now" does not wait its turn. */
    @Test fun alertsOnceAfterTenSecondsAndTriesNow() {
        turnOn(killSwitch = true, firewallOn = false)
        breakTunnels()
        awaitState(ProtectionState.BLOCKED)
        eventually { actions(1) == listOf("Try now", "Turn off") }
        Thread.sleep(5_000)
        assertNull("too early", actions(4))
        eventually { actions(4) == listOf("Try now", "Turn off") }
        eventually(20_000) { TunnelFaults.failedTries.get() >= 4 } // 1 + 2 + 4 + 8 s: the next wait is 16 s
        fix()
        Thread.sleep(1_000)
        app.retryProtection()
        eventually(3_000, { "${status()}" }) { state() == ProtectionState.ON }
        eventually { actions(4) == null && actions(1) == listOf("Turn off") }
        eventually { status().lockdown == false }
        app.stopProtection()
        eventually { state() == ProtectionState.OFF && status().lockdown == null }
    }

    private fun actions(id: Int): List<String>? =
        InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(NotificationManager::class.java)
            .activeNotifications.firstOrNull { it.id == id }?.notification?.actions?.map { "${it.title}" }

    @Test fun withTheSwitchOffAFailureBlocksNothing() {
        turnOn(killSwitch = false, firewallOn = false)
        breakTunnels()
        awaitState(ProtectionState.RECOVERING)
        eventually { vpnNetwork() == null }
        assertTrue(!status().blocking)
        assertTrue(probe(A, TCP).contains(" ok"))
        fix()
        awaitState(ProtectionState.ON)
    }

    @Test fun turningProtectionOffWhileBlockedGivesTheInternetBack() {
        turnOn(killSwitch = true, firewallOn = true)
        breakTunnels()
        awaitState(ProtectionState.BLOCKED)
        app.stopProtection()
        awaitState(ProtectionState.OFF)
        assertNull(vpnNetwork())
        assertEquals(0, openTunnels())
        assertTrue(!status().blocking)
        assertTrue(probe(A, TCP).contains(" ok"))
        Thread.sleep(3_000)
        assertEquals(ProtectionState.OFF, state())
    }

    @Test fun theSwitchCanBeChangedWhileTheTunnelIsBroken() {
        turnOn(killSwitch = true, firewallOn = false)
        breakTunnels()
        awaitState(ProtectionState.BLOCKED)
        Thread.sleep(4_000) // into one of the longer waits
        app.setKillSwitch(false)
        eventually(3_000) { state() == ProtectionState.RECOVERING && vpnNetwork() == null }
        app.setKillSwitch(true)
        eventually(3_000) { state() == ProtectionState.BLOCKED && vpnNetwork() != null }
        fix()
        awaitState(ProtectionState.ON)
    }

    @Test fun doesNotClaimToBlockWhenItCannot() {
        turnOn(killSwitch = true, firewallOn = false)
        TunnelFaults.blockingBroken = true
        val seen = states {
            breakTunnels()
            awaitState(ProtectionState.RECOVERING)
            assertTrue(!status().blocking)
            TunnelFaults.blockingBroken = false
            awaitState(ProtectionState.BLOCKED)
            fix()
            awaitState(ProtectionState.ON)
        }
        assertTrue("$seen", seen.none { (it.state == ProtectionState.BLOCKED) && !it.blocking })
    }

    @Test fun blocksFromTheStartUntilTheFirstTunnelIsUp() {
        app.stopProtection()
        eventually { state() == ProtectionState.OFF }
        val seen = states { turnOn(killSwitch = true, firewallOn = false) }
        assertTrue("$seen", seen.any { it.state == ProtectionState.STARTING && it.blocking })

        app.stopProtection()
        awaitState(ProtectionState.OFF)
        breakTunnels()
        app.startProtection()
        awaitState(ProtectionState.BLOCKED)
        assertOffline()
    }

    @Test fun repeatedFailuresLeakNothing() {
        turnOn(killSwitch = true, firewallOn = true)
        repeat(8) {
            breakTunnels()
            awaitState(ProtectionState.BLOCKED)
            assertEquals(1, openTunnels())
            fix()
            awaitWake()
            eventually { openTunnels() == 1 }
        }
        assertEquals(1, shell("ip -o link").lines().count { Regex("^\\d+: tun\\d+").containsMatchIn(it) })
        assertOnline()
    }

    /** The waits may have grown long by now; turning the screen on cuts them short. */
    private fun awaitWake() = eventually(describe = { "${status()}" }) {
        if (state() != ProtectionState.ON) blink()
        state() == ProtectionState.ON
    }

    private fun blink() {
        shell("input keyevent KEYCODE_SLEEP")
        Thread.sleep(500)
        shell("input keyevent KEYCODE_WAKEUP")
        Thread.sleep(500)
    }

    private fun breakTunnels() {
        TunnelFaults.failedTries.set(0)
        TunnelFaults.broken.value = true
    }

    private fun fix() {
        TunnelFaults.broken.value = false
        TunnelFaults.blockingBroken = false
    }

    private fun turnOn(killSwitch: Boolean, firewallOn: Boolean) {
        app.setKillSwitch(killSwitch)
        firewall.setFirewallEnabled(firewallOn)
        eventually { app.settings.value!!.let { it.killSwitchEnabled == killSwitch && it.firewallEnabled == firewallOn } }
        app.startProtection()
        eventually(describe = { "${status()}" }) { status().let { it.state == ProtectionState.ON && (it.firewall != null) == firewallOn } }
    }

    private fun assertOnline() = eventually {
        probe(A, TCP).contains(" ok") && probe(A, "$UDP --es host $host").contains(" ok")
    }

    private fun assertOffline() {
        for (args in listOf(TCP, "$UDP --es host $host", "$UDP --es host $host6", "--es op tcp --es host $host6 --ei port 8099", "--es op resolve --es host example.com")) {
            val result = probe(A, args)
            assertTrue("$args: $result", " err=" in result)
        }
        assertNotNull(vpnNetwork())
    }

    /** Every status seen while [block] runs. */
    private fun states(block: () -> Unit): List<ProtectionStatus> {
        val seen = CopyOnWriteArrayList<ProtectionStatus>()
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { app.protectionStatus.collect(seen::add) }
        try { block() } finally { scope.cancel() }
        return seen
    }

    private fun awaitState(wanted: ProtectionState) = eventually(describe = { "${status()}" }) { state() == wanted }

    private fun status() = app.protectionStatus.value

    private fun state() = status().state

    private fun openTunnels(): Int = File("/proc/self/fd").listFiles().orEmpty().count {
        runCatching { Os.readlink(it.path) }.getOrNull() in setOf("/dev/tun", "/dev/net/tun")
    }

    private companion object {
        const val TCP = "--es op tcp --es host 1.1.1.1 --ei port 443"
        const val UDP = "--es op udp --ei port 8098"
    }
}
