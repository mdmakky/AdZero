package app.adzero

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.Device.eventually
import app.adzero.Device.shell
import app.adzero.Device.vpnNetwork
import app.adzero.data.Settings
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.TunnelFaults
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Banking Mode against the real VPN, with two of Android's own apps standing in for banking apps. Emulator only: it
 * needs Usage access granted to AdZero. The user's Banking Mode settings are put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class BankingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var app: AppViewModel
    private lateinit var banking: BankingViewModel
    private lateinit var firewall: FirewallViewModel
    private lateinit var before: Settings

    @Before fun start() {
        assumeTrue("Usage access is not granted", "allow" in shell("appops get app.adzero GET_USAGE_STATS"))
        Device.grant()
        shell("input keyevent KEYCODE_WAKEUP")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity {
            val vm = ViewModelProvider(it)
            app = vm[AppViewModel::class.java]
            banking = vm[BankingViewModel::class.java]
            firewall = vm[FirewallViewModel::class.java]
        }
        eventually { app.settings.value != null }
        before = app.settings.value!!
        before.bankingPackages.forEach { banking.select(it, false) }
        banking.select(A, true)
        banking.select(B, true)
        banking.setGrace(5)
        banking.setEnabled(true)
        eventually { app.settings.value!!.let { it.bankingEnabled && it.bankingPackages == setOf(A, B) && it.bankingGraceSeconds == 5 } }
    }

    @After fun stop() {
        if (!::before.isInitialized) return
        shell("appops set app.adzero GET_USAGE_STATS allow")
        TunnelFaults.broken.value = false
        app.setKillSwitch(before.killSwitchEnabled)
        app.stopProtection()
        eventually { state() in setOf(ProtectionState.OFF, ProtectionState.OFF_REVOKED) }
        banking.setEnabled(before.bankingEnabled)
        listOf(A, B).forEach { banking.select(it, it in before.bankingPackages) }
        before.bankingPackages.forEach { banking.select(it, true) }
        banking.setGrace(before.bankingGraceSeconds)
        firewall.setFirewallEnabled(before.firewallEnabled)
        eventually { app.settings.value!!.let { it.bankingPackages == before.bankingPackages && it.firewallEnabled == before.firewallEnabled } }
        shell("am start -W -n app.adzero/.MainActivity") // closing needs the activity in front
        scenario.close()
    }

    @Test fun takesTheVpnDownAndBringsItBackWithDnsOnly() = pausesAndComesBack(firewallOn = false)

    @Test fun takesTheVpnDownAndBringsItBackWithTheFirewall() = pausesAndComesBack(firewallOn = true)

    private fun pausesAndComesBack(firewallOn: Boolean) {
        turnOn(firewallOn)
        val states = CopyOnWriteArrayList<ProtectionState>()
        val scope = CoroutineScope(Dispatchers.Default)
        open(A)
        eventually(describe = ::describe) { state() == ProtectionState.PAUSED }
        eventually(5_000) { vpnNetwork() == null }
        assertEquals("Protection paused", notificationTitle())
        val first = app.protectionStatus.value.pausedFor

        // To the other banking app: the VPN stays down throughout.
        scope.launch { app.protectionStatus.map { it.state }.distinctUntilChanged().collect(states::add) }
        open(B)
        eventually(describe = ::describe) { app.protectionStatus.value.pausedFor != first }
        SystemClock.sleep(6_000) // longer than the grace period
        assertEquals(listOf(ProtectionState.PAUSED), states.toList())
        assertNull(vpnNetwork())
        scope.cancel()

        shell("input keyevent KEYCODE_HOME")
        SystemClock.sleep(2_000)
        assertEquals("still within the grace period", ProtectionState.PAUSED, state())
        eventually(describe = ::describe) { state() == ProtectionState.ON && vpnNetwork() != null }
        eventually { (app.protectionStatus.value.firewall != null) == firewallOn }
        eventually { InetAddress.getAllByName("ad.doubleclick.net").all(InetAddress::isAnyLocalAddress) }
        assertNull(app.protectionStatus.value.pausedFor)
        eventually { notificationTitle()!!.startsWith("Protection is on") }
    }

    @Test fun resumeNowThenAManualOffIsFinal() {
        turnOn(firewallOn = false)
        open(A)
        eventually(describe = ::describe) { state() == ProtectionState.PAUSED }

        context.startService(Intent("app.adzero.vpn.RESUME").setComponent(ComponentName(context, "app.adzero.vpn.AdZeroVpnService")))
        eventually(describe = ::describe) { state() == ProtectionState.ON }
        SystemClock.sleep(3_000)
        assertEquals("the open app stays ignored", ProtectionState.ON, state())

        shell("input keyevent KEYCODE_HOME")
        SystemClock.sleep(2_000)
        open(A)
        eventually(describe = ::describe) { state() == ProtectionState.PAUSED }

        app.stopProtection()
        eventually { state() == ProtectionState.OFF && app.settings.value?.protectionWanted == false }
        shell("input keyevent KEYCODE_HOME")
        SystemClock.sleep(7_000)
        assertEquals("leaving the app must not turn it back on", ProtectionState.OFF, state())
        assertNull(vpnNetwork())
    }

    /** The firewall is switched on and off while the pause arrives, so the pause meets a handover at some point of it. */
    @Test fun aPauseDuringAHandoverStaysPausedAndResumesInTheNewestMode() {
        turnOn(firewallOn = false)
        open(A)
        var on = false
        eventually(describe = ::describe) {
            repeat(5) { on = !on; firewall.setFirewallEnabled(on); SystemClock.sleep(20) }
            state() == ProtectionState.PAUSED
        }
        firewall.setFirewallEnabled(true)
        SystemClock.sleep(3_000)
        assertEquals(ProtectionState.PAUSED, state())
        assertNull(vpnNetwork())

        shell("input keyevent KEYCODE_HOME")
        eventually(describe = ::describe) { state() == ProtectionState.ON && app.protectionStatus.value.firewall != null }
        eventually { InetAddress.getAllByName("ad.doubleclick.net").all(InetAddress::isAnyLocalAddress) }
    }

    /** The kill switch gives way to a banking app the user picked, and blocks again after it. */
    @Test fun aBankingAppPausesTheKillSwitchToo() {
        app.setKillSwitch(true)
        turnOn(firewallOn = false)
        TunnelFaults.broken.value = true
        eventually(describe = ::describe) { state() == ProtectionState.BLOCKED }
        open(A)
        eventually(describe = ::describe) { state() == ProtectionState.PAUSED && vpnNetwork() == null }
        assertEquals(false, app.protectionStatus.value.blocking)
        shell("input keyevent KEYCODE_HOME")
        eventually(describe = ::describe) { state() == ProtectionState.BLOCKED && vpnNetwork() != null }
        TunnelFaults.broken.value = false
        eventually(describe = ::describe) { state() == ProtectionState.ON }
        eventually { notificationTitle()!!.startsWith("Protection is on") }
    }

    @Test fun losingUsageAccessOrTurningTheModeOffResumesAtOnce() {
        turnOn(firewallOn = false)
        open(A)
        eventually(describe = ::describe) { state() == ProtectionState.PAUSED }
        shell("appops set app.adzero GET_USAGE_STATS ignore")
        eventually(5_000, ::describe) { state() == ProtectionState.ON }
        shell("appops set app.adzero GET_USAGE_STATS allow")
        eventually(describe = ::describe) { state() == ProtectionState.PAUSED }
        banking.setEnabled(false)
        eventually(4_000, ::describe) { state() == ProtectionState.ON }
    }

    @Test fun aStartWithTheAppAlreadyOpenBuildsNoTunnelFirst() {
        app.stopProtection()
        eventually { state() == ProtectionState.OFF }
        open(A)
        SystemClock.sleep(1_500)
        val states = CopyOnWriteArrayList<ProtectionState>()
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { app.protectionStatus.map { it.state }.distinctUntilChanged().collect(states::add) }
        shell("am start-foreground-service --user 0 -n app.adzero/app.adzero.vpn.AdZeroVpnService")
        if (state() == ProtectionState.OFF) app.startProtection()
        eventually(describe = ::describe) { state() == ProtectionState.PAUSED }
        scope.cancel()
        assertTrue("$states", ProtectionState.ON !in states)
        assertNull(vpnNetwork())
    }

    private fun turnOn(firewallOn: Boolean) {
        firewall.setFirewallEnabled(firewallOn)
        eventually { app.settings.value?.firewallEnabled == firewallOn }
        app.startProtection()
        eventually(describe = ::describe) { app.protectionStatus.value.let { it.state == ProtectionState.ON && (it.firewall != null) == firewallOn } }
        eventually { notificationTitle()!!.startsWith("Protection is on") }
    }

    private fun open(pkg: String) {
        val out = shell("am start -W -a ${if (pkg == A) "android.settings.SETTINGS" else "android.intent.action.SHOW_ALARMS"}")
        assertTrue(out, "Status: ok" in out)
    }

    private fun state() = app.protectionStatus.value.state

    private fun describe() = "${app.protectionStatus.value}"

    private fun notificationTitle() = context.getSystemService(NotificationManager::class.java).activeNotifications
        .firstOrNull { it.id == 1 }?.notification?.extras?.getString(Notification.EXTRA_TITLE)

    private companion object {
        const val A = "com.android.settings"
        const val B = "com.google.android.deskclock"
    }
}
