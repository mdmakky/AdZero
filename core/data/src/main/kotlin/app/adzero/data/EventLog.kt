package app.adzero.data

import app.adzero.engine.DnsEvent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Local lookup history, capped at [MAX_ROWS] rows and [MAX_AGE_DAYS] days. */
@Singleton
class EventLog @Inject constructor(private val dao: EventDao, private val reward: RewardDao, private val settings: SettingsRepository) {
    // Under extreme load the oldest unsaved events are dropped; DNS answers never wait for the disk.
    private val queue = Channel<Pair<Long, DnsEvent>>(1024, BufferOverflow.DROP_OLDEST)

    fun recent(blockedOnly: Boolean): Flow<List<Event>> = dao.recent(blockedOnly)

    fun record(event: DnsEvent) {
        queue.trySend(System.currentTimeMillis() to event)
    }

    /** Writes queued events in batches until cancelled. */
    suspend fun writeQueued() {
        while (true) {
            val batch = mutableListOf(queue.receive())
            delay(BATCH_MS)
            while (batch.size < 1024) batch += queue.tryReceive().getOrNull() ?: break
            if (!settings.settings.first().logActivity) continue
            // The UID is read now, not when queued: in DNS-only mode the app is often known only after the answer.
            val rows = batch.map { (time, e) -> Event(time = time, domain = e.domain, type = e.type, outcome = e.outcome, uid = e.uid, category = e.category) }
            dao.insertAndTrim(rows, System.currentTimeMillis() - TimeUnit.DAYS.toMillis(MAX_AGE_DAYS), MAX_ROWS)
        }
    }

    /**
     * Clears every activity table: lookups, connections, [PrivacyStats] and [AdActivity] sessions. Ad allowances
     * and per-app choices are settings, not logs, and stay.
     */
    suspend fun clear() {
        dao.clearActivity()
        reward.clearSessions()
    }

    companion object {
        const val MAX_ROWS = 5_000
        const val MAX_AGE_DAYS = 7L
        private const val BATCH_MS = 500L
    }
}
