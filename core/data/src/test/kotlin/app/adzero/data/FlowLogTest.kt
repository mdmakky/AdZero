package app.adzero.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.adzero.engine.FlowVerdict
import app.adzero.engine.NetworkKind
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FlowLogTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun event(port: Int) = FlowEvent(
        time = 1, uid = 10_001, packageName = "a", protocol = 6, remoteAddress = "192.0.2.1", remotePort = port,
        network = NetworkKind.WIFI, verdict = FlowVerdict.BLOCKED_BY_RULE,
    )

    private fun settings() = SettingsRepository(PreferenceDataStoreFactory.create { tmp.root.resolve("s.preferences_pb") })

    @Test fun recordNeverBlocksAndKeepsTheNewest() = runTest {
        val dao = RecordingFlowEventDao()
        val log = FlowLog(dao, settings())
        repeat(10_000) { log.record(event(it)) } // would hang here if record could block

        backgroundScope.launch(Dispatchers.Default) { log.writeQueued() }
        dao.awaitBatches(1)

        val written = dao.batches.flatten()
        assertEquals(1024, written.size)
        assertEquals(9_999, written.last().remotePort)
        assertTrue(dao.batches.all { it.size <= 1024 })
    }

    @Test fun writesWithTheEventLogBounds() = runTest {
        val dao = RecordingFlowEventDao()
        val log = FlowLog(dao, settings())
        log.record(event(1))
        backgroundScope.launch(Dispatchers.Default) { log.writeQueued() }
        dao.awaitBatches(1)

        assertEquals(listOf(5_000), dao.keeps)
        val age = System.currentTimeMillis() - dao.befores.single()
        assertTrue(age in TimeUnit.DAYS.toMillis(7)..TimeUnit.DAYS.toMillis(7) + 60_000)
    }

    @Test fun logActivityOffWritesNothing() = runTest {
        val dao = RecordingFlowEventDao()
        val settings = settings().apply { setLogActivity(false) }
        val log = FlowLog(dao, settings)
        log.record(event(1))
        backgroundScope.launch(Dispatchers.Default) { log.writeQueued() }
        withContext(Dispatchers.Default) { delay(1_500) } // one 500 ms batch plus the settings read
        assertEquals(emptyList<List<FlowEvent>>(), dao.batches)
    }

    @Test fun lastActiveIsAMap() = runTest {
        val dao = RecordingFlowEventDao()
        assertEquals(mapOf(10_001 to 9L), FlowLog(dao, settings()).lastActive().first())
    }
}

/** Written to from the log's real dispatcher; the test only reads after [awaitBatches]. */
private class RecordingFlowEventDao : FlowEventDao {
    val batches: MutableList<List<FlowEvent>> = java.util.Collections.synchronizedList(mutableListOf())
    val befores: MutableList<Long> = java.util.Collections.synchronizedList(mutableListOf())
    val keeps: MutableList<Int> = java.util.Collections.synchronizedList(mutableListOf())

    // DataStore reads run on real IO threads, so this waits in real time rather than virtual time.
    suspend fun awaitBatches(n: Int) = withContext(Dispatchers.Default) {
        withTimeout(5_000) { while (keeps.size < n) delay(10) }
    }

    override fun recentFor(uid: Int): Flow<List<FlowEvent>> = emptyFlow()
    override fun lastActive(): Flow<List<UidActivity>> = flowOf(listOf(UidActivity(10_001, 9)))
    override suspend fun toResolvers(since: Long, addresses: List<String>) = emptyList<FlowEvent>()
    override suspend fun count() = batches.sumOf { it.size }
    override fun verdictCounts(since: Long): Flow<List<VerdictCount>> = emptyFlow()
    override fun recent(limit: Int): Flow<List<FlowEvent>> = emptyFlow()
    override suspend fun insert(events: List<FlowEvent>) {
        batches += events
    }
    override suspend fun trim(before: Long, keep: Int) {
        befores += before
        keeps += keep
    }
    override suspend fun clear() = batches.clear()
}
