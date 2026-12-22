package app.adzero

import android.os.SystemClock
import android.util.Log
import androidx.core.os.bundleOf
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.Device.A
import app.adzero.Device.B
import app.adzero.Device.eventually
import app.adzero.Device.probe
import app.adzero.Device.uidOf
import app.adzero.Device.vpnNetwork
import app.adzero.data.AppGroup
import app.adzero.data.FirewallProfile
import app.adzero.data.ProfileTemplate
import app.adzero.engine.Mask
import app.adzero.vpn.ProtectionState
import app.adzero.vpn.ScheduleAlarm
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * M3 profiles end to end, in firewall mode: a profile switch changes the firewall and the DNS filter without a new
 * tunnel. Uses the probe apps (testing/probe) and internet access; no host servers.
 */
@RunWith(AndroidJUnit4::class)
class ProfilesTest {
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var app: AppViewModel
    private lateinit var firewall: FirewallViewModel
    private lateinit var profiles: ProfilesViewModel
    private var uidA = 0
    private var uidB = 0
    private val run = "i3${Random.nextInt(1 shl 30).toString(36)}"
    private val name = "I3 $run"

    @Before fun start() {
        Device.grant()
        uidA = uidOf(probe(A, "--es op none"))
        uidB = uidOf(probe(B, "--es op none"))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity {
            val vm = ViewModelProvider(it)
            app = vm[AppViewModel::class.java]
            firewall = vm[FirewallViewModel::class.java]
            profiles = vm[ProfilesViewModel::class.java]
        }
        app.completeOnboarding()
        profiles.setActive(FirewallProfile.DEFAULT_ID)
        firewall.setFirewallEnabled(true)
        turnOn()
    }

    @After fun stop() {
        // Deleting the active profile switches to Default first.
        all().filter { it.name.startsWith("I3 ") }.forEach { profiles.delete(it.id) }
        eventually { all().none { it.name.startsWith("I3 ") } && all().single { it.active }.id == FirewallProfile.DEFAULT_ID }
        firewall.setFirewallEnabled(false)
        app.stopProtection()
        eventually { app.protectionStatus.value.state == ProtectionState.OFF }
        scenario.close()
    }

    @Test fun switchingBlocksAnAppAtOnceWithoutANewTunnelAndSurvivesARestart() {
        val id = create()
        // The profile's own app list, as the profile editor opens it: probe A blocked there only.
        val scoped = scopedFirewall(id)
        scoped.setRule(uidA, Mask.ALL_NETWORKS)
        awaitGroups(scoped) { it.first { g -> g.uid == uidA }.mask == Mask.ALL_NETWORKS || false.also { scoped.setRule(uidA, Mask.ALL_NETWORKS) } }
        awaitGroups(firewall) { it.first { g -> g.uid == uidA }.mask == null }
        assertTrue(online(A))

        val tunnel = vpnNetwork()
        assertTrue("a VPN network", tunnel != null)
        val states = CopyOnWriteArrayList<ProtectionState>()
        val watch = CoroutineScope(Dispatchers.Default).apply { launch { app.protectionStatus.collect { states += it.state } } }
        val started = SystemClock.elapsedRealtime()
        profiles.setActive(id)
        eventually(5_000) { !online(A) }
        Log.i(TAG, "blocked ${SystemClock.elapsedRealtime() - started} ms after the switch")
        watch.cancel()
        assertTrue(online(B))
        assertEquals("same tunnel", tunnel, vpnNetwork())
        assertTrue("never restarted: $states", states.all { it == ProtectionState.ON })
        eventually { app.protectionStatus.value.activeProfile == name }

        // A new service reads the stored profile before its first packet.
        app.stopProtection()
        eventually { app.protectionStatus.value.state == ProtectionState.OFF }
        app.startProtection()
        eventually { app.protectionStatus.value.let { it.state == ProtectionState.ON && it.firewall != null } }
        assertTrue("A blocked from the first moment", !online(A))
        eventually { online(B) }
        assertEquals(name, app.protectionStatus.value.activeProfile)

        profiles.setActive(FirewallProfile.DEFAULT_ID)
        eventually(5_000) { online(A) }
    }

