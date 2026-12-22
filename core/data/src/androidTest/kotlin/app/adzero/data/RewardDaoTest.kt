package app.adzero.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.engine.AdFinding
import app.adzero.engine.Confidence
import app.adzero.engine.Outcome
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RewardDaoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, AdZeroDatabase::class.java).addCallback(DefaultBlocklist).build()
    private val dao = db.reward()
    private val repo = RewardRepository(dao)

    @After fun close() = db.close()

    private fun session(startedAt: Long, uid: Int = 10_001, id: Long = 0, blocked: Int = 1) = AdSession(
        id, uid, "a.app", startedAt, startedAt + 1_000, "lab", blocked, 0, AdFinding.NOT_LOADED_PROBABLY, Confidence.HIGH,
    )

    private fun domain(name: String, count: Int, blocked: Boolean = true) = AdSessionDomain(0, name, blocked, count, "lab")

    @Test fun writeInsertsThenUpdatesAndDomainsKeepAbsoluteCounts() = runTest {
        val id = dao.writeAndTrim(listOf(session(100) to listOf(domain("a", 1))), 0, 5_000).single()
        dao.writeAndTrim(listOf(session(100, id = id, blocked = 4) to listOf(domain("a", 3), domain("b", 1), domain("a", 1, blocked = false))), 0, 5_000)

        assertEquals(session(100, id = id, blocked = 4), repo.session(id).first())
        assertEquals(listOf("a" to 3, "b" to 1, "a" to 1), repo.domains(id).first().map { it.domain to it.count }) // blocked first, busiest first
        assertEquals(1, repo.recent(0).first().size)
    }

    @Test fun anUpdateOfARemovedSessionInsertsANewRow() = runTest {
        val id = dao.writeAndTrim(listOf(session(100) to listOf(domain("a", 1))), 0, 5_000).single()
        dao.clearSessions()
        val again = dao.writeAndTrim(listOf(session(100, id = id) to listOf(domain("a", 2))), 0, 5_000).single()
        assertEquals(listOf(again), repo.recent(0).first().map { it.id })
        assertEquals(listOf(2), repo.domains(again).first().map { it.count })
    }

    @Test fun trimDropsOldSessionsAndTheOldestBeyondTheCapWithTheirDomains() = runTest {
        val ids = dao.writeAndTrim((1..5L).map { session(it * 100) to listOf(domain("d$it", 1)) }, 0, 5_000)
        dao.writeAndTrim(listOf(session(600) to emptyList()), before = 200, keep = 3)
        assertEquals(listOf(600L, 500L, 400L), repo.recent(0).first().map { it.startedAt })
        assertEquals(emptyList<AdSessionDomain>(), repo.domains(ids[0]).first()) // cascade
        assertEquals(emptyList<AdSessionDomain>(), repo.domains(ids[2]).first())
        assertNull(repo.session(ids[2]).first())
    }

    @Test fun readsFilterByAppAndTime() = runTest {
        dao.writeAndTrim(listOf(session(100) to emptyList(), session(200, uid = 10_002) to emptyList(), session(300) to emptyList(),
            session(400, uid = DomainStat.NO_UID) to emptyList()), 0, 5_000)
        assertEquals(listOf(300L), repo.ofApp(10_001, 200).first().map { it.startedAt })
        assertEquals(listOf(400L, 300L, 200L), repo.recent(200).first().map { it.startedAt })
        assertEquals(1, repo.recent(0).first().count { it.uid == DomainStat.NO_UID }) // "App not recorded"
    }

    @Test fun allowancesAndAppChoicesRoundTrip() = runTest {
        dao.upsertAllowance(AdAllowance("a.app", 500, 0))
        dao.upsertAllowance(AdAllowance("b.app", 200, 0))
        dao.upsertAllowance(AdAllowance("c.app", 100, 0))
        assertEquals(listOf("b.app", "a.app"), dao.allowances(100).first().map { it.packageName })
        dao.deleteExpiredAllowances(200)
        assertEquals(listOf("a.app"), dao.allowances(0).first().map { it.packageName })

        val settings = RewardAppSettings(dao)
        settings.setNotify("a.app", true)
        settings.setMonitor("a.app", false)
        assertEquals(mapOf("a.app" to RewardApp("a.app", monitor = false, notify = true)), settings.apps.first())
    }

    @Test fun clearEmptiesAdSessionsButKeepsAllowancesAndAppChoices() = runTest {
        dao.writeAndTrim(listOf(session(100) to listOf(domain("a", 1))), 0, 5_000)
        dao.upsertAllowance(AdAllowance("a.app", Long.MAX_VALUE, 0))
        dao.upsertApp(RewardApp("a.app", monitor = false))
        db.events().insert(listOf(Event(time = 1, domain = "a", type = 1, outcome = Outcome.ALLOWED)))

        val settings = SettingsRepository(PreferenceDataStoreFactory.create {
            File(context.cacheDir, "reward-clear-${System.nanoTime()}.preferences_pb")
        })
        val ads = AdActivity(dao, settings, InstalledApps({ emptyList() }, backgroundScope), RewardAppSettings(dao), { { _, _ -> emptyList() } }, { 0L })
        EventLog(db.events(), ads, settings).clear()

        assertEquals(emptyList<AdSession>(), repo.recent(0).first())
        assertEquals(emptyList<Event>(), db.events().recent(false).first())
        assertEquals(1, dao.allowances(0).first().size)
        assertEquals(1, dao.apps().first().size)
    }
}
