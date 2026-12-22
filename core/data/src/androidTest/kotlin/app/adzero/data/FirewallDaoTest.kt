package app.adzero.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.engine.FlowVerdict
import app.adzero.engine.NetworkKind
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirewallDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        AdZeroDatabase::class.java,
    ).addCallback(DefaultBlocklist).build()
    private val firewall = db.firewall()
    private val flows = db.flowEvents()

    @After fun close() = db.close()

    private fun flow(uid: Int, time: Long) = FlowEvent(
        time = time, uid = uid, packageName = null, protocol = 6, remoteAddress = "192.0.2.1", remotePort = 443,
        network = NetworkKind.WIFI, verdict = FlowVerdict.ALLOWED,
    )

    @Test fun insertAndTrimKeepsNewest5000() = runTest {
        val now = System.currentTimeMillis()
        flows.insertAndTrim(List(5_001) { flow(10_000, now) }, now - TimeUnit.DAYS.toMillis(7), 5_000)
        assertEquals(5_000, flows.count())
    }

    @Test fun insertAndTrimDropsRowsOlderThan7Days() = runTest {
        val now = System.currentTimeMillis()
        val cutoff = now - TimeUnit.DAYS.toMillis(7)
        flows.insertAndTrim(listOf(flow(10_000, cutoff - 1), flow(10_000, now)), cutoff, 5_000)
        assertEquals(listOf(now), flows.recentFor(10_000).first().map { it.time })
    }

    @Test fun deletingProfileCascadesAndProfile1Stays() = runTest {
        val id = firewall.insert(FirewallProfile(name = "Work"))
        firewall.put(listOf(rule(id, "a"), rule(1, "a")))

        firewall.delete(id)
        firewall.delete(1)

        assertEquals(listOf(1L), firewall.profiles().first().map { it.id })
        assertEquals(emptyList<AppRule>(), firewall.rules(id).first())
        assertEquals(listOf("a"), firewall.rules(1).first().map { it.packageName })
    }

    @Test fun lastActiveIsOneRowPerUidWithMaxTime() = runTest {
        flows.insert(listOf(flow(10_001, 5), flow(10_001, 9), flow(10_002, 3)))
        assertEquals(mapOf(10_001 to 9L, 10_002 to 3L), flows.lastActive().first().associate { it.uid to it.time })
    }

    @Test fun forgetRemovesPackageInEveryProfile() = runTest {
        val id = firewall.insert(FirewallProfile(name = "Work"))
        firewall.put(listOf(rule(id, "gone"), rule(1, "gone"), rule(1, "kept")))
        firewall.forget("gone")
        assertEquals(listOf("kept"), firewall.rules(1).first().map { it.packageName })
        assertEquals(emptyList<AppRule>(), firewall.rules(id).first())
    }

    private fun rule(profile: Long, pkg: String) = AppRule(profile, pkg, true, true, false, false, 0)
}
