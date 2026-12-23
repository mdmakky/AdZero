package app.adzero.data

import app.adzero.engine.FlowVerdict
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Local connection history: one row per new flow, same bounds and `logActivity` switch as [EventLog]. */
@Singleton
class FlowLog @Inject constructor(private val dao: FlowEventDao, private val settings: SettingsRepository) {
    // Under load the oldest unsaved rows are dropped; the forwarding thread never waits for the disk.
    private val queue = Channel<FlowEvent>(1024, BufferOverflow.DROP_OLDEST)

    /** Non-blocking; safe to call from the forwarding or decision thread. */
    fun record(event: FlowEvent) {
        queue.trySend(event)
    }

    /** Writes queued rows in batches until cancelled, trimming to [EventLog.MAX_ROWS] rows and [EventLog.MAX_AGE_DAYS] days. */
    suspend fun writeQueued() {
        while (true) {
            val batch = mutableListOf(queue.receive())
            delay(BATCH_MS)
            while (batch.size < 1024) batch += queue.tryReceive().getOrNull() ?: break
            if (!settings.settings.first().logActivity) continue
            dao.insertAndTrim(batch, System.currentTimeMillis() - TimeUnit.DAYS.toMillis(EventLog.MAX_AGE_DAYS), EventLog.MAX_ROWS)
        }
    }

    /** Logged connections per verdict since [since]; the log keeps [EventLog.MAX_AGE_DAYS] days at most. */
    fun verdictCounts(since: Long): Flow<Map<FlowVerdict, Long>> = dao.verdictCounts(since).map { rows -> rows.associate { it.verdict to it.count } }

    /** The newest [limit] logged connections, any app. */
    fun recent(limit: Int): Flow<List<FlowEvent>> = dao.recent(limit)

    /** The newest 200 flows of [uid]. */
    fun recentFor(uid: Int): Flow<List<FlowEvent>> = dao.recentFor(uid)

    /** UID to the time of its newest flow, for the "recently active" sort and filter. */
    fun lastActive(): Flow<Map<Int, Long>> = dao.lastActive().map { rows -> rows.associate { it.uid to it.time } }

    /** Flows since [since] to port 853 or to one of [addresses], newest first, at most 1,000. */
    suspend fun toResolvers(since: Long, addresses: List<String>): List<FlowEvent> = dao.toResolvers(since, addresses)

    suspend fun clear() = dao.clear()

    private companion object {
        const val BATCH_MS = 500L
    }
}
