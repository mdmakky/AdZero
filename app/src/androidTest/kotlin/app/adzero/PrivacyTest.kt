package app.adzero

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.Device.A
import app.adzero.Device.B
import app.adzero.Device.eventUids
import app.adzero.Device.eventually
import app.adzero.Device.probe
import app.adzero.Device.query
import app.adzero.Device.statUids
import app.adzero.Device.uidOf
import app.adzero.data.DomainStat
import app.adzero.engine.Category
import app.adzero.vpn.ProtectionState
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * M3 privacy statistics end to end: the real service, engine and database, with lookups made by the two probe
 * apps (testing/probe), which have their own UIDs. Needs internet access; no host servers.
 */
@RunWith(AndroidJUnit4::class)
class PrivacyTest {
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var app: AppViewModel
    private lateinit var firewall: FirewallViewModel
    private lateinit var filters: FiltersViewModel
    private lateinit var privacy: PrivacyViewModel
    private var uidA = 0
    private var uidB = 0
    /** Every name in a test carries it, so rows from earlier runs never count. */
    private val run = "i3${Random.nextInt(1 shl 30).toString(36)}"
    private var list: File? = null

    @Before fun start() {
        Device.grant()
        uidA = uidOf(probe(A, "--es op none"))
        uidB = uidOf(probe(B, "--es op none"))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity {
            val vm = ViewModelProvider(it)
            app = vm[AppViewModel::class.java]
            firewall = vm[FirewallViewModel::class.java]
            filters = vm[FiltersViewModel::class.java]
            privacy = vm[PrivacyViewModel::class.java]
        }
        app.completeOnboarding()
        app.setLogActivity(true)
        firewall.setFirewallEnabled(false)
        eventually { app.settings.value?.let { it.logActivity && !it.firewallEnabled } == true }
        turnOn()
    }

    @After fun stop() {
        app.setLogActivity(true)
        firewall.setFirewallEnabled(false)
        list?.let { file ->
            runBlocking {
                filters.blocklists.first { it.isNotEmpty() }.find { it.name == file.name }?.let { filters.removeList(it.id) }
                withTimeout(10_000) { filters.blocklists.first { all -> all.isNotEmpty() && all.none { it.name == file.name } } }
            }
            file.delete()
        }
        app.stopProtection()
        eventually { app.protectionStatus.value.state == ProtectionState.OFF }
        scenario.close()
    }

    /** A fix opens Android or AdZero settings; coming back must show the new state, not the old run. */
    @Test fun checksRunAgainAfterAFix() {
        privacy.ensureChecks()
        val first = runBlocking { withTimeout(30_000) { privacy.checklist.first { it != null } } }
        privacy.onReturn() // no fix pending: keeps the run
        assertTrue(privacy.checklist.value === first)
        privacy.recheckOnReturn()
        privacy.onReturn()
        runBlocking { withTimeout(30_000) { privacy.checklist.first { it != null && it !== first } } }
    }

    @Test fun recordsEachProbesOwnUidInDnsOnlyMode() = assertAttributed("m1")

    @Test fun recordsEachProbesOwnUidInFirewallMode() {
        firewall.setFirewallEnabled(true)
        eventually(describe = { "${app.protectionStatus.value}" }) {
            app.protectionStatus.value.let { it.state == ProtectionState.ON && it.firewall != null }
        }
        assertAttributed("fw")
    }

    @Test fun countsATrackerListMatchUnderTrackers() {
        val zone = trackerList()
        val name = "x.$zone"
        assertTrue(probe(B, "--es op resolve --es host $name").contains("addrs=0.0.0.0"))
        eventually(describe = { rows(name).toString() }) { rows(name).isNotEmpty() }
        // Blocked by AdZero itself, so the UID may be "not recorded" (spike S1), and the A and AAAA lookups can land
        // in two rows (probe B and not recorded). The category may never be missing.
        for ((category, blocked, uid) in rows(name)) {
            assertEquals("TRACKERS", category)
            assertEquals(1, blocked)
            assertTrue("uid $uid", uid == uidB || uid == DomainStat.NO_UID)
        }
    }

    @Test fun dashboardNumbersEqualTheStoredRows() {
        val zone = trackerList()
        repeat(BURST) { k ->
            assertTrue(probe(if (k % 2 == 0) A else B, "--es op resolve --es host b$k.$zone").contains("addrs=0.0.0.0"))
            probe(B, "--es op resolve --es host u$k.$run.example.com") // upstream: NXDOMAIN
        }
        val today = privacyToday()
        eventually(describe = { "db ${totals(today)}" }) { trackerCount(today) >= BURST }
        // The dashboard reads the same rows: its totals and its tracker rows must match the table to the unit, at
        // a moment with no write in between. Its parts are separate queries, so it may need a moment to settle.
        eventually(describe = { "dashboard ${privacy.data.value} db ${totals(today)}" }) {
            val before = totals(today)
            val data = runBlocking { withTimeout(5_000) { privacy.data.first { it != null }!! } }
            val shown = data.totals.groupBy { it.category?.name to it.blocked }.mapValues { (_, v) -> v.sumOf { it.count } }
            val trackersMatch = data.trackers.any { it.domain.endsWith(zone) } && data.trackers.all { row ->
                row.count == query(
                    "SELECT SUM(count) FROM domain_stat WHERE day = ? AND domain = ? AND blocked = ?",
                    today.toString(), row.domain, if (row.blocked) "1" else "0",
                ) { it.getLong(0) }.single()
            }
            shown == before && trackersMatch && totals(today) == before
        }
        Log.i(TAG, "dashboard ${privacy.data.value}")
    }

