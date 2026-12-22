package app.adzero.data

import app.adzero.engine.AdActivityState
import app.adzero.engine.AdCatalog
import app.adzero.engine.AdClassifier
import app.adzero.engine.AdLookup
import app.adzero.engine.DnsEvent
import app.adzero.engine.Outcome
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first

/**
 * Ad activity per app (M4): lookups are batched like [PrivacyStats], grouped into sessions by the engine's
 * classifier, and stored at most [MAX_AGE_DAYS] days and [MAX_SESSIONS] sessions. The stored finding is
 * always the classifier's. Same `logActivity` switch and "Clear" as [EventLog].
 *
 * @param classify `AdClassifier.offer`; it keeps the open sessions, so this is its only caller.
 */
@Singleton
class AdActivity internal constructor(
    private val dao: RewardDao,
    private val settings: SettingsRepository,
    private val apps: InstalledApps,
    private val appSettings: RewardAppSettings,
    private val classify: (List<AdLookup>, Long) -> List<AdActivityState>,
    private val clock: () -> Long,
) {
    /** [catalog] comes from the app: debug builds add the test lab's family (`AdNetworks.LAB`). */
    @Inject constructor(
        dao: RewardDao,
        settings: SettingsRepository,
        apps: InstalledApps,
        appSettings: RewardAppSettings,
        catalog: AdCatalog,
    ) : this(dao, settings, apps, appSettings, AdClassifier(catalog)::offer, System::currentTimeMillis)

    /** The event is kept, not its UID: in DNS-only mode the app is often known only after the answer. */
    private class Lookup(val time: Long, val event: DnsEvent)

    // ponytail: 4,096 pending lookups before the oldest are dropped, as in PrivacyStats.
    private val queue = Channel<Lookup>(CAPACITY, BufferOverflow.DROP_OLDEST)

    /** Classifier session key to its row; only [writeQueued] touches it. Closed sessions leave. */
    private val rows = HashMap<Long, Long>()

    private val written = MutableSharedFlow<AdSession>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Each session just written, with its row id. The service's opt-in notification listens. */
    val writes: SharedFlow<AdSession> = written

    /** Never blocks. FAILED lookups got no answer from AdZero, so they say nothing about ads. */
    fun record(event: DnsEvent) {
        if (event.outcome == Outcome.FAILED) return
        queue.trySend(Lookup(clock(), event))
    }

    /** Classifies and writes queued lookups every [BATCH_MS] until cancelled. */
    suspend fun writeQueued() {
        while (true) {
            val batch = mutableListOf(queue.receive())
            delay(BATCH_MS)
            while (batch.size < CAPACITY) batch += queue.tryReceive().getOrNull() ?: break
            if (!settings.settings.first().logActivity) continue
            val now = clock()
            val states = classify(batch.map { AdLookup(it.time, it.event.uid ?: DomainStat.NO_UID, it.event.domain, it.event.outcome, it.event.category) }, now)
            if (states.isNotEmpty()) write(states, now)
        }
    }

    private suspend fun write(states: List<AdActivityState>, now: Long) {
        // ponytail: one package per UID; apps sharing a UID show as whichever PackageManager listed first.
        val packages = apps.packages.value.reversed().associate { it.uid to it.packageName }
        val choices = appSettings.apps.first()
        val kept = states.filter { s -> packages[s.uid]?.let { choices[it]?.monitor } != false }
        val sessions = kept.map { s ->
            AdSession(
                id = rows[s.key] ?: 0, uid = s.uid, packageName = packages[s.uid], startedAt = s.startedAt, lastAt = s.lastAt,
                families = s.families.sorted().joinToString(","), blocked = s.blocked, allowed = s.allowed,
                finding = s.finding, confidence = s.confidence,
            ) to s.domains.map { (k, count) -> AdSessionDomain(0, k.domain, k.blocked, count, k.family) }
        }
        val ids = dao.writeAndTrim(sessions, now - TimeUnit.DAYS.toMillis(MAX_AGE_DAYS), MAX_SESSIONS)
        kept.zip(ids).forEach { (s, id) -> rows[s.key] = id }
        sessions.zip(ids).forEach { (s, id) -> written.tryEmit(s.first.copy(id = id)) }
        states.forEach { if (it.closed || it !in kept) rows.remove(it.key) }
    }

    companion object {
        const val MAX_SESSIONS = 5_000
        const val MAX_AGE_DAYS = 30L
        private const val CAPACITY = 4096
        private const val BATCH_MS = 2_000L
    }
}
