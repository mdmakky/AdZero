package app.adzero.data

import android.os.Build
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import app.adzero.engine.Category
import app.adzero.engine.DnsEvent
import app.adzero.engine.Outcome
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

@Dao
interface StatDao {
    /** SQLite 3.24+ (API 30+). */
    @Query(
        """INSERT INTO domain_stat (day, domain, uid, category, blocked, count) VALUES (:day, :domain, :uid, :category, :blocked, :count)
        ON CONFLICT (day, domain, uid, blocked) DO UPDATE SET count = count + excluded.count, category = excluded.category""",
    )
    suspend fun upsert(day: Int, domain: String, uid: Int, category: Category?, blocked: Boolean, count: Int)

    /** API 29 (SQLite 3.22) has no upsert: add to an existing row, then insert if there was none. */
    @Query(
        """UPDATE domain_stat SET count = count + :count, category = :category
        WHERE day = :day AND domain = :domain AND uid = :uid AND blocked = :blocked""",
    )
    suspend fun addTo(day: Int, domain: String, uid: Int, category: Category?, blocked: Boolean, count: Int)

    @Query("INSERT OR IGNORE INTO domain_stat (day, domain, uid, category, blocked, count) VALUES (:day, :domain, :uid, :category, :blocked, :count)")
    suspend fun insertNew(day: Int, domain: String, uid: Int, category: Category?, blocked: Boolean, count: Int)

    @Query("DELETE FROM domain_stat WHERE day < :minDay")
    suspend fun trimAge(minDay: Int)

    // ponytail: row-level cut inside the oldest day kept, so that day may read low; whole-day cuts if that confuses.
    @Query(
        """DELETE FROM domain_stat WHERE rowid IN
        (SELECT rowid FROM domain_stat ORDER BY day LIMIT MAX(0, (SELECT COUNT(*) FROM domain_stat) - :keep))""",
    )
    suspend fun trimRows(keep: Int)

    /** Adds [rows] to the stored counts, then drops days before [minDay] and the oldest rows beyond [keep]. */
    @Transaction
    suspend fun addAndTrim(rows: List<DomainStat>, legacy: Boolean, minDay: Int, keep: Int) {
        for (r in rows) {
            if (legacy) {
                addTo(r.day, r.domain, r.uid, r.category, r.blocked, r.count)
                insertNew(r.day, r.domain, r.uid, r.category, r.blocked, r.count)
            } else {
                upsert(r.day, r.domain, r.uid, r.category, r.blocked, r.count)
            }
        }
        trimAge(minDay)
        trimRows(keep)
    }

    @Query("SELECT COUNT(*) FROM domain_stat")
    suspend fun count(): Int

    @Query(
        """SELECT day, category, blocked, SUM(count) AS count FROM domain_stat WHERE day BETWEEN :from AND :to
        GROUP BY day, category, blocked ORDER BY day""",
    )
    fun dayTotals(from: Int, to: Int): Flow<List<DayTotal>>

    @Query(
        """SELECT domain, MAX(category) AS category, blocked, SUM(count) AS count,
            COUNT(DISTINCT CASE WHEN uid != -1 THEN uid END) AS apps
        FROM domain_stat WHERE day BETWEEN :from AND :to
            AND (:blocked IS NULL OR blocked = :blocked) AND (:category IS NULL OR category = :category)
            AND (:uid IS NULL OR uid = :uid)
        GROUP BY domain, blocked ORDER BY SUM(count) DESC, domain LIMIT :limit""",
    )
    fun topDomains(from: Int, to: Int, blocked: Boolean?, category: Category?, uid: Int?, limit: Int): Flow<List<DomainCount>>

    @Query(
        """SELECT uid, SUM(CASE WHEN blocked THEN 0 ELSE count END) AS allowed, SUM(CASE WHEN blocked THEN count ELSE 0 END) AS blocked,
            SUM(CASE WHEN category = 'TRACKERS' THEN count ELSE 0 END) AS trackers, COUNT(DISTINCT domain) AS domains
        FROM domain_stat WHERE day BETWEEN :from AND :to GROUP BY uid ORDER BY SUM(count) DESC, uid""",
    )
    fun appCounts(from: Int, to: Int): Flow<List<AppCount>>