    @Test fun aProfileDomainRuleAppliesAfterSwitching() {
        val id = create()
        val zone = "r.$run.example.org"
        profiles.putDomainRule(id, zone, allow = false)
        runBlocking { withTimeout(10_000) { profiles.domainRules(id).first { it.any { r -> r.domain == zone } } } }
        // Fresh names each time, so no answer cached by Android hides the change (60 s cap otherwise).
        assertTrue(probe(B, "--es op resolve --es host a.$zone").contains("UnknownHostException"))

        profiles.setActive(id)
        var k = 0
        eventually(5_000) { probe(B, "--es op resolve --es host b${k++}.$zone").contains("addrs=0.0.0.0") }

        profiles.setActive(FirewallProfile.DEFAULT_ID)
        eventually(5_000) { probe(B, "--es op resolve --es host c${k++}.$zone").contains("UnknownHostException") }
    }

    /** M5 lane LA (test-plan A3): the alarm, not a screen or a tap, switches the profile; the tunnel stays. */
    @Test fun aScheduleAlarmSwitchesTheProfileWithoutANewTunnel() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = create()
        val scoped = scopedFirewall(id)
        scoped.setRule(uidA, Mask.ALL_NETWORKS)
        awaitGroups(scoped) { it.first { g -> g.uid == uidA }.mask == Mask.ALL_NETWORKS || false.also { scoped.setRule(uidA, Mask.ALL_NETWORKS) } }
        assertTrue(online(A))

        // Every day, from the minute after next (60-120 s ahead) for 10 min. Written beside Room, as no editor route exists yet.
        val start = LocalTime.now().plusMinutes(2).let { it.hour * 60 + it.minute }
        Device.query(
            "INSERT INTO profile_schedule (profileId, days, startMinute, endMinute, enabled) VALUES (?, 127, ?, ?, 1)",
            "$id", "$start", "${(start + 10) % 1440}",
        ) { }
        // A tunnel start is a trigger: it applies Default (outside the window) and arms the alarm.
        app.stopProtection()
        eventually { app.protectionStatus.value.state == ProtectionState.OFF }
        turnOn()
        eventually { ScheduleAlarm.armed(context) }
        assertEquals(FirewallProfile.DEFAULT_ID, all().single { it.active }.id)
        Device.shell("input keyevent KEYCODE_WAKEUP")

        val tunnel = vpnNetwork()
        assertTrue("a VPN network", tunnel != null)
        val states = CopyOnWriteArrayList<ProtectionState>()
        val watch = CoroutineScope(Dispatchers.Default).apply { launch { app.protectionStatus.collect { states += it.state } } }
        // Inexact: up to about 75 % of the 1-2 min delay late on the emulator (spike S-A), so allow 5 min.
        eventually(300_000) { app.protectionStatus.value.activeProfile == name }
        Log.i(TAG, "scheduled switch at ${LocalTime.now()}, boundary minute $start")
        eventually(5_000) { !online(A) }
        watch.cancel()
        assertTrue(online(B))
        assertEquals("same tunnel", tunnel, vpnNetwork())
        assertTrue("never restarted: $states", states.all { it == ProtectionState.ON })
    }

    // ---- helpers ----

    private fun all() = runBlocking { withTimeout(10_000) { profiles.all.first { it != null }!! } }

    private fun create(): Long {
        profiles.create(name, ProfileTemplate.CUSTOM)
        var id = 0L
        eventually { all().find { it.name == name }?.id?.also { id = it } != null }
        return id
    }

    /** A FirewallViewModel under `profiles/{id}/apps`, built with that route's argument. */
    private fun scopedFirewall(id: Long): FirewallViewModel {
        lateinit var model: FirewallViewModel
        scenario.onActivity {
            val extras = MutableCreationExtras(it.defaultViewModelCreationExtras).apply { set(DEFAULT_ARGS_KEY, bundleOf(FirewallViewModel.PROFILE_ARG to id)) }
            model = ViewModelProvider.create(it.viewModelStore, it.defaultViewModelProviderFactory, extras)["profile-$id", FirewallViewModel::class]
        }
        return model
    }

    private fun awaitGroups(model: FirewallViewModel, done: (List<AppGroup>) -> Boolean) = runBlocking {
        withTimeout(20_000) { model.groups.first { it != null && runCatching { done(it) }.getOrDefault(false) } }
    }

    private fun online(pkg: String) = probe(pkg, "--es op tcp --es host 1.1.1.1 --ei port 443").contains(" ok")

    private fun turnOn() {
        assertTrue("VPN consent", android.net.VpnService.prepare(InstrumentationRegistry.getInstrumentation().targetContext) == null)
        app.startProtection()
        eventually(describe = { "${app.protectionStatus.value}" }) {
            app.protectionStatus.value.let { it.state == ProtectionState.ON && it.firewall != null }
        }
        eventually { online(B) }
    }

    private companion object {
        const val TAG = "ProfilesTest"
    }
}