    @Test fun storesNothingWhileActivityIsOff() {
        app.setLogActivity(false)
        eventually { app.settings.value?.logActivity == false }
        val names = (0 until 5).map { "off$it.$run.example.com" }
        for (name in names) probe(B, "--es op resolve --es host $name")
        assertTrue(probe(B, "--es op resolve --es host ad.doubleclick.net").contains("addrs=0.0.0.0"))
        SystemClock.sleep(6_000) // three write batches
        for (name in names) {
            assertEquals(name, emptyList<Int>(), statUids(name))
            assertEquals(name, emptyList<Int?>(), eventUids(name))
        }
        // And the switch back on records again.
        app.setLogActivity(true)
        eventually { app.settings.value?.logActivity == true }
        val on = "on.$run.example.com"
        probe(B, "--es op resolve --es host $on")
        eventually { statUids(on).isNotEmpty() }
    }

    // ---- helpers ----

    /**
     * Probe A and probe B each look up fresh names; AdZero asks upstream for every one (NXDOMAIN). Each name's
     * rows must carry the asking probe's UID, or "not recorded" for a lookup answered from AdZero's own cache
     * (an AAAA after its A, spike S1), and never the other probe's.
     */
    private fun assertAttributed(mode: String) {
        val names = listOf(A to uidA, B to uidB).flatMap { (pkg, uid) ->
            (0 until 5).map { k -> Triple(pkg, uid, "$mode${pkg.last()}$k.$run.example.com") }
        }
        for ((pkg, _, name) in names) {
            val out = probe(pkg, "--es op resolve --es host $name")
            assertTrue(out, "UnknownHostException" in out)
        }
        for ((_, uid, name) in names) {
            eventually(describe = { "$name stat=${statUids(name)} event=${eventUids(name)}" }) {
                statUids(name).contains(uid) && eventUids(name).contains(uid)
            }
            val allowed = setOf(uid, DomainStat.NO_UID)
            assertTrue("$name ${statUids(name)}", statUids(name).all { it in allowed })
            assertTrue("$name ${eventUids(name)}", eventUids(name).all { it == null || it in allowed })
        }
    }

    /** Adds a TRACKERS list from a file holding one zone, waits until the engine blocks it, and returns the zone. */
    private fun trackerList(): String {
        val zone = "trk.$run.example.net"
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "i3-trackers-$run.txt")
        file.writeText("# I3 test list\n$zone\n")
        list = file
        filters.addFile(Uri.fromFile(file), Category.TRACKERS)
        runBlocking { withTimeout(20_000) { filters.blocklists.first { all -> all.any { it.name == file.name && it.category == Category.TRACKERS } } } }
        // Fresh names, so Android never caches an answer from before the list compiled.
        var k = 0
        eventually { probe(B, "--es op resolve --es host w${k++}.$zone").contains("addrs=0.0.0.0") }
        return zone
    }

    private fun rows(domain: String) =
        query("SELECT category, blocked, uid FROM domain_stat WHERE domain = ?", domain) { Triple(it.getString(0), it.getInt(1), it.getInt(2)) }

    private fun totals(day: Int): Map<Pair<String?, Boolean>, Long> =
        query("SELECT category, blocked, SUM(count) FROM domain_stat WHERE day = ? GROUP BY category, blocked", day.toString()) {
            (if (it.isNull(0)) null else it.getString(0)) to (it.getInt(1) == 1) to it.getLong(2)
        }.toMap()

    private fun trackerCount(day: Int): Long =
        query("SELECT COALESCE(SUM(count), 0) FROM domain_stat WHERE day = ? AND blocked = 1 AND domain LIKE ?", day.toString(), "%.trk.$run.example.net") {
            it.getLong(0)
        }.single()

    private fun privacyToday() = java.time.LocalDate.now().toEpochDay().toInt()

    private fun turnOn() {
        assertTrue("VPN consent", android.net.VpnService.prepare(InstrumentationRegistry.getInstrumentation().targetContext) == null)
        app.startProtection()
        eventually(describe = { "${app.protectionStatus.value}" }) { app.protectionStatus.value.state == ProtectionState.ON }
        eventually { probe(B, "--es op resolve --es host www.wikipedia.org").contains(" ok") }
    }

    private companion object {
        const val TAG = "PrivacyTest"
        const val BURST = 10
    }
}