    @Query("SELECT day, uid, blocked, SUM(count) AS count FROM domain_stat WHERE domain = :domain GROUP BY day, uid, blocked ORDER BY day")
    fun domainHistory(domain: String): Flow<List<DomainDay>>

    @Query("DELETE FROM domain_stat")
    suspend fun clear()
}

/**
 * Lookup counts per day, domain, app and verdict, kept [MAX_AGE_DAYS] days and at most [MAX_ROWS] rows. Same
 * shape and `logActivity` switch as [EventLog]. Days are local days since the epoch ([today]).
 */
@Singleton
class PrivacyStats internal constructor(
    private val dao: StatDao,
    private val settings: SettingsRepository,
    private val clock: () -> Long,
    private val zone: () -> ZoneId,
    /** Two-statement upsert for API 29, whose SQLite predates `ON CONFLICT DO UPDATE`. */
    private val legacyUpsert: Boolean,
) {
    @Inject constructor(dao: StatDao, settings: SettingsRepository) :
        this(dao, settings, System::currentTimeMillis, ZoneId::systemDefault, Build.VERSION.SDK_INT < Build.VERSION_CODES.R)

    /** The event is kept, not its UID: in DNS-only mode the app is often known only after the answer. */
    private class Lookup(val time: Long, val event: DnsEvent)

    private data class Key(val day: Int, val domain: String, val uid: Int, val blocked: Boolean)

    // ponytail: 4,096 pending lookups (about 2,000 a second) before the oldest are dropped; counts are lower bounds anyway.
    private val queue = Channel<Lookup>(CAPACITY, BufferOverflow.DROP_OLDEST)

    /** Never blocks. FAILED lookups got no answer from AdZero, so they are neither allowed nor blocked and are not counted. */
    fun record(event: DnsEvent) {
        if (event.outcome == Outcome.FAILED) return
        queue.trySend(Lookup(clock(), event))
    }

    /** Writes queued lookups every [BATCH_MS] as summed rows until cancelled. */
    suspend fun writeQueued() {
        while (true) {
            val batch = mutableListOf(queue.receive())
            delay(BATCH_MS)
            while (batch.size < CAPACITY) batch += queue.tryReceive().getOrNull() ?: break
            if (!settings.settings.first().logActivity) continue
            val zone = zone()
            val rows = batch.groupBy { Key(dayOf(it.time, zone), it.event.domain, it.event.uid ?: DomainStat.NO_UID, it.event.outcome.blocked) }.map { (k, all) ->
                DomainStat(k.day, k.domain, k.uid, all.last().event.category, k.blocked, all.size)
            }
            dao.addAndTrim(rows, legacyUpsert, today() - MAX_AGE_DAYS + 1, MAX_ROWS)
        }
    }

    /** Today as a local day since the epoch, the unit every read takes. */
    fun today(): Int = dayOf(clock(), zone())

    /** Blocked and allowed totals per day and category, [from] to [to] inclusive. */
    fun dayTotals(from: Int, to: Int): Flow<List<DayTotal>> = dao.dayTotals(from, to)

    /** The most looked-up domains; each null filter matches everything. A domain both blocked and allowed is two rows. */
    fun topDomains(
        from: Int,
        to: Int,
        blocked: Boolean? = null,
        category: Category? = null,
        uid: Int? = null,
        limit: Int = 50,
    ): Flow<List<DomainCount>> = dao.topDomains(from, to, blocked, category, uid, limit)

    /** One row per app, busiest first. Trackers are lookups a TRACKERS list matched, blocked or not. */
    fun appCounts(from: Int, to: Int): Flow<List<AppCount>> = dao.appCounts(from, to)

    /** Every stored day of [domain], per app and verdict. */
    fun domainHistory(domain: String): Flow<List<DomainDay>> = dao.domainHistory(domain)

    suspend fun clear() = dao.clear()

    companion object {
        const val MAX_ROWS = 50_000
        /** Today and the 29 days before it. */
        const val MAX_AGE_DAYS = 30
        private const val CAPACITY = 4096
        private const val BATCH_MS = 2_000L

        internal fun dayOf(time: Long, zone: ZoneId): Int =
            Instant.ofEpochMilli(time).atZone(zone).toLocalDate().toEpochDay().toInt()
    }
}
