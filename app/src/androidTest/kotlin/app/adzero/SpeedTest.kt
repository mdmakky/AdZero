package app.adzero

import android.app.Notification
import android.app.NotificationManager
import android.graphics.drawable.Icon
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.Device.eventually
import app.adzero.Device.probe
import app.adzero.Device.shell
import app.adzero.data.Settings
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.Speed
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The live speed against a download of a known size. Needs `python3 testing/hostservers.py` on the host. */
@RunWith(AndroidJUnit4::class)
class SpeedTest {
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var app: AppViewModel
    private lateinit var firewall: FirewallViewModel
    private lateinit var before: Settings

    @Before fun start() {
        Device.grant()
        shell("input keyevent KEYCODE_WAKEUP")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity {
            app = ViewModelProvider(it)[AppViewModel::class.java]
            firewall = ViewModelProvider(it)[FirewallViewModel::class.java]
        }
        eventually { app.settings.value != null }
        before = app.settings.value!!
    }

    @After fun stop() {
        shell("input keyevent KEYCODE_WAKEUP")
        app.setLiveSpeed(before.liveSpeed)
        app.stopProtection()
        eventually { state() == ProtectionState.OFF }
        firewall.setFirewallEnabled(before.firewallEnabled)
        eventually { app.settings.value!!.let { it.liveSpeed == before.liveSpeed && it.firewallEnabled == before.firewallEnabled } }
        scenario.close()
    }

    @Test fun countsADownloadOnceWithoutTheFirewall() = countsOnce(firewallOn = false)

    /** Here every byte also crosses the tunnel, so counting all interfaces would show twice the speed. */
    @Test fun countsADownloadOnceThroughTheFirewall() = countsOnce(firewallOn = true)

    private fun countsOnce(firewallOn: Boolean) {
        turnOn(firewallOn)
        eventually { app.speed.value != null }
        val seen = CopyOnWriteArrayList<Speed>()
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { app.speed.collect { it?.let(seen::add) } }
        val result = probe(Device.B, "--es op download --es url http://10.0.2.2:8099/64m.bin")
        assertTrue(result, "bytes=${64 shl 20}" in result)
        Thread.sleep(5_000)
        scope.cancel()
        val counted = seen.sumOf { it.down } * 2 / (64.0 * (1 shl 20)) // one sample every two seconds
        assertTrue("counted $counted of the download; $seen", counted in 0.85..1.35)
    }

    @Test fun showsInTheNotificationOnlyWhileOnAndTheScreenIsOn() {
        turnOn(firewallOn = false)
        eventually { "/s" in text() && icon() == Icon.TYPE_BITMAP }
        shell("input keyevent KEYCODE_SLEEP")
        eventually { app.speed.value == null }
        Thread.sleep(3_000)
        assertNull(app.speed.value)
        shell("input keyevent KEYCODE_WAKEUP")
        eventually { app.speed.value != null }

        app.setLiveSpeed(false)
        eventually { app.speed.value == null && "/s" !in text() && icon() == Icon.TYPE_RESOURCE }
        app.setLiveSpeed(true)
        eventually { "/s" in text() }
        app.stopProtection()
        eventually { state() == ProtectionState.OFF && app.speed.value == null }
        Thread.sleep(3_000)
        assertNull("the notification came back", notification())
    }

    private fun turnOn(firewallOn: Boolean) {
        firewall.setFirewallEnabled(firewallOn)
        app.setLiveSpeed(true)
        eventually { app.settings.value!!.let { it.liveSpeed && it.firewallEnabled == firewallOn } }
        app.startProtection()
        eventually { app.protectionStatus.value.let { it.state == ProtectionState.ON && (it.firewall != null) == firewallOn } }
    }

    private fun state() = app.protectionStatus.value.state

    private fun notification(): Notification? =
        InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(NotificationManager::class.java)
            .activeNotifications.firstOrNull { it.id == 1 }?.notification

    private fun icon() = notification()?.smallIcon?.type

    private fun text() = notification()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
}
