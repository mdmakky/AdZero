package app.adzero.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.engine.Category
import app.adzero.engine.FlowVerdict
import app.adzero.engine.NetworkKind
import app.adzero.engine.Outcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        AdZeroDatabase::class.java,
    ).addCallback(DefaultBlocklist).build()
    private val dao = db.stats()

    @After fun close() = db.close()

    private fun stat(day: Int, domain: String, count: Int, uid: Int = 10_001, blocked: Boolean = true, category: Category? = Category.ADS) =
        DomainStat(day, domain, uid, category, blocked, count)

    private suspend fun countsOf(day: Int) = dao.topDomains(day, day, null, null, null, 100).first().associate { (it.domain to it.blocked) to it.count }

    /** The API 30+ upsert and the API 29 two-statement path must store the same counts. */
    private fun countsAddUpAcrossBatches(legacy: Boolean) = runTest {
        dao.addAndTrim(listOf(stat(100, "a", 3), stat(100, "b", 1)), legacy, 0, 50_000)
        dao.addAndTrim(listOf(stat(100, "a", 2), stat(100, "a", 4, blocked = false)), legacy, 0, 50_000)
        dao.addAndTrim(listOf(stat(100, "a", 5)), legacy, 0, 50_000)
        assertEquals(mapOf(("a" to true) to 10L, ("a" to false) to 4L, ("b" to true) to 1L), countsOf(100))
        assertEquals(3, dao.count())
    }

    @Test fun countsAddUpAcrossBatches() = countsAddUpAcrossBatches(legacy = false)

    // ponytail: no API 29 emulator here, so the fallback SQL runs on API 35 SQLite, forced by the flag.
    @Test fun countsAddUpAcrossBatchesWithTheApi29Fallback() = countsAddUpAcrossBatches(legacy = true)

    @Test fun trimDropsDaysPastTheWindowAndOldestDaysFirst() = runTest {
        dao.addAndTrim(listOf(stat(69, "old", 1), stat(70, "x", 1), stat(70, "y", 1), stat(71, "x", 1), stat(72, "x", 1)), false, 70, 50_000)
        assertEquals(4, dao.count()) // day 69 is past the window
        dao.addAndTrim(listOf(stat(72, "y", 1)), false, 70, 3)
        assertEquals(mapOf(70 to 0, 71 to 1, 72 to 2), (70..72).associateWith { countsOf(it).size })
    }

    @Test fun readModels() = runTest {
        dao.addAndTrim(
            listOf(
                stat(10, "t.example", 4, category = Category.TRACKERS),
                stat(10, "t.example", 1, uid = 10_002, blocked = false, category = Category.TRACKERS),
                stat(11, "t.example", 2, uid = DomainStat.NO_UID, category = Category.TRACKERS),
                stat(11, "ads.example", 7),
                stat(11, "ok.example", 9, blocked = false, category = null),
            ),
            false, 0, 50_000,
        )
        assertEquals(
            listOf(
                DayTotal(10, Category.TRACKERS, false, 1), DayTotal(10, Category.TRACKERS, true, 4),
                DayTotal(11, null, false, 9), DayTotal(11, Category.ADS, true, 7), DayTotal(11, Category.TRACKERS, true, 2),
            ),
            dao.dayTotals(10, 11).first().sortedWith(compareBy({ it.day }, { it.category?.ordinal ?: -1 }, { it.blocked })),
        )
        assertEquals(
            listOf(DomainCount("ads.example", Category.ADS, true, 7, 1), DomainCount("t.example", Category.TRACKERS, true, 6, 1)),
            dao.topDomains(10, 11, true, null, null, 10).first(),
        )
        assertEquals(listOf("t.example"), dao.topDomains(10, 11, null, Category.TRACKERS, 10_002, 10).first().map { it.domain })
        assertEquals(1, dao.topDomains(10, 11, null, null, null, 1).first().size)
        assertEquals(
            listOf(AppCount(10_001, 9, 11, 4, 3), AppCount(DomainStat.NO_UID, 0, 2, 2, 1), AppCount(10_002, 1, 0, 1, 1)),
            dao.appCounts(10, 11).first(),
        )
        assertEquals(
            listOf(DomainDay(10, 10_001, true, 4), DomainDay(10, 10_002, false, 1), DomainDay(11, DomainStat.NO_UID, true, 2)),
            dao.domainHistory("t.example").first().sortedWith(compareBy({ it.day }, { it.uid })),
        )
    }

    @Test fun clearActivityEmptiesEveryActivityTable() = runTest {
        db.events().insert(listOf(Event(time = 1, domain = "a", type = 1, outcome = Outcome.ALLOWED)))
        db.flowEvents().insert(
            listOf(FlowEvent(time = 1, uid = 1, packageName = null, protocol = 6, remoteAddress = "192.0.2.1", remotePort = 1, network = NetworkKind.WIFI, verdict = FlowVerdict.ALLOWED)),
        )
        dao.addAndTrim(listOf(stat(1, "a", 1)), false, 0, 50_000)
        db.rules().put(Rule("kept.example", true))

        val settings = SettingsRepository(androidx.datastore.preferences.core.PreferenceDataStoreFactory.create {
            java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "clear-${System.nanoTime()}.preferences_pb")
        })
        val ads = AdActivity(db.reward(), settings, InstalledApps({ emptyList() }, backgroundScope), RewardAppSettings(db.reward()), { { _, _ -> emptyList() } }, { 0L })
        EventLog(db.events(), ads, settings).clear()

        assertEquals(emptyList<Event>(), db.events().recent(false).first())
        assertEquals(0, db.flowEvents().count())
        assertEquals(0, dao.count())
        assertEquals(1, db.rules().all().first().size) // rules are settings, not activity
    }
}
