package app.adzero.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.adzero.engine.Asker
import app.adzero.engine.Category
import app.adzero.engine.DnsEvent
import app.adzero.engine.Outcome
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrivacyStatsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val tokyo = ZoneId.of("Asia/Tokyo")
    private var now = ZonedDateTime.of(2026, 12, 22, 12, 0, 0, 0, tokyo).toInstant().toEpochMilli()

    private fun settings() = SettingsRepository(PreferenceDataStoreFactory.create { tmp.root.resolve("s.preferences_pb") })

    private fun stats(dao: RecordingStatDao, settings: SettingsRepository = settings(), legacy: Boolean = false) =
        PrivacyStats(dao, settings, { now }, { tokyo }, legacy)

    private fun event(domain: String, outcome: Outcome = Outcome.BLOCKED_BY_LIST, uid: Int? = 10_001, category: Category? = Category.ADS) =
        DnsEvent(domain, 1, outcome, category, Asker(uid))

    @Test fun aBatchIsSummedPerDayDomainAppAndVerdict() = runTest {
        val dao = RecordingStatDao()
        val stats = stats(dao)
        repeat(3) { stats.record(event("ads.example")) }
        stats.record(event("ads.example", uid = 10_002))
        stats.record(event("ads.example", outcome = Outcome.ALLOWED_BY_RULE, category = null))
        stats.record(event("ads.example", uid = null))
        stats.record(event("ads.example", outcome = Outcome.FAILED, category = null)) // not counted
        backgroundScope.launch(Dispatchers.Default) { stats.writeQueued() }
        dao.awaitBatches(1)

        val today = LocalDate.of(2026, 12, 22).toEpochDay().toInt()
        assertEquals(
            setOf(
                DomainStat(today, "ads.example", 10_001, Category.ADS, true, 3),
                DomainStat(today, "ads.example", 10_002, Category.ADS, true, 1),
                DomainStat(today, "ads.example", 10_001, null, false, 1),
                DomainStat(today, "ads.example", DomainStat.NO_UID, Category.ADS, true, 1),
            ),
            dao.batches.single().toSet(),
        )
        assertEquals(today - 29, dao.minDays.single())
        assertEquals(50_000, dao.keeps.single())
        assertEquals(false, dao.legacy.single())
    }

    @Test fun dayBoundaryIsLocalMidnight() = runTest {
        val dao = RecordingStatDao()
        val stats = stats(dao, legacy = true)
        // Both are 21 December in UTC; in Tokyo they fall either side of midnight.
        now = ZonedDateTime.of(2026, 12, 21, 23, 59, 59, 0, tokyo).toInstant().toEpochMilli()
        stats.record(event("a.example"))
        now += 2_000
        stats.record(event("a.example"))
        backgroundScope.launch(Dispatchers.Default) { stats.writeQueued() }
        dao.awaitBatches(1)

        assertEquals(
            listOf(LocalDate.of(2026, 12, 21).toEpochDay().toInt(), LocalDate.of(2026, 12, 22).toEpochDay().toInt()),
            dao.batches.single().map { it.day }.sorted(),
        )
        assertEquals(true, dao.legacy.single())
        assertEquals(stats.today(), LocalDate.of(2026, 12, 22).toEpochDay().toInt())
    }

    @Test fun activityOffWritesNothing() = runTest {
        val dao = RecordingStatDao()
        val stats = stats(dao, settings().apply { setLogActivity(false) })
        stats.record(event("a.example"))
        backgroundScope.launch(Dispatchers.Default) { stats.writeQueued() }
        withContext(Dispatchers.Default) { delay(3_000) } // one 2 s batch plus the settings read
        assertEquals(emptyList<List<DomainStat>>(), dao.batches)
    }

    @Test fun aBurstNeverBlocksAndStaysWithinTheRowBudget() = runTest {
        val dao = RecordingStatDao()
        val stats = stats(dao)
        val start = System.nanoTime()
        repeat(10_000) { stats.record(event("d$it.example")) } // would hang here if record could block
        assertTrue("record took ${(System.nanoTime() - start) / 1_000_000} ms", System.nanoTime() - start < 1_000_000_000)

        backgroundScope.launch(Dispatchers.Default) { stats.writeQueued() }
        dao.awaitBatches(1)

        val rows = dao.batches.single()
        assertEquals(4096, rows.size) // the queue keeps the newest 4,096; the rest is dropped, not waited for
        assertTrue(rows.any { it.domain == "d9999.example" })
        assertTrue(rows.size <= PrivacyStats.MAX_ROWS)
    }
}

private class RecordingStatDao : StatDao {
    val batches: MutableList<List<DomainStat>> = java.util.Collections.synchronizedList(mutableListOf())
    val minDays: MutableList<Int> = java.util.Collections.synchronizedList(mutableListOf())
    val keeps: MutableList<Int> = java.util.Collections.synchronizedList(mutableListOf())
    val legacy: MutableList<Boolean> = java.util.Collections.synchronizedList(mutableListOf())

    suspend fun awaitBatches(n: Int) = withContext(Dispatchers.Default) {
        withTimeout(10_000) { while (keeps.size < n) delay(10) }
    }

    override suspend fun addAndTrim(rows: List<DomainStat>, legacy: Boolean, minDay: Int, keep: Int) {
        batches += rows
        this.legacy += legacy
        minDays += minDay
        keeps += keep
    }

    override suspend fun upsert(day: Int, domain: String, uid: Int, category: Category?, blocked: Boolean, count: Int) = error("unused")
    override suspend fun addTo(day: Int, domain: String, uid: Int, category: Category?, blocked: Boolean, count: Int) = error("unused")
    override suspend fun insertNew(day: Int, domain: String, uid: Int, category: Category?, blocked: Boolean, count: Int) = error("unused")
    override suspend fun trimAge(minDay: Int) = error("unused")
    override suspend fun trimRows(keep: Int) = error("unused")
    override suspend fun count(): Int = error("unused")
    override fun dayTotals(from: Int, to: Int): Flow<List<DayTotal>> = emptyFlow()
    override fun topDomains(from: Int, to: Int, blocked: Boolean?, category: Category?, uid: Int?, limit: Int): Flow<List<DomainCount>> = emptyFlow()
    override fun appCounts(from: Int, to: Int): Flow<List<AppCount>> = emptyFlow()
    override fun domainHistory(domain: String): Flow<List<DomainDay>> = emptyFlow()
    override suspend fun clear() = error("unused")
}
